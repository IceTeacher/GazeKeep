package cn.rainafter.app.gazekeep.backend.lsposed

import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.RemoteException
import cn.rainafter.app.gazekeep.core.backend.ExtendResult
import cn.rainafter.app.gazekeep.core.backend.ExtendToken
import cn.rainafter.app.gazekeep.core.backend.TimeoutDeadline
import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.core.model.Readiness
import cn.rainafter.app.gazekeep.core.model.SetupStep
import cn.rainafter.app.gazekeep.xposed.protocol.BridgeProtocol
import cn.rainafter.app.gazekeep.xposed.protocol.IGazeKeepClient
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 以本地 Binder 模拟 system_server 侧桥接，按 BridgeProtocol 的真实 Parcel 布局应答。 */
private class FakePowerBridge(
  var protocol: Int = BridgeProtocol.PROTOCOL_VERSION,
  var mainHook: Int = BridgeProtocol.HOOK_READY,
  var indicatorHook: Int? = BridgeProtocol.HOOK_READY,
  var register: Int = BridgeProtocol.RESULT_OK,
  var extend: Int = BridgeProtocol.RESULT_OK,
  var failure: Throwable? = null,
  var deathRegistrationFailure: Throwable? = null,
  var onRegisterCallback: ((IGazeKeepClient) -> Unit)? = null,
) : Binder() {
  val codes = mutableListOf<Int>()
  val extendedSeqs = mutableListOf<Long>()
  var client: IGazeKeepClient? = null

  override fun linkToDeath(recipient: IBinder.DeathRecipient, flags: Int) {
    deathRegistrationFailure?.let { throw it }
    super.linkToDeath(recipient, flags)
  }

  override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
    codes += code
    failure?.let { throw it }
    data.enforceInterface(BridgeProtocol.DESCRIPTOR)
    reply!!.writeNoException()
    when (code) {
      BridgeProtocol.TX_PING -> {
        reply.writeInt(protocol)
        reply.writeInt(mainHook)
        reply.writeString("candidate")
        indicatorHook?.let(reply::writeInt)
      }

      BridgeProtocol.TX_REGISTER -> {
        val registered = IGazeKeepClient.Stub.asInterface(data.readStrongBinder())
        client = registered
        if (register == BridgeProtocol.RESULT_OK && registered != null) {
          onRegisterCallback?.invoke(registered)
        }
        reply.writeInt(register)
      }

      BridgeProtocol.TX_EXTEND -> {
        extendedSeqs += data.readLong()
        reply.writeInt(extend)
      }

      else -> reply.writeInt(BridgeProtocol.RESULT_OK)
    }
    return true
  }
}

@RunWith(RobolectricTestRunner::class)
class LsposedKeepAwakeBackendTest {
  private fun backend(power: IBinder?) =
    LsposedKeepAwakeBackend(8_000L, hideCameraIndicator = false, resolvePower = { power })

  @Test
  fun missingPowerServiceRequiresFramework() = runTest {
    val backend = backend(null)
    assertEquals(Readiness.NeedsSetup(SetupStep.InstallFramework), backend.checkReadiness())
    backend.attach()
    assertEquals(Readiness.NeedsSetup(SetupStep.InstallFramework), backend.readiness.value)
    assertIs<ExtendResult.Failed>(backend.extend(ExtendToken.Seq(1L)))
  }

  @Test
  fun protocolMismatchOrUnreadyHookNeverRegisters() = runTest {
    for (bridge in listOf(
      FakePowerBridge(protocol = BridgeProtocol.PROTOCOL_VERSION - 1),
      FakePowerBridge(mainHook = 0),
    )) {
      val backend = backend(bridge)
      assertEquals(Readiness.NeedsSetup(SetupStep.Reboot), backend.checkReadiness())
      backend.attach()
      assertEquals(Readiness.NeedsSetup(SetupStep.Reboot), backend.readiness.value)
      assertFalse(BridgeProtocol.TX_REGISTER in bridge.codes)
      assertIs<ExtendResult.Failed>(backend.extend(ExtendToken.Seq(1L)))
    }
  }

