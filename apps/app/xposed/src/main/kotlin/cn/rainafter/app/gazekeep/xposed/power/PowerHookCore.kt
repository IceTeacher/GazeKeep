package cn.rainafter.app.gazekeep.xposed.power

import android.annotation.SuppressLint
import android.content.Context
import android.os.Binder
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Parcel
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import cn.rainafter.app.gazekeep.xposed.protocol.BridgeProtocol
import cn.rainafter.app.gazekeep.xposed.protocol.IGazeKeepClient
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** system_server 中的最小状态核心；不持久化、不启动协程，也不触碰相机。 */
class PowerHookCore(private val systemContext: Context) {
  private val thread = HandlerThread("GazeKeep").apply { start() }
  private val handler: Handler = Handler(thread.looper) { message ->
    when (message.what) {
      MSG_PRE_TIMEOUT -> {
        dispatch(message.obj as PreTimeout)
        true
      }

      MSG_SCHEDULE_DEADLINE -> {
        applyDeadlineSchedule(message.obj as PreTimeoutScheduleCoordinator.ScheduledTimeout)
        true
      }

      MSG_SCHEDULE_CACHED -> {
        applyCachedSchedule(message.obj as CachedClientSchedule)
        true
      }

      MSG_CANCEL_PRE_TIMEOUT -> {
        handler.removeMessages(MSG_PRE_TIMEOUT)
        true
      }

      else -> false
    }
  }
  private val client = AtomicReference<ClientRecord?>(null)
  private val tickets = ExtendTicketGate()
  private val currentSeq = AtomicLong(0L)
  private val pendingCycle = PendingCycleCache()
  private val scheduler = PreTimeoutScheduleCoordinator(currentSeq, tickets, pendingCycle)

  @Volatile private var ourLastEventTime = -1L

  private val uidMatcher = PackageUidMatcher {
    systemContext.packageManager.getPackageUid(PACKAGE_NAME, 0)
  }

  @Volatile private var hideCameraIndicator = false

  @Volatile private var indicatorHookInstalled = false

  @Volatile private var indicatorHookDisabled = false

  @Volatile private var closed = false

  fun markIndicatorHookInstalled() {
    indicatorHookInstalled = true
  }

  /** 隐私指示器 Hook 异常熔断仅降级绿点隐藏，不关闭电源超时主链路。 */
  fun disableIndicatorHook() {
    indicatorHookDisabled = true
    hideCameraIndicator = false
  }

  fun shouldHideCameraIndicator(): Boolean = !closed && !indicatorHookDisabled && hideCameraIndicator

  fun isOurCameraOp(uid: Int, packageName: String?): Boolean {
    if (packageName != PACKAGE_NAME) return false
    return uidMatcher.matchesCached(uid)
  }

  /** 在 PMS 锁内调用；这里只无锁缓存、推进代次并向自己的单线程 Handler 投递消息。 */
  fun onDeadlineComputed(screenOffAt: Long, lastActivityTime: Long, screenDimAt: Long = -1L) {
    if (closed) return
    val current = client.get()
    val scheduled = scheduler.onDeadlineComputed(
      screenOffAt = screenOffAt,
      lastActivityTime = lastActivityTime,
      screenDimAt = screenDimAt,
      nowUptime = SystemClock.uptimeMillis(),
      ourLastEventTime = ourLastEventTime,
      leadMillis = current?.leadMillis,
    ) ?: return
    handler.sendMessage(handler.obtainMessage(MSG_SCHEDULE_DEADLINE, scheduled))
  }

  private fun applyDeadlineSchedule(scheduled: PreTimeoutScheduleCoordinator.ScheduledTimeout) {
    if (closed || client.get() == null) return
    val accepted = scheduler.acceptDeadlineOnHandler(scheduled) ?: return
    replacePreTimeout(accepted)
  }

  private fun applyCachedSchedule(request: CachedClientSchedule) {
    if (closed || client.get() !== request.record) return
    val accepted = scheduler.acceptCachedOnHandler(request.schedule, ourLastEventTime) ?: return
    replacePreTimeout(accepted)
  }

  private fun replacePreTimeout(scheduled: PreTimeoutScheduleCoordinator.ScheduledTimeout) {
    handler.removeMessages(MSG_PRE_TIMEOUT)
    handler.sendMessageAtTime(
      handler.obtainMessage(
        MSG_PRE_TIMEOUT,
        PreTimeout(
          seq = scheduled.seq,
          screenOffAt = scheduled.screenOffAt,
          screenDimAt = scheduled.screenDimAt,
          lastExternalActivity = scheduled.lastExternalActivity,
        ),
      ),
      scheduled.triggerAtUptime,
    )
  }

