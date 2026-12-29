package cn.rainafter.app.gazekeep.engine.gate

import cn.rainafter.app.gazekeep.core.diagnostic.CameraAvailabilityStatus
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CameraAvailabilityProbeTest {
  @Test
  fun returnsAvailableWhenAllCamerasReportAvailableWithoutOpeningCamera() = runBlocking {
    var unregistered = false
    val observer = object : CameraAvailabilityObserver {
      override fun frontCameraIds(): List<String> = listOf("1")
      override fun allCameraIds(): List<String> = listOf("0", "1")
      override fun register(onAvailable: (String) -> Unit, onUnavailable: (String) -> Unit): AutoCloseable {
        onAvailable("0")
        onAvailable("1")
        return AutoCloseable { unregistered = true }
      }
    }
    val status = CameraAvailabilityProbe(observer).probe(timeoutMs = 100L)
    assertEquals(CameraAvailabilityStatus.Available, status)
    assertTrue(unregistered)
  }

  @Test
  fun returnsBusyImmediatelyWhenAnyCameraIsUnavailable() = runBlocking {
    var unregistered = false
    val observer = object : CameraAvailabilityObserver {
      override fun frontCameraIds(): List<String> = listOf("1")
      override fun allCameraIds(): List<String> = listOf("0", "1")
      override fun register(onAvailable: (String) -> Unit, onUnavailable: (String) -> Unit): AutoCloseable {
        onUnavailable("1")
        return AutoCloseable { unregistered = true }
      }
    }
    val status = CameraAvailabilityProbe(observer).probe(timeoutMs = 100L)
    assertEquals(CameraAvailabilityStatus.Busy, status)
    assertTrue(unregistered)
  }

  @Test
  fun returnsUnknownOnTimeoutOrMissingFrontCameraAndAlwaysUnregisters() = runBlocking {
    var unregistered = false
    val observer = object : CameraAvailabilityObserver {
      override fun frontCameraIds(): List<String> = listOf("1")
      override fun allCameraIds(): List<String> = listOf("0", "1")
      override fun register(onAvailable: (String) -> Unit, onUnavailable: (String) -> Unit): AutoCloseable {
        onAvailable("0")
        return AutoCloseable { unregistered = true }
      }
    }
    assertEquals(CameraAvailabilityStatus.Unknown, CameraAvailabilityProbe(observer).probe(timeoutMs = 30L))
    assertTrue(unregistered)

    val noFront = object : CameraAvailabilityObserver {
      override fun frontCameraIds(): List<String> = emptyList()
      override fun allCameraIds(): List<String> = listOf("0")
      override fun register(onAvailable: (String) -> Unit, onUnavailable: (String) -> Unit): AutoCloseable =
        error("should not register when no front camera exists")
    }
    assertEquals(CameraAvailabilityStatus.Unknown, CameraAvailabilityProbe(noFront).probe(timeoutMs = 30L))
  }

  @Test
  fun returnsUnknownWhenCameraIdEnumerationThrows() = runBlocking {
    val throwingFront = object : CameraAvailabilityObserver {
      override fun frontCameraIds(): List<String> = throw IllegalStateException("camera service died")
      override fun allCameraIds(): List<String> = listOf("0")
      override fun register(onAvailable: (String) -> Unit, onUnavailable: (String) -> Unit): AutoCloseable =
        AutoCloseable {}
    }
    assertEquals(CameraAvailabilityStatus.Unknown, CameraAvailabilityProbe(throwingFront).probe(timeoutMs = 30L))

    val throwingAll = object : CameraAvailabilityObserver {
      override fun frontCameraIds(): List<String> = listOf("1")
      override fun allCameraIds(): List<String> = throw SecurityException("camera query denied")
      override fun register(onAvailable: (String) -> Unit, onUnavailable: (String) -> Unit): AutoCloseable =
        AutoCloseable {}
    }
    assertEquals(CameraAvailabilityStatus.Unknown, CameraAvailabilityProbe(throwingAll).probe(timeoutMs = 30L))
  }

  @Test
  fun resolveFrontCameraIdsIgnoresSingleAuxiliaryLensFailure() {
    val resolved = resolveFrontCameraIds(listOf("0", "1", "2")) { id ->
      when (id) {
        "0" -> android.hardware.camera2.CameraCharacteristics.LENS_FACING_BACK
        "1" -> android.hardware.camera2.CameraCharacteristics.LENS_FACING_FRONT
        else -> throw IllegalArgumentException("hidden aux camera $id")
      }
    }
    assertEquals(listOf("1"), resolved)
  }
}
