package cn.toside.music.nativeapp.data.download

import android.content.Context
import android.net.Uri
import cn.toside.music.nativeapp.domain.model.DownloadTask
import java.io.File

/**
 * 下载任务的落盘文件当前是否还在、是否可读。
 *
 * 与「播放本地下载」共用同一套规则：content:// 要能打开描述符，普通路径要是非空文件。
 * 文件被用户在文件管理器里删掉时返回 null，调用方据此撤掉「已下载」标记并允许重新入队。
 */
object LocalFileResolver {
    fun uriOrNull(context: Context?, task: DownloadTask): String? {
        val raw = task.contentUri.ifBlank { task.tempPath }
        if (raw.isBlank()) return null
        if (raw.startsWith("content://")) {
            val readable = runCatching {
                context?.contentResolver?.openFileDescriptor(Uri.parse(raw), "r")?.use { true }
            }.getOrNull() == true
            return raw.takeIf { readable }
        }
        val path = if (raw.startsWith("file://")) Uri.parse(raw).path.orEmpty() else raw
        val file = File(path)
        return if (file.isFile && file.length() > 0L) Uri.fromFile(file).toString() else null
    }

    fun isAvailable(context: Context?, task: DownloadTask): Boolean = uriOrNull(context, task) != null
}
