package cn.rainafter.app.gazekeep.selftest

import cn.rainafter.app.gazekeep.core.engine.DecisionReason
import cn.rainafter.app.gazekeep.core.engine.DecisionRecord
import cn.rainafter.app.gazekeep.core.model.AppFilterMode
import cn.rainafter.app.gazekeep.core.model.Attention
import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.core.model.GazeConfig
import cn.rainafter.app.gazekeep.core.policy.LiveVerifyInterruptReason
import cn.rainafter.app.gazekeep.core.policy.LiveVerifyStatus
import cn.rainafter.app.gazekeep.runtime.RuntimeStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LiveVerifyCoordinatorTest {
  private val selfPkg = "cn.rainafter.app.gazekeep"

  @Test
  fun refusesColdStartUnloadedOrStaleReadinessAndOutOfScopeWhitelist() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val events = MutableSharedFlow<DecisionRecord>(extraBufferCapacity = 8)
    val runtime = MutableStateFlow(RuntimeStatus(running = true, backend = BackendId.Shizuku))
    val coordinator = LiveVerifyCoordinator(
      scope = scope,
      selfPackageName = selfPkg,
      decisionEvents = events,
      runtimeStatus = runtime,
      currentRecordId = { 5L },
      screenOffTimeoutReader = { 30_000L },
      delayFn = { CompletableDeferred<Unit>().await() },
    )
    try {
      val allConfig = GazeConfig(enabled = true, appFilterMode = AppFilterMode.All)
      // 冷启动 loaded = false 或 readinessFresh = false 不得启动验证。
      coordinator.start(allConfig, loaded = false, readinessFresh = true, selfTestPassed = true)
      assertEquals(LiveVerifyStatus.Idle, coordinator.state.value.status)

      coordinator.start(allConfig, loaded = true, readinessFresh = false, selfTestPassed = true)
      assertEquals(LiveVerifyStatus.Idle, coordinator.state.value.status)

      // 白名单不包含本应用时明确报 NotInScope，不改写名单。
      val whitelistConfig = GazeConfig(
        enabled = true,
        appFilterMode = AppFilterMode.Whitelist,
        whitelistPackages = setOf("com.example.reader"),
      )
      coordinator.start(whitelistConfig, loaded = true, readinessFresh = true, selfTestPassed = true)
      assertEquals(LiveVerifyStatus.NotInScope, coordinator.state.value.status)
    } finally {
      coordinator.close()
      scope.cancel()
    }
  }

  @Test
  fun upgradesFromExtendedReceiptToConfirmedDelayedOffOnlyAfterDeadlinePassesUntouched() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val events = MutableSharedFlow<DecisionRecord>(extraBufferCapacity = 8)
    val runtime = MutableStateFlow(RuntimeStatus(running = true, backend = BackendId.Lsposed))
    var now = 10_000L
    val observationGate = CompletableDeferred<Unit>()
    val timeoutGate = CompletableDeferred<Unit>()
    val coordinator = LiveVerifyCoordinator(
      scope = scope,
      selfPackageName = selfPkg,
      decisionEvents = events,
      runtimeStatus = runtime,
      currentRecordId = { 10L },
      screenOffTimeoutReader = { 30_000L },
      isInteractiveReader = { true },
      uptimeClock = { now },
      delayFn = { ms ->
        if (ms > 20_000L) {
          timeoutGate.await()
        } else {
          observationGate.await()
        }
      },
    )
    try {
      coordinator.start(
        config = GazeConfig(enabled = true, appFilterMode = AppFilterMode.All),
        loaded = true,
        readinessFresh = true,
        selfTestPassed = true,
      )
      assertEquals(LiveVerifyStatus.WaitingReceipt, coordinator.state.value.status)

      // 历史回执与跨后端回执均被拒收。
      events.tryEmit(
        DecisionRecord(
          uptime = 12_000L,
          foregroundPackage = selfPkg,
          attention = Attention.Looking,
          reason = DecisionReason.Extended,
          backend = BackendId.Lsposed,
          extended = true,
          latencyMs = 200L,
          recordId = 10L,
          deadlineScreenOffAtUptime = 25_000L,
        ),
      )
      assertEquals(LiveVerifyStatus.WaitingReceipt, coordinator.state.value.status)

      events.tryEmit(
        DecisionRecord(
          uptime = 12_500L,
          foregroundPackage = selfPkg,
          attention = Attention.Looking,
          reason = DecisionReason.Extended,
          backend = BackendId.Shizuku,
          extended = true,
          latencyMs = 200L,
          recordId = 11L,
          deadlineScreenOffAtUptime = 25_000L,
        ),
      )
      assertEquals(LiveVerifyStatus.WaitingReceipt, coordinator.state.value.status)

      // 本轮真实保亮回执到达 → 「本页已执行一次保亮」。
      now = 18_000L
      events.tryEmit(
        DecisionRecord(
          uptime = 18_000L,
          foregroundPackage = selfPkg,
          attention = Attention.Looking,
          reason = DecisionReason.Extended,
          backend = BackendId.Lsposed,
          extended = true,
          latencyMs = 310L,
          recordId = 12L,
          deadlineScreenOffAtUptime = 25_000L,
        ),
      )
      assertEquals(LiveVerifyStatus.ExtendedReceipt, coordinator.state.value.status)
      assertTrue(coordinator.state.value.hasExtendReceipt)
      assertFalse(coordinator.state.value.hasConfirmedDelayedOff)

      // 越过原熄屏时刻 + 1200ms 仍亮屏且无触屏 → 「已确认延后熄屏」。
      now = 26_300L
      observationGate.complete(Unit)
      assertEquals(LiveVerifyStatus.ConfirmedDelayedOff, coordinator.state.value.status)
      assertTrue(coordinator.state.value.hasConfirmedDelayedOff)
    } finally {
      timeoutGate.complete(Unit)
      coordinator.close()
      scope.cancel()
    }
  }

  @Test
  fun touchDuringWaitingInterruptsAndDropsLateReceipts() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val events = MutableSharedFlow<DecisionRecord>(extraBufferCapacity = 8)
    val runtime = MutableStateFlow(RuntimeStatus(running = true, backend = BackendId.Accessibility))
    val timeoutGate = CompletableDeferred<Unit>()
    val coordinator = LiveVerifyCoordinator(
      scope = scope,
      selfPackageName = selfPkg,
      decisionEvents = events,
      runtimeStatus = runtime,
      currentRecordId = { 20L },
      screenOffTimeoutReader = { 30_000L },
      uptimeClock = { 10_000L },
      delayFn = { timeoutGate.await() },
    )
    try {
      coordinator.start(
        config = GazeConfig(enabled = true, appFilterMode = AppFilterMode.All),
        loaded = true,
        readinessFresh = true,
        selfTestPassed = true,
      )
      assertEquals(LiveVerifyStatus.WaitingReceipt, coordinator.state.value.status)

      coordinator.onUserTouched()
      assertEquals(LiveVerifyStatus.Interrupted, coordinator.state.value.status)
      assertEquals(LiveVerifyInterruptReason.UserTouched, coordinator.state.value.interruptReason)

      // 中止后迟到回执被丢弃。
      events.tryEmit(
        DecisionRecord(
          uptime = 20_000L,
          foregroundPackage = null,
          attention = Attention.Looking,
          reason = DecisionReason.Extended,
          backend = BackendId.Accessibility,
          extended = true,
          latencyMs = 200L,
          recordId = 21L,
          deadlineScreenOffAtUptime = 30_000L,
        ),
      )
      assertEquals(LiveVerifyStatus.Interrupted, coordinator.state.value.status)
    } finally {
      timeoutGate.complete(Unit)
      coordinator.close()
      scope.cancel()
    }
  }

  @Test
  fun runtimeDisableInterruptsWaitingBackendAndServiceStopInterruptsWaitingReceipt() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val events = MutableSharedFlow<DecisionRecord>(extraBufferCapacity = 8)
    val runtime = MutableStateFlow(RuntimeStatus(running = false, backend = null))
    val timeoutGate = CompletableDeferred<Unit>()
    val coordinator = LiveVerifyCoordinator(
      scope = scope,
      selfPackageName = selfPkg,
      decisionEvents = events,
      runtimeStatus = runtime,
      currentRecordId = { 30L },
      screenOffTimeoutReader = { 30_000L },
      uptimeClock = { 10_000L },
      delayFn = { timeoutGate.await() },
    )
    try {
      // 1. WaitingBackend 阶段关闭总开关，必须立刻转为 Interrupted(Disabled)。
      coordinator.start(
        config = GazeConfig(enabled = true, appFilterMode = AppFilterMode.All),
        loaded = true,
        readinessFresh = true,
        selfTestPassed = true,
      )
      assertEquals(LiveVerifyStatus.WaitingBackend, coordinator.state.value.status)

      coordinator.onRuntimeChanged(enabled = false, running = false, activeBackend = null)
      assertEquals(LiveVerifyStatus.Interrupted, coordinator.state.value.status)
      assertEquals(LiveVerifyInterruptReason.Disabled, coordinator.state.value.interruptReason)

      // 2. WaitingReceipt 阶段运行中服务突然停止（running=false, backend=null），必须立刻中断而非死等超时。
      runtime.value = RuntimeStatus(running = true, backend = BackendId.Shizuku)
      coordinator.start(
        config = GazeConfig(enabled = true, appFilterMode = AppFilterMode.All),
        loaded = true,
        readinessFresh = true,
        selfTestPassed = true,
      )
      assertEquals(LiveVerifyStatus.WaitingReceipt, coordinator.state.value.status)

      runtime.value = RuntimeStatus(running = false, backend = null)
      coordinator.onRuntimeChanged(enabled = true, running = false, activeBackend = null)
      assertEquals(LiveVerifyStatus.Interrupted, coordinator.state.value.status)
      assertEquals(LiveVerifyInterruptReason.BackendChanged, coordinator.state.value.interruptReason)
    } finally {
      timeoutGate.complete(Unit)
      coordinator.close()
      scope.cancel()
    }
  }
}
