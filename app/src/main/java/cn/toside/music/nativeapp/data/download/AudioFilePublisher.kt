package cn.toside.music.nativeapp.data.download

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import cn.toside.music.nativeapp.domain.download.DownloadFolder
import java.io.File
import java.io.FileInputStream

/**
 * 把下载完成的临时文件发布到系统音乐库。
 *
 * Android 10 起写入 MediaStore 的 Music/Aurora 目录不需要存储权限，其他应用与文件管理器可直接看到；
 * 更低版本退回到应用外部私有音乐目录，避免额外申请写入权限。
 */
class AudioFilePublisher(
    private val context: Context,
    /** 落盘目录，相对外部存储，例如 `Music/Aurora`。 */
    private val folder: String = DownloadFolder.DEFAULT
) {

    data class Published(val uri: String, val location: String)

    fun isNameTaken(fileName: String): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val projection = arrayOf(MediaStore.Audio.Media._ID)
            val selection = "${MediaStore.Audio.Media.DISPLAY_NAME} = ? AND " +
                "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?"
            val args = arrayOf(fileName, "$relativeDir%")
            runCatching {
                context.contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    args,
                    null
                )?.use { cursor -> return cursor.count > 0 }
            }.onFailure { Log.w("AudioFilePublisher", "查询同名文件失败", it) }
            return false
        }
        val dir = legacyDirectory() ?: return false
        return File(dir, fileName).exists()
    }

    fun publish(tempFile: File, fileName: String, mimeType: String): Published? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            publishToMediaStore(tempFile, fileName, mimeType)
        } else {
            publishToPrivateDir(tempFile, fileName)
        }
    }

    private fun publishToMediaStore(tempFile: File, fileName: String, mimeType: String): Published? {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
            put(MediaStore.Audio.Media.RELATIVE_PATH, relativeDir)
            // 写入期间对其它应用隐藏，避免扫描到不完整文件。
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val uri: Uri = runCatching {
            resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
        }.onFailure { Log.e("AudioFilePublisher", "创建媒体记录失败", it) }.getOrNull() ?: return null

        val copied = runCatching {
            resolver.openOutputStream(uri)?.use { output ->
                FileInputStream(tempFile).use { input -> input.copyTo(output, BUFFER_SIZE) }
            } ?: error("无法打开媒体库输出流")
        }.isSuccess

        if (!copied) {
            runCatching { resolver.delete(uri, null, null) }
            return null
        }

        val done = ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }
        runCatching { resolver.update(uri, done, null, null) }
        return Published(uri.toString(), relativeDir + fileName)
    }

    private fun publishToPrivateDir(tempFile: File, fileName: String): Published? {
        val dir = legacyDirectory() ?: return null
        if (!dir.exists() && !dir.mkdirs()) return null
        val target = File(dir, fileName)
        return runCatching {
            tempFile.copyTo(target, overwrite = true)
            Published(Uri.fromFile(target).toString(), target.absolutePath)
        }.onFailure { Log.e("AudioFilePublisher", "写入私有音乐目录失败", it) }.getOrNull()
    }

    /**
     * 低版本没有 RELATIVE_PATH，用公共目录 + 子路径拼出与高版本一致的位置。
     * 选定 Music 之外的目录时回落到下载目录，避免文件凭空出现在音乐库里。
     */
    private fun legacyDirectory(): File? {
        val top = DownloadFolder.topSegment(folder)
        val baseType = when (top.lowercase()) {
            "download", "downloads" -> Environment.DIRECTORY_DOWNLOADS
            else -> Environment.DIRECTORY_MUSIC
        }
        val base = context.getExternalFilesDir(baseType) ?: return null
        val child = DownloadFolder.childPath(folder)
        return if (child.isBlank()) base else File(base, child)
    }

    /** MediaStore 要求以 `/` 结尾，这里统一补齐。 */
    private val relativeDir: String = folder.trimEnd('/') + "/"

    private companion object {
        const val BUFFER_SIZE = 64 * 1024
    }
}
