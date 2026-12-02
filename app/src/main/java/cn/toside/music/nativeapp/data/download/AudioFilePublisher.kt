package cn.toside.music.nativeapp.data.download

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.io.FileInputStream

/**
 * 把下载完成的临时文件发布到系统音乐库。
 *
 * Android 10 起写入 MediaStore 的 Music/Aurora 目录不需要存储权限，其他应用与文件管理器可直接看到；
 * 更低版本退回到应用外部私有音乐目录，避免额外申请写入权限。
 */
class AudioFilePublisher(private val context: Context) {

    data class Published(val uri: String, val location: String)

    fun isNameTaken(fileName: String): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val projection = arrayOf(MediaStore.Audio.Media._ID)
            val selection = "${MediaStore.Audio.Media.DISPLAY_NAME} = ? AND " +
                "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?"
            val args = arrayOf(fileName, "$RELATIVE_DIR%")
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
            put(MediaStore.Audio.Media.RELATIVE_PATH, RELATIVE_DIR)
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
        return Published(uri.toString(), RELATIVE_DIR + fileName)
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

    private fun legacyDirectory(): File? = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
        ?.let { File(it, AURORA_FOLDER) }

    private companion object {
        const val AURORA_FOLDER = "Aurora"
        const val RELATIVE_DIR = "Music/$AURORA_FOLDER/"
        const val BUFFER_SIZE = 64 * 1024
    }
}