  @Test
  fun readinessProbeDoesNotTakeOverTheServiceCallback() {
    val bridge = FakePowerBridge()
    assertEquals(Readiness.Ready, backend(bridge).checkReadiness())
    assertEquals(listOf(BridgeProtocol.TX_PING), bridge.codes)
  }

  @Test
  fun rejectedRegistrationIsNotReady() = runTest {
    val backend = backend(FakePowerBridge(register = BridgeProtocol.RESULT_DENIED))
    backend.attach()
    assertEquals(Readiness.NeedsSetup(SetupStep.Reboot), backend.readiness.value)
  }

  @Test
  fun deathRecipientRegistrationFailureDoesNotPublishReady() = runTest {
    val backend = backend(FakePowerBridge(deathRegistrationFailure = RemoteException("cannot link death")))
    backend.attach()

    assertEquals(Readiness.Unavailable("lsposed death recipient unavailable"), backend.readiness.value)
    assertIs<cn.rainafter.app.gazekeep.core.backend.BackendRecoveryState.Reconnecting>(
      backend.recoveryState.value,
    )
    backend.detach()
  }

  @Test
  fun extendForwardsSeqAndMapsStaleAndRejectionWithoutDone() = runTest {
    val bridge = FakePowerBridge()
    val backend = backend(bridge)
    backend.attach()
    assertEquals(Readiness.Ready, backend.readiness.value)
    assertEquals(ExtendResult.Done, backend.extend(ExtendToken.Seq(42L)))
    bridge.extend = BridgeProtocol.RESULT_STALE
    assertEquals(ExtendResult.Stale, backend.extend(ExtendToken.Seq(41L)))
    for (result in listOf(BridgeProtocol.RESULT_DENIED, BridgeProtocol.RESULT_UNAVAILABLE)) {
      bridge.extend = result
      assertIs<ExtendResult.Failed>(backend.extend(ExtendToken.Seq(43L)))
    }
    assertEquals(listOf(42L, 41L, 43L, 43L), bridge.extendedSeqs)
    assertIs<ExtendResult.Failed>(backend.extend(ExtendToken.None))
    assertEquals(4, bridge.extendedSeqs.size)
  }

  @Test
  fun binderFailureFailsClosed() = runTest {
    val bridge = FakePowerBridge()
    val backend = backend(bridge)
    backend.attach()
    bridge.failure = RemoteException("system_server died")
    assertIs<ExtendResult.Failed>(backend.extend(ExtendToken.Seq(7L)))
    assertEquals(Readiness.NeedsSetup(SetupStep.Reboot), backend.checkReadiness())
    assertFalse(backend.syncHideCameraIndicator(enabled = false))
  }

  @Test
  fun detachUnregistersAndRejectsLaterExtend() = runTest {
    val bridge = FakePowerBridge()
    val backend = backend(bridge)
    backend.attach()
    backend.detach()
    assertTrue(BridgeProtocol.TX_UNREGISTER in bridge.codes)
    assertIs<ExtendResult.Failed>(backend.extend(ExtendToken.Seq(1L)))
  }

  @Test
  fun preTimeoutCallbackPublishesSeqDeadlineAndDropsInvalidOptionalTimes() = runTest {
    val bridge = FakePowerBridge()
    val backend = backend(bridge)
    val deadlines = mutableListOf<TimeoutDeadline>()
    backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { backend.deadlines.collect { deadlines += it } }
    backend.attach()
    val client = bridge.client!!
    client.onPreTimeout(9L, 60_000L, 48_000L, "com.example.reader", 1_000L)
    client.onPreTimeout(10L, 60_000L, 70_000L, null, -1L)
    assertEquals(2, deadlines.size)
    val (valid, invalid) = deadlines
    assertEquals(ExtendToken.Seq(9L), valid.token)
    assertEquals(48_000L, valid.screenDimAtUptime)
    assertEquals("com.example.reader", valid.foregroundPackage)
    assertEquals(1_000L, valid.lastExternalActivityUptime)
    assertEquals(BackendId.Lsposed, valid.backend)
    assertNull(invalid.screenDimAtUptime)
    assertNull(invalid.lastExternalActivityUptime)
  }

