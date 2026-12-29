package cn.rainafter.app.gazekeep.engine.gate

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import cn.rainafter.app.gazekeep.core.diagnostic.CameraAvailabilityStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

internal object CameraAvailabilityEvaluator {
  fun evaluate(
    frontIds: List<String>,
    cameraIds: List<String>,
    available: Map<String, Boolean>,
  ): CameraAvailabilityStatus {
    if (frontIds.isEmpty()) return CameraAvailabilityStatus.Unknown
    if (cameraIds.any { available[it] == false } || frontIds.any { available[it] == false }) {
      return CameraAvailabilityStatus.Busy
    }
    if (frontIds.any { available[it] == true } && cameraIds.all { available[it] == true }) {
      return CameraAvailabilityStatus.Available
    }
    return CameraAvailabilityStatus.Unknown
  }
}

internal interface CameraAvailabilityObserver {
  fun frontCameraIds(): List<String>
  fun allCameraIds(): List<String>
  fun register(onAvailable: (String) -> Unit, onUnavailable: (String) -> Unit): AutoCloseable
}

internal fun resolveFrontCameraIds(cameraIds: List<String>, lensFacingReader: (String) -> Int?): List<String> =
  cameraIds.filter { id ->
    runCatching { lensFacingReader(id) }.getOrNull() == CameraCharacteristics.LENS_FACING_FRONT
  }

private class AndroidCameraAvailabilityObserver(context: Context) : CameraAvailabilityObserver {
  private val cameras = context.getSystemService(CameraManager::class.java)
  private val allIds = runCatching { cameras?.cameraIdList?.toList().orEmpty() }.getOrDefault(emptyList())
  private val frontIds = resolveFrontCameraIds(allIds) { id ->
    cameras?.getCameraCharacteristics(id)?.get(CameraCharacteristics.LENS_FACING)
  }

  override fun frontCameraIds(): List<String> = frontIds
  override fun allCameraIds(): List<String> = allIds

  override fun register(onAvailable: (String) -> Unit, onUnavailable: (String) -> Unit): AutoCloseable {
    val manager = cameras ?: return AutoCloseable {}
    val callback = object : CameraManager.AvailabilityCallback() {
      override fun onCameraAvailable(cameraId: String) = onAvailable(cameraId)
      override fun onCameraUnavailable(cameraId: String) = onUnavailable(cameraId)
    }
    manager.registerAvailabilityCallback(callback, Handler(Looper.getMainLooper()))
    return AutoCloseable { runCatching { manager.unregisterAvailabilityCallback(callback) } }
  }
}

/** 仅通过 AvailabilityCallback 瞬时探测可用性，严禁打开相机或触发隐私指示器。 */
class CameraAvailabilityProbe internal constructor(private val observer: CameraAvailabilityObserver) {
  constructor(context: Context) : this(AndroidCameraAvailabilityObserver(context))

  suspend fun probe(timeoutMs: Long = DEFAULT_PROBE_TIMEOUT_MS): CameraAvailabilityStatus {
    var handle: AutoCloseable? = null
    return try {
      val frontIds = observer.frontCameraIds()
      if (frontIds.isEmpty()) return CameraAvailabilityStatus.Unknown
      val cameraIds = observer.allCameraIds()
      val available = ConcurrentHashMap<String, Boolean>()
      val settled = CompletableDeferred<CameraAvailabilityStatus>()

      fun onUpdate(cameraId: String, state: Boolean) {
        available[cameraId] = state
        val result = CameraAvailabilityEvaluator.evaluate(frontIds, cameraIds, available)
        if (result != CameraAvailabilityStatus.Unknown) {
          settled.complete(result)
        }
      }

      handle = observer.register(
        onAvailable = { id -> onUpdate(id, true) },
        onUnavailable = { id -> onUpdate(id, false) },
      )
      withTimeoutOrNull(timeoutMs) { settled.await() }
        ?: CameraAvailabilityEvaluator.evaluate(frontIds, cameraIds, available)
    } catch (error: CancellationException) {
      throw error
    } catch (_: Exception) {
      CameraAvailabilityStatus.Unknown
    } finally {
      runCatching { handle?.close() }
    }
  }

  companion object {
    const val DEFAULT_PROBE_TIMEOUT_MS: Long = 300L
  }
}
