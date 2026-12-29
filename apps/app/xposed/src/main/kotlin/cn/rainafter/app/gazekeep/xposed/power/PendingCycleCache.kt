package cn.rainafter.app.gazekeep.xposed.power

/**
 * PMS 锁内无锁缓存最近一次有效熄屏周期（单写者 seqlock：不加锁、不分配对象、消除跨周期撕裂读），
 * 供客户端冷启动 register() 时若周期尚未过期立即补发一次 MSG_PRE_TIMEOUT。
 */
internal class PendingCycleCache {
  @Volatile private var version = 0L

  @Volatile private var pendingScreenOffAt = Long.MIN_VALUE

  @Volatile private var pendingLastActivityTime = -1L

  @Volatile private var pendingScreenDimAt = -1L

  data class CachedCycle(val screenOffAt: Long, val lastActivityTime: Long, val screenDimAt: Long)

  fun record(screenOffAt: Long, lastActivityTime: Long, screenDimAt: Long) {
    val next = version + 1L
    version = next
    pendingLastActivityTime = lastActivityTime
    pendingScreenDimAt = screenDimAt
    pendingScreenOffAt = screenOffAt
    version = next + 1L
  }

  fun snapshotIfValid(nowUptime: Long): CachedCycle? {
    repeat(MAX_READ_ATTEMPTS) {
      val v1 = version
      if ((v1 and 1L) != 0L) return@repeat
      val screenOffAt = pendingScreenOffAt
      val lastActivityTime = pendingLastActivityTime
      val screenDimAt = pendingScreenDimAt
      val v2 = version
      if (v1 == v2) {
        if (screenOffAt == Long.MIN_VALUE || screenOffAt <= nowUptime) return null
        return CachedCycle(
          screenOffAt = screenOffAt,
          lastActivityTime = lastActivityTime,
          screenDimAt = screenDimAt,
        )
      }
    }
    return null
  }

  fun clear() {
    val next = version + 1L
    version = next
    pendingScreenOffAt = Long.MIN_VALUE
    pendingLastActivityTime = -1L
    pendingScreenDimAt = -1L
    version = next + 1L
  }

  private companion object {
    const val MAX_READ_ATTEMPTS = 16
  }
}
