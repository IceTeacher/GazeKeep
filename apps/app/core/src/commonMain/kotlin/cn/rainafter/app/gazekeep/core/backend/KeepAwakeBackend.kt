package cn.rainafter.app.gazekeep.core.backend

import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.core.model.Readiness
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private val IDLE_RECOVERY_STATE: StateFlow<BackendRecoveryState> =
  MutableStateFlow<BackendRecoveryState>(BackendRecoveryState.Idle).asStateFlow()

interface KeepAwakeBackend {
  val id: BackendId
  val readiness: StateFlow<Readiness>
  val recoveryState: StateFlow<BackendRecoveryState> get() = IDLE_RECOVERY_STATE
  suspend fun extend(token: ExtendToken): ExtendResult
  suspend fun release()

  /** 放弃保亮（到达上限、被切换走）时的释放，不得推迟恢复临时设置；默认与 [release] 相同。 */
  suspend fun forceRelease() = release()
  suspend fun attach()
  suspend fun detach()

  /** 主动解除限频或冷却状态并尝试恢复；不支持或无需恢复时返回 false。 */
  fun retryRecovery(): Boolean = false

  /** 权限或前置条件变化后重新探测就绪并尝试附着，不计入掉线重连恢复统计；无需动作时返回 false。 */
  fun recheckReadiness(): Boolean = false
}

sealed interface ExtendToken {
  data object None : ExtendToken
  data class Seq(val value: Long) : ExtendToken
}

sealed interface ExtendResult {
  data object Done : ExtendResult
  data object Stale : ExtendResult
  data class Failed(val cause: Throwable) : ExtendResult
}
