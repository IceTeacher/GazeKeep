package cn.rainafter.app.gazekeep.xposed.power

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PendingCycleCacheTest {
  @Test
  fun cachesLatestCycleAndReturnsOnlyWhenNotExpired() {
    val cache = PendingCycleCache()
    assertNull(cache.snapshotIfValid(nowUptime = 10_000L))

    cache.record(screenOffAt = 30_000L, lastActivityTime = 15_000L, screenDimAt = 24_000L)
    val valid = cache.snapshotIfValid(nowUptime = 20_000L)
    assertEquals(PendingCycleCache.CachedCycle(30_000L, 15_000L, 24_000L), valid)

    // 较新周期覆盖较旧周期。
    cache.record(screenOffAt = 45_000L, lastActivityTime = 30_000L, screenDimAt = 39_000L)
    assertEquals(
      PendingCycleCache.CachedCycle(45_000L, 30_000L, 39_000L),
      cache.snapshotIfValid(nowUptime = 44_999L),
    )

    // 周期已过期时绝不补发。
    assertNull(cache.snapshotIfValid(nowUptime = 45_000L))
    assertNull(cache.snapshotIfValid(nowUptime = 50_000L))

    cache.clear()
    assertNull(cache.snapshotIfValid(nowUptime = 1_000L))
  }

  @Test
  fun concurrentRecordAndSnapshotNeverProducesTornTriplet() {
    val cache = PendingCycleCache()
    val running = AtomicBoolean(true)
    val tornFailure = AtomicReference<String?>(null)

    val writer = Thread {
      var cycle = 1L
      while (running.get() && tornFailure.get() == null) {
        val base = cycle * 10_000L
        cache.record(
          screenOffAt = base + 3_000L,
          lastActivityTime = base + 1_000L,
          screenDimAt = base + 2_000L,
        )
        cycle++
      }
    }
    writer.start()

    try {
      repeat(200_000) {
        val snapshot = cache.snapshotIfValid(nowUptime = 0L) ?: return@repeat
        val expectedLastActivity = snapshot.screenOffAt - 2_000L
        val expectedDim = snapshot.screenOffAt - 1_000L
        if (snapshot.lastActivityTime != expectedLastActivity || snapshot.screenDimAt != expectedDim) {
          tornFailure.compareAndSet(
            null,
            "检测到跨周期撕裂读：$snapshot",
          )
          return@repeat
        }
      }
    } finally {
      running.set(false)
      writer.join(2_000L)
    }
    assertNull(tornFailure.get(), tornFailure.get() ?: "")
  }
}
