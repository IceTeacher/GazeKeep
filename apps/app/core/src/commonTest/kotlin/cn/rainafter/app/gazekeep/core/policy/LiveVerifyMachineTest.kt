package cn.rainafter.app.gazekeep.core.policy

import cn.rainafter.app.gazekeep.core.engine.DecisionReason
import cn.rainafter.app.gazekeep.core.engine.DecisionRecord
import cn.rainafter.app.gazekeep.core.model.AppFilterMode
import cn.rainafter.app.gazekeep.core.model.Attention
import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.core.model.GazeConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LiveVerifyMachineTest {
  private val selfPkg = "cn.rainafter.app.gazekeep"
  private val session = LiveVerifySession(
    sessionId = 1L,
    startRecordId = 10L,
    expectedBackend = BackendId.Shizuku,
    selfPackageName = selfPkg,
    startedAtUptime = 10_000L,
  )

  private fun extendRecord(
    recordId: Long = 11L,
    backend: BackendId? = BackendId.Shizuku,
    pkg: String? = selfPkg,
    deadline: Long? = 25_000L,
  ) = DecisionRecord(
    uptime = 18_000L,
    foregroundPackage = pkg,
    attention = Attention.Looking,
    reason = DecisionReason.Extended,
    backend = backend,
    extended = true,
    latencyMs = 450L,
    recordId = recordId,
    deadlineScreenOffAtUptime = deadline,
  )

  @Test
  fun rejectsHistoricalCrossBackendAndOtherAppReceipts() {
    val waiting = LiveVerifyState(status = LiveVerifyStatus.WaitingReceipt, sessionBackend = BackendId.Shizuku)

    // 历史回执（recordId <= startRecordId）拒收。
    assertEquals(
      LiveVerifyStatus.WaitingReceipt,
      LiveVerifyMachine.onDecisionRecord(
        session,
        waiting,
        extendRecord(recordId = 10L),
        true,
        BackendId.Shizuku,
      ).status,
    )
    // 跨后端回执拒收。
    assertEquals(
      LiveVerifyStatus.WaitingReceipt,
      LiveVerifyMachine.onDecisionRecord(
        session,
        waiting,
        extendRecord(backend = BackendId.Accessibility),
        true,
        BackendId.Shizuku,
      ).status,
    )
    // 他应用回执拒收。
    assertEquals(
      LiveVerifyStatus.WaitingReceipt,
      LiveVerifyMachine.onDecisionRecord(
        session,
        waiting,
        extendRecord(pkg = "com.other.app"),
        true,
        BackendId.Shizuku,
      ).status,
    )
    // 非 RESUMED 拒收。
    assertEquals(
      LiveVerifyStatus.WaitingReceipt,
      LiveVerifyMachine.onDecisionRecord(session, waiting, extendRecord(), false, BackendId.Shizuku).status,
    )
  }

  @Test
  fun distinguishesExtendedReceiptFromConfirmedDelayedOff() {
    val waiting = LiveVerifyState(status = LiveVerifyStatus.WaitingReceipt, sessionBackend = BackendId.Shizuku)

    // 无障碍刚连接时 foregroundPackage 可能为 null（ADR-3 允许 null || self）。
    val receipt = LiveVerifyMachine.onDecisionRecord(
      session,
      waiting,
      extendRecord(pkg = null, deadline = 25_000L),
      isResumed = true,
      currentBackend = BackendId.Shizuku,
    )
    assertEquals(LiveVerifyStatus.ExtendedReceipt, receipt.status)
    assertTrue(receipt.hasExtendReceipt)
    assertFalse(receipt.hasConfirmedDelayedOff)

    // 尚未越过原熄屏时刻，绝不升格为 ConfirmedDelayedOff。
    val tooEarly = LiveVerifyMachine.onPostDeadlineCheck(
      receipt,
      nowUptime = 25_500L,
      isInteractive = true,
      isResumed = true,
    )
    assertEquals(LiveVerifyStatus.ExtendedReceipt, tooEarly.status)

    // 越过原熄屏时刻 + 观测余量且无触屏仍亮屏，升格为「已确认延后熄屏」。
    val confirmed = LiveVerifyMachine.onPostDeadlineCheck(
      receipt,
      nowUptime = 26_300L,
      isInteractive = true,
      isResumed = true,
    )
    assertEquals(LiveVerifyStatus.ConfirmedDelayedOff, confirmed.status)
    assertTrue(confirmed.hasConfirmedDelayedOff)

    // 缺少 deadlineScreenOffAtUptime 时只保留「本页已执行一次保亮」，绝不虚报「已确认延后熄屏」。
    val noDeadlineReceipt = LiveVerifyMachine.onDecisionRecord(
      session,
      waiting,
      extendRecord(deadline = null),
      isResumed = true,
      currentBackend = BackendId.Shizuku,
    )
    val stillReceiptOnly = LiveVerifyMachine.onPostDeadlineCheck(
      noDeadlineReceipt,
      nowUptime = 99_999L,
      isInteractive = true,
      isResumed = true,
    )
    assertEquals(LiveVerifyStatus.ExtendedReceipt, stillReceiptOnly.status)
  }

  @Test
  fun interruptionAbortsWaitingSessionAndDropsLateReceipts() {
    val waiting = LiveVerifyState(status = LiveVerifyStatus.WaitingReceipt, sessionBackend = BackendId.Lsposed)
    val interrupted = LiveVerifyMachine.interrupt(waiting, LiveVerifyInterruptReason.UserTouched)
    assertEquals(LiveVerifyStatus.Interrupted, interrupted.status)
    assertEquals(LiveVerifyInterruptReason.UserTouched, interrupted.interruptReason)

    val afterLate = LiveVerifyMachine.onDecisionRecord(
      session.copy(expectedBackend = BackendId.Lsposed),
      interrupted,
      extendRecord(backend = BackendId.Lsposed),
      isResumed = true,
      currentBackend = BackendId.Lsposed,
    )
    assertEquals(LiveVerifyStatus.Interrupted, afterLate.status)
  }

  @Test
  fun scopeAndLongTimeoutRulesAreAccurate() {
    assertTrue(LiveVerifyMachine.isSelfPackageInScope(GazeConfig(appFilterMode = AppFilterMode.All), selfPkg))
    assertFalse(
      LiveVerifyMachine.isSelfPackageInScope(
        GazeConfig(appFilterMode = AppFilterMode.Whitelist, whitelistPackages = setOf("com.reader")),
        selfPkg,
      ),
    )
    assertTrue(
      LiveVerifyMachine.isSelfPackageInScope(
        GazeConfig(appFilterMode = AppFilterMode.Whitelist, whitelistPackages = setOf(selfPkg)),
        selfPkg,
      ),
    )
    assertFalse(
      LiveVerifyMachine.isSelfPackageInScope(
        GazeConfig(appFilterMode = AppFilterMode.Blacklist, blacklistPackages = setOf(selfPkg)),
        selfPkg,
      ),
    )
    assertFalse(LiveVerifyMachine.isLongSystemTimeout(60_000L))
    assertFalse(LiveVerifyMachine.isLongSystemTimeout(90_000L))
    assertTrue(LiveVerifyMachine.isLongSystemTimeout(120_000L))
  }

  @Test
  fun interruptedExtendedReceiptCannotPromoteAndNullOrStaleReceiptsAreRejected() {
    val waiting = LiveVerifyState(status = LiveVerifyStatus.WaitingReceipt, sessionBackend = BackendId.Shizuku)

    // 后端失联（currentBackend == null）时应中断，不可接收迟到回执。
    val lostBackend = LiveVerifyMachine.onDecisionRecord(
      session,
      waiting,
      extendRecord(),
      isResumed = true,
      currentBackend = null,
    )
    assertEquals(LiveVerifyStatus.Interrupted, lostBackend.status)
    assertEquals(LiveVerifyInterruptReason.BackendChanged, lostBackend.interruptReason)

    // 启动前产生的旧 uptime 回执拒收；deadline <= startedAtUptime 不可瞬时升格为 ConfirmedDelayedOff。
    val staleUptime = LiveVerifyMachine.onDecisionRecord(
      session,
      waiting,
      extendRecord().copy(uptime = session.startedAtUptime - 1L),
      isResumed = true,
      currentBackend = BackendId.Shizuku,
    )
    assertEquals(LiveVerifyStatus.WaitingReceipt, staleUptime.status)

    val staleDeadlineReceipt = LiveVerifyMachine.onDecisionRecord(
      session,
      waiting,
      extendRecord(deadline = session.startedAtUptime),
      isResumed = true,
      currentBackend = BackendId.Shizuku,
    )
    assertEquals(LiveVerifyStatus.ExtendedReceipt, staleDeadlineReceipt.status)
    val notPromotedStale = LiveVerifyMachine.onPostDeadlineCheck(
      staleDeadlineReceipt,
      nowUptime = 99_999L,
      isInteractive = true,
      isResumed = true,
    )
    assertEquals(LiveVerifyStatus.ExtendedReceipt, notPromotedStale.status)

    // 已拿到 ExtendedReceipt 后若触屏中断，纯状态机自身也绝不能再被 onPostDeadlineCheck 升格。
    val receipt = LiveVerifyMachine.onDecisionRecord(
      session,
      waiting,
      extendRecord(deadline = 25_000L),
      isResumed = true,
      currentBackend = BackendId.Shizuku,
    )
    val touchedAfterReceipt = LiveVerifyMachine.interrupt(receipt, LiveVerifyInterruptReason.UserTouched)
    assertEquals(LiveVerifyStatus.ExtendedReceipt, touchedAfterReceipt.status)
    val afterPostCheck = LiveVerifyMachine.onPostDeadlineCheck(
      touchedAfterReceipt,
      nowUptime = 30_000L,
      isInteractive = true,
      isResumed = true,
    )
    assertEquals(LiveVerifyStatus.ExtendedReceipt, afterPostCheck.status)
  }
}
