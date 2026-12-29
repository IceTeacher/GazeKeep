package cn.rainafter.app.gazekeep.xposed.power

import java.util.concurrent.atomic.AtomicLong

/**
 * 纯调度串行化协议（无 Android Looper 依赖，便于主机多线程单测自证）：
 * - PMS 锁内仅做无锁缓存与代次推进，并返回 [ScheduleCommand] 交由单线程 Handler 替换队列；
 * - Binder register() 不直接写队列，而是携带注册代次提交 [CachedScheduleCommand]，
 *   在 Handler 线程以 CAS 确认期间未有新 PMS 周期介入后才补调度，杜绝丢唤醒与旧周期覆盖。
 */
internal class PreTimeoutScheduleCoordinator(
  private val currentSeq: AtomicLong,
  private val tickets: ExtendTicketGate,
  private val pendingCycle: PendingCycleCache,
) {
  @Volatile var lastScreenOffAt: Long = Long.MIN_VALUE
    private set

  data class ScheduledTimeout(
    val seq: Long,
    val screenOffAt: Long,
    val screenDimAt: Long,
    val lastExternalActivity: Long,
    val triggerAtUptime: Long,
  )

  data class CachedScheduleRequest(
    val expectedSeq: Long,
    val cached: PendingCycleCache.CachedCycle,
    val leadMillis: Long,
    val nowUptime: Long,
  )

  fun onDeadlineComputed(
    screenOffAt: Long,
    lastActivityTime: Long,
    screenDimAt: Long,
    nowUptime: Long,
    ourLastEventTime: Long,
    leadMillis: Long?,
  ): ScheduledTimeout? {
    pendingCycle.record(screenOffAt, lastActivityTime, screenDimAt)
    val lead = leadMillis ?: return null
    if (screenOffAt == lastScreenOffAt) return null
    tickets.invalidate()
    lastScreenOffAt = screenOffAt
    val seq = currentSeq.incrementAndGet()
    return buildTimeout(seq, screenOffAt, lastActivityTime, screenDimAt, ourLastEventTime, lead, nowUptime)
  }

  fun beginRegister(): Long {
    tickets.invalidate()
    lastScreenOffAt = Long.MIN_VALUE
    return currentSeq.incrementAndGet()
  }

  fun buildCachedScheduleRequest(expectedSeq: Long, leadMillis: Long, nowUptime: Long): CachedScheduleRequest? {
    val cached = pendingCycle.snapshotIfValid(nowUptime) ?: return null
    return CachedScheduleRequest(
      expectedSeq = expectedSeq,
      cached = cached,
      leadMillis = leadMillis,
      nowUptime = nowUptime,
    )
  }

  /** 在单线程 Handler 上执行：丢弃过时代次的 PMS 调度。 */
  fun acceptDeadlineOnHandler(timeout: ScheduledTimeout): ScheduledTimeout? =
    timeout.takeIf { it.seq == currentSeq.get() }

  /** 在单线程 Handler 上执行：仅当注册后尚未有新周期推进 currentSeq 时才补调度缓存周期。 */
  fun acceptCachedOnHandler(request: CachedScheduleRequest, ourLastEventTime: Long): ScheduledTimeout? {
    val newSeq = request.expectedSeq + 1L
    if (!currentSeq.compareAndSet(request.expectedSeq, newSeq)) return null
    lastScreenOffAt = request.cached.screenOffAt
    return buildTimeout(
      seq = newSeq,
      screenOffAt = request.cached.screenOffAt,
      lastActivityTime = request.cached.lastActivityTime,
      screenDimAt = request.cached.screenDimAt,
      ourLastEventTime = ourLastEventTime,
      leadMillis = request.leadMillis,
      nowUptime = request.nowUptime,
    )
  }

  fun resetLastDeadline() {
    lastScreenOffAt = Long.MIN_VALUE
  }

  fun clear() {
    pendingCycle.clear()
    lastScreenOffAt = Long.MIN_VALUE
  }

  private fun buildTimeout(
    seq: Long,
    screenOffAt: Long,
    lastActivityTime: Long,
    screenDimAt: Long,
    ourLastEventTime: Long,
    leadMillis: Long,
    nowUptime: Long,
  ): ScheduledTimeout {
    val external = if (lastActivityTime != ourLastEventTime) lastActivityTime else -1L
    val dimAt = screenDimAt.takeIf { it > 0L && it <= screenOffAt } ?: -1L
    val at = preTimeoutAt(screenOffAt, dimAt, leadMillis, nowUptime)
    return ScheduledTimeout(
      seq = seq,
      screenOffAt = screenOffAt,
      screenDimAt = dimAt,
      lastExternalActivity = external,
      triggerAtUptime = at,
    )
  }
}
