package org.robbiemed.coderecorder.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.robbiemed.coderecorder.data.AudioFile
import org.robbiemed.coderecorder.data.CatalogItem
import org.robbiemed.coderecorder.data.EventEntity
import org.robbiemed.coderecorder.data.EventRevision
import org.robbiemed.coderecorder.data.EventType
import org.robbiemed.coderecorder.data.SessionEntity
import java.time.Instant

@Serializable
data class RevisionExport(val revision: Int, val changedAt: String, val snapshot: EventEntity)

@Serializable
data class EventExport(
    val event: EventEntity,
    val description: String,
    val wallTime: String,
    val wallTimeMonitor: String,
    val tPlus: String,
    val audioOffset: String? = null,
    val revisions: List<RevisionExport> = emptyList(),
)

@Serializable
data class SessionExport(
    val format: String = FORMAT,
    val exportedAt: String,
    val session: SessionEntity,
    val startWallTimeIso: String,
    val monitorOffset: String,
    val totals: Map<String, String>,
    val prehospital: List<String>,
    val events: List<EventExport>,
    val audio: List<AudioFile>,
    val catalog: List<CatalogItem>,
) {
    companion object {
        const val FORMAT = "code-recorder/1"
    }
}

/** One timeline line before formatting. */
data class TimelineRow(val offsetMs: Long, val text: String, val event: EventEntity?)

