package cn.rainafter.app.gazekeep.notification

import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryOutcome
import cn.rainafter.app.gazekeep.core.backend.BackendRecoveryRecord
import cn.rainafter.app.gazekeep.core.engine.DecisionReason
import cn.rainafter.app.gazekeep.core.engine.DecisionRecord
import cn.rainafter.app.gazekeep.core.model.ConfigBackupCodec
import cn.rainafter.app.gazekeep.ui.contract.LogEntry
import cn.rainafter.app.gazekeep.ui.contract.LogLevel
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

/**
 * 每条记录独立保存，清理不需读取包名或其他记录内容。调用方使用单一 IO 队列。
 * 时间戳取事件发生时刻（由调用方传入），排队写盘不改变记录时间；保留期清理由调用方定期触发，写入不扫描目录。
 */
class DecisionLogStore(
  private val directory: File,
  private val appVersion: String = "unknown",
  private val clock: () -> Long = System::currentTimeMillis,
) {
  constructor(directory: File, clock: () -> Long) : this(directory, "unknown", clock)
  private var enabled = false
  private val sequence = AtomicLong(0L)

  @Synchronized fun setEnabled(value: Boolean) {
    enabled = value
    if (!value) {
      clear()
    } else {
      cleanup()
    }
  }

  @Synchronized fun clear() {
    directory.listFiles()?.filter { it.extension == "log" }?.forEach { check(it.delete()) }
  }

  @Synchronized fun cleanup() {
    val cutoff = clock() - RETENTION_MS
    directory.listFiles()?.filter { it.extension == "log" }?.forEach { file ->
      val at = file.name.substringBefore('-').toLongOrNull()
      if (at == null || at <= cutoff) check(file.delete())
    }
  }

  @Synchronized fun append(record: DecisionRecord, atMs: Long = clock()): LogEntry? {
    if (!enabled) return null
    val packageName = record.foregroundPackage?.takeIf { PACKAGE.matches(it) }
    val target = packageName ?: record.backend?.name ?: "system"
    val level = when (record.reason) {
      DecisionReason.Extended -> LogLevel.Info

      DecisionReason.NotLooking, DecisionReason.GateSkipped, DecisionReason.MaxHold -> LogLevel.Debug

      DecisionReason.Unknown, DecisionReason.TooLate, DecisionReason.StaleExtend, DecisionReason.Aborted ->
        LogLevel.Warning

      DecisionReason.FailedExtend -> LogLevel.Error
    }
    val safeAppVersion = appVersion.replace(UNSAFE_CHARS, " ").trim().ifEmpty { "unknown" }
    val details = buildList {
      add("reason=${record.reason}")
      add("attention=${record.attention ?: "-"}")
      add("extended=${record.extended}")
      add("backend=${record.backend ?: "-"}")
      add("camera=${record.attemptedCamera}")
      record.latencyMs?.let { add("latencyMs=$it") }
      record.cameraOpenMs?.let { add("openMs=$it") }
      record.inferenceMs?.let { add("inferMs=$it") }
      add("retryFallback=${record.retriedFastFallback}")
      record.batteryPercent?.let { add("battery=$it") }
      record.powerConnection?.let { add("power=$it") }
      record.isCharging?.let { add("charging=$it") }
      record.powerSaveMode?.let { add("powerSave=$it") }
      add("maxHold=${record.inMaxHoldLimit}")
      record.skipReason?.let { add("skip=$it") }
      record.abortReason?.let { add("abort=$it") }
      record.frameReason?.let { add("frame=$it") }
      add("appVersion=$safeAppVersion")
      add("schemaVersion=${ConfigBackupCodec.CURRENT_SCHEMA_VERSION}")
    }.joinToString(" ")
    return writeEntry(
      atMs = atMs,
      level = level,
      tag = "Decision",
      target = target,
      message = "DecisionRecord [main] $details",
    )
  }

  @Synchronized fun appendRecovery(record: BackendRecoveryRecord, atMs: Long = clock()): LogEntry? {
    if (!enabled) return null
    val level = when (record.outcome) {
      BackendRecoveryOutcome.Recovered -> LogLevel.Info

      BackendRecoveryOutcome.Failed -> LogLevel.Warning

      BackendRecoveryOutcome.RateLimited,
      BackendRecoveryOutcome.Unrecoverable,
      -> LogLevel.Error
    }
    val safeReason = record.triggerReason.replace(UNSAFE_CHARS, " ").trim().ifEmpty { "unknown" }
    val safeAppVersion = appVersion.replace(UNSAFE_CHARS, " ").trim().ifEmpty { "unknown" }
    val message = buildList {
      add("BackendRecovery [main]")
      add("backend=${record.backend}")
      add("outcome=${record.outcome}")
      add("attempts=${record.attempts}")
      add("delayMs=${record.lastDelayMs ?: "-"}")
      add("reason=$safeReason")
      add("appVersion=$safeAppVersion")
      add("schemaVersion=${ConfigBackupCodec.CURRENT_SCHEMA_VERSION}")
    }.joinToString(" ")
    return writeEntry(
      atMs = atMs,
      level = level,
      tag = "BackendRecovery",
      target = record.backend.name,
      message = message,
    )
  }

  @Synchronized fun appendLog(
    level: LogLevel,
    tag: String,
    target: String? = "system",
    message: String,
    atMs: Long = clock(),
  ): LogEntry? {
    if (!enabled) return null
    val safeTag = tag.replace(UNSAFE_CHARS, " ").trim().ifEmpty { "GazeKeep" }
    val safeTarget = target?.takeIf { TARGET.matches(it) } ?: "system"
    val safeMessage = message.replace(UNSAFE_CHARS, " ").trim()
    return writeEntry(atMs = atMs, level = level, tag = safeTag, target = safeTarget, message = safeMessage)
  }

  @Synchronized fun readEntries(): List<LogEntry> {
    if (!enabled) return emptyList()
    cleanup()
    val files = directory.listFiles()?.filter { it.extension == "log" } ?: return emptyList()
    return files
      .mapNotNull { file -> parseFile(file) }
      .sortedWith(compareBy<ParsedFile>({ it.entry.timestampMs }, { it.seq }, { it.entry.id }).reversed())
      .map { it.entry }
  }

  private fun writeEntry(atMs: Long, level: LogLevel, tag: String, target: String, message: String): LogEntry {
    check(directory.isDirectory || directory.mkdirs())
    val seq = sequence.incrementAndGet()
    val id = "$atMs-$seq-${UUID.randomUUID()}"
    directory.resolve("$id.log").writeText(
      listOf(
        FORMAT_V2,
        atMs.toString(),
        level.name,
        tag,
        SOURCE_PACKAGE,
        target,
        message,
      ).joinToString("\t") + "\n",
    )
    return LogEntry(
      id = id,
      timestampMs = atMs,
      level = level,
      tag = tag,
      source = SOURCE_PACKAGE,
      target = target,
      message = message,
    )
  }

  private data class ParsedFile(val seq: Long, val entry: LogEntry)

  private fun parseFile(file: File): ParsedFile? {
    val line = runCatching { file.readText().lineSequence().firstOrNull() }.getOrNull() ?: return null
    val parts = line.split("\t")
    val nameParts = file.nameWithoutExtension.split("-")
    val fileTimestamp = nameParts.firstOrNull()?.toLongOrNull() ?: return null
    val seq = nameParts.getOrNull(1)?.toLongOrNull() ?: 0L
    if (parts.firstOrNull() == FORMAT_V2 && parts.size >= 7) {
      val timestamp = parts[1].toLongOrNull() ?: fileTimestamp
      val level = runCatching { LogLevel.valueOf(parts[2]) }.getOrDefault(LogLevel.Info)
      return ParsedFile(
        seq = seq,
        entry = LogEntry(
          id = file.nameWithoutExtension,
          timestampMs = timestamp,
          level = level,
          tag = parts[3],
          source = parts[4],
          target = parts[5],
          message = parts.subList(6, parts.size).joinToString(" "),
        ),
      )
    }
    return null
  }

  companion object {
    const val RETENTION_MS = 86_400_000L
    private const val FORMAT_V2 = "v2"
    private const val SOURCE_PACKAGE = "cn.rainafter.app.gazekeep"
    private val PACKAGE = Regex("[A-Za-z0-9_.]+")
    private val TARGET = Regex("[A-Za-z0-9_.:-]+")
    private val UNSAFE_CHARS = Regex("[\\t\\r\\n]+")
  }
}
