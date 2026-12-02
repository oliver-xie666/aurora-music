package cn.toside.music.nativeapp.data.download

import android.util.Log
import cn.toside.music.nativeapp.data.network.AudioRequestHeaders
import cn.toside.music.nativeapp.data.repository.DebugLogStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 单文件下载内核。
 *
 * 采用「断点续传 + 私有临时文件」策略：数据先写入应用私有目录，校验完成后再发布到媒体库。
 * 这样暂停/继续只需要在临时文件末尾追加，不必依赖 MediaStore 输出流的随机写能力。
 */
class SongDownloader(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        // 超过 30 秒收不到任何数据就判定该地址不可用，让用户尽早换音质，
        // 而不是让任务在「0%」上长时间挂起。
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
) {

    /**
     * @param onProgress 已下载字节、总字节（未知为 0）、瞬时速度（字节/秒）
     */
    suspend fun download(
        url: String,
        tempFile: File,
        onProgress: (downloaded: Long, total: Long, speedBytesPerSec: Long) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val resumeFrom = tempFile.takeIf { it.isFile }?.length() ?: 0L
        val request = Request.Builder()
            .url(url)
            .apply { if (resumeFrom > 0L) header("Range", "bytes=$resumeFrom-") }
            .build()
        val call = client.newCall(AudioRequestHeaders.apply(request))

        // 协程取消（切歌、用户暂停、任务被移除）时立即中断网络读取，避免任务悬挂。
        val job = currentCoroutineContext()[Job]
        val cancelHandle = job?.invokeOnCompletion { call.cancel() }

        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("下载地址返回 HTTP ${response.code}")
                }
                val body = response.body ?: throw IOException("下载响应为空")
                DebugLogStore.add(
                    "DOWNLOAD",
                    "下载响应 HTTP ${response.code} type=${response.header("Content-Type") ?: "未知"} " +
                        "length=${body.contentLength()}"
                )
                val append = resumeFrom > 0L && response.code == 206
                val startBytes = if (append) resumeFrom else 0L
                val totalBytes = body.contentLength().takeIf { it > 0L }
                    ?.let { if (append) startBytes + it else it } ?: 0L

                if (!append && resumeFrom > 0L) {
                    // 服务端不支持断点续传：丢弃旧的半成品，从头开始。
                    tempFile.delete()
                }
                tempFile.parentFile?.mkdirs()

                var downloaded = startBytes
                var lastTickAt = System.currentTimeMillis()
                var lastTickBytes = downloaded
                var lastReportAt = 0L

                body.byteStream().use { input ->
                    FileOutputStream(tempFile, append).use { output ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read

                            val now = System.currentTimeMillis()
                            if (now - lastReportAt >= PROGRESS_INTERVAL_MS) {
                                val elapsed = (now - lastTickAt).coerceAtLeast(1L)
                                val speed = ((downloaded - lastTickBytes) * 1000L) / elapsed
                                onProgress(downloaded, totalBytes, speed)
                                lastReportAt = now
                                lastTickAt = now
                                lastTickBytes = downloaded
                            }
                        }
                        output.flush()
                    }
                }

                if (totalBytes > 0L && downloaded < totalBytes) {
                    throw IOException("下载中断，已收到 ${downloaded}/${totalBytes} 字节")
                }
                onProgress(downloaded, if (totalBytes > 0L) totalBytes else downloaded, 0L)
                Result.success(Unit)
            }
        } catch (error: Throwable) {
            Log.w("SongDownloader", "下载失败：${url.substringBefore('?')}", error)
            Result.failure(error)
        } finally {
            cancelHandle?.dispose()
        }
    }

    private companion object {
        const val BUFFER_SIZE = 64 * 1024
        const val PROGRESS_INTERVAL_MS = 400L
    }
}
