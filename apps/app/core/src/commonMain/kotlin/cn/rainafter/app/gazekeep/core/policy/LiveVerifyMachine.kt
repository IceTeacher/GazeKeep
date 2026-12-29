package cn.rainafter.app.gazekeep.core.policy

import cn.rainafter.app.gazekeep.core.engine.DecisionReason
import cn.rainafter.app.gazekeep.core.engine.DecisionRecord
import cn.rainafter.app.gazekeep.core.model.AppFilterMode
import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.core.model.GazeConfig

/** 本页真实保亮验证状态（严守 ADR-3 与不变量 16）。 */
enum class LiveVerifyStatus {
  Idle,
  WaitingBackend,
  WaitingReceipt,
  ExtendedReceipt,
  ConfirmedDelayedOff,
  Interrupted,
  TimedOut,
  NotInScope,
}

enum class LiveVerifyInterruptReason {
  UserTouched,
  LeftScreen,
  ScreenOff,
  BackendChanged,
  Disabled,
}

data class LiveVerifySession(
  val sessionId: Long,
  val startRecordId: Long,
  val expectedBackend: BackendId,
  val selfPackageName: String,
  val startedAtUptime: Long,
)

data class LiveVerifyState(
  val status: LiveVerifyStatus = LiveVerifyStatus.Idle,
  val sessionBackend: BackendId? = null,
  val interruptReason: LiveVerifyInterruptReason? = null,
  val deadlineScreenOffAtUptime: Long? = null,
  val systemScreenOffTimeoutMs: Long? = null,
  val lastRejectedReason: DecisionReason? = null,
) {
  val isRunning: Boolean
    get() = status == LiveVerifyStatus.WaitingBackend || status == LiveVerifyStatus.WaitingReceipt

  val hasExtendReceipt: Boolean
    get() = status == LiveVerifyStatus.ExtendedReceipt || status == LiveVerifyStatus.ConfirmedDelayedOff

  val hasConfirmedDelayedOff: Boolean
    get() = status == LiveVerifyStatus.ConfirmedDelayedOff

  val isLongSystemTimeout: Boolean
    get() = LiveVerifyMachine.isLongSystemTimeout(systemScreenOffTimeoutMs)
}

/**
 * 本页真实保亮验证纯规则：
 * - 只承认本轮（recordId > startRecordId）、当前后端、当前验证页（foreground == null || self）
 *   且全程无触屏/离页/锁屏中断的真实 ExtendResult.Done 回执；
 * - 区分「本页已执行一次保亮（ExtendedReceipt）」与「已确认延后熄屏（ConfirmedDelayedOff）」两级证据；
 * - 绝不把历史记录、模拟演示、其他应用或其他后端回执包装为本页验证成功。
 */
object LiveVerifyMachine {
  const val LONG_TIMEOUT_THRESHOLD_MS: Long = 90_000L
  const val POST_DEADLINE_OBSERVATION_MARGIN_MS: Long = 1_200L

  fun isSelfPackageInScope(config: GazeConfig, selfPackageName: String): Boolean = when (config.appFilterMode) {
    AppFilterMode.All -> true
    AppFilterMode.Whitelist -> selfPackageName in config.whitelistPackages
    AppFilterMode.Blacklist -> selfPackageName !in config.blacklistPackages
  }

  fun isLongSystemTimeout(timeoutMs: Long?): Boolean = timeoutMs != null && timeoutMs > LONG_TIMEOUT_THRESHOLD_MS

  fun onDecisionRecord(
    session: LiveVerifySession,
    state: LiveVerifyState,
    record: DecisionRecord,
    isResumed: Boolean,
    currentBackend: BackendId?,
  ): LiveVerifyState {
    if (state.status != LiveVerifyStatus.WaitingReceipt) return state
    if (!isResumed) return state
    if (record.recordId <= session.startRecordId) return state
    if (record.uptime < session.startedAtUptime) return state
    if (currentBackend == null || currentBackend != session.expectedBackend) {
      return interrupt(state, LiveVerifyInterruptReason.BackendChanged)
    }
    if (record.backend != session.expectedBackend) return state
    if (record.foregroundPackage != null && record.foregroundPackage != session.selfPackageName) return state

    return if (record.reason == DecisionReason.Extended && record.extended) {
      state.copy(
        status = LiveVerifyStatus.ExtendedReceipt,
        deadlineScreenOffAtUptime = record.deadlineScreenOffAtUptime?.takeIf { it > session.startedAtUptime },
        lastRejectedReason = null,
      )
    } else {
      state.copy(lastRejectedReason = record.reason)
    }
  }

  fun onPostDeadlineCheck(
    state: LiveVerifyState,
    nowUptime: Long,
    isInteractive: Boolean,
    isResumed: Boolean,
  ): LiveVerifyState {
    if (state.status != LiveVerifyStatus.ExtendedReceipt) return state
    if (state.interruptReason != null) return state
    if (!isResumed || !isInteractive) return state
    val deadline = state.deadlineScreenOffAtUptime ?: return state
    return if (nowUptime >= deadline + POST_DEADLINE_OBSERVATION_MARGIN_MS) {
      state.copy(status = LiveVerifyStatus.ConfirmedDelayedOff)
    } else {
      state
    }
  }

  fun interrupt(state: LiveVerifyState, reason: LiveVerifyInterruptReason): LiveVerifyState = when (state.status) {
    LiveVerifyStatus.WaitingBackend,
    LiveVerifyStatus.WaitingReceipt,
    -> state.copy(
      status = LiveVerifyStatus.Interrupted,
      interruptReason = reason,
    )

    // 已经拿到真实保亮回执时，保留已发生的真实回执事实，但清除延后观测截止时间防止误升格为「已确认延后熄屏」。
    LiveVerifyStatus.ExtendedReceipt -> state.copy(
      interruptReason = reason,
      deadlineScreenOffAtUptime = null,
    )

    LiveVerifyStatus.ConfirmedDelayedOff -> state

    else -> state
  }

  fun timeout(state: LiveVerifyState): LiveVerifyState = when (state.status) {
    LiveVerifyStatus.WaitingBackend,
    LiveVerifyStatus.WaitingReceipt,
    -> state.copy(status = LiveVerifyStatus.TimedOut)

    else -> state
  }
}
