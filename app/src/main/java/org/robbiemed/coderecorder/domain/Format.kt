package org.robbiemed.coderecorder.domain

import org.robbiemed.coderecorder.data.AudioFile
import org.robbiemed.coderecorder.data.EventEntity
import org.robbiemed.coderecorder.data.EventType
import org.robbiemed.coderecorder.data.SessionEntity
import org.robbiemed.coderecorder.data.Subtype
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

object Fmt {
    private val hms = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)
    private val hm = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
    private val date = DateTimeFormatter.ofPattern("ddMMMyyyy", Locale.US)

    fun zone(session: SessionEntity): ZoneId = runCatching { ZoneId.of(session.zoneId) }.getOrDefault(ZoneId.systemDefault())

    /** MM:SS, then H:MM:SS from one hour. Negative values get a leading minus. */
    fun duration(ms: Long): String {
        val neg = ms < 0
        val total = abs(ms) / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        val body = if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%02d:%02d", m, s)
        return if (neg) "-$body" else body
    }

    /** Compact "4:10" style for "X ago" labels. */
    fun ago(ms: Long): String {
        val total = abs(ms) / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
    }

    /** "T+02:16" relative to the (backdated) code start. */
    fun tPlus(session: SessionEntity, offsetMs: Long): String {
        val rel = offsetMs + session.backdateMs
        return if (rel < 0) "T-" + duration(-rel) else "T+" + duration(rel)
    }

    /** Wall clock of an event; [monitor] applies the per-session monitor clock offset. */
    fun wallMs(session: SessionEntity, offsetMs: Long, monitor: Boolean): Long =
        session.startWallTime + offsetMs + if (monitor) session.monitorOffsetMs else 0

    fun wall(session: SessionEntity, offsetMs: Long, monitor: Boolean = true): String =
        hms.format(Instant.ofEpochMilli(wallMs(session, offsetMs, monitor)).atZone(zone(session)))

    fun wallHm(session: SessionEntity, epochMs: Long): String = hm.format(Instant.ofEpochMilli(epochMs).atZone(zone(session)))
    fun date(session: SessionEntity, epochMs: Long): String = date.format(Instant.ofEpochMilli(epochMs).atZone(zone(session))).uppercase(Locale.US)
    fun dateLocal(epochMs: Long): String = date.format(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault())).uppercase(Locale.US)
    fun hmsLocal(epochMs: Long): String = hms.format(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()))

    /** "+0:47" / "-1:05". */
    fun signedOffset(ms: Long): String {
        val sign = if (ms < 0) "-" else "+"
        val t = abs(ms) / 1000
        return String.format(Locale.US, "%s%d:%02d", sign, t / 60, t % 60)
    }

    fun num(d: Double?): String {
        if (d == null) return ""
        val r = (d * 1000).roundToLong() / 1000.0
        return if (r == r.toLong().toDouble()) r.toLong().toString() else r.toString()
    }

    fun dose(d: Double?, unit: String?): String = if (d == null) "" else listOfNotNull(num(d), unit?.takeIf { it.isNotBlank() }).joinToString(" ")

    /** One-line description of an event, used in the log, summary and plain-text export. */
    fun describe(e: EventEntity): String {
        val base = when (e.type) {
            EventType.DRUG -> {
                val d = dose(e.dose, e.unit)
                listOf(e.label, d.ifEmpty { "(dose not entered)" }, e.route.orEmpty()).filter { it.isNotBlank() }.joinToString(" ")
            }
            EventType.INFUSION -> {
                val rate = dose(e.dose, e.unit)
                when (e.subtype) {
                    Subtype.INF_STOP -> "${e.label} stopped"
                    Subtype.INF_RATE -> "${e.label} rate ${rate.ifEmpty { "(not entered)" }}"
                    else -> "${e.label} started ${rate.ifEmpty { "(rate not entered)" }}"
                }
            }
            EventType.SHOCK -> when (e.subtype) {
                Subtype.SYNC -> "Synchronized cardioversion" + (e.energyJ?.let { " $it J" } ?: "")
                Subtype.PACING -> "Transcutaneous pacing" + (e.value?.let { " $it" } ?: "")
                Subtype.DSED -> "Double sequential defibrillation" + (e.energyJ?.let { " $it J" } ?: "")
                else -> "Shock" + (e.energyJ?.let { " $it J" } ?: "")
            }
            EventType.RHYTHM -> buildString {
                append(e.label.ifBlank { "Rhythm check" })
                if (e.rhythm != null) append(": ").append(e.rhythm)
                if (!e.value.isNullOrBlank()) append(", ").append(e.value)
            }
            EventType.PROCEDURE, EventType.STATE -> if (e.value.isNullOrBlank()) e.label else if (e.value.first().isDigit() || e.value.startsWith("to ")) "${e.label} ${e.value}" else "${e.label}, ${e.value}"
            EventType.HANDOFF -> "EMS: ${e.label}" + (e.value?.let { " $it" } ?: "")
            EventType.NOTE -> "Note: " + (e.note ?: e.value ?: "")
            else -> e.label
        }
        val note = if (e.type != EventType.NOTE && !e.note.isNullOrBlank()) " (${e.note})" else ""
        return base + note
    }

    /** "audio 03:42" for an event, from the session's recordings; null if no recording covers it. */
    fun audioOffset(session: SessionEntity, audio: List<AudioFile>, offsetMs: Long): String? {
        if (audio.isEmpty()) return null
        val sorted = audio.sortedBy { it.startWallTime }
        for ((i, a) in sorted.withIndex()) {
            val rel = if (a.bootCount == session.bootCount) {
                session.startElapsed + offsetMs - a.startElapsed
            } else {
                session.startWallTime + offsetMs - a.startWallTime
            }
            val end = if (a.finished) a.durationMs else Long.MAX_VALUE
            if (rel in 0..end) {
                val tag = if (sorted.size > 1) "audio ${i + 1} " else "audio "
                return tag + duration(rel)
            }
        }
        return null
    }
}
