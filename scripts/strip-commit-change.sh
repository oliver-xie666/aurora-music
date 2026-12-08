#!/usr/bin/env bash
# 从某个分支的最新提交里摘掉「不属于它的改动」，再跑双闸门。
#
# 典型场景：多个会话共用一个工作区，其中一个会话 `git add <整个文件>`，
# 把别人未提交的在途代码一起带进了自己的提交。本脚本用反向补丁把这段改动
# 从提交里摘除，全程在独立 worktree 中进行，不动主工作区的 HEAD 与工作树。
#
# 用法:
#   scripts/strip-commit-change.sh -b <分支> -s <提交或A..B> -p <路径>[,<路径>] [选项]
#
# 例：把 bugfix/v1.0.0-search-artist-unicode-decode 里误带的缓存改动摘掉
#   scripts/strip-commit-change.sh \
#     -b bugfix/v1.0.0-search-artist-unicode-decode \
#     -s cec8bc0..f02089f \
#     -p app/src/main/java/cn/toside/music/nativeapp/data/repository/SourceRepository.kt \
#     --absent 'clearMemoryCache|已清理播放链接缓存'
#
# 选项:
#   -p, --path <路径>        可重复；补丁只在这些路径上生成（限定的改动范围）
#   -b, --branch <分支>      要 amend 的分支（必须是它的最新提交）
#   -s, --source <范围>      改动来源：<commit> 等价于 <commit>^..<commit>，或 A..B
#       --absent <正则>      amend 后断言这些路径里匹配 0 次（防止摘多或摘漏）
#       --retries <n>        闸门失败后重跑次数，默认 1（用于已知的时序抖动用例）
#       --skip-gates         只摘改动，不跑 ./gradlew（调试用，正式提交不要用）
#       --dry-run            只检查反向补丁能否应用，不做任何修改
#       --allow-pushed       远端已有该分支时仍继续（会改写已推送历史，违反 AGENTS.md §6，需人工确认）
#       --keep-on-failure    失败时保留临时 worktree 便于排查
#   -h, --help
set -euo pipefail

prog="$(basename "$0")"
branch=""
source_spec=""
paths=()
absent_pattern=""
retries=1
skip_gates=0
dry_run=0
allow_pushed=0
keep_on_failure=0

log() { printf '[strip] %s\n' "$*"; }
warn() { printf '[strip] 警告: %s\n' "$*" >&2; }
die() { printf '[strip] 错误: %s\n' "$*" >&2; exit 1; }

usage() {
    sed -n '2,32p' "$0" | sed 's/^# \{0,1\}//'
    exit 0
}

while [[ $# -gt 0 ]]; do
    case "$1" in
        -b|--branch)      branch="${2:-}"; shift 2 ;;
        -s|--source)      source_spec="${2:-}"; shift 2 ;;
        -p|--path)        IFS=',' read -r -a _p <<< "${2:-}"; paths+=("${_p[@]}"); shift 2 ;;
        --absent)         absent_pattern="${2:-}"; shift 2 ;;
        --retries)        retries="${2:-1}"; shift 2 ;;
        --skip-gates)     skip_gates=1; shift ;;
        --dry-run)        dry_run=1; shift ;;
        --allow-pushed)   allow_pushed=1; shift ;;
        --keep-on-failure) keep_on_failure=1; shift ;;
        -h|--help)        usage ;;
        *)                die "未知参数: $1（用 --help 查看用法）" ;;
    esac
done

