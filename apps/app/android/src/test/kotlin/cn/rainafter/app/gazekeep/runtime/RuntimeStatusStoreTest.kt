package cn.rainafter.app.gazekeep.runtime

import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryOutcome
import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryRecord
import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryState
import cn.rainafter.app.gazekeep.core.engine.DecisionReason
import cn.rainafter.app.gazekeep.core.engine.DecisionRecord
import cn.rainafter.app.gazekeep.core.engine.LastOutcome
import cn.rainafter.app.gazekeep.core.engine.toLastOutcome
import cn.rainafter.app.gazekeep.core.model.Attention
import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.core.model.Readiness
import cn.rainafter.app.gazekeep.core.policy.SkipReason
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RuntimeStatusStoreTest {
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
    RuntimeStatusStore.recordDecisionRecord(record)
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
    assertEquals(record.toLastOutcome(), RuntimeStatusStore.status.value.lastOutcome)
    assertEquals(record, RuntimeStatusStore.status.value.lastRecord)
    assertEquals(recovery, RuntimeStatusStore.status.value.lastRecovery)

    // 服务重配或会话关闭时保留最近一次判定、记录与恢复结果摘要
    RuntimeStatusStore.updateRunning(running = false, backend = null)
    RuntimeStatusStore.markUnexpectedStop()
    assertFalse(RuntimeStatusStore.status.value.running)
    assertNull(RuntimeStatusStore.status.value.serviceStartedAtUptime)
    assertTrue(RuntimeStatusStore.status.value.unexpectedStopDetected)
    assertEquals(record, RuntimeStatusStore.status.value.lastRecord)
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
}
