#!/usr/bin/env bash
# 一键试跑：在一次性沙箱里把 strip-commit-change.sh 的 6 步完整演练一遍。
#
# 不碰任何真实分支、不推送、不读远端历史；跑完自动删掉沙箱分支与目录。
# 适合两种情况：第一次用这个脚本前先看它到底做了什么；改过 strip 脚本后做回归。
#
# 用法:
#   scripts/strip-commit-change-selftest.sh [--base <ref>] [--with-gates] [--keep]
#
#   --base <ref>    沙箱起点提交，默认 HEAD（必须是一个含完整工程的提交）
#   --with-gates    第 5 步真跑 ./gradlew testDebugUnitTest assembleDebug（慢，数分钟）
#   --keep          失败时保留沙箱目录与分支，便于人工复现
#
# 退出码: 0 全部通过 / 1 有用例失败 / 2 环境不满足（不在仓库内、缺 origin）
set -uo pipefail

prog="$(basename "$0")"
base_ref="HEAD"
with_gates=0
keep=0

log()  { printf '[selftest] %s\n' "$*"; }
warn() { printf '[selftest] 警告: %s\n' "$*" >&2; }
rule() { printf '%s\n' "------------------------------------------------------------"; }

usage() {
    sed -n '2,17p' "$0" | sed 's/^# \{0,1\}//'
    exit 0
}

while [[ $# -gt 0 ]]; do
    case "$1" in
        --base)       base_ref="${2:-}"; shift 2 ;;
        --with-gates) with_gates=1; shift ;;
        --keep)       keep=1; shift ;;
        -h|--help)    usage ;;
        *)            warn "未知参数: $1"; usage ;;
    esac
done

repo_root="$(git rev-parse --show-toplevel 2>/dev/null)" || { warn "不在 git 仓库内"; exit 2; }
cd "$repo_root"
git remote get-url origin >/dev/null 2>&1 || { warn "缺少 origin 远端；strip 脚本需要它来判断分支是否已推送"; exit 2; }
[[ -x scripts/strip-commit-change.sh || -f scripts/strip-commit-change.sh ]] \
    || { warn "找不到 scripts/strip-commit-change.sh"; exit 2; }

head_before="$(git rev-parse --short HEAD)"

suffix="$$"
tmp_root="${TMPDIR:-/tmp}"
sb="${tmp_root%/}/aurora-selftest-$suffix"
br_base="selftest/strip-$suffix-base"
br_src="selftest/strip-$suffix-source"
br_tgt="selftest/strip-$suffix-target"
br_occ="selftest/strip-$suffix-occupied"

