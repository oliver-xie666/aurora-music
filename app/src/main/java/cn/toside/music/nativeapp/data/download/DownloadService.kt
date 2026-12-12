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
import android.util.Log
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
        createChannel()
        // 契约：以 startForegroundService() 启动后，必须在系统超时窗口内无条件调用
        // startForeground()。下面任何「先判断、再进入前台」的写法都会留下违约窗口——
        // 主线程一旦被占住（例如批量落盘），窗口一过就是
        // ForegroundServiceDidNotStartInTimeException，整个进程跟着崩。
        if (!enterForeground(buildPendingNotification())) return

        val repository = DownloadRepositoryHolder.peek()
        if (repository == null) {
            stopSelf()
            return
        }
        serviceScope.launch {
            repository.tasks.collectLatest { tasks ->
                val active = tasks.filter { it.status.isActive }
                if (active.isEmpty()) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    isForeground = false
                    stopSelf()
                    return@collectLatest
                }
                val notification = buildNotification(repository, active.size)
                if (isForeground) {
                    val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    manager.notify(NOTIFICATION_ID, notification)
                } else if (!enterForeground(notification)) {
                    return@collectLatest
                }
            }
        }
    }

    /**
     * 进入前台。失败时主动停止服务，避免留下一个永远等不到 startForeground 的记录。
     * @return 是否成功进入前台
     */
    private fun enterForeground(notification: Notification): Boolean {
        val started = runCatching { startForeground(NOTIFICATION_ID, notification) }
            .onFailure { Log.w(TAG, "进入前台失败，停止服务：${it.message}") }
            .isSuccess
        isForeground = started
        isRunning = started
        if (!started) stopSelf()
        return started
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isRunning = false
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

    /** 进入前台用的占位通知：此时还没拿到队列，只表达「服务已就绪」。 */
    private fun buildPendingNotification(): Notification =
        newBuilder()
            .setContentTitle("正在准备下载")
            .setContentText("下载任务即将开始")
            .setProgress(0, 0, true)
            .build()

    private fun newBuilder(): NotificationCompat.Builder {
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_OPEN_DOWNLOADS, true)
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentIntent(contentIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
    }

    private fun buildNotification(repository: DownloadRepository, activeCount: Int): Notification {
        val tasks = repository.tasks.value
        val running = tasks.firstOrNull { it.status == DownloadStatus.RUNNING }
        val completed = tasks.count { it.status == DownloadStatus.COMPLETED }
        val total = tasks.size

        val builder = newBuilder()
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

    companion object {
        private const val TAG = "DownloadService"
        private const val CHANNEL_ID = "aurora_download"
        private const val NOTIFICATION_ID = 2027

        /** 服务是否已在前台运行。上层据此避免每个进度回调都重发 startForegroundService。 */
        @Volatile
        var isRunning: Boolean = false
            private set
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