object Export {
    val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }
    private val compact = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    fun snapshot(e: EventEntity): String = compact.encodeToString(EventEntity.serializer(), e)
    fun parseSnapshot(s: String): EventEntity? = runCatching { compact.decodeFromString(EventEntity.serializer(), s) }.getOrNull()

    fun state(session: SessionEntity, events: List<EventEntity>, t: Thresholds = Thresholds()): CodeState =
        CodeEngine.compute(session, events, session.endOffsetMs ?: 0, t)

    /** Live timeline: code start, events (handoff fields go to the Prehospital block instead), code end. */
    fun timeline(session: SessionEntity, events: List<EventEntity>): List<TimelineRow> {
        val rows = mutableListOf(TimelineRow(-session.backdateMs, "Code start", null))
        CodeEngine.live(events).filter { it.type != EventType.HANDOFF }.forEach { rows += TimelineRow(it.eventOffsetMs, Fmt.describe(it), it) }
        session.endOffsetMs?.let { rows += TimelineRow(it, "Code end", null) }
        return rows.sortedBy { it.offsetMs }
    }

    fun totalsLine(s: CodeState): String = buildString {
        append("Epinephrine x${s.epiCount}  Shocks x${s.shockCount}")
        if (s.amioTotalMg > 0) append("  Amiodarone ${Fmt.num(s.amioTotalMg)} mg")
        if (s.lidoTotalMg > 0) append("  Lidocaine ${Fmt.num(s.lidoTotalMg)} mg")
        append("  Cycles ${s.cycles}")
    }

    fun plainText(session: SessionEntity, events: List<EventEntity>, audio: List<AudioFile>): String {
        val st = state(session, events)
        val sb = StringBuilder()
        val codeStartOffset = -session.backdateMs
        val startWall = Fmt.wallMs(session, codeStartOffset, true)
        sb.append("CODE RECORD ").append(Fmt.date(session, startWall)).append('\n')
        sb.append("Start ").append(Fmt.wall(session, codeStartOffset))
        val end = session.endOffsetMs
        if (end != null) {
            sb.append("  End ").append(Fmt.wall(session, end))
            sb.append("  Duration ").append(Fmt.duration(end - codeStartOffset))
        } else {
            sb.append("  (code running)")
        }
        sb.append('\n')
        if (!session.outcome.isNullOrBlank()) sb.append("Outcome: ").append(session.outcome).append('\n')
        sb.append(totalsLine(st)).append('\n')
        st.initialRhythm?.let { sb.append("Initial ED rhythm: ").append(it).append('\n') }
        if (session.monitorOffsetMs != 0L) {
            sb.append("Times adjusted to monitor clock (").append(Fmt.signedOffset(session.monitorOffsetMs)).append(")\n")
        }

        val pre = Handoff.block(session, events, end?.let { session.startWallTime + it })
        if (pre.isNotEmpty()) {
            sb.append('\n').append("Prehospital").append('\n')
            pre.forEach { sb.append(it).append('\n') }
        }

        sb.append('\n').append("Timeline").append('\n')
        val rows = timeline(session, events)
        val tWidth = rows.maxOfOrNull { Fmt.tPlus(session, it.offsetMs).length } ?: 7
        for (r in rows) {
            sb.append(Fmt.wall(session, r.offsetMs)).append("  ")
            sb.append(Fmt.tPlus(session, r.offsetMs).padEnd(tWidth)).append("  ")
            sb.append(r.text)
            if (r.event != null) Fmt.audioOffset(session, audio, r.offsetMs)?.let { sb.append("  [").append(it).append(']') }
            sb.append('\n')
        }
        return sb.toString()
    }

    private fun csvField(s: String?): String {
        val v = s ?: ""
        return if (v.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + v.replace("\"", "\"\"") + "\"" else v
    }

    fun csv(session: SessionEntity, events: List<EventEntity>, audio: List<AudioFile>): String {
        val header = listOf(
            "event_id", "type", "subtype", "catalog_item_id", "label", "description", "dose", "unit", "route", "energy_j",
            "rhythm", "value", "note", "wall_time", "wall_time_monitor", "t_plus", "event_offset_ms", "entered_offset_ms",
            "audio_offset", "deleted", "revision",
        )
        val sb = StringBuilder(header.joinToString(",")).append("\r\n")
        val sorted = events.sortedWith(compareBy({ it.eventOffsetMs }, { it.enteredOffsetMs }))
        for (e in sorted) {
            val row = listOf(
                e.id, e.type, e.subtype, e.catalogItemId, e.label, Fmt.describe(e), Fmt.num(e.dose), e.unit, e.route,
                e.energyJ?.toString(), e.rhythm, e.value, e.note,
                Fmt.wall(session, e.eventOffsetMs, monitor = false), Fmt.wall(session, e.eventOffsetMs, monitor = true),
                Fmt.tPlus(session, e.eventOffsetMs), e.eventOffsetMs.toString(), e.enteredOffsetMs.toString(),
                Fmt.audioOffset(session, audio, e.eventOffsetMs), e.deleted.toString(), e.revision.toString(),
            )
            sb.append(row.joinToString(",") { csvField(it) }).append("\r\n")
        }
        return sb.toString()
    }

    fun buildJson(
        session: SessionEntity, events: List<EventEntity>, revisions: List<EventRevision>, audio: List<AudioFile>,
        catalog: List<CatalogItem>, nowWall: Long,
    ): String {
        val st = state(session, events)
        val revs = revisions.groupBy { it.eventId }
        val exp = SessionExport(
            exportedAt = Instant.ofEpochMilli(nowWall).toString(),
            session = session,
            startWallTimeIso = Instant.ofEpochMilli(session.startWallTime).toString(),
            monitorOffset = Fmt.signedOffset(session.monitorOffsetMs),
            totals = mapOf(
                "epinephrineDoses" to st.epiCount.toString(),
                "shocks" to st.shockCount.toString(),
                "cycles" to st.cycles.toString(),
                "amiodaroneMg" to Fmt.num(st.amioTotalMg),
                "lidocaineMg" to Fmt.num(st.lidoTotalMg),
                "initialRhythm" to (st.initialRhythm ?: ""),
            ),
            prehospital = Handoff.block(session, events, session.endOffsetMs?.let { session.startWallTime + it }),
            events = events.sortedWith(compareBy({ it.eventOffsetMs }, { it.enteredOffsetMs })).map { e ->
                EventExport(
                    event = e,
                    description = Fmt.describe(e),
                    wallTime = Fmt.wall(session, e.eventOffsetMs, monitor = false),
                    wallTimeMonitor = Fmt.wall(session, e.eventOffsetMs, monitor = true),
                    tPlus = Fmt.tPlus(session, e.eventOffsetMs),
                    audioOffset = Fmt.audioOffset(session, audio, e.eventOffsetMs),
                    revisions = revs[e.id].orEmpty().mapNotNull { r ->
                        parseSnapshot(r.snapshot)?.let { RevisionExport(r.revision, Instant.ofEpochMilli(r.changedAt).toString(), it) }
                    },
                )
            },
            audio = audio,
            catalog = catalog,
        )
        return json.encodeToString(SessionExport.serializer(), exp)
    }

    fun parseJson(text: String): SessionExport = json.decodeFromString(SessionExport.serializer(), text)

    /** File-name stem such as "code_04DEC2026_2114". */
    fun fileStem(session: SessionEntity): String {
        val start = Fmt.wallMs(session, -session.backdateMs, false)
        return "code_" + Fmt.date(session, start) + "_" + Fmt.wallHm(session, start).replace(":", "")
    }
}
