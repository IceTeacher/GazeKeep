package cn.rainafter.app.gazekeep.backend.shizuku.client

import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryPolicy
import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * UserService 进程退出而 Shizuku 仍在线时，系统不会再回调 binderReceived；由此按退避重新绑定。
 * Shizuku 自身离线时不重试，等待 binderReceived 驱动的正常刷新。[bind] 返回 false 表示绑定调用失败
 *（不会再有 onServiceDisconnected），此时继续按退避安排下一次；达上限后进入限频态停止空转。
 */
internal class UserServiceReconnector(
  private val scope: CoroutineScope,
  private val binderAlive: () -> Boolean,
  private val bind: () -> Boolean,
  private val delaysMs: List<Long> = BackendRecoveryPolicy.DEFAULT_DELAYS_MS,
  private val maxAttempts: Int = BackendRecoveryPolicy.MAX_CONSECUTIVE_ATTEMPTS,
  private val uptimeClock: () -> Long = { 0L },
  private val onStateChanged: (BackendRecoveryState) -> Unit = {},
) {
  private var attempts = 0
  private var recovering = false
  private var rateLimited = false
  private var pending: Job? = null

  @Synchronized fun onLost(reason: String = "lost") {
    if (pending?.isActive == true || rateLimited) return
    recovering = true
    schedule(reason)
  }

  private fun schedule(reason: String) {
    val step = BackendRecoveryPolicy.nextStep(attempts, reason, delaysMs, maxAttempts)
    if (step is BackendRecoveryState.RateLimited) {
      rateLimited = true
      pending = null
      onStateChanged(step)
      return
    }
    val reconnecting = step as BackendRecoveryState.Reconnecting
    attempts++
    onStateChanged(reconnecting)
    pending = scope.launch {
      delay(reconnecting.nextDelayMs)
      if (!binderAlive()) {
        synchronized(this@UserServiceReconnector) {
          pending = null
        }
        return@launch
      }
      if (!bind()) synchronized(this@UserServiceReconnector) { schedule(reason) }
    }
  }

  @Synchronized fun resetAndRetry(reason: String = "manual_retry"): Boolean {
    pending?.cancel()
    pending = null
    attempts = 0
    rateLimited = false
    recovering = true
    onStateChanged(BackendRecoveryState.Idle)
    val ok = bind()
    if (!ok && binderAlive()) {
      schedule(reason)
    }
    return ok
  }

  @Synchronized fun onConnected() {
    val previousAttempts = attempts
    val wasRecovering = recovering || previousAttempts > 0
    attempts = 0
    recovering = false
    rateLimited = false
    pending?.cancel()
    pending = null
    onStateChanged(
      if (wasRecovering) {
        BackendRecoveryState.Recovered(uptimeClock(), previousAttempts.coerceAtLeast(1))
      } else {
        BackendRecoveryState.Idle
      },
    )
  }

  @Synchronized fun cancel() {
    pending?.cancel()
    pending = null
    recovering = false
    rateLimited = false
    onStateChanged(BackendRecoveryState.Idle)
  }
}
