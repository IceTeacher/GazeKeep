package cn.rainafter.app.gazekeep.runtime

import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryOutcome
import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryRecord
import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryState
import cn.rainafter.app.gazekeep.core.engine.DecisionReason
import cn.rainafter.app.gazekeep.core.engine.DecisionRecord
import cn.rainafter.app.gazekeep.core.engine.toLastOutcome
import cn.rainafter.app.gazekeep.core.model.Attention
import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.core.model.Readiness
import cn.rainafter.app.gazekeep.core.policy.SkipReason
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RuntimeStatusStoreTest {
  @After
  fun tearDown() {
    RuntimeStatusStore.resetForTest()
  }

  @Test fun sessionClosePreservesLastDecisionAndOutcomeUntilExplicitlyCleared() {
    RuntimeStatusStore.resetForTest()
    RuntimeStatusStore.updateRunning(running = true, backend = BackendId.Shizuku, startedAtUptime = 1_000L)
    val record = DecisionRecord(
      uptime = 2_000L,
      foregroundPackage = "example.reader",
      attention = Attention.Looking,
      reason = DecisionReason.GateSkipped,
      backend = BackendId.Shizuku,
      extended = false,
      latencyMs = null,
      skipReason = SkipReason.PowerSaveMode,
    )
    val stored = RuntimeStatusStore.recordDecisionRecord(record)
    val recovery = BackendRecoveryRecord(
      backend = BackendId.Shizuku,
      atUptime = 2_500L,
      triggerReason = "lost",
      attempts = 1,
      lastDelayMs = 1_000L,
      outcome = BackendRecoveryOutcome.Recovered,
    )
    RuntimeStatusStore.updateRecoveryState(BackendId.Shizuku, BackendRecoveryState.Recovered(2_500L, 1), recovery)
    assertEquals(Attention.Looking, RuntimeStatusStore.status.value.lastDecision)
    assertEquals(stored.toLastOutcome(), RuntimeStatusStore.status.value.lastOutcome)
    assertEquals(stored, RuntimeStatusStore.status.value.lastRecord)
    assertEquals(recovery, RuntimeStatusStore.status.value.lastRecovery)

    // 服务重配或会话关闭时保留最近一次判定、记录与恢复结果摘要
    RuntimeStatusStore.updateRunning(running = false, backend = null)
    RuntimeStatusStore.markUnexpectedStop()
    assertFalse(RuntimeStatusStore.status.value.running)
    assertNull(RuntimeStatusStore.status.value.serviceStartedAtUptime)
    assertTrue(RuntimeStatusStore.status.value.unexpectedStopDetected)
    assertEquals(stored, RuntimeStatusStore.status.value.lastRecord)
    assertEquals(recovery, RuntimeStatusStore.status.value.lastRecovery)

    // 用户显式关闭或清空诊断记录时同步清空
    RuntimeStatusStore.clearLastDecision()
    assertNull(RuntimeStatusStore.status.value.lastDecision)
    assertNull(RuntimeStatusStore.status.value.lastOutcome)
    assertNull(RuntimeStatusStore.status.value.lastRecord)
    assertNull(RuntimeStatusStore.status.value.lastRecovery)
    assertFalse(RuntimeStatusStore.status.value.unexpectedStopDetected)
  }

  @Test fun updatesBackendReadinessAndSynchronizesShizukuReadiness() {
    RuntimeStatusStore.resetForTest()
    val timeout = Readiness.Unavailable("bind user service timed out")
    RuntimeStatusStore.updateBackendReadiness(BackendId.Shizuku, timeout)
    assertEquals(timeout, RuntimeStatusStore.status.value.shizukuReadiness)
    assertEquals(timeout, RuntimeStatusStore.status.value.backendReadiness[BackendId.Shizuku])
  }

  @Test
  fun assignsMonotonicRecordIdsAndEmitsEveryDecisionEvent() = runBlocking {
    RuntimeStatusStore.resetForTest()
    val startId = RuntimeStatusStore.currentRecordId()
    val collected = async(start = CoroutineStart.UNDISPATCHED) {
      withTimeout(2_000L) {
        RuntimeStatusStore.decisionEvents.take(2).toList()
      }
    }

    val first = RuntimeStatusStore.recordDecisionRecord(
      DecisionRecord(
        uptime = 10_000L,
        foregroundPackage = "cn.rainafter.app.gazekeep",
        attention = Attention.Looking,
        reason = DecisionReason.Extended,
        backend = BackendId.Shizuku,
        extended = true,
        latencyMs = 180L,
        deadlineScreenOffAtUptime = 20_000L,
      ),
    )
    val second = RuntimeStatusStore.recordDecisionRecord(
      DecisionRecord(
        uptime = 25_000L,
        foregroundPackage = "cn.rainafter.app.gazekeep",
        attention = Attention.Away,
        reason = DecisionReason.NotLooking,
        backend = BackendId.Shizuku,
        extended = false,
        latencyMs = 140L,
        deadlineScreenOffAtUptime = 35_000L,
      ),
    )

    assertTrue(first.recordId > startId)
    assertEquals(first.recordId + 1, second.recordId)
    assertEquals(listOf(first, second), collected.await())
    assertEquals(second, RuntimeStatusStore.status.value.lastRecord)
  }

  @Test
  fun tracksAndClearsActiveDeadlineScreenOffAtUptime() {
    RuntimeStatusStore.resetForTest()
    RuntimeStatusStore.updateRunning(
      running = true,
      backend = BackendId.Lsposed,
      startedAtUptime = 1_000L,
      activeDeadlineScreenOffAtUptime = 31_000L,
    )
    assertEquals(31_000L, RuntimeStatusStore.status.value.activeDeadlineScreenOffAtUptime)

    RuntimeStatusStore.updateRunning(running = false, backend = null)
    assertNull(RuntimeStatusStore.status.value.activeDeadlineScreenOffAtUptime)
  }
}