  /** 由 IPowerManager.Stub#onTransact 的适配器调用。 */
  fun handleTransaction(code: Int, data: Parcel, reply: Parcel, callingUid: Int): Boolean {
    if (closed) return false
    if (code !in BridgeProtocol.TX_PING..BridgeProtocol.TX_BASE + 0xFF) return false
    return try {
      data.enforceInterface(BridgeProtocol.DESCRIPTOR)
      when (code) {
        BridgeProtocol.TX_PING -> {
          reply.writeNoException()
          reply.writeInt(BridgeProtocol.PROTOCOL_VERSION)
          reply.writeInt(BridgeProtocol.HOOK_READY)
          reply.writeString("runtime")
          reply.writeInt(
            if (indicatorHookInstalled && !indicatorHookDisabled) {
              BridgeProtocol.HOOK_READY
            } else {
              BridgeProtocol.HOOK_UNSUPPORTED
            },
          )
        }

        BridgeProtocol.TX_REGISTER -> register(data, reply, callingUid)

        BridgeProtocol.TX_EXTEND -> extend(data, reply, callingUid)

        BridgeProtocol.TX_UNREGISTER -> unregister(reply, callingUid)

        BridgeProtocol.TX_SET_HIDE_INDICATOR -> setHideIndicator(data, reply, callingUid)

        else -> {
          reply.writeNoException()
          reply.writeInt(BridgeProtocol.RESULT_UNAVAILABLE)
        }
      }
      true
    } catch (throwable: Throwable) {
      Log.w(TAG, "bridge transaction failed", throwable)
      runCatching { reply.writeException(throwable as? Exception ?: RuntimeException(throwable)) }
      true
    }
  }

  fun disable() {
    closed = true
    hideCameraIndicator = false
    tickets.invalidate()
    currentSeq.incrementAndGet()
    handler.post { close() }
  }

  fun close() {
    closed = true
    hideCameraIndicator = false
    tickets.invalidate()
    currentSeq.incrementAndGet()
    client.getAndSet(null)?.let { runCatching { it.binder.unlinkToDeath(it.deathRecipient, 0) } }
    scheduler.clear()
    handler.removeCallbacksAndMessages(null)
    thread.quitSafely()
  }

  private fun register(data: Parcel, reply: Parcel, callingUid: Int) {
    if (!isOurUid(callingUid)) {
      reply.writeNoException()
      reply.writeInt(BridgeProtocol.RESULT_DENIED)
      return
    }
    val binder = data.readStrongBinder()
    val callback = IGazeKeepClient.Stub.asInterface(binder)
    val leadMillis = data.readLong().coerceAtLeast(0L)
    val hideIndicator = if (data.dataAvail() >= Int.SIZE_BYTES) data.readInt() != 0 else hideCameraIndicator
    if (callback == null) {
      reply.writeNoException()
      reply.writeInt(BridgeProtocol.RESULT_UNAVAILABLE)
      return
    }
    hideCameraIndicator = hideIndicator
    val regSeq = scheduler.beginRegister()
    client.getAndSet(null)?.let { runCatching { it.binder.unlinkToDeath(it.deathRecipient, 0) } }
    lateinit var record: ClientRecord
    val deathRecipient = IBinder.DeathRecipient {
      if (client.compareAndSet(record, null)) {
        tickets.invalidate()
        currentSeq.incrementAndGet()
        scheduler.resetLastDeadline()
        handler.sendEmptyMessage(MSG_CANCEL_PRE_TIMEOUT)
      }
    }
    record = ClientRecord(binder, callback, leadMillis, deathRecipient)
    client.set(record)
    try {
      binder.linkToDeath(deathRecipient, 0)
    } catch (error: Throwable) {
      client.compareAndSet(record, null)
      throw error
    }
    scheduler.buildCachedScheduleRequest(
      expectedSeq = regSeq,
      leadMillis = leadMillis,
      nowUptime = SystemClock.uptimeMillis(),
    )?.let { cachedRequest ->
      handler.sendMessage(handler.obtainMessage(MSG_SCHEDULE_CACHED, CachedClientSchedule(record, cachedRequest)))
    }
    reply.writeNoException()
    reply.writeInt(BridgeProtocol.RESULT_OK)
  }

  private fun setHideIndicator(data: Parcel, reply: Parcel, callingUid: Int) {
    if (!isOurUid(callingUid)) {
      reply.writeNoException()
      reply.writeInt(BridgeProtocol.RESULT_DENIED)
      return
    }
    hideCameraIndicator = data.readInt() != 0
    reply.writeNoException()
    reply.writeInt(BridgeProtocol.RESULT_OK)
  }

