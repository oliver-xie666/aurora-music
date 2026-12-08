package cn.toside.music.nativeapp.ui.screens.download

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import android.util.LruCache
import cn.toside.music.nativeapp.data.network.AudioRequestHeaders
import cn.toside.music.nativeapp.domain.model.DownloadStatus
import cn.toside.music.nativeapp.domain.model.DownloadTask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 下载列表封面。
 *
 * 取图顺序：已完成任务先读文件内嵌封面（离线可用、与音频一致），
 * 读不到再回退到平台的专辑图地址。列表滚动会反复组合同一行，
 * 因此结果按 key 缓存，避免每次重组合都打一次网络。
 */
internal object CoverLoader {

    private const val TAG = "CoverLoader"

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    /** 缩略图按像素占用计费，8MB 足够覆盖整屏并留出滚动余量。 */
    private val cache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private fun remembered(key: String): Bitmap? = cache.get(key)

    private fun remember(key: String, bitmap: Bitmap): Bitmap = bitmap.also { cache.put(key, it) }

    suspend fun load(context: Context, task: DownloadTask, size: Int): Bitmap? {
        if (task.status == DownloadStatus.COMPLETED) {
            val uri = task.contentUri.takeIf(String::isNotBlank)
            if (uri != null) {
                val key = "art:$uri@$size"
                remembered(key)?.let { return it }
                val artwork = withContext(Dispatchers.IO) { embeddedArtwork(context, uri, size) }
                if (artwork != null) return remember(key, artwork)
            }
        }
        val url = task.song.picUrl ?: return null
        return load(url, size)
    }

    /** 只有专辑图地址的场景（单曲操作面板尚未产生任务记录）。 */
    suspend fun load(url: String?, size: Int): Bitmap? {
        val candidate = url?.takeIf(String::isNotBlank) ?: return null
        val key = "${candidate.replace("{size}", size.toString())}@$size"
        remembered(key)?.let { return it }
        val remote = withContext(Dispatchers.IO) { fetch(candidate, size) } ?: return null
        return remember(key, remote)
    }

    /** 平台图片域名同样校验 Referer，直接开流会被拒成空图。 */
    private fun fetch(url: String, size: Int): Bitmap? {
        val target = url.replace("{size}", size.toString())
        return runCatching {
            val request = AudioRequestHeaders.apply(Request.Builder().url(target).build())
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.w(TAG, "封面请求失败 ${response.code}：$target")
                    return@use null
                }
                response.body?.byteStream()?.use { decode(it.readBytes(), size) }
            }
        }.onFailure { Log.w(TAG, "封面加载异常：$target", it) }.getOrNull()
    }

    /** 内嵌封面常常是 1000px 以上，按需降采样，别把内存留给用不上的像素。 */
    private fun embeddedArtwork(context: Context, uri: String, size: Int): Bitmap? {
        // close() 是 API 29 才有的，老系统只能显式 release()。
        val retriever = MediaMetadataRetriever()
        val bytes = runCatching {
            retriever.setDataSource(context, Uri.parse(uri))
            retriever.embeddedPicture
        }.getOrNull()
        runCatching { retriever.release() }
        return bytes?.let { decode(it, size) }
    }

    private fun decode(bytes: ByteArray, size: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        var sample = 1
        while (longest / sample > size * 2) sample *= 2
        return BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample }
        )
    }
}
