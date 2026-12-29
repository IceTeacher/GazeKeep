package cn.rainafter.app.gazekeep.engine.runtime

import cn.rainafter.app.gazekeep.core.backend.ExtendResult
import cn.rainafter.app.gazekeep.core.backend.ExtendToken
import cn.rainafter.app.gazekeep.core.backend.KeepAwakeBackend
import cn.rainafter.app.gazekeep.core.backend.TimeoutDeadline
import cn.rainafter.app.gazekeep.core.engine.CapturePlan
import cn.rainafter.app.gazekeep.core.engine.EngineEffect
import cn.rainafter.app.gazekeep.core.engine.EngineEvent
import cn.rainafter.app.gazekeep.core.model.AppFilterMode
import cn.rainafter.app.gazekeep.core.model.Attention
import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.core.model.GazeConfig
import cn.rainafter.app.gazekeep.core.model.PowerConnectionState
import cn.rainafter.app.gazekeep.core.model.Readiness
import cn.rainafter.app.gazekeep.core.model.Sensitivity
import cn.rainafter.app.gazekeep.core.policy.GateContext
import cn.rainafter.app.gazekeep.core.policy.GateDecision
import cn.rainafter.app.gazekeep.core.policy.GateInput
import cn.rainafter.app.gazekeep.core.policy.SkipReason
import cn.rainafter.app.gazekeep.engine.camera.CaptureOutcome
import cn.rainafter.app.gazekeep.engine.capture.AttentionCaptureResult
import cn.rainafter.app.gazekeep.engine.gate.GateProbe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class DefaultEngineEffectRunnerTest {
  private val plan = CapturePlan(abortAtUptime = 10_000L, sensitivity = Sensitivity.Standard)
  private val looking = AttentionCaptureResult(Attention.Looking, emptyList(), 100L, CaptureOutcome.Completed)

  private class Scheduler : WakeScheduler {
    var pending: (() -> Unit)? = null
    override fun schedule(atUptime: Long, onWake: () -> Unit) {
      pending = onWake
    }
    override fun cancel() {
      pending = null
    }
  }

  private fun runner(
    scope: CoroutineScope,
    scheduler: Scheduler = Scheduler(),
    capture: suspend (CapturePlan) -> AttentionCaptureResult = { error("unexpected capture") },
    gate: GateProbe = object : GateProbe {
      override suspend fun collect(): GateInput = error("unexpected gate")
    },
    onExtended: () -> Unit = { error("must not extend") },
    backend: KeepAwakeBackend? = null,
    onReleased: () -> Unit = {},
    onClearAlert: (cn.rainafter.app.gazekeep.core.engine.Alert) -> Unit = {},
    config: GazeConfig = GazeConfig(),
    powerEpochProvider: () -> Long = { 0L },
  ) = DefaultEngineEffectRunner(
    parentScope = scope,
    config = config,
    gateProbe = gate,
    scheduler = scheduler,
    snapshot = { null },
    backend = { backend },
    capture = capture,
    onExtended = onExtended,
    onReleased = onReleased,
    onRecord = {},
    onNotify = {},
    onClearAlert = onClearAlert,
    powerEpochProvider = powerEpochProvider,
  )

  @Test
  fun cancelledCaptureCannotInjectAnAbortIntoTheNextRound() = runBlocking {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val oldCapture = CompletableDeferred<AttentionCaptureResult>()
    var rounds = 0
    val runner = runner(scope, capture = { if (rounds++ == 0) oldCapture.await() else looking })
    val events = mutableListOf<EngineEvent>()
    try {
      runner.run(EngineEffect.StartCapture(plan), events::add)
      runner.run(EngineEffect.CancelCapture, events::add)
      runner.run(EngineEffect.StartCapture(plan), events::add)
      oldCapture.complete(looking)
      assertEquals(listOf<EngineEvent>(EngineEvent.CaptureFinished(Attention.Looking, emptyList(), 100L)), events)
    } finally {
      runner.close()
      scope.cancel()
    }
  }

  private val proceedingInput = GateInput(true, false, "app", 0, true, null, null, null)

  @Test
  fun earlierGateSkipDoesNotOpenTheSensorWindow() = runBlocking {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val deadline = TimeoutDeadline(10_000L)
    val gate = object : GateProbe {
      override suspend fun collect() = proceedingInput.copy(interactive = false)
      override suspend fun withEnvironment(input: GateInput, includeFaceDown: Boolean): GateInput =
        error("sensor window must stay closed")
    }
    val runner = runner(scope, gate = gate, config = GazeConfig(appFilterMode = AppFilterMode.All))
    val events = mutableListOf<EngineEvent>()
    try {
      runner.run(EngineEffect.RunGates(deadline), events::add)
      assertEquals(
        listOf<EngineEvent>(
          EngineEvent.GateResult(
            GateDecision.Skip(SkipReason.ScreenOff),
            "app",
            deadline,
            PowerConnectionState.Disconnected,
            0L,
            null,
            false,
          ),
        ),
        events,
      )
    } finally {
      runner.close()
      scope.cancel()
    }
  }

  @Test
  fun sensorWindowStillGatesAfterOtherChecksPass() = runBlocking {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val deadline = TimeoutDeadline(10_000L)
    var sampled = 0
    val gate = object : GateProbe {
      override suspend fun collect() = proceedingInput
      override suspend fun withEnvironment(input: GateInput, includeFaceDown: Boolean): GateInput {
        sampled++
        return input.copy(proximityNear = true)
      }
    }
    val runner = runner(scope, gate = gate, config = GazeConfig(appFilterMode = AppFilterMode.All))
    val events = mutableListOf<EngineEvent>()
    try {
      runner.run(EngineEffect.RunGates(deadline), events::add)
      assertEquals(1, sampled)
      assertEquals(
        listOf<EngineEvent>(
          EngineEvent.GateResult(
            GateDecision.Skip(SkipReason.Pocket),
            "app",
            deadline,
            PowerConnectionState.Disconnected,
            0L,
            null,
            false,
          ),
        ),
        events,
      )
    } finally {
      runner.close()
      scope.cancel()
    }
  }

  @Test
  fun runGatesForwardsChargingFlagAndSkipsFaceDownWhenDisabled() = runBlocking {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val deadline = TimeoutDeadline(10_000L)
    val observedIncludeFaceDown = mutableListOf<Boolean>()
    val gate = object : GateProbe {
      override suspend fun collect() = proceedingInput.copy(powerConnection = PowerConnectionState.Connected)
      override suspend fun withEnvironment(input: GateInput, includeFaceDown: Boolean): GateInput {
        observedIncludeFaceDown += includeFaceDown
        return input
      }
    }
    val relaxedRunner = runner(
      scope,
      gate = gate,
      config = GazeConfig(appFilterMode = AppFilterMode.All, faceDownGateEnabled = false),
    )
    val strictRunner = runner(
      scope,
      gate = gate,
      config = GazeConfig(appFilterMode = AppFilterMode.All, faceDownGateEnabled = true),
    )
    val events = mutableListOf<EngineEvent>()
    try {
      relaxedRunner.run(EngineEffect.RunGates(deadline), events::add)
      strictRunner.run(EngineEffect.RunGates(deadline), events::add)
      assertEquals(listOf(false, true), observedIncludeFaceDown)
      assertEquals(
        listOf<EngineEvent>(
          EngineEvent.GateResult(
            GateDecision.Proceed,
            "app",
            deadline,
            powerConnection = PowerConnectionState.Connected,
            powerEpoch = 0L,
            powerSaveMode = false,
          ),
          EngineEvent.GateResult(
            GateDecision.Proceed,
            "app",
            deadline,
            powerConnection = PowerConnectionState.Connected,
            powerEpoch = 0L,
            powerSaveMode = false,
          ),
        ),
        events,
      )
    } finally {
      relaxedRunner.close()
      strictRunner.close()
      scope.cancel()
    }
  }

  @Test
  fun closingSessionCancelsGateCaptureAndWakeWithoutCancellingItsParent() = runBlocking {
    val parent = SupervisorJob()
    val scope = CoroutineScope(parent + Dispatchers.Unconfined)
    val gateResult = CompletableDeferred<GateInput>()
    val captureResult = CompletableDeferred<AttentionCaptureResult>()
    val scheduler = Scheduler()
    val runner = runner(
      scope,
      scheduler,
      capture = { captureResult.await() },
      gate = object : GateProbe {
        override suspend fun collect() = gateResult.await()
      },
    )
    val events = mutableListOf<EngineEvent>()
    try {
      runner.run(EngineEffect.ScheduleWake(1_000L), events::add)
      runner.run(EngineEffect.RunGates(TimeoutDeadline(10_000L)), events::add)
      runner.run(EngineEffect.StartCapture(plan), events::add)
      runner.close()
      captureResult.complete(looking)
      gateResult.complete(GateInput(true, false, null, 0, true, null, null, null))
      assertTrue(events.isEmpty())
      assertEquals(null, scheduler.pending)
      assertTrue(parent.isActive)
    } finally {
      runner.close()
      scope.cancel()
    }
  }

  @Test fun cancelledExtendCannotPublishLateSuccessOrResetTheOracle() = runBlocking {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    lateinit var late: Continuation<ExtendResult>
    var extensions = 0
    val backend = object : KeepAwakeBackend {
      override val id = BackendId.Accessibility
      override val readiness = MutableStateFlow<Readiness>(Readiness.Ready)
      override suspend fun extend(token: ExtendToken): ExtendResult = suspendCoroutine { late = it }
      override suspend fun release() = Unit
      override suspend fun attach() = Unit
      override suspend fun detach() = Unit
    }
    val runner = runner(scope, backend = backend, onExtended = { extensions++ })
    val events = mutableListOf<EngineEvent>()
    try {
      runner.run(EngineEffect.Extend(ExtendToken.None), events::add)
      runner.run(EngineEffect.CancelCapture, events::add)
      late.resume(ExtendResult.Done)
      assertTrue(events.isEmpty())
      assertEquals(0, extensions)
    } finally {
      runner.close()
      scope.cancel()
    }
  }

  @Test
  fun forceReleaseUsesTheBackendsNonDeferringRelease() = runBlocking {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val calls = mutableListOf<String>()
    val backend = object : KeepAwakeBackend {
      override val id = BackendId.Shizuku
      override val readiness = MutableStateFlow<Readiness>(Readiness.Ready)
      override suspend fun extend(token: ExtendToken): ExtendResult = ExtendResult.Done
      override suspend fun release() {
        calls += "release"
      }
      override suspend fun forceRelease() {
        calls += "force"
      }
      override suspend fun attach() = Unit
      override suspend fun detach() = Unit
    }
    // 释放可能写回临时超时；之后须重新读取 deadline，否则引擎按旧超时安排检测。
    val runner = runner(scope, backend = backend, onReleased = { calls += "reread" })
    try {
      runner.run(EngineEffect.Release) {}
      runner.run(EngineEffect.ForceRelease) {}
      assertEquals(listOf("release", "reread", "force", "reread"), calls)
    } finally {
      runner.close()
      scope.cancel()
    }
  }

  @Test
  fun disconnectedBackendFeedsFailureBackWithoutMarkingExtended() = runBlocking {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val runner = runner(scope)
    val events = mutableListOf<EngineEvent>()
    try {
      runner.run(EngineEffect.Extend(ExtendToken.None), events::add)
      val event = assertIs<EngineEvent.ExtendFinished>(events.single())
      assertIs<ExtendResult.Failed>(event.result)
      Unit
    } finally {
      runner.close()
      scope.cancel()
    }
  }

  @Test
  fun clearAlertForwardsToCallback() = runBlocking {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val cleared = mutableListOf<cn.rainafter.app.gazekeep.core.engine.Alert>()
    val runner = runner(scope, onClearAlert = cleared::add)
    try {
      runner.run(EngineEffect.ClearAlert(cn.rainafter.app.gazekeep.core.engine.Alert.BackendUnavailable)) {}
      assertEquals(listOf(cn.rainafter.app.gazekeep.core.engine.Alert.BackendUnavailable), cleared)
    } finally {
      runner.close()
      scope.cancel()
    }
  }

  @Test
  fun quiesceCancelsActiveCaptureAndWaitsForInFlightExtendBeforeReturning() = runBlocking {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val extendStarted = CompletableDeferred<Unit>()
    val extendGate = CompletableDeferred<Unit>()
    var cleanedUp = false
    val backend = object : KeepAwakeBackend {
      override val id = BackendId.Accessibility
      override val readiness = MutableStateFlow<Readiness>(Readiness.Ready)
      override suspend fun extend(token: ExtendToken): ExtendResult {
        extendStarted.complete(Unit)
        try {
          kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
            extendGate.await()
          }
        } finally {
          cleanedUp = true
        }
        return ExtendResult.Done
      }
      override suspend fun release() = Unit
      override suspend fun attach() = Unit
      override suspend fun detach() = Unit
    }
    val runner = runner(scope, backend = backend)
    val events = mutableListOf<EngineEvent>()
    try {
      runner.run(EngineEffect.Extend(ExtendToken.None), events::add)
      extendStarted.await()

      val quiesceDone = CompletableDeferred<Unit>()
      val quiesceJob = launch {
        runner.quiesce()
        quiesceDone.complete(Unit)
      }
      kotlinx.coroutines.yield()
      kotlin.test.assertFalse(quiesceDone.isCompleted)

      extendGate.complete(Unit)
      quiesceJob.join()
      assertTrue(cleanedUp)
      assertTrue(quiesceDone.isCompleted)
      assertTrue(events.isEmpty())
    } finally {
      runner.close()
      scope.cancel()
    }
  }

  @Test
  fun runGatesSnapshotsPowerEpochBeforeSuspendingForSensorWindow() = runBlocking {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val deadline = TimeoutDeadline(10_000L, ExtendToken.Seq(9L))
    var currentEpoch = 4L
    val gate = object : GateProbe {
      override suspend fun collect() = proceedingInput.copy(powerConnection = PowerConnectionState.Connected)
      override suspend fun withEnvironment(input: GateInput, includeFaceDown: Boolean): GateInput {
        // 模拟传感器短窗挂起期间拔电，代次递增。
        currentEpoch = 5L
        return input
      }
    }
    val runner = runner(
      scope = scope,
      gate = gate,
      config = GazeConfig(appFilterMode = AppFilterMode.All),
      powerEpochProvider = { currentEpoch },
    )
    val events = mutableListOf<EngineEvent>()
    try {
      runner.run(EngineEffect.RunGates(deadline), events::add)
      val gateEvent = assertIs<EngineEvent.GateResult>(events.single())
      assertEquals(4L, gateEvent.powerEpoch)
      assertEquals(PowerConnectionState.Connected, gateEvent.powerConnection)
    } finally {
      runner.close()
      scope.cancel()
    }
  }

  @Test
  fun forwardsBatteryPowerSaveAndCaptureTimingsIntoEvents() = runBlocking {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val deadline = TimeoutDeadline(10_000L, ExtendToken.Seq(5L))
    val gate = object : GateProbe {
      override suspend fun collect() = proceedingInput.copy(
        batteryPercent = 27,
        powerConnection = PowerConnectionState.Disconnected,
        powerSaveMode = true,
      )
    }
    val detailedResult = AttentionCaptureResult(
      attention = Attention.Looking,
      frames = emptyList(),
      elapsedMs = 490L,
      outcome = CaptureOutcome.Completed,
      timings = cn.rainafter.app.gazekeep.engine.capture.CaptureTimings(
        firstFrameMs = 380L,
        classifyMs = listOf(42L, 38L),
        tailMs = 30L,
      ),
      retriedFastFallback = true,
    )
    val runner = runner(
      scope = scope,
      gate = gate,
      capture = { detailedResult },
      config = GazeConfig(appFilterMode = AppFilterMode.All),
    )
    val events = mutableListOf<EngineEvent>()
    try {
      runner.run(EngineEffect.RunGates(deadline), events::add)
      runner.run(EngineEffect.StartCapture(plan), events::add)
      val gateEvent = assertIs<EngineEvent.GateResult>(events[0])
      assertEquals(27, gateEvent.batteryPercent)
      assertEquals(PowerConnectionState.Disconnected, gateEvent.powerConnection)
      assertEquals(true, gateEvent.powerSaveMode)

      val captureEvent = assertIs<EngineEvent.CaptureFinished>(events[1])
      assertEquals(380L, captureEvent.cameraOpenMs)
      assertEquals(80L, captureEvent.inferenceMs)
      assertTrue(captureEvent.fastFallback)
    } finally {
      runner.close()
      scope.cancel()
    }
  }
}