  private fun extend(data: Parcel, reply: Parcel, callingUid: Int) {
    val seq = data.readLong()
    val result = when {
      !isOurUid(callingUid) -> BridgeProtocol.RESULT_DENIED
      closed || client.get() == null || seq != currentSeq.get() -> BridgeProtocol.RESULT_STALE
      !tickets.consume(seq, SystemClock.uptimeMillis()) -> BridgeProtocol.RESULT_STALE
      invokeUserActivity() -> BridgeProtocol.RESULT_OK
      else -> BridgeProtocol.RESULT_UNAVAILABLE
    }
    reply.writeNoException()
    reply.writeInt(result)
  }

  private fun unregister(reply: Parcel, callingUid: Int) {
    if (isOurUid(callingUid)) {
      tickets.invalidate()
      currentSeq.incrementAndGet()
      client.getAndSet(null)?.let { runCatching { it.binder.unlinkToDeath(it.deathRecipient, 0) } }
      scheduler.resetLastDeadline()
      handler.sendEmptyMessage(MSG_CANCEL_PRE_TIMEOUT)
    }
    reply.writeNoException()
    reply.writeInt(if (isOurUid(callingUid)) BridgeProtocol.RESULT_OK else BridgeProtocol.RESULT_DENIED)
  }

  private fun dispatch(timeout: PreTimeout) {
    if (closed) return
    val current = client.get() ?: return
    if (timeout.seq != currentSeq.get() || SystemClock.uptimeMillis() >= timeout.screenOffAt) return
    tickets.offer(timeout.seq, timeout.screenOffAt)
    runCatching {
      current.callback.onPreTimeout(
        timeout.seq,
        timeout.screenOffAt,
        timeout.screenDimAt,
        foregroundPackage(),
        timeout.lastExternalActivity,
      )
    }.onFailure { error ->
      tickets.invalidate()
      currentSeq.incrementAndGet()
      if (client.compareAndSet(current, null)) {
        runCatching { current.binder.unlinkToDeath(current.deathRecipient, 0) }
        handler.removeMessages(MSG_PRE_TIMEOUT)
      }
      Log.w(TAG, "pre-timeout callback failed", error)
    }
  }

  // 仅在 system_server 的 Handler 中执行；普通应用不调用，ROM 签名差异返回未知。
  @SuppressLint("BlockedPrivateApi")
  private fun foregroundPackage(): String? = runCatching {
    val manager = Class.forName("android.app.ActivityTaskManager")
    val instance = manager.getDeclaredMethod("getInstance").invoke(null) ?: return null
    val method = manager.getDeclaredMethod("getTasks", Int::class.javaPrimitiveType)
    val task = (method.invoke(instance, 1) as? List<*>)?.singleOrNull() ?: return null
    val top = task.javaClass.getField("topActivity").get(task) as? android.content.ComponentName
    top?.packageName
  }.getOrNull()

  private fun invokeUserActivity(): Boolean {
    val now = SystemClock.uptimeMillis()
    // system_server 加载 Xposed 入口时，power 服务可能尚未注册；每次执行时再取，避免永久缓存 null。
    val power = runCatching {
      systemContext.getSystemService(PowerManager::class.java)
    }.getOrNull() ?: return false
    val token = Binder.clearCallingIdentity()
    return try {
      val method = power.javaClass.methods.firstOrNull { candidate ->
        candidate.name == "userActivity" && candidate.parameterTypes.contentEquals(
          arrayOf(Long::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType),
        )
      } ?: return false
      method.invoke(power, now, USER_ACTIVITY_EVENT_OTHER, 0)
      ourLastEventTime = now
      true
    } catch (throwable: Throwable) {
      Log.w(TAG, "userActivity unavailable", throwable)
      false
    } finally {
      Binder.restoreCallingIdentity(token)
    }
  }

  private fun isOurUid(uid: Int): Boolean = uidMatcher.matchesOrRefresh(uid)

  private data class ClientRecord(
    val binder: IBinder,
    val callback: IGazeKeepClient,
    val leadMillis: Long,
    val deathRecipient: IBinder.DeathRecipient,
  )

  private data class CachedClientSchedule(
    val record: ClientRecord,
    val schedule: PreTimeoutScheduleCoordinator.CachedScheduleRequest,
  )

  private data class PreTimeout(
    val seq: Long,
    val screenOffAt: Long,
    val screenDimAt: Long,
    val lastExternalActivity: Long,
  )

  private companion object {
    const val TAG = "GazeKeepXposed"
    const val PACKAGE_NAME = "cn.rainafter.app.gazekeep"
    const val MSG_PRE_TIMEOUT = 1
    const val MSG_SCHEDULE_DEADLINE = 2
    const val MSG_SCHEDULE_CACHED = 3
    const val MSG_CANCEL_PRE_TIMEOUT = 4
    const val USER_ACTIVITY_EVENT_OTHER = 1
  }
}
