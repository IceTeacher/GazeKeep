package cn.rainafter.app.gazekeep.engine.gate

import android.app.KeyguardManager
import android.content.Context
import android.media.AudioManager
import android.os.PowerManager
import cn.rainafter.app.gazekeep.core.model.PowerConnectionState
import cn.rainafter.app.gazekeep.core.policy.GateInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

interface GateProbe {
  /** 不打开传感器的门控输入；接近、光照与朝下保持 null。 */
  suspend fun collect(): GateInput

  /** 按需补齐传感器读数；只在其余门控已放行时调用，关闭倒扣门控时不打开加速度计。 */
  suspend fun withEnvironment(input: GateInput, includeFaceDown: Boolean = true): GateInput = input
}

fun interface ForegroundAppSource {
  suspend fun currentPackage(): String?
}

/** 门控探测归运行会话所有，不读取窗口内容。 */
class AndroidGateProbe(private val context: Context, private val foreground: ForegroundAppSource) :
  GateProbe,
  AutoCloseable {
  private val environment = EnvironmentMonitor(context)
  private val power = context.getSystemService(PowerManager::class.java)
  private val keyguard = context.getSystemService(KeyguardManager::class.java)
  private val audio = context.getSystemService(AudioManager::class.java)

  override suspend fun collect(): GateInput = withContext(Dispatchers.Default) {
    val powerState = AndroidPowerStateReader.read(context)
    GateInput(
      interactive = power?.isInteractive == true,
      keyguardLocked = keyguard?.isKeyguardLocked == true,
      foregroundPackage = foreground.currentPackage(),
      audioMode = audio?.mode ?: AudioManager.MODE_NORMAL,
      frontCameraAvailable = environment.frontCameraAvailable(),
      proximityNear = null,
      lux = null,
      faceDown = null,
      powerSaveMode = powerState.powerSaveMode == true,
      batteryPercent = powerState.batteryPercent,
      powerConnection = powerState.connection,
    )
  }

  companion object {
    fun currentPowerConnection(context: Context): PowerConnectionState =
      AndroidPowerStateReader.read(context).connection
  }

  override suspend fun withEnvironment(input: GateInput, includeFaceDown: Boolean): GateInput {
    val reading = environment.sample(includeFaceDown = includeFaceDown)
    return input.copy(proximityNear = reading.proximityNear, lux = reading.lux, faceDown = reading.faceDown)
  }

  fun setInteractive(interactive: Boolean) = environment.setInteractive(interactive)
  override fun close() = environment.close()
}
