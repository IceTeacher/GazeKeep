package cn.rainafter.app.gazekeep.notification

import cn.rainafter.app.gazekeep.core.engine.DecisionReason
import cn.rainafter.app.gazekeep.core.engine.DecisionRecord
import cn.rainafter.app.gazekeep.core.model.Attention
import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.ui.contract.LogLevel
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DecisionLogStoreTest {
  @Test fun disabledByDefaultAndSwitchingOffDeletesRecords() {
    val dir = Files.createTempDirectory("gaze-log").toFile()
    try {
      val store = DecisionLogStore(dir) { 100L }
      val record = DecisionRecord(10L, "example.reader", Attention.Unknown, DecisionReason.Unknown, null, false, 20L)
      store.append(record)
      assertEquals(0, dir.listFiles()!!.size)
      assertTrue(store.readEntries().isEmpty())
      store.setEnabled(true)
      store.append(record)
      assertEquals(1, dir.listFiles()!!.size)
      assertEquals(1, store.readEntries().size)
      store.setEnabled(false)
      assertEquals(0, dir.listFiles()!!.size)
      assertTrue(store.readEntries().isEmpty())
    } finally {
      dir.deleteRecursively()
    }
  }

  @Test fun retentionBoundaryAndUntrustedPackageCannotLeakExtraFields() {
    val dir = Files.createTempDirectory("gaze-log").toFile()
    var now = 100L
    try {
      val store = DecisionLogStore(dir) { now }
      store.setEnabled(true)
      store.append(DecisionRecord(1L, "bad\nprivate", Attention.Unknown, DecisionReason.Unknown, null, false, null))
      assertTrue(!dir.listFiles()!!.single().readText().contains("private"))
      now += DecisionLogStore.RETENTION_MS - 1
      store.cleanup()
      assertEquals(1, dir.listFiles()!!.size)
      now++
      store.cleanup()
      assertEquals(0, dir.listFiles()!!.size)
    } finally {
      dir.deleteRecursively()
    }
  }

  @Test fun readsStructuredDecisionAndRuntimeLogsAndSupportsClear() {
    val dir = Files.createTempDirectory("gaze-log").toFile()
    var now = 1_000L
    try {
      val store = DecisionLogStore(dir) { now }
      store.setEnabled(true)
      store.appendLog(LogLevel.Info, "GazeEngine", "system", "state=Armed backend=Lsposed")
      now = 2_000L
      store.append(
        DecisionRecord(
          uptime = 500L,
          foregroundPackage = "example.reader",
          attention = Attention.Looking,
          reason = DecisionReason.Extended,
          backend = BackendId.Lsposed,
          extended = true,
          latencyMs = 120L,
        ),
      )
      // 最新记录在前。
      val entries = store.readEntries()
      assertEquals(2, entries.size)
      assertEquals(LogLevel.Info, entries[1].level)
      assertEquals("GazeEngine", entries[1].tag)
      assertEquals("system", entries[1].target)
      assertTrue(entries[1].message.contains("state=Armed"))
      assertEquals(LogLevel.Info, entries[0].level)
      assertEquals("example.reader", entries[0].target)
      assertTrue(entries[0].message.contains("Extended"))
      assertTrue(entries[0].message.contains("Looking"))

      store.clear()
      assertTrue(store.readEntries().isEmpty())
    } finally {
      dir.deleteRecursively()
    }
  }

  @Test fun keepsEventTimeWhenWrittenLaterAndReturnsTheWrittenEntry() {
    val dir = Files.createTempDirectory("gaze-log").toFile()
    try {
      // 写盘时钟已到 90 s，但事件分别发生在 10 s 与 40 s，不能因排队写入而挤到同一时刻。
      val store = DecisionLogStore(dir) { 90_000L }
      store.setEnabled(true)
      val first = store.appendLog(LogLevel.Verbose, "GazeKeepEngine", "system", "deadline a", atMs = 10_000L)
      val second = store.appendLog(LogLevel.Verbose, "GazeKeepEngine", "system", "deadline b", atMs = 40_000L)
      assertEquals(10_000L, first?.timestampMs)
      assertEquals(40_000L, second?.timestampMs)
      assertEquals(listOf(40_000L, 10_000L), store.readEntries().map { it.timestampMs })
      assertEquals(listOf(second, first), store.readEntries())
    } finally {
      dir.deleteRecursively()
    }
  }

  @Test fun disabledStoreReturnsNoEntryOnWrite() {
    val dir = Files.createTempDirectory("gaze-log").toFile()
    try {
      val store = DecisionLogStore(dir) { 1_000L }
      assertEquals(null, store.appendLog(LogLevel.Info, "GazeKeepEngine", "system", "ignored"))
    } finally {
      dir.deleteRecursively()
    }
  }

  @Test fun logsDiagnosticFieldsAndBackendRecoveryWhileRemainingBackwardCompatible() {
    val dir = Files.createTempDirectory("gaze-log").toFile()
    try {
      // Pre-populate legacy v2 log file without diagnostic fields.
      dir.resolve("500-1-legacy.log").writeText(
        "v2\t500\tInfo\tDecision\tcn.rainafter.app.gazekeep\texample.reader\tDecisionRecord [main] reason=Extended\n",
      )
      val store = DecisionLogStore(dir, appVersion = "v1.1.8") { 2_000L }
      store.setEnabled(true)
      val decision = store.append(
        DecisionRecord(
          uptime = 1_500L,
          foregroundPackage = "example.reader",
          attention = Attention.Looking,
          reason = DecisionReason.Extended,
          backend = BackendId.Shizuku,
          extended = true,
          latencyMs = 460L,
          attemptedCamera = true,
          cameraOpenMs = 380L,
          inferenceMs = 45L,
          retriedFastFallback = true,
          batteryPercent = 66,
          isCharging = false,
          powerSaveMode = false,
          inMaxHoldLimit = false,
        ),
      )!!
      assertFalse(decision.message.contains("code="))
      assertTrue(decision.message.contains("reason=Extended"))
      assertTrue(decision.message.contains("camera=true"))
      assertTrue(decision.message.contains("openMs=380"))
      assertTrue(decision.message.contains("inferMs=45"))
      assertTrue(decision.message.contains("retryFallback=true"))
      assertTrue(decision.message.contains("battery=66"))
      assertTrue(decision.message.contains("appVersion=v1.1.8"))
      assertTrue(decision.message.contains("schemaVersion=1"))

      val recovery = store.appendRecovery(
        cn.rainafter.app.gazekeep.core.backend.BackendRecoveryRecord(
          backend = BackendId.Lsposed,
          atUptime = 1_800L,
          triggerReason = "binder_died",
          attempts = 2,
          lastDelayMs = 2_000L,
          outcome = cn.rainafter.app.gazekeep.core.backend.BackendRecoveryOutcome.Recovered,
        ),
        atMs = 2_500L,
      )!!
      assertEquals("BackendRecovery", recovery.tag)
      assertEquals(LogLevel.Info, recovery.level)
      assertTrue(recovery.message.contains("outcome=Recovered"))

      val entries = store.readEntries()
      assertEquals(3, entries.size)
      assertEquals("500-1-legacy", entries.last().id)

      store.setEnabled(false)
      assertEquals(0, dir.listFiles()!!.size)
    } finally {
      dir.deleteRecursively()
    }
  }
}