purged=0
purge() {
    (( purged )) && return 0
    purged=1
    cd "$repo_root" 2>/dev/null || true
    git worktree remove --force "$sb" >/dev/null 2>&1 || true
    git worktree remove --force "${sb}-occupied" >/dev/null 2>&1 || true
    if [[ -d "$sb" ]]; then
        # 与 strip 脚本同一套规避：相对路径 + 不加引号，否则 MSYS 会把参数转义坏
        ( cd "$tmp_root" && cmd //c "rmdir /s /q aurora-selftest-$suffix" >/dev/null 2>&1 ) || true
    fi
    [[ -d "${sb}-occupied" ]] && ( cd "$tmp_root" && cmd //c "rmdir /s /q aurora-selftest-$suffix-occupied" >/dev/null 2>&1 ) || true
    git worktree prune >/dev/null 2>&1 || true
    git branch -D "$br_tgt" "$br_src" "$br_base" "$br_occ" >/dev/null 2>&1 || true
    rm -rf "$sb" "${sb}-occupied" 2>/dev/null || true
}

on_exit() {
    local code=$?
    if (( keep )) && (( code != 0 )); then
        warn "保留沙箱便于排查: $sb"
        warn "分支: $br_base / $br_src / $br_tgt / $br_occ"
        exit $code
    fi
    purge
    exit $code
}
trap on_exit EXIT

# 结果收集：每行 "序号|结论|用例|证据"
results=()
record() { results+=("$1|$2|$3|$4"); }

die_env() { warn "$*"; purge; exit 2; }

# ---------- 沙箱准备（不属于 6 步，只为造出「真实改动 + 误带污染」的混合提交）----------
log "沙箱: $sb"
log "起点: $base_ref（$(git rev-parse --short "$base_ref" 2>/dev/null || echo 无法解析)）"
git rev-parse --verify --quiet "$base_ref^{commit}" >/dev/null || die_env "无法解析 --base $base_ref"
git worktree add "$sb" -b "$br_base" "$base_ref" >/dev/null 2>&1 \
    || die_env "创建沙箱 worktree 失败（$sb 可能已存在）"

sbgit() { git -C "$sb" -c core.autocrlf=false "$@"; }

mkdir -p "$sb/docs/selftest"
for i in $(seq -w 1 40); do printf 'line %s\n' "$i"; done > "$sb/docs/selftest/scaffold.md"
sbgit add docs/selftest/scaffold.md
sbgit commit -q -m "test: 沙箱脚手架"
base_commit="$(sbgit rev-parse --short HEAD)"

# 污染提交：只改 05~07 三行（模拟别的会话误带的、与业务无关的改动）
sbgit checkout -q -b "$br_src"
sed -i \
    -e 's/^line 05$/line 05 @@POLLUTION@@ A/' \
    -e 's/^line 06$/line 06 @@POLLUTION@@ B/' \
    -e 's/^line 07$/line 07 @@POLLUTION@@ C/' \
    "$sb/docs/selftest/scaffold.md"
sbgit commit -q -am "test: 沙箱污染提交"
src_head="$(sbgit rev-parse --short HEAD)"

# 混合提交：同一文件里既有误带污染（05~07），又有真正的业务改动（30~31）
sbgit checkout -q -b "$br_tgt" "$base_commit"
sed -i \
    -e 's/^line 05$/line 05 @@POLLUTION@@ A/' \
    -e 's/^line 06$/line 06 @@POLLUTION@@ B/' \
    -e 's/^line 07$/line 07 @@POLLUTION@@ C/' \
    -e 's/^line 30$/line 30 @@REAL@@ 业务改动/' \
    -e 's/^line 31$/line 31 @@REAL@@ 业务改动/' \
    "$sb/docs/selftest/scaffold.md"
sbgit commit -q -am "test: 沙箱混合提交（业务改动 + 误带污染）"
tgt_before="$(sbgit rev-parse --short HEAD)"
log "已造出混合提交 $tgt_before（污染 3 行 + 业务改动 2 行）"

# 关键：strip 的前置检查会拒绝「已被某个工作区占用」的分支，
# 所以造完提交必须先把沙箱 worktree 摘掉，模拟真实的「提交已存在、工作区已切走」状态
git worktree remove --force "$sb" >/dev/null 2>&1 || true
git worktree prune >/dev/null 2>&1 || true
log "沙箱 worktree 已摘除（$br_tgt 现在不被任何工作区占用）"
rule

# ---------- 正式试跑：一条命令跑完 6 步 ----------
strip_args=(-b "$br_tgt" -s "$base_commit..$src_head" -p docs/selftest/scaffold.md --absent '@@POLLUTION@@')
(( with_gates )) || strip_args+=(--skip-gates)

log "执行: scripts/strip-commit-change.sh ${strip_args[*]}"
sb_out="$(bash scripts/strip-commit-change.sh "${strip_args[@]}" 2>&1)"
sb_code=$?
printf '%s\n' "$sb_out" | sed 's/^/    /'
rule

# 第 1 步：前置检查（本地分支存在、未被 worktree 占用、远端无同名分支）
if (( sb_code == 0 )); then
    record 1 PASS "前置检查" "脚本未因「分支占用 / 远端已有分支 / 参数非法」中止"
else
    record 1 FAIL "前置检查" "strip 退出码 $sb_code，见上方输出"
fi

# 第 2 步：反向补丁（污染行必须消失，业务行必须保留）
pol_left="$(git show "$br_tgt:docs/selftest/scaffold.md" | grep -c '@@POLLUTION@@' || true)"
real_left="$(git show "$br_tgt:docs/selftest/scaffold.md" | grep -c '@@REAL@@' || true)"
if [[ "$pol_left" == "0" && "$real_left" == "2" ]]; then
    record 2 PASS "反向补丁" "污染 3→0 行，业务改动 2 行保留"
else
    record 2 FAIL "反向补丁" "污染残留 $pol_left 行 / 业务行 $real_left 行（应为 0 / 2）"
fi

# 第 3 步：隔离 worktree（跑完不留残留，当前工作区 HEAD 不被改动）
wt_left="$(git worktree list --porcelain | grep -c 'aurora-strip-' || true)"
head_after="$(git rev-parse --short HEAD)"
if [[ "$wt_left" == "0" && "$head_after" == "$head_before" ]]; then
    record 3 PASS "隔离 worktree" "无残留 worktree，本工作区 HEAD 仍为 $head_before"
else
    record 3 FAIL "隔离 worktree" "残留 $wt_left 个 / HEAD ${head_before}→${head_after}"
fi

# 第 4 步：amend（sha 变化，但提交数不变——是改写不是新增）
tgt_after="$(git rev-parse --short "$br_tgt")"
commit_count="$(git rev-list --count "$base_commit..$br_tgt")"
if [[ "$tgt_after" != "$tgt_before" && "$commit_count" == "1" ]]; then
    record 4 PASS "amend" "$tgt_before → $tgt_after，提交数仍为 1"
else
    record 4 FAIL "amend" "sha ${tgt_before}→${tgt_after}，提交数 $commit_count（应为 1）"
fi

# 第 5 步：复核 + 闸门
absent_line="$(printf '%s\n' "$sb_out" | grep -c '复核通过' || true)"
if (( with_gates )); then
    gate_line="$(printf '%s\n' "$sb_out" | grep -c 'BUILD SUCCESSFUL' || true)"
    gate_ev="--absent 断言 0 处 + 闸门 BUILD SUCCESSFUL"
    gate_ok=$(( absent_line > 0 && gate_line > 0 ))
else
    gate_ev="--absent 断言 0 处 + 闸门跳过（--skip-gates）"
    gate_ok=$(( absent_line > 0 ))
fi
if (( gate_ok )); then
    record 5 PASS "复核 + 闸门" "$gate_ev"
else
    record 5 FAIL "复核 + 闸门" "$gate_ev（未满足）"
fi

# ---------- 附加用例：四条失败/干跑路径 ----------
log "附加用例（失败路径）"
extra=()

# A. --dry-run：可应用则退出 0，且不改提交
dry_out="$(bash scripts/strip-commit-change.sh -b "$br_src" -s "$base_commit..$src_head" -p docs/selftest/scaffold.md --dry-run 2>&1)"
dry_code=$?
dry_sha="$(git rev-parse --short "$br_src")"
if (( dry_code == 0 )) && [[ "$dry_sha" == "$src_head" ]]; then
    extra+=("PASS|--dry-run 只检查不修改|退出 0，$br_src 仍为 $src_head")
else
    extra+=("FAIL|--dry-run 只检查不修改|退出码 $dry_code / sha ${src_head}→${dry_sha}")
fi

# B. 重复摘除：污染已不存在，反向补丁必须被拒
rep_out="$(bash scripts/strip-commit-change.sh -b "$br_tgt" -s "$base_commit..$src_head" -p docs/selftest/scaffold.md --skip-gates 2>&1)"
rep_code=$?
rep_sha="$(git rev-parse --short "$br_tgt")"
if (( rep_code != 0 )) && [[ "$rep_sha" == "$tgt_after" ]]; then
    extra+=("PASS|重复摘除被拒且不留痕|退出 $rep_code，sha 仍为 $tgt_after")
else
    extra+=("FAIL|重复摘除被拒且不留痕|退出码 $rep_code / sha ${tgt_after}→${rep_sha}")
fi

# C. 空补丁：来源范围在该路径上没有改动，必须直接报错
emp_out="$(bash scripts/strip-commit-change.sh -b "$br_tgt" -s "$base_commit..$base_commit" -p docs/selftest/scaffold.md --skip-gates 2>&1)"
emp_code=$?
if (( emp_code != 0 )) && [[ "$emp_out" == *"没有改动"* ]]; then
    extra+=("PASS|空补丁直接报错|退出 $emp_code，提示「没有改动」")
else
    extra+=("FAIL|空补丁直接报错|退出码 $emp_code，输出: $(printf '%s' "$emp_out" | tail -1)")
fi

# D. 分支被 worktree 占用：必须拒绝，不能并行改同一分支
git worktree add "${sb}-occupied" "$br_tgt" >/dev/null 2>&1
occ_out="$(bash scripts/strip-commit-change.sh -b "$br_tgt" -s "$base_commit..$src_head" -p docs/selftest/scaffold.md --skip-gates 2>&1)"
occ_code=$?
if (( occ_code != 0 )) && [[ "$occ_out" == *"已被某个工作区占用"* ]]; then
    extra+=("PASS|分支被占用时拒绝|退出 $occ_code，提示「已被某个工作区占用」")
else
    extra+=("FAIL|分支被占用时拒绝|退出码 $occ_code，输出: $(printf '%s' "$occ_out" | tail -1)")
fi
git worktree remove --force "${sb}-occupied" >/dev/null 2>&1 || true
git worktree prune >/dev/null 2>&1 || true

# ---------- 第 6 步：清理 ----------
purge
br_left="$(git branch --list "selftest/strip-$suffix-*" | wc -l | tr -d ' ')"
wt_left2="$(git worktree list --porcelain | grep -c 'aurora-selftest-' || true)"
dir_left=0
[[ -d "$sb" ]] && dir_left=1
if [[ "$br_left" == "0" && "$wt_left2" == "0" && "$dir_left" == "0" ]]; then
    record 6 PASS "清理" "沙箱分支 0 个、worktree 0 个、目录 0 个"
else
    record 6 FAIL "清理" "残留分支 $br_left 个 / worktree $wt_left2 个 / 目录 $dir_left"
fi
rule

# ---------- 汇总 ----------
fail_n=0
printf '  步骤  结论  用例 —— 证据\n'
for row in "${results[@]}"; do
    IFS='|' read -r no verdict name ev <<< "$row"
    [[ "$verdict" == "PASS" ]] || fail_n=$((fail_n + 1))
    printf '   %s    %-4s  %s —— %s\n' "$no" "$verdict" "$name" "$ev"
done
for row in "${extra[@]}"; do
    IFS='|' read -r verdict name ev <<< "$row"
    [[ "$verdict" == "PASS" ]] || fail_n=$((fail_n + 1))
    printf '   +    %-4s  %s —— %s\n' "$verdict" "$name" "$ev"
done
rule
if (( fail_n == 0 )); then
    log "试跑通过：6 步 + 4 条失败路径全部符合预期，沙箱已清理"
    exit 0
fi
warn "试跑失败：$fail_n 条不符合预期（加 --keep 可保留现场）"
exit 1
