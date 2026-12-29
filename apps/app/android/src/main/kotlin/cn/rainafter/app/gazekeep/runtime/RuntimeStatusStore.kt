package cn.rainafter.app.gazekeep.runtime

import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryRecord
import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryState
import cn.rainafter.app.gazekeep.core.engine.DecisionRecord
import cn.rainafter.app.gazekeep.core.engine.LastOutcome
import cn.rainafter.app.gazekeep.core.engine.toLastOutcome
import cn.rainafter.app.gazekeep.core.model.Attention
import cn.rainafter.app.gazekeep.core.model.BackendId
import cn.rainafter.app.gazekeep.core.model.Readiness
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

data class RuntimeStatus(
  val running: Boolean = false,
  val serviceStartedAtUptime: Long? = null,
  val backend: BackendId? = null,
  val activeDeadlineScreenOffAtUptime: Long? = null,
  val backendReadiness: Map<BackendId, Readiness> = emptyMap(),
  val lastDecision: Attention? = null,
  val lastOutcome: LastOutcome? = null,
  val lastRecord: DecisionRecord? = null,
  val lastRecovery: BackendRecoveryRecord? = null,
  val recoveryStates: Map<BackendId, BackendRecoveryState> = emptyMap(),
  val unexpectedStopDetected: Boolean = false,
  val shizukuReadiness: Readiness? = null,
)

/** 只发布 reducer 的输出与服务生命周期，不能通过此对象驱动决策。 */
object RuntimeStatusStore {
  @Volatile var intentionalStop: Boolean = false

  @Volatile private var recoveryRetryHandler: (() -> Boolean)? = null

  @Volatile private var backendSyncHandler: (() -> Boolean)? = null

  private val nextRecordId = AtomicLong(0L)
  private val mutableStatus = MutableStateFlow(RuntimeStatus())
  val status = mutableStatus.asStateFlow()
  private val mutableDecisionEvents = MutableSharedFlow<DecisionRecord>(extraBufferCapacity = 16)
  val decisionEvents: SharedFlow<DecisionRecord> = mutableDecisionEvents.asSharedFlow()

  fun currentRecordId(): Long = nextRecordId.get()

  fun publish(status: RuntimeStatus) {
    mutableStatus.value = status
  }

  fun updateRunning(
    running: Boolean,
    backend: BackendId?,
    startedAtUptime: Long? = null,
    activeDeadlineScreenOffAtUptime: Long? = null,
  ) {
    mutableStatus.update {
      if (running) {
        it.copy(
          running = true,
          serviceStartedAtUptime = it.serviceStartedAtUptime ?: startedAtUptime,
          backend = backend,
          activeDeadlineScreenOffAtUptime = activeDeadlineScreenOffAtUptime,
          unexpectedStopDetected = false,
        )
      } else {
        it.copy(
          running = false,
          serviceStartedAtUptime = null,
          backend = null,
          activeDeadlineScreenOffAtUptime = null,
          backendReadiness = emptyMap(),
          recoveryStates = emptyMap(),
          shizukuReadiness = null,
        )
      }
    }
  }

  fun updateShizukuReadiness(readiness: Readiness?) {
    updateBackendReadiness(BackendId.Shizuku, readiness)
  }

  fun updateBackendReadiness(id: BackendId, readiness: Readiness?) {
    mutableStatus.update { current ->
      val updatedMap = if (readiness == null) {
        current.backendReadiness - id
      } else {
        current.backendReadiness + (id to readiness)
      }
      current.copy(
        backendReadiness = updatedMap,
        shizukuReadiness = if (id == BackendId.Shizuku) readiness else current.shizukuReadiness,
      )
    }
  }

  fun recordDecision(attention: Attention) {
    mutableStatus.update { it.copy(lastDecision = attention) }
  }

  fun recordOutcome(outcome: LastOutcome, attention: Attention?) {
    mutableStatus.update {
      it.copy(
        lastOutcome = outcome,
        lastDecision = attention ?: it.lastDecision,
      )
    }
  }

  fun recordDecisionRecord(record: DecisionRecord): DecisionRecord {
    val assigned = if (record.recordId > 0L) {
      nextRecordId.accumulateAndGet(record.recordId, ::maxOf)
      record
    } else {
      record.copy(recordId = nextRecordId.incrementAndGet())
    }
    mutableStatus.update {
      it.copy(
        lastRecord = assigned,
        lastOutcome = assigned.toLastOutcome(),
        lastDecision = assigned.attention ?: it.lastDecision,
      )
    }
    mutableDecisionEvents.tryEmit(assigned)
    return assigned
  }

  fun updateRecoveryState(id: BackendId, state: BackendRecoveryState, record: BackendRecoveryRecord? = null) {
    mutableStatus.update {
      it.copy(
        recoveryStates = it.recoveryStates + (id to state),
        lastRecovery = record ?: it.lastRecovery,
      )
    }
  }

  fun markUnexpectedStop() {
    mutableStatus.update { it.copy(unexpectedStopDetected = true) }
  }

  fun registerRecoveryRetry(handler: (() -> Boolean)?) {
    recoveryRetryHandler = handler
  }

  fun retryRateLimitedBackends(): Boolean = recoveryRetryHandler?.invoke() == true

  fun registerBackendSync(handler: (() -> Boolean)?) {
    backendSyncHandler = handler
  }

  fun syncSessionBackends(): Boolean = backendSyncHandler?.invoke() == true

  fun clearLastDecision() {
    mutableStatus.update {
      it.copy(
        lastDecision = null,
        lastOutcome = null,
        lastRecord = null,
        lastRecovery = null,
        unexpectedStopDetected = false,
      )
    }
  }

  fun resetForTest() {
    intentionalStop = false
    recoveryRetryHandler = null
    backendSyncHandler = null
    nextRecordId.set(0L)
    mutableStatus.value = RuntimeStatus()
  }
}
