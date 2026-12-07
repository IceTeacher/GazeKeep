package cn.rainafter.app.gazekeep.backend.shizuku.client

import cn.rainafter.app.gazekeep.backend.shizuku.protocol.IGazeKeepShell
import cn.rainafter.app.gazekeep.backend.shizuku.protocol.PowerSnapshot
import cn.rainafter.app.gazekeep.backend.shizuku.restore.PendingRestore
import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryState
import cn.rainafter.app.gazekeep.core.model.Readiness
import cn.rainafter.app.gazekeep.core.model.SetupStep
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ShizukuKeepAwakeBackendLifecycleTest {
  private class FakeShell(
    private val protocolVersion: Int = IGazeKeepShell.Stub.PROTOCOL_VERSION,
    private val onGetTimeout: () -> Int = { 30_000 },
    private val onSetTimeout: (Int) -> Unit = {},
  ) : IGazeKeepShell {
    override fun asBinder() = error("unused in jvm test")
    override fun foregroundPackage(): String? = null
    override fun version(): Int = protocolVersion
    override fun userActivity(uptime: Long) = Unit
    override fun readPower(): PowerSnapshot = PowerSnapshot(null, null, null, false, true, null)
    override fun getScreenOffTimeout(): Int = onGetTimeout()
    override fun setScreenOffTimeout(millis: Int) = onSetTimeout(millis)
  }

  private class RecordingBridge : ShizukuBridge {
    private data class Binding(val onConnected: (IGazeKeepShell?) -> Unit, val onDisconnected: () -> Unit)

    private class FakeHandle : ShizukuBridge.ListenerHandle

    var binderAlive = true
    var granted = true
    val events = mutableListOf<String>()
    private val bindings = mutableMapOf<String, Binding>()
    private val activeListeners = mutableListOf<() -> Unit>()
    private val permissionListeners = mutableListOf<(Boolean) -> Unit>()

    override fun pingBinder(): Boolean = binderAlive
    override fun isPreV11(): Boolean = false
    override fun hasPermission(): Boolean = granted

    override fun addListeners(
      onBinderReceived: () -> Unit,
      onBinderDead: () -> Unit,
      onPermissionResult: (Boolean) -> Unit,
    ): ShizukuBridge.ListenerHandle {
      activeListeners.add(onBinderReceived)
      permissionListeners.add(onPermissionResult)
      if (binderAlive) onBinderReceived()
      return FakeHandle()
    }

    override fun removeListeners(handle: ShizukuBridge.ListenerHandle) = Unit

    override fun bindUserService(tag: String, onConnected: (IGazeKeepShell?) -> Unit, onDisconnected: () -> Unit) {
      events += "bind:$tag"
      bindings[tag] = Binding(onConnected, onDisconnected)
    }

    override fun unbindUserService(tag: String, remove: Boolean) {
      events += "unbind:$tag:$remove"
      if (remove) bindings.remove(tag)
    }

    fun deliverConnected(tag: String, shell: IGazeKeepShell? = FakeShell()) {
      bindings[tag]?.onConnected?.invoke(shell)
    }

    fun deliverDisconnected(tag: String) {
      bindings[tag]?.onDisconnected?.invoke()
    }

    fun deliverPermissionResult(isGranted: Boolean) {
      granted = isGranted
      permissionListeners.forEach { it(isGranted) }
    }

    fun boundTags(): Set<String> = bindings.keys.toSet()
  }

  private fun backend(
    testScope: TestScope,
    bridge: RecordingBridge,
    lifecycle: ShizukuLifecycleCoordinator,
    readRestore: () -> PendingRestore? = { null },
    writeRestore: (PendingRestore) -> Boolean = { true },
    clearRestore: () -> Boolean = { true },
    bindTimeoutMs: Long = 5_000L,
  ): ShizukuKeepAwakeBackend {
    val dispatcher = StandardTestDispatcher(testScope.testScheduler)
    return ShizukuKeepAwakeBackend(
      userServiceVersion = IGazeKeepShell.Stub.PROTOCOL_VERSION,
      fallbackExtensionMs = 60_000,
      bridge = bridge,
      readRestore = readRestore,
      writeRestore = writeRestore,
      clearRestore = clearRestore,
      lifecycle = lifecycle,
      reconnectorDispatcher = dispatcher,
      recoveryDispatcher = dispatcher,
      uptimeClock = { 1_000L },
      bindTimeoutMs = bindTimeoutMs,
    )
  }

  @Test
  fun newAttachWaitsForOldBackgroundDetachBeforeBinding() = runTest {
    val bridge = RecordingBridge()
    val lifecycle = ShizukuLifecycleCoordinator()
    val restoreGate = CompletableDeferred<Unit>()
    var pendingRestore: PendingRestore? = PendingRestore(30_000, 60_000)

    val oldBackend = backend(
      this,
      bridge,
      lifecycle,
      readRestore = { pendingRestore },
      clearRestore = {
        pendingRestore = null
        true
      },
    )
    oldBackend.attach()
    runCurrent()
    val oldTag = bridge.boundTags().single()
    pendingRestore = null
    bridge.deliverConnected(oldTag, FakeShell())
    runCurrent()
    assertEquals(Readiness.Ready, oldBackend.readiness.value)

    // 注册延迟清理任务模拟 oldSession.close() 的异步 detach。
    val cleanupJob = launch {
      restoreGate.await()
      oldBackend.detach()
    }
    lifecycle.trackCleanup(cleanupJob)

    val newBackend = backend(this, bridge, lifecycle)
    val attachJob = launch { newBackend.attach() }
    runCurrent()

    // 旧会话仍在等待恢复/解绑时，新会话不得提前调用 bindUserService。
    assertEquals(listOf("bind:$oldTag"), bridge.events)
    assertTrue(newBackend.readiness.value !is Readiness.Ready)

    restoreGate.complete(Unit)
    cleanupJob.join()
    attachJob.join()
    runCurrent()

    val newTag = bridge.boundTags().single()
    assertTrue(oldTag != newTag)
    assertEquals(
      listOf(
        "bind:$oldTag",
        "unbind:$oldTag:false",
        "unbind:$oldTag:true",
        "bind:$newTag",
      ),
      bridge.events,
    )

    bridge.deliverConnected(newTag, FakeShell())
    runCurrent()
    assertEquals(Readiness.Ready, newBackend.readiness.value)
    newBackend.detach()
  }

  @Test
  fun bindTimeoutClearsBoundFlagAndTriggersReconnector() = runTest {
    val bridge = RecordingBridge()
    val lifecycle = ShizukuLifecycleCoordinator()
    val shizuku = backend(this, bridge, lifecycle, bindTimeoutMs = 5_000L)

    shizuku.attach()
    runCurrent()
    val tag = bridge.boundTags().single()
    assertTrue(shizuku.hasPendingBind())
    assertEquals(listOf("bind:$tag"), bridge.events)

    // 5 秒内一直没收到 onServiceConnected，应判定超时解绑并触发重连。
    advanceTimeBy(5_000L)
    runCurrent()
    assertFalse(shizuku.hasPendingBind())
    assertIs<Readiness.Unavailable>(shizuku.readiness.value)
    assertEquals(listOf("bind:$tag", "unbind:$tag:false", "unbind:$tag:true"), bridge.events)

    // UserServiceReconnector 首次退避 1 秒后自动重新绑定。
    advanceTimeBy(1_000L)
    runCurrent()
    assertEquals(
      listOf("bind:$tag", "unbind:$tag:false", "unbind:$tag:true", "bind:$tag"),
      bridge.events,
    )
    assertTrue(shizuku.hasPendingBind())

    bridge.deliverConnected(tag, FakeShell())
    runCurrent()
    assertEquals(Readiness.Ready, shizuku.readiness.value)
    assertFalse(shizuku.hasPendingBind())
    shizuku.detach()
  }

  @Test
  fun detachWhileBindPendingCancelsWatchdogWithoutSpuriousRetry() = runTest {
    val bridge = RecordingBridge()
    val lifecycle = ShizukuLifecycleCoordinator()
    val shizuku = backend(this, bridge, lifecycle, bindTimeoutMs = 5_000L)

    shizuku.attach()
    runCurrent()
    val tag = bridge.boundTags().single()
    assertTrue(shizuku.hasPendingBind())

    shizuku.detach()
    runCurrent()
    assertFalse(shizuku.hasPendingBind())

    advanceTimeBy(30_000L)
    runCurrent()
    assertEquals(listOf("bind:$tag", "unbind:$tag:false", "unbind:$tag:true"), bridge.events)
  }

  @Test
  fun extendFailureCleansShellAndTriggersRecoveryWhileNeverCallingUserActivityDuringReconnect() = runTest {
    val bridge = RecordingBridge()
    val lifecycle = ShizukuLifecycleCoordinator()
    var failUserActivity = true
    var userActivityCalls = 0
    val firstShell = object : IGazeKeepShell {
      override fun asBinder() = error("unused in jvm test")
      override fun foregroundPackage(): String? = null
      override fun version(): Int = IGazeKeepShell.Stub.PROTOCOL_VERSION
      override fun userActivity(uptime: Long) {
        userActivityCalls++
        if (failUserActivity) throw IllegalStateException("shell pipe broken")
      }
      override fun readPower(): PowerSnapshot = PowerSnapshot(null, null, null, false, true, null)
      override fun getScreenOffTimeout(): Int = 30_000
      override fun setScreenOffTimeout(millis: Int) = Unit
    }
    val shizuku = backend(this, bridge, lifecycle)
    shizuku.attach()
    runCurrent()
    val tag = bridge.boundTags().single()
    bridge.deliverConnected(tag, firstShell)
    runCurrent()
    assertEquals(Readiness.Ready, shizuku.readiness.value)

    // Non-SecurityException from userActivity must clear readiness, re-bind, and forbid further userActivity until Ready.
    val result = shizuku.extend(cn.rainafter.app.gazekeep.core.backend.ExtendToken.Seq(1L))
    assertIs<cn.rainafter.app.gazekeep.core.backend.ExtendResult.Failed>(result)
    assertFalse(shizuku.readiness.value == Readiness.Ready)

    val duringReconnect = shizuku.extend(cn.rainafter.app.gazekeep.core.backend.ExtendToken.Seq(2L))
    assertIs<cn.rainafter.app.gazekeep.core.backend.ExtendResult.Failed>(duringReconnect)
    assertEquals(1, userActivityCalls)

    advanceTimeBy(1_000L)
    runCurrent()
    assertEquals(listOf("bind:$tag", "bind:$tag"), bridge.events)

    failUserActivity = false
    bridge.deliverConnected(tag, firstShell)
    runCurrent()
    assertEquals(Readiness.Ready, shizuku.readiness.value)
    assertEquals(
      cn.rainafter.app.gazekeep.core.backend.ExtendResult.Done,
      shizuku.extend(cn.rainafter.app.gazekeep.core.backend.ExtendToken.Seq(3L)),
    )
    shizuku.detach()
  }

  @Test
  fun timeoutRestoreFailedIsRecoverableViaRetryRecovery() = runTest {
    val bridge = RecordingBridge()
    val lifecycle = ShizukuLifecycleCoordinator()
    var failRestore = true
    var currentTimeout = 60_000
    var pending: PendingRestore? = PendingRestore(30_000, 60_000)
    val shell = FakeShell(
      onGetTimeout = {
        if (failRestore) throw IllegalStateException("transient restore failure")
        currentTimeout
      },
      onSetTimeout = { currentTimeout = it },
    )
    val shizuku = backend(
      this,
      bridge,
      lifecycle,
      readRestore = { pending },
      clearRestore = {
        pending = null
        true
      },
    )
    shizuku.attach()
    runCurrent()
    val tag = bridge.boundTags().single()
    bridge.deliverConnected(tag, shell)
    runCurrent()
    assertEquals(Readiness.Unavailable("timeout restore failed"), shizuku.readiness.value)

    failRestore = false
    assertTrue(shizuku.retryRecovery())
    runCurrent()
    assertEquals(Readiness.Ready, shizuku.readiness.value)
    shizuku.detach()
  }

  @Test
  fun permissionGrantCallbackTriggersImmediateBindWithoutFalseRecovered() = runTest {
    val bridge = RecordingBridge().apply { granted = false }
    val lifecycle = ShizukuLifecycleCoordinator()
    val shizuku = backend(this, bridge, lifecycle)

    shizuku.attach()
    runCurrent()
    assertEquals(Readiness.NeedsSetup(SetupStep.GrantShizukuPermission), shizuku.readiness.value)
    assertTrue(bridge.boundTags().isEmpty())

    bridge.deliverPermissionResult(true)
    runCurrent()
    val tag = bridge.boundTags().single()
    assertEquals(listOf("bind:$tag"), bridge.events)

    bridge.deliverConnected(tag, FakeShell())
    runCurrent()
    assertEquals(Readiness.Ready, shizuku.readiness.value)
    assertEquals(BackendRecoveryState.Idle, shizuku.recoveryState.value)
    shizuku.detach()
  }

  @Test
  fun recheckReadinessBindsAfterExternalPermissionGrant() = runTest {
    val bridge = RecordingBridge().apply { granted = false }
    val lifecycle = ShizukuLifecycleCoordinator()
    val shizuku = backend(this, bridge, lifecycle)

    shizuku.attach()
    runCurrent()
    assertEquals(Readiness.NeedsSetup(SetupStep.GrantShizukuPermission), shizuku.readiness.value)
    assertTrue(bridge.boundTags().isEmpty())

    bridge.granted = true
    assertTrue(shizuku.recheckReadiness())
    runCurrent()
    val tag = bridge.boundTags().single()
    assertEquals(listOf("bind:$tag"), bridge.events)

    bridge.deliverConnected(tag, FakeShell())
    runCurrent()
    assertEquals(Readiness.Ready, shizuku.readiness.value)
    assertEquals(BackendRecoveryState.Idle, shizuku.recoveryState.value)
    shizuku.detach()
  }

  @Test
  fun initialStickyBinderAttachDoesNotEmitFalseRecovered() = runTest {
    val bridge = RecordingBridge()
    val lifecycle = ShizukuLifecycleCoordinator()
    val shizuku = backend(this, bridge, lifecycle)

    shizuku.attach()
    runCurrent()
    val tag = bridge.boundTags().single()
    bridge.deliverConnected(tag, FakeShell())
    runCurrent()
    assertEquals(Readiness.Ready, shizuku.readiness.value)
    assertEquals(BackendRecoveryState.Idle, shizuku.recoveryState.value)
    shizuku.detach()
  }

  @Test
  fun losingPermissionDuringReconnectCancelsReconnectingState() = runTest {
    val bridge = RecordingBridge()
    val lifecycle = ShizukuLifecycleCoordinator()
    val shizuku = backend(this, bridge, lifecycle)

    shizuku.attach()
    runCurrent()
    val tag = bridge.boundTags().single()
    bridge.deliverConnected(tag, FakeShell())
    runCurrent()
    assertEquals(Readiness.Ready, shizuku.readiness.value)

    bridge.deliverDisconnected(tag)
    runCurrent()
    assertIs<BackendRecoveryState.Reconnecting>(shizuku.recoveryState.value)

    bridge.granted = false
    advanceTimeBy(1_000L)
    runCurrent()
    assertEquals(Readiness.NeedsSetup(SetupStep.GrantShizukuPermission), shizuku.readiness.value)
    assertEquals(BackendRecoveryState.Idle, shizuku.recoveryState.value)
    shizuku.detach()
  }
}
