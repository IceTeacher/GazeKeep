package cn.rainafter.app.gazekeep.engine.camera

import androidx.camera.core.CameraState
import androidx.camera.lifecycle.ProcessCameraProvider
import cn.rainafter.app.gazekeep.core.engine.AbortReason
import cn.rainafter.app.gazekeep.core.engine.CapturePlan
import cn.rainafter.app.gazekeep.core.model.Sensitivity
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CameraStateMappingTest {
  @Test
  fun frameSourceMapsProviderExecutionExceptionAndClearsStuckFutureOnTimeout() {
    var factoryCalls = 0
    val source = CameraXFrameSource(
      providerFactory = {
        factoryCalls++
        when (factoryCalls) {
          1 -> failedFuture(SecurityException("camera permission revoked"))
          2 -> neverCompletingFuture()
          else -> failedFuture(IllegalStateException("camera init failed"))
        }
      },
      clock = { 1_000L },
      mainDispatcher = Dispatchers.Unconfined,
    )
    try {
      // 构造阶段（App 首次启动、尚未授权相机前）绝不可提前调用 ProcessCameraProvider.getInstance。
      assertEquals(0, factoryCalls)

      val plan = CapturePlan(abortAtUptime = 2_600L, sensitivity = Sensitivity.Standard)
      val timeoutPlan = CapturePlan(abortAtUptime = 1_120L, sensitivity = Sensitivity.Standard)
      // 1. ExecutionException(SecurityException) 必须映射为 PermissionLost 而非抛出逃逸。
      assertEquals(
        CaptureOutcome.Aborted(AbortReason.PermissionLost),
        runBlocking { source.capture(plan) { true } },
      )
      assertEquals(1, factoryCalls)

      // 2. Provider 初始化挂死触发超时后必须清缓存，不能永久复用挂死 Future。
      assertEquals(
        CaptureOutcome.Aborted(AbortReason.Deadline),
        runBlocking { source.capture(timeoutPlan) { true } },
      )
      assertEquals(2, factoryCalls)

      // 3. 下一轮重新调用 providerFactory，且普通异常映射为 Error。
      assertEquals(
        CaptureOutcome.Aborted(AbortReason.Error),
        runBlocking { source.capture(plan) { true } },
      )
      assertEquals(3, factoryCalls)
    } finally {
      source.close()
    }
  }

  private fun failedFuture(cause: Throwable): ListenableFuture<ProcessCameraProvider> =
    object : ListenableFuture<ProcessCameraProvider> {
      override fun cancel(mayInterruptIfRunning: Boolean) = false
      override fun isCancelled() = false
      override fun isDone() = true
      override fun get(): ProcessCameraProvider = throw ExecutionException(cause)
      override fun get(timeout: Long, unit: TimeUnit): ProcessCameraProvider = throw ExecutionException(cause)
      override fun addListener(listener: Runnable, executor: Executor) = executor.execute(listener)
    }

  private fun neverCompletingFuture(): ListenableFuture<ProcessCameraProvider> =
    object : ListenableFuture<ProcessCameraProvider> {
      override fun cancel(mayInterruptIfRunning: Boolean) = false
      override fun isCancelled() = false
      override fun isDone() = false
      override fun get(): ProcessCameraProvider = error("never completes")
      override fun get(timeout: Long, unit: TimeUnit): ProcessCameraProvider = error("never completes")
      override fun addListener(listener: Runnable, executor: Executor) = Unit
    }

  @Test
  fun mapsExplicitCameraStateBlockingErrors() {
    assertEquals(AbortReason.CameraInUse, mapCameraStateError(CameraState.ERROR_CAMERA_IN_USE))
    assertEquals(AbortReason.CameraInUse, mapCameraStateError(CameraState.ERROR_MAX_CAMERAS_IN_USE))
    assertEquals(AbortReason.CameraDisabled, mapCameraStateError(CameraState.ERROR_CAMERA_DISABLED))
    assertEquals(AbortReason.CameraDisabled, mapCameraStateError(CameraState.ERROR_DO_NOT_DISTURB_MODE_ENABLED))
    assertEquals(AbortReason.Error, mapCameraStateError(CameraState.ERROR_CAMERA_FATAL_ERROR))
    assertEquals(AbortReason.Error, mapCameraStateError(CameraState.ERROR_STREAM_CONFIG))
    assertNull(mapCameraStateError(CameraState.ERROR_OTHER_RECOVERABLE_ERROR))
  }

  @Test
  fun mapsSecurityExceptionOnBindToPermissionLost() {
    assertEquals(AbortReason.PermissionLost, mapBindException(SecurityException("camera denied")))
    assertEquals(AbortReason.Error, mapBindException(IllegalStateException("camera init failed")))
  }

  @Test
  fun ignoresInitialStickyClosedCameraStateErrorButAcceptsLiveErrors() {
    val closedWithError = CameraState.create(
      CameraState.Type.CLOSED,
      CameraState.StateError.create(CameraState.ERROR_CAMERA_IN_USE),
    )
    val openingWithError = CameraState.create(
      CameraState.Type.OPENING,
      CameraState.StateError.create(CameraState.ERROR_CAMERA_IN_USE),
    )
    assertTrue(shouldIgnoreStickyCameraState(attached = false, state = closedWithError))
    assertFalse(shouldIgnoreStickyCameraState(attached = true, state = closedWithError))
    assertFalse(shouldIgnoreStickyCameraState(attached = false, state = openingWithError))
  }
}
