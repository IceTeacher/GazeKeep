package cn.rainafter.app.gazekeep.selftest

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import cn.rainafter.app.gazekeep.core.engine.DecisionRecord
import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.core.model.GazeConfig
import cn.rainafter.app.gazekeep.core.policy.LiveVerifyInterruptReason
import cn.rainafter.app.gazekeep.core.policy.LiveVerifyMachine
import cn.rainafter.app.gazekeep.core.policy.LiveVerifySession
import cn.rainafter.app.gazekeep.core.policy.LiveVerifyState
import cn.rainafter.app.gazekeep.core.policy.LiveVerifyStatus
import cn.rainafter.app.gazekeep.runtime.RuntimeStatus
import cn.rainafter.app.gazekeep.runtime.RuntimeStatusStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicLong

/**
 * 本页真实保亮验证会话协调器（ADR-3 & 不变量 16）：
 * - 仅绑定一次真实运行会话，严禁把历史记录、模拟结果或他应用/他后端回执标为成功；
 * - 触屏、离页、锁屏、后端切换或关闭总开关立即中止并丢弃迟到回执；
 * - 严格区分「本页已执行一次保亮（ExtendedReceipt）」与「已确认延后熄屏（ConfirmedDelayedOff）」。
 */
internal class LiveVerifyCoordinator(
  private val scope: CoroutineScope,
  private val selfPackageName: String,
  private val decisionEvents: Flow<DecisionRecord> = RuntimeStatusStore.decisionEvents,
  private val runtimeStatus: StateFlow<RuntimeStatus> = RuntimeStatusStore.status,
  private val currentRecordId: () -> Long = RuntimeStatusStore::currentRecordId,
  private val screenOffTimeoutReader: () -> Long? = { null },
  private val isInteractiveReader: () -> Boolean = { true },
  private val uptimeClock: () -> Long = { SystemClock.uptimeMillis() },
  private val delayFn: suspend (Long) -> Unit = { delay(it) },
  private val backendConnectWaitMs: Long = DEFAULT_BACKEND_WAIT_MS,
) : AutoCloseable {
  constructor(
    context: Context,
    scope: CoroutineScope,
  ) : this(
    scope = scope,
    selfPackageName = context.applicationContext.packageName,
    screenOffTimeoutReader = {
      runCatching {
        Settings.System.getLong(context.applicationContext.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT)
      }.getOrNull()?.takeIf { it > 0L }
    },
    isInteractiveReader = {
      runCatching {
        context.applicationContext.getSystemService(PowerManager::class.java)?.isInteractive == true
      }.getOrDefault(true)
    },
  )

  private val mutableState = MutableStateFlow(LiveVerifyState())
  val state: StateFlow<LiveVerifyState> = mutableState.asStateFlow()

  private val sessionCounter = AtomicLong(0L)
  private var activeSession: LiveVerifySession? = null
  private var verifyJob: Job? = null
  private var observationJob: Job? = null
  private var resumed = true
  private var closed = false

  fun refreshEnvironment(config: GazeConfig? = null) {
    if (closed) return
    val timeoutMs = runCatching { screenOffTimeoutReader() }.getOrNull()
    mutableState.update { current ->
      val nextStatus = if (config != null &&
        !LiveVerifyMachine.isSelfPackageInScope(config, selfPackageName) &&
        current.status == LiveVerifyStatus.Idle
      ) {
        LiveVerifyStatus.NotInScope
      } else if (config != null &&
        LiveVerifyMachine.isSelfPackageInScope(config, selfPackageName) &&
        current.status == LiveVerifyStatus.NotInScope
      ) {
        LiveVerifyStatus.Idle
      } else {
        current.status
      }
      current.copy(status = nextStatus, systemScreenOffTimeoutMs = timeoutMs)
    }
  }

  fun start(config: GazeConfig, loaded: Boolean, readinessFresh: Boolean, selfTestPassed: Boolean) {
    if (closed || !resumed || !loaded || !readinessFresh || !selfTestPassed) return
    cancelJobs()
    activeSession = null

    val timeoutMs = runCatching { screenOffTimeoutReader() }.getOrNull()
    if (!LiveVerifyMachine.isSelfPackageInScope(config, selfPackageName)) {
      mutableState.value = LiveVerifyState(
        status = LiveVerifyStatus.NotInScope,
        systemScreenOffTimeoutMs = timeoutMs,
      )
      return
    }

    val sessionId = sessionCounter.incrementAndGet()
    mutableState.value = LiveVerifyState(
      status = LiveVerifyStatus.WaitingBackend,
      sessionBackend = runtimeStatus.value.backend,
      systemScreenOffTimeoutMs = timeoutMs,
    )

    verifyJob = scope.launch {
      try {
        val readyStatus = withTimeoutOrNull(backendConnectWaitMs) {
          runtimeStatus.first { it.running && it.backend != null }
        }
        val expectedBackend = readyStatus?.backend
        if (sessionId != sessionCounter.get() || !resumed) return@launch
        if (expectedBackend == null) {
          mutableState.update { LiveVerifyMachine.timeout(it) }
          return@launch
        }

        val session = LiveVerifySession(
          sessionId = sessionId,
          startRecordId = currentRecordId(),
          expectedBackend = expectedBackend,
          selfPackageName = selfPackageName,
          startedAtUptime = uptimeClock(),
        )
        activeSession = session
        mutableState.update {
          it.copy(
            status = LiveVerifyStatus.WaitingReceipt,
            sessionBackend = expectedBackend,
            interruptReason = null,
            deadlineScreenOffAtUptime = null,
            lastRejectedReason = null,
          )
        }

        val waitBudgetMs = ((timeoutMs ?: DEFAULT_WAIT_MS).coerceIn(15_000L, 95_000L)) + RECEIPT_GRACE_MS
        val timeoutJob = launch {
          delayFn(waitBudgetMs)
          if (sessionId == sessionCounter.get() && mutableState.value.status == LiveVerifyStatus.WaitingReceipt) {
            mutableState.update { LiveVerifyMachine.timeout(it) }
            verifyJob?.cancel()
          }
        }

        try {
          decisionEvents.collect { record ->
            if (sessionId != sessionCounter.get()) return@collect
            val next = LiveVerifyMachine.onDecisionRecord(
              session = session,
              state = mutableState.value,
              record = record,
              isResumed = resumed,
              currentBackend = runtimeStatus.value.backend,
            )
            mutableState.value = next
            if (next.status == LiveVerifyStatus.ExtendedReceipt) {
              timeoutJob.cancel()
              schedulePostDeadlineObservation(sessionId, next.deadlineScreenOffAtUptime)
              verifyJob?.cancel()
            } else if (next.status == LiveVerifyStatus.Interrupted) {
              timeoutJob.cancel()
              verifyJob?.cancel()
            }
          }
        } finally {
          timeoutJob.cancel()
        }
      } catch (error: CancellationException) {
        throw error
      } catch (_: Exception) {
        if (sessionId == sessionCounter.get()) {
          mutableState.update { LiveVerifyMachine.timeout(it) }
        }
      }
    }
  }

  private fun schedulePostDeadlineObservation(sessionId: Long, deadlineScreenOffAtUptime: Long?) {
    observationJob?.cancel()
    if (deadlineScreenOffAtUptime == null) return
    observationJob = scope.launch {
      val waitMs = (deadlineScreenOffAtUptime + LiveVerifyMachine.POST_DEADLINE_OBSERVATION_MARGIN_MS - uptimeClock())
        .coerceAtLeast(0L)
      if (waitMs > 0L) delayFn(waitMs)
      if (sessionId != sessionCounter.get()) return@launch
      mutableState.update { current ->
        LiveVerifyMachine.onPostDeadlineCheck(
          state = current,
          nowUptime = uptimeClock(),
          isInteractive = isInteractiveReader(),
          isResumed = resumed,
        )
      }
    }
  }

  fun onUserTouched() {
    val current = mutableState.value
    if (current.isRunning) {
      interrupt(LiveVerifyInterruptReason.UserTouched)
    } else if (current.status == LiveVerifyStatus.ExtendedReceipt) {
      // 已收到保亮回执后若用户主动触屏，取消后续延后熄屏观测并锁定状态，避免把触屏保亮当成「已确认延后熄屏」。
      observationJob?.cancel()
      observationJob = null
      mutableState.update { LiveVerifyMachine.interrupt(it, LiveVerifyInterruptReason.UserTouched) }
    }
  }

  fun onResume() {
    resumed = true
  }

  fun onPause() {
    resumed = false
    if (mutableState.value.isRunning) {
      interrupt(LiveVerifyInterruptReason.LeftScreen)
    } else {
      observationJob?.cancel()
      observationJob = null
      if (mutableState.value.status == LiveVerifyStatus.ExtendedReceipt) {
        mutableState.update { LiveVerifyMachine.interrupt(it, LiveVerifyInterruptReason.LeftScreen) }
      }
    }
  }

  fun onScreenOff() {
    if (mutableState.value.isRunning) {
      interrupt(LiveVerifyInterruptReason.ScreenOff)
    } else {
      observationJob?.cancel()
      observationJob = null
      if (mutableState.value.status == LiveVerifyStatus.ExtendedReceipt) {
        mutableState.update { LiveVerifyMachine.interrupt(it, LiveVerifyInterruptReason.ScreenOff) }
      }
    }
  }

  fun onRuntimeChanged(enabled: Boolean, running: Boolean, activeBackend: BackendId?) {
    val current = mutableState.value
    if (!enabled) {
      if (current.isRunning) {
        interrupt(LiveVerifyInterruptReason.Disabled)
      } else {
        if (current.status == LiveVerifyStatus.ExtendedReceipt) {
          mutableState.update { LiveVerifyMachine.interrupt(it, LiveVerifyInterruptReason.Disabled) }
        }
        observationJob?.cancel()
        observationJob = null
      }
      return
    }
    val session = activeSession ?: return
    if (!running || activeBackend == null || activeBackend != session.expectedBackend) {
      if (current.isRunning) {
        interrupt(LiveVerifyInterruptReason.BackendChanged)
      } else {
        if (current.status == LiveVerifyStatus.ExtendedReceipt) {
          mutableState.update { LiveVerifyMachine.interrupt(it, LiveVerifyInterruptReason.BackendChanged) }
        }
        observationJob?.cancel()
        observationJob = null
      }
    }
  }

  fun resetToIdle() {
    sessionCounter.incrementAndGet()
    cancelJobs()
    activeSession = null
    val timeoutMs = runCatching { screenOffTimeoutReader() }.getOrNull()
    mutableState.value = LiveVerifyState(
      status = LiveVerifyStatus.Idle,
      systemScreenOffTimeoutMs = timeoutMs,
    )
  }

  private fun interrupt(reason: LiveVerifyInterruptReason) {
    sessionCounter.incrementAndGet()
    cancelJobs()
    activeSession = null
    mutableState.update { LiveVerifyMachine.interrupt(it, reason) }
  }

  private fun cancelJobs() {
    verifyJob?.cancel()
    verifyJob = null
    observationJob?.cancel()
    observationJob = null
  }

  override fun close() {
    if (closed) return
    closed = true
    sessionCounter.incrementAndGet()
    cancelJobs()
    activeSession = null
  }

  companion object {
    const val DEFAULT_BACKEND_WAIT_MS: Long = 5_000L
    const val DEFAULT_WAIT_MS: Long = 35_000L
    const val RECEIPT_GRACE_MS: Long = 15_000L
  }
}