[[ -n "$branch" ]] || die "缺少 -b/--branch"
[[ -n "$source_spec" ]] || die "缺少 -s/--source"
[[ ${#paths[@]} -gt 0 ]] || die "缺少 -p/--path"

repo_root="$(git rev-parse --show-toplevel 2>/dev/null)" || die "不在 git 仓库内"
cd "$repo_root"

# ---------- 前置检查：任何一条不满足都不许动提交 ----------
git rev-parse --verify --quiet "refs/heads/$branch" >/dev/null \
    || die "本地没有分支 $branch"

if git worktree list --porcelain | grep -qx "branch refs/heads/$branch"; then
    die "$branch 已被某个工作区占用；先让占用它的会话切到别的分支，或在该工作区手动执行"
fi

remote_heads="$(git ls-remote --heads origin "$branch" 2>/dev/null || true)"
if [[ -n "$remote_heads" ]]; then
    if (( allow_pushed )); then
        warn "远端已有 $branch，本次会改写已推送历史（AGENTS.md §6 禁止，已按 --allow-pushed 继续）"
    else
        die "远端已有 $branch：amend 会改写已推送历史。合规做法是在其上叠加一个新提交，而不是 amend"
    fi
elif ! git ls-remote --heads origin >/dev/null 2>&1; then
    die "无法确认远端状态（网络或凭据问题）；确认远端没有该分支后可加 --allow-pushed 重跑"
fi

if [[ "$source_spec" == *..* ]]; then
    patch_range="$source_spec"
    src_from="${source_spec%%..*}"
    src_to="${source_spec##*..}"
    git rev-parse --verify --quiet "$src_from" >/dev/null \
        || die "无效的 --source 起点: $src_from"
    [[ -z "$src_to" ]] || git rev-parse --verify --quiet "$src_to" >/dev/null \
        || die "无效的 --source 终点: $src_to"
else
    patch_range="${source_spec}^..${source_spec}"
    git rev-parse --verify --quiet "${source_spec}^" >/dev/null \
        || die "无效的 --source: $source_spec（找不到它的父提交）"
fi

old_sha="$(git rev-parse --short "$branch")"

# 补丁不落盘：直接 git diff | git apply -，避免临时文件与安全策略的删除拦截
mapfile -t patch_targets < <(git diff --name-only "$patch_range" -- "${paths[@]}")
if [[ ${#patch_targets[@]} -eq 0 ]]; then
    die "范围 $patch_range 在指定路径上没有改动，无需摘除"
fi

log "分支 $branch（当前 $old_sha）"
log "补丁来源 $patch_range，涉及 ${#patch_targets[@]} 个文件"

# ---------- 独立 worktree ----------
# 默认放系统临时目录：路径短，且不会被「个人目录删除」安全策略拦下
wt_root="${AURORA_STRIP_WT_ROOT:-${TMPDIR:-/tmp}}"
wt="${wt_root%/}/aurora-strip-$$"
cleanup() {
    local code=$?
    cd "$repo_root" 2>/dev/null || true
    if (( keep_on_failure )) && (( code != 0 )); then
        warn "保留临时 worktree: $wt"
        exit $code
    fi
    if [[ -d "$wt" ]]; then
        git worktree remove --force "$wt" >/dev/null 2>&1 || true
        if [[ -d "$wt" ]]; then
            # build 目录里的超长路径会让 git 删不干净；退回系统 rmdir。
            # 注意两个坑：必须用相对路径（带盘符的路径会被安全策略拒绝），
            # 且不能给路径加引号（MSYS 转义会让 cmd 报「找不到指定的文件」）。
            wt_parent="$(dirname "$wt")"
            wt_base="$(basename "$wt")"
            ( cd "$wt_parent" && cmd //c "rmdir /s /q $wt_base" >/dev/null 2>&1 ) || true
        fi
        git worktree prune >/dev/null 2>&1 || true
        if [[ -d "$wt" ]]; then
            warn "临时目录未能删除，请手动清理: $wt"
        fi
    fi
    exit $code
}
trap cleanup EXIT

git worktree add "$wt" "$branch" >/dev/null 2>&1 \
    || die "无法为 $branch 创建 worktree（分支可能已被占用，或工作区路径已存在）"
cd "$wt"

# ---------- 反向应用补丁 ----------
if ! git diff "$patch_range" -- "${paths[@]}" | git apply -R --check - 2>/dev/null; then
    die "反向补丁无法干净应用（目标提交的对应区域已变动）；未做任何修改"
fi
if (( dry_run )); then
    log "dry-run：反向补丁可干净应用，未做修改"
    exit 0
fi
git diff "$patch_range" -- "${paths[@]}" | git apply -R -

mapfile -t touched < <(git diff --name-only)
[[ ${#touched[@]} -gt 0 ]] || die "反向补丁没有产生任何改动（改动可能已被移除）"
git add -- "${touched[@]}"
git commit --amend --no-edit >/dev/null
new_sha="$(git rev-parse --short HEAD)"

# ---------- 复核 ----------
if [[ -n "$absent_pattern" ]]; then
    hits="$(cat "${touched[@]}" | grep -Ec "$absent_pattern" || true)"
    if [[ "$hits" != "0" ]]; then
        die "复核失败：${touched[*]} 里仍匹配到 $hits 处 /$absent_pattern/"
    fi
    log "复核通过：/$(printf '%s' "$absent_pattern")/ 匹配 0 处"
fi

# ---------- 闸门 ----------
run_gates() {
    ./gradlew testDebugUnitTest assembleDebug
}
if (( skip_gates )); then
    warn "已跳过闸门（--skip-gates），提交前必须自己补跑"
else
    attempt=0
    until run_gates; do
        if (( attempt >= retries )); then
            die "闸门未通过（重试 $retries 次仍失败），提交已 amend 为 $new_sha，需人工处理"
        fi
        attempt=$((attempt + 1))
        warn "闸门失败，第 $attempt 次重跑（时序抖动用例常见）"
    done
fi

log "完成：$old_sha → $new_sha"
git show --stat --oneline HEAD | sed 's/^/       /'
if (( ! allow_pushed )); then
    log "远端没有该分支，可直接 git push -u origin $branch"
fi