  @Test
  fun hidingIndicatorRequiresIndicatorHookButShowingDoesNot() {
    val bridge = FakePowerBridge(indicatorHook = null)
    val backend = backend(bridge)
    assertFalse(backend.checkIndicatorHookReadiness())
    assertFalse(backend.syncHideCameraIndicator(enabled = true))
    assertFalse(BridgeProtocol.TX_SET_HIDE_INDICATOR in bridge.codes)
    assertTrue(backend.syncHideCameraIndicator(enabled = false))
    assertTrue(BridgeProtocol.TX_SET_HIDE_INDICATOR in bridge.codes)
  }

  @Test
  fun unreadyMainHookAndDeniedRegistrationEnterUnrecoverableWithoutSpinning() = runTest {
    val unready = FakePowerBridge(mainHook = 0)
    val unreadyBackend = backend(unready)
    unreadyBackend.attach()
    assertIs<cn.rainafter.app.gazekeep.core.backend.BackendRecoveryState.Unrecoverable>(
      unreadyBackend.recoveryState.value,
    )
    assertFalse(unreadyBackend.retryRecovery())

    val denied = FakePowerBridge(register = BridgeProtocol.RESULT_DENIED)
    val deniedBackend = backend(denied)
    deniedBackend.attach()
    assertIs<cn.rainafter.app.gazekeep.core.backend.BackendRecoveryState.Unrecoverable>(
      deniedBackend.recoveryState.value,
    )
  }

  @Test
  fun binderDeathTriggersBoundedReconnectAndRateLimitsAfterMaxAttempts() = runTest {
    val dispatcher = kotlinx.coroutines.test.StandardTestDispatcher(testScheduler)
    var currentPower: FakePowerBridge? = FakePowerBridge()
    val backend = LsposedKeepAwakeBackend(
      leadMillis = 8_000L,
      hideCameraIndicator = false,
      resolvePower = { currentPower },
      recoveryDispatcher = dispatcher,
      delaysMs = listOf(1_000L, 2_000L),
      maxRecoveryAttempts = 2,
      uptimeClock = { 5_000L },
    )
    backend.attach()
    assertEquals(Readiness.Ready, backend.readiness.value)

    // Simulate power binder death -> enters Reconnecting without calling extend.
    currentPower = null
    backend.simulateBinderDiedForTest()
    assertFalse(backend.readiness.value == Readiness.Ready)
    assertIs<cn.rainafter.app.gazekeep.core.backend.BackendRecoveryState.Reconnecting>(
      backend.recoveryState.value,
    )
    assertIs<ExtendResult.Failed>(backend.extend(ExtendToken.Seq(99L)))

    // 2 attempts fail (power still null) -> enters RateLimited.
    testScheduler.advanceTimeBy(1_000L)
    testScheduler.runCurrent()
    testScheduler.advanceTimeBy(2_000L)
    testScheduler.runCurrent()
    assertIs<cn.rainafter.app.gazekeep.core.backend.BackendRecoveryState.RateLimited>(
      backend.recoveryState.value,
    )

    // Power comes back and manual retry recovers cleanly.
    val recoveredPower = FakePowerBridge()
    currentPower = recoveredPower
    assertTrue(backend.retryRecovery())
    testScheduler.runCurrent()
    assertEquals(Readiness.Ready, backend.readiness.value)
    assertIs<cn.rainafter.app.gazekeep.core.backend.BackendRecoveryState.Recovered>(
      backend.recoveryState.value,
    )
    assertEquals(ExtendResult.Done, backend.extend(ExtendToken.Seq(100L)))
    backend.detach()
  }

  @Test
  fun preTimeoutFiredDuringRegisterIsDeliveredOnceWhenSubscriberAttaches() = runTest {
    val now = 10_000L
    val bridge = FakePowerBridge(
      onRegisterCallback = { client ->
        // 模拟冷启动注册已处于提前量窗口，TX_REGISTER 返回前就同步回调 onPreTimeout。
        client.onPreTimeout(11L, 15_000L, 12_000L, "com.example.reader", 1_000L)
      },
    )
    val backend = LsposedKeepAwakeBackend(
      leadMillis = 8_000L,
      hideCameraIndicator = false,
      resolvePower = { bridge },
      uptimeClock = { now },
    )
    backend.attach()

    // 订阅者晚于 attach() 才建立，必须完整收到注册期间到达的有效周期。
    val received = mutableListOf<TimeoutDeadline>()
    val firstJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
      backend.deadlines.collect { received += it }
    }
    assertEquals(1, received.size)
    assertEquals(ExtendToken.Seq(11L), received.single().token)
    assertEquals(15_000L, received.single().screenOffAtUptime)
    assertEquals("com.example.reader", received.single().foregroundPackage)

