package cn.toside.music.nativeapp.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * 进程级协程作用域。
 *
 * 播放引擎与下载仓库的寿命应等于进程，而非 Activity 或 ViewModel。配置变更会重建
 * Activity，退出界面会清空 ViewModelStore；若这些对象的作业跑在 viewModelScope 上，
 * 后台播放与下载会在上述时刻被静默掐断。这里统一持有，只有进程结束才回收。
 *
 * 注意：本作用域不随界面销毁而取消，因此提交到这里的作业必须自带失败隔离
 * （SupervisorJob）且不得持有 Activity/View 引用，否则会泄漏。
 */
object ProcessScope {
    val coroutine: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
}
