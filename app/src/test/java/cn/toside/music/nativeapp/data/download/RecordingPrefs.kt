package cn.toside.music.nativeapp.data.download

import android.content.SharedPreferences

/**
 * 只记录「写了几次、最后写成什么」的 SharedPreferences 替身。
 *
 * 比 mockk 更适合断言批量落盘次数：mockk 在断言失败时会把每次调用的参数（可达数十 KB）
 * 全量打印进报告，队列一长就把测试 JVM 撑爆。
 */
internal class RecordingPrefs(restored: String?) : SharedPreferences {

    /** 与 [DownloadRepository] 的私有常量 KEY_TASKS 保持一致。 */
    private val keyTasks = "download_tasks"

    private val values = mutableMapOf<String, String?>()
    private val writes = mutableListOf<String?>()

    init {
        if (restored != null) values[keyTasks] = restored
    }

    val writeCount: Int get() = writes.size
    val lastWritten: String? get() = writes.lastOrNull()

    /** 尚未落盘的内存值，用于断言「请求已受理但还没写」。 */
    val storedOnDisk: String? get() = values[keyTasks]

    override fun getString(key: String, defValue: String?): String? = values[key] ?: defValue

    override fun edit(): SharedPreferences.Editor = Editor()

    private inner class Editor : SharedPreferences.Editor {
        private val pending = mutableMapOf<String, String?>()
        private var cleared = false

        override fun putString(key: String, value: String?): SharedPreferences.Editor = apply {
            if (cleared) pending.clear()
            pending[key] = value
        }

        override fun commit(): Boolean {
            flush()
            return true
        }

        override fun apply() = flush()

        private fun flush() {
            pending.forEach { (key, value) -> values[key] = value }
            writes += pending[keyTasks]
            pending.clear()
            cleared = false
        }

        override fun clear(): SharedPreferences.Editor = apply {
            cleared = true
            pending.clear()
        }

        override fun remove(key: String): SharedPreferences.Editor = apply {
            if (cleared) pending.clear()
            pending[key] = null
        }

        override fun putStringSet(key: String, values: MutableSet<String>?) = this
        override fun putInt(key: String, value: Int) = this
        override fun putLong(key: String, value: Long) = this
        override fun putFloat(key: String, value: Float) = this
        override fun putBoolean(key: String, value: Boolean) = this
    }

    override fun getAll(): MutableMap<String, *> = values.toMutableMap()
    override fun getStringSet(key: String, defValues: MutableSet<String>?) = defValues
    override fun getInt(key: String, defValue: Int) = defValue
    override fun getLong(key: String, defValue: Long) = defValue
    override fun getFloat(key: String, defValue: Float) = defValue
    override fun getBoolean(key: String, defValue: Boolean) = defValue
    override fun contains(key: String) = values.containsKey(key)
    override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
}