    // 取消后重新订阅不得重复回放已经消费过的周期。
    firstJob.cancel()
    val replayed = mutableListOf<TimeoutDeadline>()
    val secondJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
      backend.deadlines.collect { replayed += it }
    }
    assertTrue(replayed.isEmpty(), "已消费的周期不得在新订阅时重复回放")
    secondJob.cancel()
    backend.detach()
  }

  @Test
  fun preSubscriptionDeadlinesCoalesceToLatestAndDropExpiredOrInvalidatedOnes() = runTest {
    var now = 10_000L
    val bridge = FakePowerBridge()
    val backend = LsposedKeepAwakeBackend(
      leadMillis = 8_000L,
      hideCameraIndicator = false,
      resolvePower = { bridge },
      uptimeClock = { now },
    )
    backend.attach()
    val client = bridge.client!!

    // 无订阅者时连续到达两条回调，仅保留最新有效周期。
    client.onPreTimeout(21L, 20_000L, 15_000L, "com.example.old", 1_000L)
    client.onPreTimeout(22L, 30_000L, 25_000L, "com.example.new", 2_000L)
    val coalesced = mutableListOf<TimeoutDeadline>()
    val job1 = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
      backend.deadlines.collect { coalesced += it }
    }
    assertEquals(listOf(ExtendToken.Seq(22L)), coalesced.map { it.token })
    assertEquals("com.example.new", coalesced.single().foregroundPackage)
    job1.cancel()

    // 订阅建立前周期已过期（screenOffAt <= now）时应自动丢弃。
    client.onPreTimeout(23L, 35_000L, 30_000L, "com.example.expired", 3_000L)
    now = 35_000L
    val expired = mutableListOf<TimeoutDeadline>()
    val job2 = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
      backend.deadlines.collect { expired += it }
    }
    assertTrue(expired.isEmpty(), "订阅前已过期的缓存周期不应交付")
    job2.cancel()

    // Binder 死亡后应清空待交付周期并忽略旧 client 的迟到回调。
    now = 10_000L
    client.onPreTimeout(24L, 40_000L, 35_000L, "com.example.before_death", 4_000L)
    backend.simulateBinderDiedForTest()
    client.onPreTimeout(25L, 45_000L, 40_000L, "com.example.after_death", 5_000L)
    val afterDeath = mutableListOf<TimeoutDeadline>()
    val job3 = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
      backend.deadlines.collect { afterDeath += it }
    }
    assertTrue(afterDeath.isEmpty(), "断连前的挂起周期与旧回调的迟到事件均不得交付")
    job3.cancel()
    backend.detach()

    // linkToDeath 注册失败时，即使 TX_REGISTER 期间已收到提前回调也必须清空。
    val failingBridge = FakePowerBridge(
      deathRegistrationFailure = RemoteException("cannot link death"),
      onRegisterCallback = { registered ->
        registered.onPreTimeout(26L, 50_000L, 45_000L, "com.example.failed_link", 6_000L)
      },
    )
    val failingBackend = LsposedKeepAwakeBackend(
      leadMillis = 8_000L,
      hideCameraIndicator = false,
      resolvePower = { failingBridge },
      uptimeClock = { 10_000L },
    )
    failingBackend.attach()
    val fromFailedAttach = mutableListOf<TimeoutDeadline>()
    val job4 = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
      failingBackend.deadlines.collect { fromFailedAttach += it }
    }
    assertTrue(fromFailedAttach.isEmpty(), "注册未提交成功时不得保留提前回调周期")
    job4.cancel()
    failingBackend.detach()
  }
}
