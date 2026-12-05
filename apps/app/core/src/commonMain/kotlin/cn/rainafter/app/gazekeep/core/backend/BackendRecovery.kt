package cn.rainafter.app.gazekeep.core.backend

import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.core.model.SetupStep

sealed interface BackendRecoveryState {
  data object Idle : BackendRecoveryState

  data class Reconnecting(val attempt: Int, val nextDelayMs: Long, val reason: String) : BackendRecoveryState

  data class Recovered(val atUptime: Long, val attempts: Int) : BackendRecoveryState

  data class RateLimited(val reason: String, val failedAttempts: Int) : BackendRecoveryState

  data class Unrecoverable(val step: SetupStep, val cause: String) : BackendRecoveryState
}

enum class BackendRecoveryOutcome {
  Recovered,
  Failed,
  RateLimited,
  Unrecoverable,
}

data class BackendRecoveryRecord(
  val backend: BackendId,
  val atUptime: Long,
  val triggerReason: String,
  val attempts: Int,
  val lastDelayMs: Long?,
  val outcome: BackendRecoveryOutcome,
)

/** 受限退避与限频策略：完成一轮退避序列后停止后台自旋，等待系统回调或前台手动触发恢复。 */
object BackendRecoveryPolicy {
  val DEFAULT_DELAYS_MS: List<Long> = listOf(1_000L, 2_000L, 5_000L, 10_000L, 30_000L)
  const val MAX_CONSECUTIVE_ATTEMPTS: Int = 6

  fun nextStep(
    failedAttempts: Int,
    reason: String,
    delaysMs: List<Long> = DEFAULT_DELAYS_MS,
    maxAttempts: Int = MAX_CONSECUTIVE_ATTEMPTS,
  ): BackendRecoveryState {
    require(failedAttempts >= 0) { "failedAttempts must be non-negative" }
    require(maxAttempts > 0) { "maxAttempts must be positive" }
    require(delaysMs.isNotEmpty()) { "delaysMs must not be empty" }
    if (failedAttempts >= maxAttempts) {
      return BackendRecoveryState.RateLimited(
        reason = reason,
        failedAttempts = failedAttempts,
      )
    }
    val delayMs = delaysMs[minOf(failedAttempts, delaysMs.lastIndex)]
    return BackendRecoveryState.Reconnecting(
      attempt = failedAttempts + 1,
      nextDelayMs = delayMs,
      reason = reason,
    )
  }
}
