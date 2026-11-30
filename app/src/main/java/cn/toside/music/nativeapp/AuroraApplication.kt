package cn.toside.music.nativeapp

import android.app.Application
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.multidex.MultiDex
import java.io.File
import kotlin.system.exitProcess

/**
 * Aurora Music Native Application with MultiDex support and Global Crash Recovery.
 */
class AuroraApplication : Application() {

    companion object {
        lateinit var instance: AuroraApplication
            private set
    }

    override fun attachBaseContext(base: Context?) {
        super.attachBaseContext(base)
        MultiDex.install(this)
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        setupCrashHandler()
    }

    private fun setupCrashHandler() {
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val stackTraceString = Log.getStackTraceString(throwable)
                Log.e("AURORA_CRASH", "FATAL EXCEPTION in thread: ${thread.name}\n$stackTraceString")

                // Write to persistent crash log file
                val crashFile = File(filesDir, "latest_crash.txt")
                crashFile.writeText("Thread: ${thread.name}\nTime: ${System.currentTimeMillis()}\n$stackTraceString")

                // Launch crash reporter activity
                val intent = Intent(this, CrashReportActivity::class.java).apply {
                    putExtra("extra_crash_message", throwable.message ?: throwable.javaClass.simpleName)
                    putExtra("extra_crash_stacktrace", stackTraceString)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                }
                startActivity(intent)
            } catch (e: Throwable) {
                Log.e("AURORA_CRASH", "Failed to handle uncaught exception", e)
                defaultHandler?.uncaughtException(thread, throwable)
            } finally {
                android.os.Process.killProcess(android.os.Process.myPid())
                exitProcess(10)
            }
        }
    }
}
