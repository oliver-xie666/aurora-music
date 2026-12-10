package cn.toside.music.nativeapp.data.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import android.util.LruCache
import cn.toside.music.nativeapp.data.network.AudioRequestHeaders
import cn.toside.music.nativeapp.domain.media.CoverSource
import cn.toside.music.nativeapp.domain.media.CoverUrlScaler
import cn.toside.music.nativeapp.domain.model.DownloadStatus
import cn.toside.music.nativeapp.domain.model.DownloadTask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 专辑封面取图。播放页、底栏、下载列表共用同一份缓存与降采样策略，
 * 避免三处各写一套取图逻辑，导致「有的页面有封面、有的页面是色块」。
 *
 * 取图顺序由 [CoverSource] 决定：本地播放先读文件内嵌封面（离线可用、与正在响的文件一致），
 * 读不到再回退平台专辑图地址。界面滚动与重组会反复请求同一张图，
 * 因此结果按「来源 + 尺寸档位」缓存，命中后不再发起任何 IO。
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

    /**
     * @param sizePx 期望的最长边像素。会先吸附到平台支持的尺寸档位再请求：
     * 既不会拿 120px 缩略图铺满整块唱片，也不会请求平台没有的尺寸。
     */
    suspend fun load(context: Context?, source: CoverSource, sizePx: Int): Bitmap? {
        if (source.isMissing) return null
        val tier = CoverUrlScaler.tierFor(sizePx)
        // 键带档位：同一首歌在底栏（42dp）与播放页（310dp）各缓存一份，互不顶掉。
        val key = "${source.localUri ?: source.remoteUrl}@$tier"
        remembered(key)?.let { return it }

        val localUri = source.localUri
        if (localUri != null && context != null) {
            val artwork = withContext(Dispatchers.IO) { embeddedArtwork(context, localUri, tier) }
            if (artwork != null) return remember(key, artwork)
        }

        val remote = source.remoteUrl ?: return null
        val scaled = CoverUrlScaler.scale(remote, tier) ?: return null
        val bitmap = withContext(Dispatchers.IO) {
            // 升清只是「尽量更好」：平台改版导致大图地址失效时，回退原地址再试一次。
            fetch(scaled, tier) ?: if (scaled != remote) fetch(remote, tier) else null
        } ?: return null
        return remember(key, bitmap)
    }

    /** 下载列表：已完成任务优先读内嵌封面，其余走平台地址。 */
    suspend fun load(context: Context, task: DownloadTask, sizePx: Int): Bitmap? = load(
        context = context,
        source = CoverSource(
            localUri = task.contentUri.takeIf { task.status == DownloadStatus.COMPLETED && it.isNotBlank() },
            remoteUrl = task.song.picUrl
        ),
        sizePx = sizePx
    )

    /** 只有专辑图地址的场景（单曲操作面板尚未产生下载任务记录）。 */
    suspend fun load(url: String?, sizePx: Int): Bitmap? =
        load(context = null, source = CoverSource(remoteUrl = url), sizePx = sizePx)

    /** 平台图片域名同样校验 Referer，直接开流会被拒成空图。 */
    private fun fetch(url: String, size: Int): Bitmap? = runCatching {
        val request = AudioRequestHeaders.apply(Request.Builder().url(url).build())
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                Log.w(TAG, "封面请求失败 ${response.code}：$url")
                return@use null
            }
            response.body?.byteStream()?.use { decode(it.readBytes(), size) }
        }
    }.onFailure { Log.w(TAG, "封面加载异常：$url", it) }.getOrNull()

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
