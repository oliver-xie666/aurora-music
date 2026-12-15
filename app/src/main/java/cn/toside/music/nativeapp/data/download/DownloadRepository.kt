package cn.toside.music.nativeapp.data.download

import android.content.ContentUris
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import cn.toside.music.nativeapp.data.repository.DebugLogStore
import cn.toside.music.nativeapp.data.repository.SourceRepository
import cn.toside.music.nativeapp.domain.download.DownloadFolder
import cn.toside.music.nativeapp.domain.download.DownloadNaming
import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.domain.model.DownloadStatus
import cn.toside.music.nativeapp.domain.model.DownloadTask
import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.domain.model.SongMeta
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 下载队列的唯一状态源。
 *
 * 职责边界：
 * - 任务排队与并发控制（最多同时 DOWNLOAD_CONCURRENCY 个）
 * - 取链接交给 [SourceRepository]（含跨平台换源）
 * - 落盘与断点续传交给 [SongDownloader] + [AudioFilePublisher]
 * - 状态持久化沿用 SharedPreferences（与工程内其它仓库一致）
 */
class DownloadRepository(
    private val context: Context?,
    private val sourceRepository: SourceRepository,
    private val scope: CoroutineScope,
    private val downloader: SongDownloader = SongDownloader(),
    private val prefs: SharedPreferences? = context?.getSharedPreferences("aurora_download_prefs", Context.MODE_PRIVATE),
    private val workerDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** 同源重试前的等待时间，测试可置 0 让流程保持同步。 */
    private val retryDelayMillis: Long = RETRY_DELAY_MS,
    /** 并发上限来源；默认读常量，应用侧注入设置值。 */
    private val concurrencyProvider: () -> Int = { DOWNLOAD_CONCURRENCY },
    /** 落盘目录来源；目录变化时重建发布器。 */
    private val folderProvider: () -> String = { DownloadFolder.DEFAULT },
    /** 发布器工厂；测试用它验证每个任务按自己的 folder 落盘。 */
    private val publisherFactory: (android.content.Context, String) -> AudioFilePublisher =
        { ctx, folder -> AudioFilePublisher(ctx, folder) },
    /** 已完成任务的本地文件是否仍可读；JVM 测试里可注入替身，避免依赖 Android Uri。 */
    private val localFileAvailability: (DownloadTask) -> Boolean = { task ->
        context == null || LocalFileResolver.isAvailable(context, task)
    }
) {
    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = _tasks.asStateFlow()

    private val _loaded = MutableStateFlow(false)

    /**
     * 队列是否已从磁盘读完。
     *
     * 恢复在后台进行，[tasks] 的初始值是空表；界面必须靠这个信号区分「还在载入」与
     * 「确实一条下载都没有」，否则冷启动会先闪一下空态再跳出上百条记录。
     */
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    private var currentFolder: String =
        runCatching { DownloadFolder.normalize(folderProvider()) }.getOrNull() ?: DownloadFolder.DEFAULT
    /** 发布器按目录缓存：歌单任务与全局任务可同时下载到不同位置。 */
    private val publishers = ConcurrentHashMap<String, AudioFilePublisher>()
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val scheduling = AtomicBoolean(false)
    /** 封面补全是后台锦上添花，避免用户反复进出页面时重复触发。 */
    private val coverBackfill = AtomicBoolean(false)

    /** 尚未执行的持久化作业；新的请求会取消它，只保留最新一次快照。 */
    private var persistJob: Job? = null

    /** 串起「是否已恢复」与落盘请求：两者分开判断会在交界处丢掉一次写入。 */
    private val persistGate = Any()

    /** 磁盘队列是否已经读出。恢复完成前落盘会把整张表覆盖成空表。 */
    private var restored = false

    /** 恢复期间被挡下的落盘请求，恢复完成后补写一次。 */
    private var persistDeferred = false

    init {
        // 队列解析必须离开构造线程：本类由 ViewModel.init 在主线程 new 出来，而队列可能
        // 累积到两千余条、序列化 1.2 MB。构造期解析等于让冷启动首帧替下载记录买单。
        if (prefs == null) {
            restored = true
            _loaded.value = true
        } else {
            scope.launch(workerDispatcher) { finishRestore(restoreTasks()) }
        }
    }

    // region 外部操作

    /**
     * 加入下载队列，返回真正新增的任务数（已在队列或已完成的同音质任务会被忽略）。
     *
     * 去重与追加必须在同一次 CAS 里完成：读快照再写回会让并发的 enqueue 互相覆盖。
     */
    fun enqueue(
        songs: List<SongItem>,
        quality: AudioQuality,
        folder: String? = null
    ): Int {
        if (songs.isEmpty()) return 0
        val now = System.currentTimeMillis()
        val targetFolder = folder?.let { DownloadFolder.normalize(it) }.orEmpty()
        // 「已完成」记录只有在本地副本仍可读时才算真正占位；文件被用户移走或删除后，
        // 旧记录还挂在表里，若继续按签名去重，重新下载会被误判成「已在下载列表中」。
        val wantedKeys = songs.mapTo(mutableSetOf()) { "${it.source}:${it.id}|$quality|$targetFolder" }
        val staleCompleted = _tasks.value.filter { task ->
            task.status == DownloadStatus.COMPLETED &&
                "${task.songKey}|${task.quality}|${task.folder}" in wantedKeys &&
                !localFileAvailability(task)
        }
        val staleIds = staleCompleted.mapTo(mutableSetOf()) { it.id }
        var addedCount = 0
        _tasks.update { current ->
            val kept = if (staleIds.isEmpty()) current else current.filterNot { it.id in staleIds }
            val existing = kept.mapTo(mutableSetOf()) { "${it.songKey}|${it.quality}|${it.folder}" }
            val added = songs.mapNotNull { song ->
                val key = "${song.source}:${song.id}|$quality|${targetFolder}"
                if (!existing.add(key)) return@mapNotNull null
                DownloadTask(
                    id = "${song.source}_${song.id}_${quality.name}_${targetFolder.hashCode()}_$now",
                    song = song,
                    quality = quality,
                    status = DownloadStatus.WAITING,
                    createdAt = now,
                    folder = targetFolder
                )
            }
            addedCount = added.size
            if (added.isEmpty()) kept else kept + added
        }
        if (addedCount == 0) return 0
        // 旧任务的残留媒体索引顺手清掉，避免删除后还留一条空记录。
        staleCompleted.forEach { deleteLocalFile(it) }
        persist()
        DebugLogStore.add("DOWNLOAD", "加入下载队列 $addedCount 首（${quality.label}）")
        schedule()
        return addedCount
    }

    fun pause(id: String) {
        updateTask(id) { it.copy(status = DownloadStatus.PAUSED, speedBytesPerSec = 0L) }
        activeJobs.remove(id)?.cancel()
        schedule()
    }

    fun resume(id: String) {
        val task = _tasks.value.firstOrNull { it.id == id } ?: return
        if (task.status == DownloadStatus.RUNNING || task.status == DownloadStatus.WAITING) return
        updateTask(id) { it.copy(status = DownloadStatus.WAITING, error = null) }
        schedule()
    }

    fun retry(id: String) {
        val task = _tasks.value.firstOrNull { it.id == id } ?: return
        if (task.status != DownloadStatus.FAILED && task.status != DownloadStatus.PAUSED) return
        updateTask(id) { it.copy(status = DownloadStatus.WAITING, error = null, speedBytesPerSec = 0L) }
        schedule()
    }

    /**
     * 换音质重试。
     *
     * 音质不同就是另一份文件，旧的临时分片必须作废，否则续传会把两种编码拼在一起。
     * 返回 false 表示这次请求被并入已有任务（同歌同音质只保留一条记录）。
     */
    fun retryWithQuality(id: String, quality: AudioQuality): Boolean {
        val task = _tasks.value.firstOrNull { it.id == id } ?: return false
        if (task.status != DownloadStatus.FAILED && task.status != DownloadStatus.PAUSED) return false
        if (task.quality == quality) {
            retry(id)
            return true
        }
        activeJobs.remove(id)?.cancel()
        runCatching { tempFileFor(id).delete() }

        val duplicate = _tasks.value.firstOrNull {
            it.id != id && it.songKey == task.songKey && it.quality == quality && it.folder == task.folder
        }
        if (duplicate != null) {
            // 目标音质已有记录，这条让位，避免同一首歌出现两条等价下载项。
            _tasks.update { list -> list.filterNot { it.id == id } }
            persist()
            DebugLogStore.add("DOWNLOAD", "已在队列中：${task.song.name}（${quality.label}）")
            schedule()
            return false
        }

        updateTask(id) {
            it.copy(
                quality = quality,
                status = DownloadStatus.WAITING,
                downloadedBytes = 0L,
                totalBytes = 0L,
                speedBytesPerSec = 0L,
                error = null
            )
        }
        DebugLogStore.add("DOWNLOAD", "改音质重试：${task.song.name} → ${quality.label}")
        schedule()
        return true
    }

    fun pauseAll() {
        val active = _tasks.value.filter { it.status.isActive }
        if (active.isEmpty()) return
        active.forEach { activeJobs.remove(it.id)?.cancel() }
        // 一次性改写整张表：逐条 pause() 会让每条任务都触发一次全量持久化（O(n²)）。
        _tasks.update { tasks ->
            tasks.map {
                if (it.status.isActive) it.copy(status = DownloadStatus.PAUSED, speedBytesPerSec = 0L) else it
            }
        }
        persist()
    }

    fun resumeAll() {
        val targets = _tasks.value.filter { it.status == DownloadStatus.PAUSED || it.status == DownloadStatus.FAILED }
        if (targets.isEmpty()) return
        _tasks.update { tasks ->
            tasks.map {
                if (it.status == DownloadStatus.PAUSED || it.status == DownloadStatus.FAILED) {
                    it.copy(status = DownloadStatus.WAITING, error = null, speedBytesPerSec = 0L)
                } else {
                    it
                }
            }
        }
        persist()
        schedule()
    }

    /** 删除记录；已完成任务同时删除媒体库文件。 */
    fun remove(id: String) {
        val task = _tasks.value.firstOrNull { it.id == id } ?: return
        activeJobs.remove(id)?.cancel()
        deleteLocalFile(task)
        _tasks.update { list -> list.filterNot { it.id == id } }
        persist()
        schedule()
    }

    /**
     * 补齐历史记录缺失的封面。
     *
     * 只在打开下载列表时跑一次，且每条任务补到就落库，重复打开不会重复请求。
     * 补不到（平台也查不到专辑图）就维持占位图，不影响任何下载行为。
     */
    fun backfillMissingCovers() {
        if (!coverBackfill.compareAndSet(false, true)) return
        val targets = _tasks.value.filter {
            it.status == DownloadStatus.COMPLETED && it.song.picUrl.isNullOrBlank()
        }
        if (targets.isEmpty()) {
            coverBackfill.set(false)
            return
        }
        scope.launch(workerDispatcher) {
            try {
                for (target in targets) {
                    val cover = bestEffortCover(target.song) ?: continue
                    updateTask(target.id) { it.copy(song = it.song.copy(picUrl = cover)) }
                }
            } finally {
                coverBackfill.set(false)
            }
        }
    }

    /** 文件被外部删除时把任务打回失败态，让用户可以重新下载。 */
    fun markMissing(id: String) {
        val task = _tasks.value.firstOrNull { it.id == id } ?: return
        updateTask(id) {
            it.copy(
                status = DownloadStatus.FAILED,
                contentUri = "",
                tempPath = "",
                downloadedBytes = 0L,
                speedBytesPerSec = 0L,
                error = "文件已被移除，请重新下载"
            )
        }
        deleteLocalFile(task)
        DebugLogStore.add("DOWNLOAD", "本地文件丢失：${task.song.name}")
    }

    fun clearCompleted() {
        val completed = _tasks.value.filter { it.status == DownloadStatus.COMPLETED }
        completed.forEach { deleteLocalFile(it) }
        _tasks.update { list -> list.filterNot { it.status == DownloadStatus.COMPLETED } }
        persist()
    }

    // endregion

    // region 调度

    /**
     * 设置里的并发数与目录可能随时变化：目录换了要重建发布器，
     * 并发提高要让等待任务立刻有机会启动。
     */
    fun refreshSettings() {
        val folder = runCatching { DownloadFolder.normalize(folderProvider()) }.getOrNull()
            ?: DownloadFolder.DEFAULT
        if (folder != currentFolder) currentFolder = folder
        // 发布器按目录缓存，旧目录的缓存保留给仍在队列里的历史任务。
        schedule()
    }

    /** 空 folder 的任务沿用设置目录；歌单任务使用入队时冻结的目录。 */
    private fun publisherFor(folder: String): AudioFilePublisher? {
        val effective = if (folder.isBlank()) currentFolder else folder
        val normalized = runCatching { DownloadFolder.normalize(effective) }.getOrNull()
            ?: DownloadFolder.DEFAULT
        val ctx = context ?: return null
        return publishers.getOrPut(normalized) { publisherFactory(ctx, normalized) }
    }

    private val concurrency: Int
        get() = runCatching { concurrencyProvider() }.getOrDefault(DOWNLOAD_CONCURRENCY)
            .coerceIn(MIN_CONCURRENCY, MAX_CONCURRENCY)

    private fun schedule() {
        if (!scheduling.compareAndSet(false, true)) return
        try {
            while (activeJobs.size < concurrency) {
                val next = _tasks.value.firstOrNull {
                    it.status == DownloadStatus.WAITING && !activeJobs.containsKey(it.id)
                } ?: break
                startTask(next)
            }
        } finally {
            scheduling.set(false)
        }
    }

    private fun startTask(task: DownloadTask) {
        // 先注册名额再启动：协程体有可能在 launch 返回前就跑完（Unconfined，或取链失败等快速路径），
        // 那样 finally 里的 remove 会扑空，随后的 put 留下一条已结束的僵尸条目占住并发名额。
        val job = scope.launch(workerDispatcher, start = CoroutineStart.LAZY) {
            updateTask(task.id) { it.copy(status = DownloadStatus.RUNNING, error = null) }
            try {
                runTask(task)
            } catch (cancel: CancellationException) {
                // 暂停/移除已经改过状态，这里不再覆盖，避免暂停后显示成失败。
            } catch (error: Throwable) {
                Log.w("DownloadRepository", "下载任务异常 ${task.song.name}", error)
                markFailed(task.id, error.message ?: "下载失败")
            } finally {
                activeJobs.remove(task.id)
                schedule()
            }
        }
        activeJobs[task.id] = job
        job.start()
    }

    private suspend fun runTask(task: DownloadTask) {
        val tempFile = tempFileFor(task.id)
        val taskPublisher = publisherFor(task.folder)
        val primaryUrl = resolveUrl(task)
        if (primaryUrl == null) {
            markFailed(task.id, "音源未返回可用地址，可稍后重试或改用其它音质")
            return
        }
        if (primaryUrl.contains(".m3u8", ignoreCase = true)) {
            markFailed(task.id, "该平台返回的是分片流，暂不支持保存为文件")
            return
        }
        logResolved(task, primaryUrl, "取链成功")

        // 续传时临时文件长度就是已下载量，进度从它开始显示。
        if (tempFile.isFile && tempFile.length() > 0L) {
            updateTask(task.id) { it.copy(downloadedBytes = tempFile.length()) }
        }

        var extension = DownloadNaming.resolveExtension(primaryUrl, task.quality)
        var result = downloader.download(primaryUrl, tempFile, progressOf(task.id))
        var lastError = result.exceptionOrNull()?.message ?: "下载中断"

        // 第三方直链偶发在传输中被重置，同源续传一次往往就能过，代价远小于重新换源。
        if (result.isFailure && isTransient(lastError)) {
            DebugLogStore.add("DOWNLOAD", "下载中断：${task.song.name} → $lastError，同源续传重试")
            if (retryDelayMillis > 0L) delay(retryDelayMillis)
            result = downloader.download(primaryUrl, tempFile, progressOf(task.id))
            lastError = result.exceptionOrNull()?.message ?: "下载中断"
        }

        if (result.isFailure) {
            // 本地写不进去时换源没有意义，直接报错让用户清理空间。
            if (isStorageIssue(lastError)) {
                markFailed(task.id, humanize(lastError))
                return
            }
            // 地址能取到但内容始终取不下来（第三方通道限流或域名失效），
            // 换到同一首歌在其它平台的版本再试一次，避免用户只能改音质重来。
            DebugLogStore.add("DOWNLOAD", "下载中断：${task.song.name} → $lastError，尝试切换音源")
            val fallbackUrl = runCatching {
                sourceRepository.resolveFromOtherSource(task.song, task.quality.label, setOf(task.song.source))
            }.onFailure { Log.w("DownloadRepository", "下载换源失败：${task.song.name}", it) }.getOrNull()

            if (fallbackUrl.isNullOrBlank() || fallbackUrl.contains(".m3u8", ignoreCase = true)) {
                markFailed(task.id, humanize(lastError))
                return
            }
            logResolved(task, fallbackUrl, "换源成功")
            // 换源后是另一个文件，已下载的分片不能续用，清空进度重下。
            runCatching { tempFile.delete() }
            updateTask(task.id) { it.copy(downloadedBytes = 0L, totalBytes = 0L, speedBytesPerSec = 0L) }
            extension = DownloadNaming.resolveExtension(fallbackUrl, task.quality)
            result = downloader.download(fallbackUrl, tempFile, progressOf(task.id))
        }

        if (result.isFailure) {
            markFailed(task.id, humanize(result.exceptionOrNull()?.message ?: "下载中断"))
            return
        }

        val fileName = DownloadNaming.dedupe(
            DownloadNaming.buildFileName(task.song, extension),
            taskPublisher?.let { it::isNameTaken } ?: { false }
        )
        val published = taskPublisher?.publish(tempFile, fileName, DownloadNaming.mimeType(extension))
        if (published == null) {
            markFailed(task.id, "文件保存失败，请检查存储空间")
            return
        }
        tempFile.delete()
        // 有的列表接口不带专辑图，下载完补一次，列表里才不会一直是占位图。
        val cover = if (task.song.picUrl.isNullOrBlank()) bestEffortCover(task.song) else null
        updateTask(id = task.id) {
            it.copy(
                status = DownloadStatus.COMPLETED,
                downloadedBytes = it.totalBytes.takeIf { total -> total > 0L } ?: it.downloadedBytes,
                speedBytesPerSec = 0L,
                fileName = fileName,
                contentUri = published.uri,
                tempPath = published.location,
                error = null,
                song = if (cover != null) it.song.copy(picUrl = cover) else it.song,
                completedAt = System.currentTimeMillis()
            )
        }
        DebugLogStore.add("DOWNLOAD", "下载完成：${task.song.name} → ${published.location}")
    }

    /** 传输层抖动造成的失败才值得原地重试；权限、找不到文件之类的重试无用。 */
    private fun isTransient(message: String): Boolean =
        message.contains("reset", ignoreCase = true) ||
            message.contains("timeout", ignoreCase = true) ||
            message.contains("下载中断", ignoreCase = true) ||
            message.contains("unexpected end of stream", ignoreCase = true)

    private fun isStorageIssue(message: String): Boolean =
        message.contains("ENOSPC", ignoreCase = true) || message.contains("space", ignoreCase = true)

    /** 从任务所属音源取直链；取链异常或空串都归为「不可用」。 */
    private suspend fun resolveUrl(task: DownloadTask): String? =
        runCatching {
            sourceRepository.resolveAudioUrl(task.song.source, task.song, task.quality.label)
        }.onFailure { Log.w("DownloadRepository", "取链接失败：${task.song.name}", it) }
            .getOrNull()
            ?.takeIf(String::isNotBlank)

    private fun logResolved(task: DownloadTask, url: String, prefix: String) {
        val host = runCatching { java.net.URI(url).host }.getOrNull() ?: "未知"
        DebugLogStore.add("DOWNLOAD", "$prefix：${task.song.name}（${task.quality.label}）host=$host")
    }

    private fun progressOf(taskId: String): (Long, Long, Long) -> Unit = { downloaded, total, speed ->
        updateTask(taskId, persist = false) {
            it.copy(
                downloadedBytes = downloaded,
                totalBytes = if (total > 0L) total else it.totalBytes,
                speedBytesPerSec = speed
            )
        }
    }

    private fun markFailed(id: String, message: String) {
        updateTask(id) { it.copy(status = DownloadStatus.FAILED, speedBytesPerSec = 0L, error = message) }
        DebugLogStore.add("DOWNLOAD", "下载失败：$message")
    }

    private fun humanize(message: String): String = when {
        message.contains("HTTP 403") -> "服务器拒绝下载请求（403），可换音质重试"
        message.contains("HTTP 404") -> "下载地址已失效，请重试"
        message.contains("reset", ignoreCase = true) -> "连接被服务器中断，可稍后重试"
        message.contains("end of stream", ignoreCase = true) -> "连接被提前关闭，可稍后重试"
        message.contains("timeout", ignoreCase = true) -> "下载超时，请检查网络后重试"
        message.contains("Unable to resolve host", ignoreCase = true) -> "网络不可用"
        message.contains("ENOSPC", ignoreCase = true) || message.contains("space", ignoreCase = true) ->
            "存储空间不足"
        else -> message
    }

    // endregion

    /**
     * 任务状态的唯一写入口。
     *
     * `MutableStateFlow.value` 的 setter 是线程安全的，但「读 → map → 写」不是：
     * 两个下载线程各自读到同一份快照再分别写回，后写的会把先写的状态覆盖回旧值，
     * 表现为任务在下载、界面却停在「等待中」，且这份回退结果会被 persist 落库。
     * 因此一律走 [update] 的 CAS 重试，保证并发转移互不丢失。
     */
    private fun updateTask(id: String, persist: Boolean = true, block: (DownloadTask) -> DownloadTask) {
        var changed = false
        _tasks.update { tasks ->
            val updated = tasks.map { task -> if (task.id == id) block(task) else task }
            changed = updated != tasks
            updated
        }
        if (changed && persist) persist()
    }

    /** 补封面只是展示优化，任何异常都不能影响下载结论。 */
    private suspend fun bestEffortCover(song: SongItem): String? =
        runCatching { sourceRepository.resolveCoverUrl(song) }
            .onFailure { Log.w("DownloadRepository", "补封面失败：${song.name}", it) }
            .getOrNull()
            ?.takeIf(String::isNotBlank)

    private fun tempFileFor(id: String): File {
        val dir = File(context?.filesDir ?: File(System.getProperty("java.io.tmpdir") ?: "."), "downloads")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "$id.part")
    }

    private fun deleteLocalFile(task: DownloadTask) {
        // 低版本发布到私有目录时 tempPath 是绝对路径；MediaStore 场景只删媒体记录。
        task.tempPath.takeIf { it.startsWith("/") }?.let { path ->
            runCatching { File(path).delete() }
        }
        if (task.contentUri.startsWith("content://")) {
            runCatching {
                val uri = Uri.parse(task.contentUri)
                if (ContentUris.parseId(uri) > 0) context?.contentResolver?.delete(uri, null, null)
            }.onFailure { Log.w("DownloadRepository", "删除媒体文件失败", it) }
        }
    }

    // region 持久化

    /**
     * 把当前队列写入 SharedPreferences。
     *
     * 两个硬约束：
     * 1. **不得在调用线程序列化**：调用方大多是 Compose 点击回调（主线程），而队列可能累积到
     *    两千余条、序列化后 1.2 MB。同步写会让主线程被 JSON 占满，直接触发 ANR。
     * 2. **合并连续请求**：批量下载时每条任务的状态迁移都会请求一次，若每次都真写一遍，
     *    1.2 MB 的队列会被反复序列化。这里取消尚未开始的上一次写入，只落最新快照。
     * 3. **恢复完成前一律延后**：磁盘队列还没读进内存时，内存里是空表，此刻写下去就是
     *    用空表覆盖 1.28 MB 历史队列。恢复期间只记一笔待写，恢复完成后补写一次。
     *
     * 写入体没有挂起点，一旦开始就会跑完；被取消的只可能是还没轮到执行的排队作业。
     * 因此最坏情况是连续两次写入，且都以「执行那一刻的最新队列」为准，不会写回旧状态。
     */
    private fun persist() {
        val store = prefs ?: return
        // 落盘请求最频繁的来源是下载线程与点击回调，这里的临界区只有几个赋值，开销可忽略。
        synchronized(persistGate) {
            if (!restored) {
                persistDeferred = true
                return
            }
            persistJob?.cancel()
            persistJob = scope.launch(workerDispatcher) {
                val retained = pruneCompleted()
                val array = JSONArray()
                retained.forEach { task -> array.put(task.toJson()) }
                store.edit().putString(KEY_TASKS, array.toString()).apply()
            }
        }
    }

    /**
     * 在 worker 线程上执行保留策略（ADR-0004），返回应当落盘的快照。
     *
     * 只淘汰已完成的旧记录，且**只删记录不删文件**——用户主动删单条或「清空已完成」才动文件，
     * 队列上限不该变成替用户删音乐的开关。
     */
    private fun pruneCompleted(): List<DownloadTask> {
        val outcome = DownloadQueueRetention.apply(_tasks.value)
        if (outcome.evicted.isEmpty()) return outcome.kept
        val evictedIds = outcome.evicted.mapTo(HashSet()) { it.id }
        // 用 filterNot 而不是整体赋值：裁剪期间用户可能刚入队一条新任务，不能顺手抹掉。
        _tasks.update { current -> current.filterNot { it.id in evictedIds } }
        DebugLogStore.add(
            "DOWNLOAD",
            "已完成记录超过 ${DownloadQueueRetention.COMPLETED_LIMIT} 条，" +
                "淘汰最久远的 ${outcome.evicted.size} 条（只删记录，文件保留）"
        )
        return outcome.kept
    }

    /**
     * 把磁盘队列并入内存队列，并放开落盘闸门。
     *
     * 合并而不是直接赋值：恢复期间用户可能已经点了下载，内存里的记录代表更新的意图，
     * 不能被磁盘快照盖掉。顺序保持「磁盘在前、恢复期间新增的在后」，与 `enqueue` 的追加语义一致。
     */
    private fun finishRestore(stored: List<DownloadTask>) {
        _tasks.update { current -> mergeRestored(stored, current) }
        // 顺手按上限裁剪：超量历史不该等到用户下一次操作才收敛。这里只改内存不写盘，
        // 冷启动不做多余 I/O，裁剪结果随下一次落盘一起带出去。
        pruneCompleted()
        val replay = synchronized(persistGate) {
            restored = true
            persistDeferred
        }
        _loaded.value = true
        if (replay) persist()
    }

    private fun mergeRestored(stored: List<DownloadTask>, current: List<DownloadTask>): List<DownloadTask> {
        if (stored.isEmpty()) return current
        if (current.isEmpty()) return stored
        // 同歌同音质在恢复期间已被用户重新入队，磁盘里的旧记录让位，避免出现两条等价下载项。
        val taken = current.mapTo(mutableSetOf()) { "${it.songKey}|${it.quality}|${it.folder}" }
        return stored.filter { taken.add("${it.songKey}|${it.quality}|${it.folder}") } + current
    }

    private fun restoreTasks(): List<DownloadTask> {
        val raw = prefs?.getString(KEY_TASKS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            List(array.length()) { index -> array.getJSONObject(index).toTask() }
                .filterNotNull()
                // 进程被回收时仍在排队的任务改为暂停，由用户决定何时继续，避免冷启动即消耗流量。
                .map {
                    if (it.status == DownloadStatus.RUNNING || it.status == DownloadStatus.WAITING) {
                        it.copy(status = DownloadStatus.PAUSED, speedBytesPerSec = 0L)
                    } else {
                        it
                    }
                }
        }.onFailure { Log.w("DownloadRepository", "恢复下载列表失败", it) }.getOrDefault(emptyList())
    }

    private fun DownloadTask.toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("quality", quality.name)
        put("status", status.name)
        put("downloaded", downloadedBytes)
        put("total", totalBytes)
        put("fileName", fileName)
        put("contentUri", contentUri)
        put("tempPath", tempPath)
        put("error", error ?: "")
        put("createdAt", createdAt)
        put("completedAt", completedAt)
        put("song", song.toJson())
        put("folder", folder)
    }

    private fun JSONObject.toTask(): DownloadTask? {
        val songJson = optJSONObject("song") ?: return null
        val quality = runCatching { AudioQuality.valueOf(optString("quality", AudioQuality.HIGH.name)) }
            .getOrDefault(AudioQuality.HIGH)
        return DownloadTask(
            id = optString("id"),
            song = songJson.toSong() ?: return null,
            quality = quality,
            status = runCatching { DownloadStatus.valueOf(optString("status", DownloadStatus.WAITING.name)) }
                .getOrDefault(DownloadStatus.WAITING),
            downloadedBytes = optLong("downloaded"),
            totalBytes = optLong("total"),
            fileName = optString("fileName"),
            contentUri = optString("contentUri"),
            tempPath = optString("tempPath"),
            error = optString("error").takeIf(String::isNotBlank),
            createdAt = optLong("createdAt"),
            completedAt = optLong("completedAt"),
            folder = DownloadFolder.normalize(optString("folder")).orEmpty()
        )
    }

    private fun SongItem.toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("singer", singer)
        put("album", album)
        put("durationMs", durationMs)
        put("picUrl", picUrl ?: "")
        put("source", source)
        put("quality", quality.name)
        put("meta", JSONObject().apply {
            put("songmid", meta.songmid)
            put("albumId", meta.albumId)
            put("hash", meta.hash)
            put("strMediaMid", meta.strMediaMid)
            put("copyrightId", meta.copyrightId)
            put("albumName", meta.albumName)
            put("interval", meta.interval)
            put("qualities", JSONArray(meta.declaredQualities))
        })
    }

    private fun JSONObject.toSong(): SongItem? {
        val id = optString("id").takeIf(String::isNotBlank) ?: return null
        val metaJson = optJSONObject("meta")
        return SongItem(
            id = id,
            name = optString("name"),
            singer = optString("singer"),
            album = optString("album"),
            durationMs = optLong("durationMs"),
            picUrl = optString("picUrl").takeIf(String::isNotBlank),
            source = optString("source", "kw"),
            quality = runCatching { AudioQuality.valueOf(optString("quality", AudioQuality.STANDARD.name)) }
                .getOrDefault(AudioQuality.STANDARD),
            meta = SongMeta(
                songmid = metaJson?.optString("songmid").orEmpty(),
                albumId = metaJson?.optString("albumId").orEmpty(),
                hash = metaJson?.optString("hash").orEmpty(),
                strMediaMid = metaJson?.optString("strMediaMid").orEmpty(),
                copyrightId = metaJson?.optString("copyrightId").orEmpty(),
                albumName = metaJson?.optString("albumName").orEmpty(),
                interval = metaJson?.optString("interval").orEmpty(),
                declaredQualities = metaJson?.optJSONArray("qualities")?.let { array ->
                    List(array.length()) { array.optString(it) }
                }.orEmpty()
            )
        )
    }

    // endregion

    companion object {
        /** 未注入设置时的回退并发数。 */
        const val DOWNLOAD_CONCURRENCY = 2
        const val MIN_CONCURRENCY = 1
        const val MAX_CONCURRENCY = 5
        private const val KEY_TASKS = "download_tasks"
        private const val RETRY_DELAY_MS = 800L
    }
}
