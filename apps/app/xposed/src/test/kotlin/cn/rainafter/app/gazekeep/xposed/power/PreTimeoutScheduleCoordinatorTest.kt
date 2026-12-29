package cn.rainafter.app.gazekeep.xposed.power

import java.util.concurrent.atomic.AtomicLong
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PreTimeoutScheduleCoordinatorTest {
  @Test
  fun cachedRegisterScheduleIsDroppedWhenNewerPmsDeadlineAdvancesSeq() {
    val currentSeq = AtomicLong(0L)
    val tickets = ExtendTicketGate()
    val cache = PendingCycleCache()
    val coordinator = PreTimeoutScheduleCoordinator(currentSeq, tickets, cache)

    // 客户端注册前 PMS 记录了旧周期 1。
    assertNull(
      coordinator.onDeadlineComputed(
        screenOffAt = 30_000L,
        lastActivityTime = 15_000L,
        screenDimAt = 24_000L,
        nowUptime = 16_000L,
        ourLastEventTime = -1L,
        leadMillis = null,
      ),
    )

    // Binder 线程开始注册并提取旧周期 1 的补调度请求。
    val regSeq = coordinator.beginRegister()
    val cachedReq = assertNotNull(
      coordinator.buildCachedScheduleRequest(
        expectedSeq = regSeq,
        leadMillis = 8_000L,
        nowUptime = 17_000L,
      ),
    )

    // 在 Handler 尚未处理补调度前，PMS 线程并发计算出了新周期 2。
    val freshDeadline = assertNotNull(
      coordinator.onDeadlineComputed(
        screenOffAt = 60_000L,
        lastActivityTime = 45_000L,
        screenDimAt = 54_000L,
        nowUptime = 46_000L,
        ourLastEventTime = -1L,
        leadMillis = 8_000L,
      ),
    )

    // Handler 先后处理旧补调度与新周期：旧补调度必须因 CAS 失配被丢弃，不能覆盖 lastScreenOffAt 或删掉新周期。
    assertNull(coordinator.acceptCachedOnHandler(cachedReq, ourLastEventTime = -1L))
    val acceptedFresh = assertNotNull(coordinator.acceptDeadlineOnHandler(freshDeadline))
    assertEquals(currentSeq.get(), acceptedFresh.seq)
    assertEquals(60_000L, acceptedFresh.screenOffAt)
    assertEquals(60_000L, coordinator.lastScreenOffAt)
  }

  @Test
  fun cachedRegisterScheduleSucceedsWhenNoNewerDeadlineArrivesAndStalePmsScheduleIsDropped() {
    val currentSeq = AtomicLong(0L)
    val tickets = ExtendTicketGate()
    val cache = PendingCycleCache()
    val coordinator = PreTimeoutScheduleCoordinator(currentSeq, tickets, cache)

    coordinator.onDeadlineComputed(
      screenOffAt = 30_000L,
      lastActivityTime = 15_000L,
      screenDimAt = 24_000L,
      nowUptime = 16_000L,
      ourLastEventTime = -1L,
      leadMillis = null,
    )

    val regSeq = coordinator.beginRegister()
    val cachedReq = assertNotNull(
      coordinator.buildCachedScheduleRequest(
        expectedSeq = regSeq,
        leadMillis = 8_000L,
        nowUptime = 17_000L,
      ),
    )

    val acceptedCached = assertNotNull(coordinator.acceptCachedOnHandler(cachedReq, ourLastEventTime = -1L))
    assertEquals(regSeq + 1L, acceptedCached.seq)
    assertEquals(30_000L, acceptedCached.screenOffAt)
    assertEquals(30_000L, coordinator.lastScreenOffAt)

    // 紧接着两个背靠背 PMS 周期入队时，旧周期在 Handler 上必须被丢弃，最终仅保留最新周期。
    val staleDeadline = assertNotNull(
      coordinator.onDeadlineComputed(
        screenOffAt = 45_000L,
        lastActivityTime = 30_000L,
        screenDimAt = 39_000L,
        nowUptime = 31_000L,
        ourLastEventTime = -1L,
        leadMillis = 8_000L,
      ),
    )
    val latestDeadline = assertNotNull(
      coordinator.onDeadlineComputed(
        screenOffAt = 70_000L,
        lastActivityTime = 55_000L,
        screenDimAt = 64_000L,
        nowUptime = 56_000L,
        ourLastEventTime = -1L,
        leadMillis = 8_000L,
      ),
    )
    assertNull(coordinator.acceptDeadlineOnHandler(staleDeadline))
    val acceptedLatest = assertNotNull(coordinator.acceptDeadlineOnHandler(latestDeadline))
    assertEquals(currentSeq.get(), acceptedLatest.seq)
    assertEquals(70_000L, acceptedLatest.screenOffAt)
  }
}
