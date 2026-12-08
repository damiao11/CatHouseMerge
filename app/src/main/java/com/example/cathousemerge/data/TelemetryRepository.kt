package com.example.cathousemerge.data

import android.content.Context
import com.example.cathousemerge.game.TelemetryEvent
import com.example.cathousemerge.game.TelemetrySummary
import java.io.File
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Analytics sink abstraction so offline JSONL storage can be swapped for a remote SDK later. */
interface GameAnalytics {
    fun record(event: TelemetryEvent)
    fun recordAll(events: List<TelemetryEvent>)
    fun readAll(): List<TelemetryEvent>
    fun summary(): TelemetrySummary
    fun exportJsonl(): String
    fun clear()
    fun filePath(): String
}

/** Appends events as newline-delimited JSON in internal storage with a bounded size cap. */
class LocalTelemetryRepository(context: Context) : GameAnalytics {
    private val file = File(context.filesDir, "telemetry.jsonl")
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    @Synchronized
    override fun record(event: TelemetryEvent) {
        recordAll(listOf(event))
    }

    @Synchronized
    override fun recordAll(events: List<TelemetryEvent>) {
        if (events.isEmpty()) return
        runCatching {
            file.parentFile?.mkdirs()
            if (file.exists() && file.length() > MAX_FILE_BYTES) {
                trimToNewestHalf()
            }
            val payload = buildString {
                for (event in events) {
                    append(json.encodeToString(event))
                    append('\n')
                }
            }
            file.appendText(payload, Charsets.UTF_8)
        }
    }

    @Synchronized
    override fun readAll(): List<TelemetryEvent> {
        if (!file.exists()) return emptyList()
        return runCatching {
            file.useLines(Charsets.UTF_8) { lines ->
                lines.mapNotNull { line ->
                    val trimmed = line.trim()
                    if (trimmed.isEmpty()) null
                    else runCatching { json.decodeFromString<TelemetryEvent>(trimmed) }.getOrNull()
                }.toList()
            }
        }.getOrElse { emptyList() }
    }

    override fun summary(): TelemetrySummary = TelemetrySummary.fromEvents(readAll())

    @Synchronized
    override fun exportJsonl(): String =
        if (!file.exists()) "" else runCatching { file.readText(Charsets.UTF_8) }.getOrElse { "" }

    @Synchronized
    override fun clear() {
        runCatching {
            if (file.exists()) file.delete()
        }
    }

    override fun filePath(): String = file.absolutePath

    private fun trimToNewestHalf() {
        val lines = file.readLines(Charsets.UTF_8).filter { it.isNotBlank() }
        if (lines.size <= 1) {
            file.writeText("", Charsets.UTF_8)
            return
        }
        val kept = lines.subList(lines.size / 2, lines.size)
        file.writeText(kept.joinToString("\n", postfix = "\n"), Charsets.UTF_8)
    }

    private companion object {
        const val MAX_FILE_BYTES = 2L * 1024L * 1024L
    }
}
