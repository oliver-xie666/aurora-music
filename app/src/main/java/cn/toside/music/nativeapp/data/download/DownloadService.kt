package cn.toside.music.nativeapp.data.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import cn.toside.music.nativeapp.MainActivity
import cn.toside.music.nativeapp.R
import cn.toside.music.nativeapp.domain.model.DownloadStatus
import cn.toside.music.nativeapp.domain.model.DownloadText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * 下载任务的前台服务：保证退到后台后仍能继续写盘，并在通知栏给出整体进度。
 * 队列本身由 [DownloadRepository] 持有，服务只做展示与生命周期托管。
 */
class DownloadService : Service() {

    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(Dispatchers.Main + serviceJob)
    private var isForeground = false

    override fun onCreate() {
        super.onCreate()
        val repository = DownloadRepositoryHolder.peek()
        if (repository == null) {
            stopSelf()
            return
        }
        createChannel()
        serviceScope.launch {
            repository.tasks.collectLatest { tasks ->
                val active = tasks.filter { it.status == DownloadStatus.RUNNING || it.status == DownloadStatus.WAITING }
                if (active.isEmpty()) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    isForeground = false
                    stopSelf()
                    return@collectLatest
                }
                val notification = buildNotification(repository, active.size)
                if (!isForeground) {
                    startForeground(NOTIFICATION_ID, notification)
                    isForeground = true
                } else {
                    val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    manager.notify(NOTIFICATION_ID, notification)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "下载任务",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "极光音乐歌曲下载进度"
            setShowBadge(false)
        }
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(repository: DownloadRepository, activeCount: Int): Notification {
        val tasks = repository.tasks.value
        val running = tasks.firstOrNull { it.status == DownloadStatus.RUNNING }
        val completed = tasks.count { it.status == DownloadStatus.COMPLETED }
        val total = tasks.size

        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_OPEN_DOWNLOADS, true)
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentIntent(contentIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setContentTitle(if (running != null) "正在下载 ${running.song.name}" else "下载队列等待中")
            .setContentText(
                if (running != null) {
                    "${activeCount} 个任务 · ${DownloadText.subtitle(running)}"
                } else {
                    "$activeCount 个任务在排队"
                }
            )

        if (running != null) {
            builder.setProgress(100, (running.progressRatio * 100).toInt(), false)
        } else {
            builder.setProgress(0, 0, true)
        }
        builder.setSubText("已完成 $completed/$total")
        return builder.build()
    }

    private companion object {
        const val CHANNEL_ID = "aurora_download"
        const val NOTIFICATION_ID = 2027
    }
}

/** 让前台服务能够拿到进程内唯一的下载队列。 */
object DownloadRepositoryHolder {
    @Volatile
    private var repository: DownloadRepository? = null

    fun set(value: DownloadRepository) {
        repository = value
    }

    fun peek(): DownloadRepository? = repository
}
