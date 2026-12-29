package cn.rainafter.app.gazekeep.engine.camera

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex

/** 进程内相机交接；自检优先，服务只尝试一次且不排队，并共享本进程最近释放时间戳防自我误判占用。 */
class CaptureOwnershipCoordinator(private val clock: () -> Long = { System.nanoTime() / 1_000_000L }) {
  private val mutex = Mutex()
  private val guard = Any()
  private var selfTest: Lease? = null
  private var active: Job? = null
  private var lastReleaseAtMs = Long.MIN_VALUE

  inner class Lease internal constructor() : AutoCloseable {
    override fun close() {
      synchronized(guard) { if (selfTest === this) selfTest = null }
    }
  }

  fun claimSelfTest(): Lease {
    val lease = Lease()
    val previous = synchronized(guard) {
      selfTest = lease
      active
    }
    previous?.cancel()
    return lease
  }

  fun isSelfTestActive(): Boolean = synchronized(guard) { selfTest != null }

  /** 等待既有后台采集完成解绑与排空并确认租约仍有效；不更新释放时间戳。 */
  suspend fun awaitHandoff(lease: Lease): Boolean {
    mutex.lock()
    return try {
      synchronized(guard) { selfTest === lease }
    } finally {
      mutex.unlock()
    }
  }

  /** 判断本进程（后台服务或自检）是否在最近 [graceMs] 内释放过相机。 */
  fun wasReleasedWithin(graceMs: Long): Boolean {
    if (graceMs <= 0L) return false
    val releasedAt = synchronized(guard) { lastReleaseAtMs }
    if (releasedAt == Long.MIN_VALUE) return false
    val elapsed = clock() - releasedAt
    return elapsed in 0L until graceMs
  }

  suspend fun <T> capture(lease: Lease? = null, block: suspend () -> T): T? {
    if (lease == null) {
      if (!mutex.tryLock()) return null
    } else {
      mutex.lock()
    }
    val caller = currentCoroutineContext()
    try {
      return coroutineScope {
        val job = currentCoroutineContext()[Job]!!
        val allowed = synchronized(guard) {
          if (selfTest !== lease) {
            false
          } else {
            active = job
            true
          }
        }
        if (!allowed) return@coroutineScope null
        try {
          currentCoroutineContext().ensureActive()
          block()
        } finally {
          synchronized(guard) {
            if (active === job) active = null
            lastReleaseAtMs = clock()
          }
        }
      }
    } catch (error: CancellationException) {
      // 自检抢占只中止采集，调用方仍需向 reducer 回灌取消结果并释放 Hold。
      caller.ensureActive()
      return null
    } finally {
      mutex.unlock()
    }
  }
}
