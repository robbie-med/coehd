package org.robbiemed.coderecorder.domain

import org.robbiemed.coderecorder.data.EventEntity
import org.robbiemed.coderecorder.data.EventType
import org.robbiemed.coderecorder.data.SessionEntity

/** EMS handoff fields. Each is stored as one HANDOFF event, subtype = key, value = text. */
object Handoff {
    const val ARREST_TIME = "arrest_time" // value: epoch ms
    const val WITNESSED = "witnessed" // Yes / No
    const val WITNESS_BY = "witness_by" // EMS / Bystander
    const val BYSTANDER_CPR = "bystander_cpr"
    const val AED = "aed"
    const val EMS_RHYTHM = "ems_rhythm"
    const val EMS_SHOCKS = "ems_shocks" // count
    const val EMS_EPI = "ems_epi" // count
    const val EMS_MEDS = "ems_meds"
    const val AIRWAY = "airway"
    const val ACCESS = "access" // several allowed, stored "IV, IO humerus"
    const val FIELD_ROSC = "field_rosc"
    const val NOTE = "note"

    val labels = mapOf(
        ARREST_TIME to "Arrest time",
        WITNESSED to "Witnessed",
        WITNESS_BY to "Witnessed by",
        BYSTANDER_CPR to "Bystander CPR",
        AED to "AED used",
        EMS_RHYTHM to "EMS initial rhythm",
        EMS_SHOCKS to "Prehospital shocks",
        EMS_EPI to "Prehospital epinephrine doses",
        EMS_MEDS to "Other prehospital meds",
        AIRWAY to "Airway placed",
        ACCESS to "Access placed",
        FIELD_ROSC to "ROSC in the field",
        NOTE to "Note",
    )

    val rhythms = listOf("VF", "pVT", "PEA", "Asystole", "Unknown")
    val airways = listOf("None", "BVM", "Supraglottic airway", "Intubated")
    val accesses = listOf("None", "IV", "IO left tibia", "IO right tibia", "IO humerus")
    const val SEP = ", "

    fun accessSet(value: String?): List<String> = value?.split(SEP)?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()

    /** Access chips are multi-select; "None" clears the others, and any site clears "None". */
    fun toggleAccess(current: String?, tapped: String): String? {
        val now = accessSet(current)
        val next = when {
            tapped in now -> now - tapped
            tapped == "None" -> listOf("None")
            else -> now - "None" + tapped
        }
        // Keep the chip order, so "IV, IO humerus" reads the same however it was tapped.
        return next.sortedBy { accesses.indexOf(it).let { i -> if (i < 0) accesses.size else i } }.joinToString(SEP).ifEmpty { null }
    }

    /** Latest live value per field. */
    fun values(events: List<EventEntity>): Map<String, EventEntity> =
        CodeEngine.live(events).filter { it.type == EventType.HANDOFF && it.subtype != null }.associateBy { it.subtype!! }

    fun arrestWall(events: List<EventEntity>): Long? = values(events)[ARREST_TIME]?.value?.toLongOrNull()

    /** Label text shown in logs for a handoff value. */
    fun display(session: SessionEntity, key: String, value: String): String =
        if (key == ARREST_TIME) value.toLongOrNull()?.let { Fmt.wallHm(session, it) } ?: value else value

    /** The Prehospital block lines, or empty when nothing was entered. */
    fun block(session: SessionEntity, events: List<EventEntity>, codeEndWall: Long?): List<String> {
        val v = values(events).mapValues { it.value.value.orEmpty() }.filterValues { it.isNotBlank() }
        if (v.isEmpty()) return emptyList()
        val lines = mutableListOf<String>()

        val l1 = mutableListOf<String>()
        v[ARREST_TIME]?.toLongOrNull()?.let { l1 += "Arrest ${Fmt.wallHm(session, it)}" }
        when (v[WITNESSED]) {
            "Yes" -> l1 += "witnessed" + (v[WITNESS_BY]?.let { " by ${it.lowercase()}" } ?: "")
            "No" -> l1 += "unwitnessed"
            else -> v[WITNESS_BY]?.let { l1 += "witnessed by ${it.lowercase()}" }
        }
        v[BYSTANDER_CPR]?.let { l1 += "bystander CPR ${it.lowercase()}" }
        v[AED]?.let { l1 += "AED used ${it.lowercase()}" }
        if (l1.isNotEmpty()) lines += l1.joinToString(", ")

        val l2 = mutableListOf<String>()
        v[EMS_RHYTHM]?.let { l2 += "EMS rhythm $it" }
        v[EMS_SHOCKS]?.let { l2 += "shocks x$it" }
        v[EMS_EPI]?.let { l2 += "epinephrine x$it" }
        v[ACCESS]?.takeIf { it != "None" }?.let { l2 += it }
        v[AIRWAY]?.takeIf { it != "None" }?.let { l2 += it.replaceFirstChar { c -> c.lowercase() } }
        if (l2.isNotEmpty()) lines += l2.joinToString(", ")

        v[EMS_MEDS]?.let { lines += "Other meds: $it" }
        v[FIELD_ROSC]?.let { lines += "ROSC in the field: ${it.lowercase()}" }

        v[ARREST_TIME]?.toLongOrNull()?.let { arrest ->
            val codeStartWall = session.startWallTime - session.backdateMs
            val toEd = (codeStartWall - arrest) / 60_000
            val end = codeEndWall
            val parts = mutableListOf("Downtime before ED code start $toEd min")
            if (end != null) parts += "total ${(end - arrest) / 60_000} min"
            lines += parts.joinToString(", ")
        }
        v[NOTE]?.let { lines += "Note: $it" }
        return lines
    }
}
