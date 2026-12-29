package cn.rainafter.app.gazekeep.selftest

import androidx.camera.core.ImageProxy
import cn.rainafter.app.gazekeep.core.diagnostic.CameraAvailabilityStatus
import cn.rainafter.app.gazekeep.core.engine.AbortReason
import cn.rainafter.app.gazekeep.core.engine.CapturePlan
import cn.rainafter.app.gazekeep.core.model.FrameVerdict
import cn.rainafter.app.gazekeep.core.model.Sensitivity
import cn.rainafter.app.gazekeep.core.policy.AutoCameraPhase
import cn.rainafter.app.gazekeep.core.policy.AutoSelfTestMachine
import cn.rainafter.app.gazekeep.core.policy.CameraBlockReason
import cn.rainafter.app.gazekeep.engine.camera.CaptureOutcome
import cn.rainafter.app.gazekeep.engine.camera.CaptureOwnershipCoordinator
import cn.rainafter.app.gazekeep.engine.camera.FrameSource
import cn.rainafter.app.gazekeep.engine.classify.FrameClassifier
import cn.rainafter.app.gazekeep.ui.contract.SelfTestStep
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SelfTestCoordinatorTest {
  @Test
  fun oneTapRunsLookingBufferThenAwayAndReleasesLeaseImmediatelyOnPass() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val ownership = CaptureOwnershipCoordinator()
    var window = 0
    var savedCount = 0
    val verdicts = listOf(
      FrameVerdict.Looking,
      FrameVerdict.NotLooking(FrameVerdict.Reason.NoFace),
    )
    var bufferObserved = false
    val coordinator = SelfTestCoordinator(
      scope = scope,
      frameSource = object : FrameSource {
        override suspend fun capture(plan: CapturePlan, onFrame: (ImageProxy) -> Boolean): CaptureOutcome {
          window++
          repeat(2) { onFrame(image()) }
          return CaptureOutcome.Completed
        }
        override fun close() = Unit
      },
      classifier = object : FrameClassifier {
        override suspend fun classify(image: ImageProxy, sensitivity: Sensitivity) =
          verdicts[(window - 1).coerceAtMost(verdicts.lastIndex)]
        override fun close() = Unit
      },
      savePassed = { savedCount++ },
      clock = { 1_000L },
      ownership = ownership,
      delayFn = { ms ->
        if (ms == AutoSelfTestMachine.TRANSITION_BUFFER_MS) bufferObserved = true
      },
    )
    try {
      coordinator.begin()
      assertEquals(AutoCameraPhase.Idle, coordinator.state.value.phase)
      assertFalse(ownership.isSelfTestActive())

      coordinator.capture(Sensitivity.Standard)
      assertTrue(bufferObserved)
      assertEquals(2, window)
      assertEquals(1, savedCount)
      assertEquals(AutoCameraPhase.Passed, coordinator.state.value.phase)
      assertEquals(SelfTestStep.Complete, coordinator.state.value.step)
      assertTrue(coordinator.state.value.lookingPassed)
      assertTrue(coordinator.state.value.awayPassed)
      assertFalse(coordinator.state.value.running)
      assertFalse(ownership.isSelfTestActive())
    } finally {
      coordinator.close()
      scope.cancel()
    }
  }

  @Test
  fun busyCameraOrRevokedPermissionStopsImmediatelyOnFirstWindowWithoutOpeningCamera() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val ownership = CaptureOwnershipCoordinator()
    var captureCalls = 0
    val busyCoordinator = SelfTestCoordinator(
      scope = scope,
      frameSource = object : FrameSource {
        override suspend fun capture(plan: CapturePlan, onFrame: (ImageProxy) -> Boolean): CaptureOutcome {
          captureCalls++
          return CaptureOutcome.Completed
        }
        override fun close() = Unit
      },
      classifier = object : FrameClassifier {
        override suspend fun classify(image: ImageProxy, sensitivity: Sensitivity) = FrameVerdict.Looking
        override fun close() = Unit
      },
      savePassed = {},
      clock = { 1_000L },
      ownership = ownership,
      cameraAvailabilityProbe = { CameraAvailabilityStatus.Busy },
      delayFn = {},
    )
    try {
      busyCoordinator.begin()
      busyCoordinator.capture(Sensitivity.Standard)
      assertEquals(0, captureCalls)
      assertEquals(AutoCameraPhase.Blocked, busyCoordinator.state.value.phase)
      assertEquals(CameraBlockReason.CameraInUse, busyCoordinator.state.value.blockReason)
      assertFalse(ownership.isSelfTestActive())
    } finally {
      busyCoordinator.close()
    }

    val deniedCoordinator = SelfTestCoordinator(
      scope = scope,
      frameSource = object : FrameSource {
        override suspend fun capture(plan: CapturePlan, onFrame: (ImageProxy) -> Boolean): CaptureOutcome {
          captureCalls++
          return CaptureOutcome.Completed
        }
        override fun close() = Unit
      },
      classifier = object : FrameClassifier {
        override suspend fun classify(image: ImageProxy, sensitivity: Sensitivity) = FrameVerdict.Looking
        override fun close() = Unit
      },
      savePassed = {},
      clock = { 1_000L },
      ownership = ownership,
      cameraPermissionChecker = { false },
      delayFn = {},
    )
    try {
      deniedCoordinator.begin()
      deniedCoordinator.capture(Sensitivity.Standard)
      assertEquals(0, captureCalls)
      assertEquals(CameraBlockReason.PermissionDenied, deniedCoordinator.state.value.blockReason)
    } finally {
      deniedCoordinator.close()
      scope.cancel()
    }
  }

  @Test
  fun exhaustedAwayStagePreservesLookingPassAndRetriesOnlySecondStage() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val ownership = CaptureOwnershipCoordinator()
    var window = 0
    val coordinator = SelfTestCoordinator(
      scope = scope,
      frameSource = object : FrameSource {
        override suspend fun capture(plan: CapturePlan, onFrame: (ImageProxy) -> Boolean): CaptureOutcome {
          window++
          repeat(2) { onFrame(image()) }
          return CaptureOutcome.Completed
        }
        override fun close() = Unit
      },
      classifier = object : FrameClassifier {
        override suspend fun classify(image: ImageProxy, sensitivity: Sensitivity): FrameVerdict = when (window) {
          1 -> FrameVerdict.Looking
          2, 3, 4 -> FrameVerdict.Looking
          else -> FrameVerdict.NotLooking(FrameVerdict.Reason.HeadTurned)
        }
        override fun close() = Unit
      },
      savePassed = {},
      clock = { 1_000L },
      ownership = ownership,
      delayFn = {},
    )
    try {
      coordinator.begin()
      coordinator.capture(Sensitivity.Standard)
      assertEquals(4, window)
      assertEquals(AutoCameraPhase.Exhausted, coordinator.state.value.phase)
      assertTrue(coordinator.state.value.lookingPassed)
      assertFalse(coordinator.state.value.awayPassed)
      assertFalse(ownership.isSelfTestActive())

      // 重试这一步直接从第 2 段开始，1 窗通过。
      coordinator.capture(Sensitivity.Standard)
      assertEquals(5, window)
      assertEquals(AutoCameraPhase.Passed, coordinator.state.value.phase)
      assertTrue(coordinator.state.value.awayPassed)
    } finally {
      coordinator.close()
      scope.cancel()
    }
  }

  @Test
  fun pauseCancelsAndDropsLateResultAndResetsUnfinishedWhileAlreadyPassedStaysReusable() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val ownership = CaptureOwnershipCoordinator()
    lateinit var pending: Continuation<Unit>
    var captureCalls = 0
    val coordinator = SelfTestCoordinator(
      scope = scope,
      frameSource = object : FrameSource {
        override suspend fun capture(plan: CapturePlan, onFrame: (ImageProxy) -> Boolean): CaptureOutcome {
          captureCalls++
          suspendCoroutine { pending = it }
          repeat(2) { onFrame(image()) }
          return CaptureOutcome.Completed
        }
        override fun close() = Unit
      },
      classifier = object : FrameClassifier {
        override suspend fun classify(image: ImageProxy, sensitivity: Sensitivity) = FrameVerdict.Looking
        override fun close() = Unit
      },
      savePassed = {},
      clock = { 1_000L },
      ownership = ownership,
      delayFn = {},
    )
    try {
      coordinator.begin()
      coordinator.capture(Sensitivity.Standard)
      assertTrue(coordinator.state.value.running)
      assertTrue(ownership.isSelfTestActive())

      coordinator.pause()
      assertFalse(coordinator.state.value.running)
      assertFalse(ownership.isSelfTestActive())
      assertEquals(AutoCameraPhase.Idle, coordinator.state.value.phase)

      // 迟到采样恢复后绝不能推进状态。
      pending.resume(Unit)
      assertEquals(AutoCameraPhase.Idle, coordinator.state.value.phase)
      assertFalse(coordinator.state.value.lookingPassed)

      // resume 不自动开摄。
      coordinator.resume()
      assertEquals(1, captureCalls)

      // 已完整通过的记录可直接复用，不再开摄。
      coordinator.begin(alreadyPassed = true)
      assertEquals(AutoCameraPhase.Passed, coordinator.state.value.phase)
      coordinator.capture(Sensitivity.Standard)
      assertEquals(1, captureCalls)
    } finally {
      coordinator.close()
      scope.cancel()
    }
  }

  @Test
  fun failedSaveDoesNotMarkPassedAndAllowsRetry() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    var saves = 0
    var window = 0
    val coordinator = SelfTestCoordinator(
      scope = scope,
      frameSource = object : FrameSource {
        override suspend fun capture(plan: CapturePlan, onFrame: (ImageProxy) -> Boolean): CaptureOutcome {
          window++
          repeat(2) { onFrame(image()) }
          return CaptureOutcome.Completed
        }
        override fun close() = Unit
      },
      classifier = object : FrameClassifier {
        override suspend fun classify(image: ImageProxy, sensitivity: Sensitivity): FrameVerdict =
          if (window == 1) FrameVerdict.Looking else FrameVerdict.NotLooking(FrameVerdict.Reason.HeadTurned)
        override fun close() = Unit
      },
      savePassed = {
        if (saves++ == 0) throw IllegalStateException("disk error")
      },
      clock = { 1_000L },
      delayFn = {},
    )
    try {
      coordinator.begin()
      coordinator.capture(Sensitivity.Standard)
      assertEquals(AutoCameraPhase.Blocked, coordinator.state.value.phase)
      assertEquals(CameraBlockReason.SaveFailed, coordinator.state.value.blockReason)
      assertTrue(coordinator.state.value.lookingPassed)
      assertFalse(coordinator.state.value.awayPassed)

      coordinator.capture(Sensitivity.Standard)
      assertEquals(AutoCameraPhase.Passed, coordinator.state.value.phase)
      assertEquals(2, saves)
    } finally {
      coordinator.close()
      scope.cancel()
    }
  }

  @Test
  fun explicitCameraInUseAbortFromFrameSourceStopsImmediatelyOnFirstWindow() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    var windows = 0
    val coordinator = SelfTestCoordinator(
      scope = scope,
      frameSource = object : FrameSource {
        override suspend fun capture(plan: CapturePlan, onFrame: (ImageProxy) -> Boolean): CaptureOutcome {
          windows++
          return CaptureOutcome.Aborted(AbortReason.CameraInUse)
        }
        override fun close() = Unit
      },
      classifier = object : FrameClassifier {
        override suspend fun classify(image: ImageProxy, sensitivity: Sensitivity) = FrameVerdict.Looking
        override fun close() = Unit
      },
      savePassed = {},
      clock = { 1_000L },
      delayFn = {},
    )
    try {
      coordinator.begin()
      coordinator.capture(Sensitivity.Standard)
      assertEquals(1, windows)
      assertEquals(AutoCameraPhase.Blocked, coordinator.state.value.phase)
      assertEquals(CameraBlockReason.CameraInUse, coordinator.state.value.blockReason)
    } finally {
      coordinator.close()
      scope.cancel()
    }
  }

  @Test
  fun closingOldCoordinatorDoesNotReleaseNewCoordinatorsLease() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val ownership = CaptureOwnershipCoordinator()
    val gate = CompletableDeferred<Unit>()
    val source = object : FrameSource {
      override suspend fun capture(plan: CapturePlan, onFrame: (ImageProxy) -> Boolean): CaptureOutcome {
        gate.await()
        return CaptureOutcome.Completed
      }
      override fun close() = Unit
    }
    val classifier = object : FrameClassifier {
      override suspend fun classify(image: ImageProxy, sensitivity: Sensitivity) = FrameVerdict.Looking
      override fun close() = Unit
    }
    val old = SelfTestCoordinator(scope, source, classifier, {}, { 1_000L }, ownership, delayFn = {})
    val next = SelfTestCoordinator(scope, source, classifier, {}, { 1_000L }, ownership, delayFn = {})
    try {
      old.begin()
      old.capture(Sensitivity.Standard)
      next.begin()
      next.capture(Sensitivity.Standard)
      old.close()
      assertTrue(ownership.isSelfTestActive())
      next.cancel()
      assertFalse(ownership.isSelfTestActive())
    } finally {
      gate.complete(Unit)
      old.close()
      next.close()
      scope.cancel()
    }
  }

  @Test
  fun ownCameraDelayedCloseAfterWindowOneDoesNotCauseFalseCameraInUseOnWindowTwo() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val ownership = CaptureOwnershipCoordinator()
    var now = 10_000L
    var windows = 0
    var probeCalls = 0
    val coordinator = SelfTestCoordinator(
      scope = scope,
      frameSource = object : FrameSource {
        override suspend fun capture(plan: CapturePlan, onFrame: (ImageProxy) -> Boolean): CaptureOutcome {
          windows++
          now += 400L
          repeat(2) { onFrame(image()) }
          return CaptureOutcome.Completed
        }
        override fun close() = Unit
      },
      classifier = object : FrameClassifier {
        override suspend fun classify(image: ImageProxy, sensitivity: Sensitivity): FrameVerdict =
          if (windows < 2) FrameVerdict.NotLooking(FrameVerdict.Reason.NoFace) else FrameVerdict.Looking
        override fun close() = Unit
      },
      savePassed = {},
      clock = { now },
      ownership = ownership,
      // 模拟 CameraX camera-pipe 在第 1 窗解绑后 1000ms 内仍持有底层设备，导致系统 AvailabilityCallback 报 Busy。
      cameraAvailabilityProbe = {
        probeCalls++
        if (windows > 0) CameraAvailabilityStatus.Busy else CameraAvailabilityStatus.Available
      },
      delayFn = { ms -> now += ms },
    )
    try {
      coordinator.begin()
      coordinator.capture(Sensitivity.Standard)
      // 第 1 窗未命中后，第 2 窗绝不能因自身延迟关闭缓存误报 CameraInUse，应继续运行到耗尽/通过。
      assertTrue(windows >= 2, "expected window 2 to run instead of false CameraInUse, actual windows=$windows")
      assertEquals(1, probeCalls)
      assertTrue(coordinator.state.value.blockReason != CameraBlockReason.CameraInUse)
    } finally {
      coordinator.close()
      scope.cancel()
    }
  }

  @Test
  fun stopAndRecheckAfterPassRemainStartableWithoutRestartingApp() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val ownership = CaptureOwnershipCoordinator()
    var window = 0
    var savedCount = 0
    val coordinator = SelfTestCoordinator(
      scope = scope,
      frameSource = object : FrameSource {
        override suspend fun capture(plan: CapturePlan, onFrame: (ImageProxy) -> Boolean): CaptureOutcome {
          window++
          repeat(2) { onFrame(image()) }
          return CaptureOutcome.Completed
        }
        override fun close() = Unit
      },
      classifier = object : FrameClassifier {
        override suspend fun classify(image: ImageProxy, sensitivity: Sensitivity): FrameVerdict =
          if (window % 2 == 1) FrameVerdict.Looking else FrameVerdict.NotLooking(FrameVerdict.Reason.HeadTurned)
        override fun close() = Unit
      },
      savePassed = { savedCount++ },
      clock = { 1_000L },
      ownership = ownership,
      delayFn = {},
    )
    try {
      // 用户在向导中点过「停止 / 返回」触发 cancel() 后，仍在向导内再次点「开始检测」必须可立即启动。
      coordinator.begin()
      coordinator.cancel()
      coordinator.capture(Sensitivity.Standard)
      assertEquals(AutoCameraPhase.Passed, coordinator.state.value.phase)
      assertEquals(2, window)
      assertEquals(1, savedCount)

      // 已通过后点「重新检测」（begin(alreadyPassed = false)）必须回到待开始态并允许再次完整检测。
      coordinator.begin(alreadyPassed = false)
      assertEquals(AutoCameraPhase.Idle, coordinator.state.value.phase)
      coordinator.capture(Sensitivity.Standard)
      assertEquals(AutoCameraPhase.Passed, coordinator.state.value.phase)
      assertEquals(4, window)
      assertEquals(2, savedCount)
    } finally {
      coordinator.close()
      scope.cancel()
    }
  }

  @Test
  fun continuousGuidedSessionCompletesLookingBufferAndAwayInSingleCameraBind() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val ownership = CaptureOwnershipCoordinator()
    var now = 1_000L
    var bindCalls = 0
    var savedCount = 0
    var frameIndex = 0
    val coordinator = SelfTestCoordinator(
      scope = scope,
      frameSource = object : FrameSource {
        override suspend fun capture(plan: CapturePlan, onFrame: (ImageProxy) -> Boolean): CaptureOutcome {
          bindCalls++
          // 模拟单一 CameraX 绑定会话内的连续帧流：前 2 帧正视、缓冲期内 2 帧忽略、缓冲后 2 帧转头。
          while (frameIndex < 10) {
            frameIndex++
            now += 500L
            if (!onFrame(image())) break
          }
          return CaptureOutcome.Completed
        }
        override fun close() = Unit
      },
      classifier = object : FrameClassifier {
        override suspend fun classify(image: ImageProxy, sensitivity: Sensitivity): FrameVerdict =
          if (frameIndex <= 4) FrameVerdict.Looking else FrameVerdict.NotLooking(FrameVerdict.Reason.HeadTurned)
        override fun close() = Unit
      },
      savePassed = { savedCount++ },
      clock = { now },
      ownership = ownership,
      delayFn = {},
      transitionBufferMs = 1_000L,
      continuousGuidedSession = true,
    )
    try {
      coordinator.begin()
      coordinator.capture(Sensitivity.Standard)
      // 单次绑定完成两段检测，避免窗口切换导致的预览黑屏闪烁，且通过后立即释放租约。
      assertEquals(1, bindCalls)
      assertEquals(1, savedCount)
      assertEquals(AutoCameraPhase.Passed, coordinator.state.value.phase)
      assertTrue(coordinator.state.value.lookingPassed)
      assertTrue(coordinator.state.value.awayPassed)
      assertFalse(coordinator.state.value.running)
      assertFalse(ownership.isSelfTestActive())
    } finally {
      coordinator.close()
      scope.cancel()
    }
  }

  @Test
  fun continuousGuidedSessionGivesUserEnoughReactionTimeToTurnHeadBeforeExhausting() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val ownership = CaptureOwnershipCoordinator()
    var now = 1_000L
    var savedCount = 0
    val coordinator = SelfTestCoordinator(
      scope = scope,
      frameSource = object : FrameSource {
        override suspend fun capture(plan: CapturePlan, onFrame: (ImageProxy) -> Boolean): CaptureOutcome {
          // 模拟连续实时预览流（每 250ms 一帧，最长跑 12 秒）。
          repeat(48) {
            now += 250L
            if (!onFrame(image())) return CaptureOutcome.Completed
          }
          return CaptureOutcome.Completed
        }
        override fun close() = Unit
      },
      classifier = object : FrameClassifier {
        override suspend fun classify(image: ImageProxy, sensitivity: Sensitivity): FrameVerdict =
          // 用户在正视通过后继续看屏幕读提示约 5 秒（直到 t = 7500ms），随后自然转头。
          if (now < 7_500L) FrameVerdict.Looking else FrameVerdict.NotLooking(FrameVerdict.Reason.HeadTurned)
        override fun close() = Unit
      },
      savePassed = { savedCount++ },
      clock = { now },
      ownership = ownership,
      delayFn = {},
      continuousGuidedSession = true,
    )
    try {
      coordinator.begin()
      coordinator.capture(Sensitivity.Standard)
      // 连续引导模式应按时间预算等待用户反应与转头，不得因 3 窗硬上限在 ~3.5 秒内过早判定失败。
      assertEquals(AutoCameraPhase.Passed, coordinator.state.value.phase)
      assertEquals(1, savedCount)
      assertFalse(ownership.isSelfTestActive())
    } finally {
      coordinator.close()
      scope.cancel()
    }
  }

  private fun image() = Proxy.newProxyInstance(
    ImageProxy::class.java.classLoader,
    arrayOf(ImageProxy::class.java),
  ) { _, _, _ -> null } as ImageProxy

  @Test
  fun lateFrameClassificationAfterPauseCannotOverwriteIdleOrDeadlockRestart() {
    val scope = CoroutineScope(SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
    val analyzerExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    val ownership = CaptureOwnershipCoordinator()
    val enteredClassify = java.util.concurrent.CountDownLatch(1)
    val releaseClassify = java.util.concurrent.CountDownLatch(1)
    val frameFinished = java.util.concurrent.CountDownLatch(1)
    val captureCalls = java.util.concurrent.atomic.AtomicInteger(0)
    var now = 1_000L

    val coordinator = SelfTestCoordinator(
      scope = scope,
      frameSource = object : FrameSource {
        override suspend fun capture(plan: CapturePlan, onFrame: (ImageProxy) -> Boolean): CaptureOutcome {
          val call = captureCalls.incrementAndGet()
          if (call == 1) {
            analyzerExecutor.execute {
              try {
                // 先投 1 帧正视，再投第 2 帧在 classify 内挂起模拟主线程并发 pause()。
                now += 300L
                onFrame(image())
                now += 300L
                onFrame(image())
              } finally {
                frameFinished.countDown()
              }
            }
            // 等待取消，期间不提前排空后台 Analyzer 线程以复现真实并发时间窗。
            kotlinx.coroutines.CompletableDeferred<Unit>().await()
          }
          // 第 2 次重启时走正常两段通过路径。
          repeat(6) { index ->
            now += 600L
            if (!onFrame(image())) return CaptureOutcome.Completed
            if (index == 1) now += 1_200L
          }
          return CaptureOutcome.Completed
        }
        override fun close() = Unit
      },
      classifier = object : FrameClassifier {
        private val firstRunCalls = java.util.concurrent.atomic.AtomicInteger(0)
        override suspend fun classify(image: ImageProxy, sensitivity: Sensitivity): FrameVerdict {
          if (captureCalls.get() == 1) {
            if (firstRunCalls.incrementAndGet() == 2) {
              enteredClassify.countDown()
              releaseClassify.await(3, java.util.concurrent.TimeUnit.SECONDS)
            }
            return FrameVerdict.Looking
          }
          return if (now < 4_000L) {
            FrameVerdict.Looking
          } else {
            FrameVerdict.NotLooking(FrameVerdict.Reason.HeadTurned)
          }
        }
        override fun close() = Unit
      },
      savePassed = {},
      clock = { now },
      ownership = ownership,
      delayFn = {},
      transitionBufferMs = 1_000L,
      continuousGuidedSession = true,
    )
    try {
      coordinator.begin()
      coordinator.capture(Sensitivity.Standard)
      assertTrue(enteredClassify.await(3, java.util.concurrent.TimeUnit.SECONDS))

      // 在后台 Analyzer 线程正阻塞于 classify() 时，主线程触发锁屏/切后台 pause()。
      coordinator.pause()
      releaseClassify.countDown()
      assertTrue(frameFinished.await(3, java.util.concurrent.TimeUnit.SECONDS))

      // 迟到推理结果绝不可把状态回写为 running=true 或 TransitionBuffer。
      assertEquals(AutoCameraPhase.Idle, coordinator.state.value.phase)
      assertFalse(coordinator.state.value.running)
      assertFalse(ownership.isSelfTestActive())

      // 回到前台后再次点击「开始检测」必须可正常重新启动，不被残留 running=true 锁死。
      coordinator.resume()
      coordinator.capture(Sensitivity.Standard)
      val deadline = System.currentTimeMillis() + 3_000L
      while (System.currentTimeMillis() < deadline && coordinator.state.value.phase != AutoCameraPhase.Passed) {
        Thread.sleep(20L)
      }
      assertEquals(AutoCameraPhase.Passed, coordinator.state.value.phase)
      assertEquals(2, captureCalls.get())
    } finally {
      releaseClassify.countDown()
      coordinator.close()
      scope.cancel()
      analyzerExecutor.shutdownNow()
    }
  }

  @Test
  fun retestWaitsForBackgroundServiceHandoffWithoutFalseCameraInUse() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val ownership = CaptureOwnershipCoordinator()
    val cleanupStarted = CompletableDeferred<Unit>()
    val cleanupGate = CompletableDeferred<Unit>()
    val events = mutableListOf<String>()
    var serviceReleased = false
    var now = 1_000L

    // 模拟后台服务正在进行前摄采样，收到自检取消后在 finally 中执行 CameraX 解绑排空。
    val serviceJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
      ownership.capture {
        try {
          CompletableDeferred<Unit>().await()
        } finally {
          withContext(NonCancellable) {
            events += "service_unbind"
            cleanupStarted.complete(Unit)
            cleanupGate.await()
            serviceReleased = true
            events += "service_drained"
          }
        }
      }
    }

    val coordinator = SelfTestCoordinator(
      scope = scope,
      frameSource = object : FrameSource {
        override suspend fun capture(plan: CapturePlan, onFrame: (ImageProxy) -> Boolean): CaptureOutcome {
          events += "selftest_bind"
          assertTrue(serviceReleased, "自检必须在后台服务完成解绑排空后才可绑定相机")
          repeat(2) {
            assertTrue(onFrame(image()))
            now += 100L
          }
          now += 1_200L
          repeat(2) { onFrame(image()) }
          return CaptureOutcome.Completed
        }
        override fun close() = Unit
      },
      classifier = object : FrameClassifier {
        override suspend fun classify(image: ImageProxy, sensitivity: Sensitivity): FrameVerdict =
          if (now < 2_000L) FrameVerdict.Looking else FrameVerdict.NotLooking(FrameVerdict.Reason.HeadTurned)
        override fun close() = Unit
      },
      savePassed = {},
      clock = { now },
      ownership = ownership,
      // 模拟后台采集解绑期间与解绑后 ~1000ms camera-pipe 延迟关闭期均报 Busy。
      cameraAvailabilityProbe = {
        events += "probe"
        CameraAvailabilityStatus.Busy
      },
      delayFn = {},
      transitionBufferMs = 1_000L,
      continuousGuidedSession = true,
    )
    try {
      coordinator.begin()
      coordinator.capture(Sensitivity.Standard)
      assertTrue(cleanupStarted.isCompleted, "claimSelfTest 应已取消在途后台采集")
      assertEquals(
        AutoCameraPhase.CheckingLooking,
        coordinator.state.value.phase,
        "后台采集尚未排空前，自检不得提前触发可用性探测并误报 CameraInUse",
      )
      assertTrue("probe" !in events, "后台交接完成前不得执行可用性探测")
      assertTrue("selftest_bind" !in events)

      // 放行后台排空：自检在交接完成后识别本进程刚释放的宽限期，跳过误报 Busy 并顺利通过。
      cleanupGate.complete(Unit)
      assertEquals(AutoCameraPhase.Passed, coordinator.state.value.phase)
      assertTrue(coordinator.state.value.blockReason == null)
      assertEquals(listOf("service_unbind", "service_drained", "selftest_bind"), events)
    } finally {
      cleanupGate.complete(Unit)
      serviceJob.cancel()
      coordinator.close()
      scope.cancel()
    }
  }

  @Test
  fun retestShortlyAfterBackgroundServiceReleaseSkipsFalseCameraInUse() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val ownership = CaptureOwnershipCoordinator()
    var now = 1_000L

    // 后台服务刚完成一次采集并释放相机，此时 CameraX camera-pipe 仍可能在 1000ms 内令系统报 Busy。
    runBlocking {
      assertEquals(true, ownership.capture { true })
    }

    var probeCalls = 0
    val coordinator = SelfTestCoordinator(
      scope = scope,
      frameSource = object : FrameSource {
        override suspend fun capture(plan: CapturePlan, onFrame: (ImageProxy) -> Boolean): CaptureOutcome {
          repeat(2) {
            assertTrue(onFrame(image()))
            now += 100L
          }
          now += 1_200L
          repeat(2) { onFrame(image()) }
          return CaptureOutcome.Completed
        }
        override fun close() = Unit
      },
      classifier = object : FrameClassifier {
        override suspend fun classify(image: ImageProxy, sensitivity: Sensitivity): FrameVerdict =
          if (now < 2_000L) FrameVerdict.Looking else FrameVerdict.NotLooking(FrameVerdict.Reason.HeadTurned)
        override fun close() = Unit
      },
      savePassed = {},
      clock = { now },
      ownership = ownership,
      cameraAvailabilityProbe = {
        probeCalls++
        CameraAvailabilityStatus.Busy
      },
      delayFn = {},
      transitionBufferMs = 1_000L,
      continuousGuidedSession = true,
    )
    try {
      coordinator.begin()
      coordinator.capture(Sensitivity.Standard)
      assertEquals(AutoCameraPhase.Passed, coordinator.state.value.phase)
      assertEquals(0, probeCalls, "后台服务刚释放相机处于宽限期内时应跳过前置可用性探针以防误报")
    } finally {
      coordinator.close()
      scope.cancel()
    }
  }

  @Test
  fun externalBusyStillBlocksAfterReleaseGraceExpiresAndRetryIsNotBypassed() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    var now = 1_000L
    val ownership = CaptureOwnershipCoordinator(clock = { now })

    // 后台服务在 1000ms 完成采集并释放，随后推进超过 1500ms 宽限期。
    runBlocking {
      assertEquals(true, ownership.capture { true })
    }
    now = 3_000L

    var probeCalls = 0
    var captureCalls = 0
    val coordinator = SelfTestCoordinator(
      scope = scope,
      frameSource = object : FrameSource {
        override suspend fun capture(plan: CapturePlan, onFrame: (ImageProxy) -> Boolean): CaptureOutcome {
          captureCalls++
          return CaptureOutcome.Completed
        }
        override fun close() = Unit
      },
      classifier = object : FrameClassifier {
        override suspend fun classify(image: ImageProxy, sensitivity: Sensitivity): FrameVerdict = FrameVerdict.Looking
        override fun close() = Unit
      },
      savePassed = {},
      clock = { now },
      ownership = ownership,
      cameraAvailabilityProbe = {
        probeCalls++
        CameraAvailabilityStatus.Busy
      },
      delayFn = {},
      continuousGuidedSession = true,
    )
    try {
      coordinator.begin()
      coordinator.capture(Sensitivity.Standard)
      assertEquals(1, probeCalls)
      assertEquals(0, captureCalls)
      assertEquals(CameraBlockReason.CameraInUse, coordinator.state.value.blockReason)

      // 被外部占用阻断后立刻重试，不得误将上次拦截计作本进程释放而跳过探针。
      coordinator.capture(Sensitivity.Standard)
      assertEquals(2, probeCalls)
      assertEquals(0, captureCalls)
      assertEquals(CameraBlockReason.CameraInUse, coordinator.state.value.blockReason)
    } finally {
      coordinator.close()
      scope.cancel()
    }
  }
}
