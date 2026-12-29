package cn.rainafter.app.gazekeep.backend.lsposed

import android.os.IBinder
import android.os.Parcel
import android.os.SystemClock
import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryPolicy
import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryState
import cn.rainafter.app.gazekeep.core.backend.ExtendResult
import cn.rainafter.app.gazekeep.core.backend.ExtendToken
import cn.rainafter.app.gazekeep.core.backend.KeepAwakeBackend
import cn.rainafter.app.gazekeep.core.backend.TimeoutDeadline
import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.core.model.Readiness
import cn.rainafter.app.gazekeep.core.model.SetupStep
import cn.rainafter.app.gazekeep.xposed.protocol.BridgeProtocol
import cn.rainafter.app.gazekeep.xposed.protocol.IGazeKeepClient
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.launch

class LsposedKeepAwakeBackend internal constructor(
  private val leadMillis: Long,
  private val hideCameraIndicator: Boolean,
  // 主机测试注入本地 Binder，生产路径始终经 ServiceManager 解析 power 服务。
  private val resolvePower: () -> IBinder?,
  private val recoveryDispatcher: CoroutineDispatcher = Dispatchers.IO,
  private val delaysMs: List<Long> = BackendRecoveryPolicy.DEFAULT_DELAYS_MS,
  private val maxRecoveryAttempts: Int = BackendRecoveryPolicy.MAX_CONSECUTIVE_ATTEMPTS,
  private val uptimeClock: () -> Long = { SystemClock.uptimeMillis() },
) : KeepAwakeBackend {
  constructor(leadMillis: Long = 8_000L, hideCameraIndicator: Boolean = false) :
    this(leadMillis, hideCameraIndicator, SystemPowerBinderResolver()::resolve)

  private val _readiness = MutableStateFlow<Readiness>(Readiness.NeedsSetup(SetupStep.InstallFramework))
  private val _recoveryState = MutableStateFlow<BackendRecoveryState>(BackendRecoveryState.Idle)
  private val _deadlines = MutableSharedFlow<TimeoutDeadline>(
    extraBufferCapacity = 8,
    onBufferOverflow = BufferOverflow.DROP_OLDEST,
  )
  private val stateLock = Any()
  private val recoveryScope = CoroutineScope(SupervisorJob() + recoveryDispatcher)

  private var binder: IBinder? = null
  private var callback: Callback? = null
  private var registeringCallback: Callback? = null
  private var deathRecipient: IBinder.DeathRecipient? = null
  private var attached = false
  private var detaching = false
  private var recoveryJob: Job? = null
  private var recoveryAttempts = 0
  private var recovering = false
  private var rateLimited = false
  private var activeSubscribers = 0
  private var pendingDeadline: TimeoutDeadline? = null

  override val id: BackendId = BackendId.Lsposed
  override val readiness: StateFlow<Readiness> = _readiness.asStateFlow()
  override val recoveryState: StateFlow<BackendRecoveryState> = _recoveryState.asStateFlow()

  // 注册与后端切换之间提前到达的未消费有效周期暂存单槽，在应用侧订阅建立后立即交付一次，避免漏检。
  val deadlines: Flow<TimeoutDeadline> = flow {
    var registered = false
    try {
      _deadlines
        .onSubscription {
          val pending = synchronized(stateLock) {
            registered = true
            activeSubscribers++
            val candidate = pendingDeadline
            pendingDeadline = null
            candidate?.takeIf { !detaching && attached && it.screenOffAtUptime > uptimeClock() }
          }
          if (pending != null) {
            emit(pending)
          }
        }
        .collect { emit(it) }
    } finally {
      if (registered) {
        synchronized(stateLock) {
          activeSubscribers = (activeSubscribers - 1).coerceAtLeast(0)
        }
      }
    }
  }

  /** 设置页只探测桥接状态，不能抢占运行服务的单客户端回调。 */
  fun checkReadiness(): Readiness {
    val power = resolvePower()
    val readiness = when {
      power == null -> Readiness.NeedsSetup(SetupStep.InstallFramework)
      ping(power)?.mainReady != true -> Readiness.NeedsSetup(SetupStep.Reboot)
      else -> Readiness.Ready
    }
    _readiness.value = readiness
    return readiness
  }

  fun checkIndicatorHookReadiness(): Boolean {
    val power = resolvePower() ?: return false
    return ping(power)?.indicatorReady == true
  }

  /** 将实验性隐藏相机隐私指示器开关状态实时同步至 system_server。 */
  fun syncHideCameraIndicator(enabled: Boolean): Boolean {
    val power = synchronized(stateLock) { binder } ?: resolvePower() ?: return false
    val status = ping(power) ?: return false
    if (!status.mainReady || (enabled && !status.indicatorReady)) return false
    return transact(power, BridgeProtocol.TX_SET_HIDE_INDICATOR) { data ->
      data.writeInt(if (enabled) 1 else 0)
    } == BridgeProtocol.RESULT_OK
  }

  override suspend fun attach() {
    synchronized(stateLock) {
      detaching = false
      attached = true
      recoveryJob?.cancel()
      recoveryJob = null
      recoveryAttempts = 0
      recovering = false
      rateLimited = false
    }
    tryConnect()
  }

  override fun retryRecovery(): Boolean {
    val canRetry = synchronized(stateLock) {
      if (detaching || !attached) return false
      if (_recoveryState.value is BackendRecoveryState.Unrecoverable) return false
      val needsRetry = _readiness.value != Readiness.Ready ||
        _recoveryState.value is BackendRecoveryState.RateLimited
      if (!needsRetry) return false
      recoveryJob?.cancel()
      recoveryJob = null
      recoveryAttempts = 0
      recovering = true
      rateLimited = false
      true
    }
    if (!canRetry) return false
    _recoveryState.value = BackendRecoveryState.Idle
    recoveryScope.launch { tryConnect() }
    return true
  }

  private fun tryConnect(): Boolean {
    if (synchronized(stateLock) { detaching || !attached }) return false
    val power = resolvePower()
    if (power == null) {
      synchronized(stateLock) {
        unlinkDeathRecipientLocked()
        binder = null
        callback = null
        registeringCallback = null
        pendingDeadline = null
      }
      _readiness.value = Readiness.NeedsSetup(SetupStep.InstallFramework)
      scheduleReconnect("power_unavailable")
      return false
    }
    if (ping(power)?.mainReady != true) {
      synchronized(stateLock) {
        unlinkDeathRecipientLocked()
        binder = null
        callback = null
        registeringCallback = null
        pendingDeadline = null
      }
      markUnrecoverable(SetupStep.Reboot, "main_hook_unready")
      return false
    }
    val client = Callback(::handlePreTimeout)
    val canRegister = synchronized(stateLock) {
      if (detaching || !attached) {
        false
      } else {
        pendingDeadline = null
        registeringCallback = client
        true
      }
    }
    if (!canRegister) return false
    val result = transact(power, BridgeProtocol.TX_REGISTER) { data ->
      data.writeStrongBinder(client.asBinder())
      data.writeLong(leadMillis)
      data.writeInt(if (hideCameraIndicator) 1 else 0)
    }
    return when (result) {
      BridgeProtocol.RESULT_OK -> {
        val committed = synchronized(stateLock) {
          if (detaching || !attached) {
            if (registeringCallback === client) registeringCallback = null
            pendingDeadline = null
            false
          } else {
            unlinkDeathRecipientLocked()
            if (!attachDeathRecipientLocked(power)) {
              if (registeringCallback === client) registeringCallback = null
              pendingDeadline = null
              false
            } else {
              binder = power
              callback = client
              registeringCallback = null
              true
            }
          }
        }
        if (!committed) {
          transact(power, BridgeProtocol.TX_UNREGISTER)
          if (synchronized(stateLock) { attached && !detaching }) {
            _readiness.value = Readiness.Unavailable("lsposed death recipient unavailable")
            scheduleReconnect("death_recipient_unavailable")
          }
          return false
        }
        _readiness.value = Readiness.Ready
        val (wasRecovering, prevAttempts) = synchronized(stateLock) {
          val count = recoveryAttempts
          val flag = recovering || count > 0
          recoveryAttempts = 0
          recovering = false
          rateLimited = false
          flag to count
        }
        _recoveryState.value = if (wasRecovering) {
          BackendRecoveryState.Recovered(uptimeClock(), prevAttempts.coerceAtLeast(1))
        } else {
          BackendRecoveryState.Idle
        }
        true
      }

      BridgeProtocol.RESULT_UNAVAILABLE -> {
        synchronized(stateLock) {
          unlinkDeathRecipientLocked()
          binder = null
          callback = null
          if (registeringCallback === client) registeringCallback = null
          pendingDeadline = null
        }
        _readiness.value = Readiness.Unavailable("lsposed register unavailable")
        scheduleReconnect("register_unavailable")
        false
      }

      else -> {
        synchronized(stateLock) {
          unlinkDeathRecipientLocked()
          binder = null
          callback = null
          if (registeringCallback === client) registeringCallback = null
          pendingDeadline = null
        }
        markUnrecoverable(SetupStep.Reboot, "register_denied")
        false
      }
    }
  }

  private fun markUnrecoverable(step: SetupStep, cause: String) {
    synchronized(stateLock) {
      recoveryJob?.cancel()
      recoveryJob = null
      recoveryAttempts = 0
      recovering = false
      rateLimited = false
    }
    _readiness.value = Readiness.NeedsSetup(step)
    _recoveryState.value = BackendRecoveryState.Unrecoverable(step, cause)
  }

  private fun scheduleReconnect(reason: String) {
    val nextState = synchronized(stateLock) {
      if (detaching || !attached || rateLimited || recoveryJob?.isActive == true) return
      recovering = true
      val step = BackendRecoveryPolicy.nextStep(recoveryAttempts, reason, delaysMs, maxRecoveryAttempts)
      if (step is BackendRecoveryState.RateLimited) {
        rateLimited = true
        step
      } else {
        val reconnecting = step as BackendRecoveryState.Reconnecting
        recoveryAttempts++
        recoveryJob = recoveryScope.launch {
          delay(reconnecting.nextDelayMs)
          synchronized(stateLock) { recoveryJob = null }
          tryConnect()
        }
        reconnecting
      }
    }
    _recoveryState.value = nextState
  }

  private fun attachDeathRecipientLocked(power: IBinder): Boolean {
    val recipient = IBinder.DeathRecipient { handleBinderDied(power) }
    return try {
      power.linkToDeath(recipient, 0)
      deathRecipient = recipient
      true
    } catch (_: Throwable) {
      false
    }
  }

  private fun unlinkDeathRecipientLocked() {
    val power = binder
    val recipient = deathRecipient
    deathRecipient = null
    if (power != null && recipient != null) {
      runCatching { power.unlinkToDeath(recipient, 0) }
    }
  }

  private fun handlePreTimeout(source: Callback, deadline: TimeoutDeadline) {
    synchronized(stateLock) {
      if (detaching || !attached) return
      if (callback !== source && registeringCallback !== source) return
      if (activeSubscribers > 0) {
        pendingDeadline = null
        _deadlines.tryEmit(deadline)
      } else {
        pendingDeadline = deadline
      }
    }
  }

  private fun handleBinderDied(deadPower: IBinder) {
    val shouldRecover = synchronized(stateLock) {
      if (detaching || !attached || binder !== deadPower) {
        false
      } else {
        unlinkDeathRecipientLocked()
        binder = null
        callback = null
        pendingDeadline = null
        true
      }
    }
    if (!shouldRecover) return
    _readiness.value = Readiness.Unavailable("lsposed binder died")
    scheduleReconnect("binder_died")
  }

  internal fun simulateBinderDiedForTest() {
    synchronized(stateLock) { binder }?.let(::handleBinderDied)
  }

  override suspend fun detach() = detachImmediately()

  /** Service 生命周期结束时不再启动会被立即取消的协程。 */
  fun detachImmediately() {
    val power = synchronized(stateLock) {
      detaching = true
      attached = false
      recoveryJob?.cancel()
      recoveryJob = null
      recoveryAttempts = 0
      recovering = false
      rateLimited = false
      unlinkDeathRecipientLocked()
      val previous = binder
      binder = null
      callback = null
      registeringCallback = null
      pendingDeadline = null
      previous
    }
    recoveryScope.cancel()
    if (power != null) {
      transact(power, BridgeProtocol.TX_UNREGISTER)
    }
    _readiness.value = Readiness.NeedsSetup(SetupStep.InstallFramework)
    _recoveryState.value = BackendRecoveryState.Idle
  }

  override suspend fun extend(token: ExtendToken): ExtendResult {
    val seq =
      token as? ExtendToken.Seq ?: return ExtendResult.Failed(IllegalArgumentException("LSPosed requires seq"))
    val power = synchronized(stateLock) { binder }
      ?: return ExtendResult.Failed(IllegalStateException("bridge is not attached"))
    val result = transact(power, BridgeProtocol.TX_EXTEND) { it.writeLong(seq.value) }
    return when (result) {
      BridgeProtocol.RESULT_OK -> ExtendResult.Done

      BridgeProtocol.RESULT_STALE -> ExtendResult.Stale

      BridgeProtocol.RESULT_DENIED -> {
        markUnrecoverable(SetupStep.Reboot, "extend_denied")
        ExtendResult.Failed(IllegalStateException("LSPosed bridge denied extend"))
      }

      else -> {
        synchronized(stateLock) {
          unlinkDeathRecipientLocked()
          binder = null
          callback = null
        }
        _readiness.value = Readiness.Unavailable("lsposed extend unavailable")
        scheduleReconnect("extend_unavailable")
        ExtendResult.Failed(IllegalStateException("LSPosed bridge rejected extend"))
      }
    }
  }

  override suspend fun release() = Unit

  private fun transact(binder: IBinder, code: Int, write: ((Parcel) -> Unit)? = null): Int {
    val data = Parcel.obtain()
    val reply = Parcel.obtain()
    return try {
      data.writeInterfaceToken(BridgeProtocol.DESCRIPTOR)
      write?.invoke(data)
      if (!binder.transact(code, data, reply, 0)) return BridgeProtocol.RESULT_UNAVAILABLE
      reply.readException()
      reply.readInt()
    } catch (_: Throwable) {
      BridgeProtocol.RESULT_UNAVAILABLE
    } finally {
      data.recycle()
      reply.recycle()
    }
  }

  private data class PingStatus(val mainReady: Boolean, val indicatorReady: Boolean)

  private fun ping(power: IBinder): PingStatus? {
    val data = Parcel.obtain()
    val reply = Parcel.obtain()
    return try {
      data.writeInterfaceToken(BridgeProtocol.DESCRIPTOR)
      if (!power.transact(BridgeProtocol.TX_PING, data, reply, 0)) return null
      reply.readException()
      val protocol = reply.readInt()
      val mainReady = reply.readInt() == BridgeProtocol.HOOK_READY
      reply.readString()
      val indicatorReady = reply.dataAvail() >= Int.SIZE_BYTES &&
        reply.readInt() == BridgeProtocol.HOOK_READY
      if (protocol != BridgeProtocol.PROTOCOL_VERSION) null else PingStatus(mainReady, indicatorReady)
    } catch (_: Throwable) {
      null
    } finally {
      data.recycle()
      reply.recycle()
    }
  }

  private class Callback(private val onDeadline: (Callback, TimeoutDeadline) -> Unit) : IGazeKeepClient.Stub() {
    override fun onPreTimeout(
      seq: Long,
      screenOffAtUptime: Long,
      screenDimAtUptime: Long,
      topPackage: String?,
      lastExternalActivityUptime: Long,
    ) {
      onDeadline(
        this,
        TimeoutDeadline(
          screenOffAtUptime = screenOffAtUptime,
          screenDimAtUptime = screenDimAtUptime.takeIf { it > 0L && it <= screenOffAtUptime },
          token = ExtendToken.Seq(seq),
          foregroundPackage = topPackage,
          lastExternalActivityUptime = lastExternalActivityUptime.takeIf { it >= 0L },
          backend = BackendId.Lsposed,
        ),
      )
    }

    override fun onHookStatus(status: Int) = Unit
  }
}
