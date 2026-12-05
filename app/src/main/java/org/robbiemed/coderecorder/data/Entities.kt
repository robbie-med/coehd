package org.robbiemed.coderecorder.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/** Event types, stored as text. */
object EventType {
    const val DRUG = "DRUG"
    const val INFUSION = "INFUSION"
    const val SHOCK = "SHOCK"
    const val RHYTHM = "RHYTHM"
    const val PROCEDURE = "PROCEDURE"
    const val HANDOFF = "HANDOFF"
    const val NOTE = "NOTE"
    const val STATE = "STATE"
}

/** Subtypes that the clocks and exports care about. */
object Subtype {
    // SHOCK
    const val DEFIB = "DEFIB"
    const val SYNC = "SYNC"
    const val PACING = "PACING"
    const val DSED = "DSED" // double sequential external defibrillation (AHA 2025: 2b, usefulness not established)

    // INFUSION
    const val INF_START = "START"
    const val INF_RATE = "RATE"
    const val INF_STOP = "STOP"

    // STATE
    const val ROSC = "ROSC"
    const val REARREST = "REARREST"
    const val TOD = "TOD"
    const val TRANSFER = "TRANSFER"
    const val CYCLE = "CYCLE" // CPR cycle clock restarted by tapping it
    const val CPR_RESUME = "CPR_RESUME" // compressions resumed after a rhythm/pulse check or other pause
}

object SessionStatus {
    const val PENDING = "PENDING" // handoff entered before START CODE
    const val RUNNING = "RUNNING"
    const val ENDED = "ENDED"
}

object CatalogKind {
    const val BOLUS = "bolus"
    const val INFUSION = "infusion"
    const val FLUID = "fluid"
    const val PROCEDURE = "procedure"
}

object Placement {
    const val PRIMARY = "PRIMARY"
    const val QUICK = "QUICK"
    /** One quick-row chip that opens a menu: bicarbonate, calcium, magnesium. */
    const val ELECTROLYTES = "ELECTROLYTES"
    const val CATALOG = "CATALOG"
}

/**
 * One code. Every event time is an offset from the START CODE tap ([startElapsed], [startWallTime]).
 * The code clock origin is [backdateMs] before that tap.
 */
@Serializable
@Entity(tableName = "session")
data class SessionEntity(
    @PrimaryKey val id: String,
    val status: String,
    val startWallTime: Long,
    val startElapsed: Long,
    /** Settings.Global.BOOT_COUNT at start; elapsedRealtime is only valid within the same boot. */
    val bootCount: Int,
    val zoneId: String,
    val backdateMs: Long = 0,
    val endWallTime: Long? = null,
    val endOffsetMs: Long? = null,
    val outcome: String? = null,
    val monitorOffsetMs: Long = 0,
    val appVersion: String,
    val createdWallTime: Long,
)

@Serializable
@Entity(tableName = "event", indices = [Index("sessionId")])
data class EventEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val type: String,
    val subtype: String? = null,
    val catalogItemId: String? = null,
    val label: String,
    val dose: Double? = null,
    val unit: String? = null,
    val route: String? = null,
    val energyJ: Int? = null,
    val rhythm: String? = null,
    val value: String? = null,
    val note: String? = null,
    /** Milliseconds from the START CODE tap (negative = before it). */
    val eventOffsetMs: Long,
    /** When it was entered, same base. */
    val enteredOffsetMs: Long,
    val deleted: Boolean = false,
    val revision: Int = 1,
)

@Serializable
@Entity(tableName = "event_revision", primaryKeys = ["eventId", "revision"], indices = [Index("sessionId")])
data class EventRevision(
    val eventId: String,
    val revision: Int,
    val sessionId: String,
    /** JSON of the EventEntity as it stood at this revision. */
    val snapshot: String,
    val changedAt: Long,
)

@Serializable
@Entity(tableName = "catalog_item")
data class CatalogItem(
    @PrimaryKey val id: String,
    val kind: String,
    val name: String,
    /** Chip label for the quick row; falls back to [name]. */
    val shortName: String? = null,
    @ColumnInfo(name = "groupName") val group: String,
    val firstDose: Double? = null,
    val laterDose: Double? = null,
    val unit: String? = null,
    /** Default route logged. */
    val route: String? = null,
    val placement: String = Placement.CATALOG,
    val sortOrder: Int = 0,
    val hidden: Boolean = false,
    val numberPad: Boolean = false,
    val favorite: Boolean = false,
    /** Procedures: chip choices, "|" separated (e.g. "Left|Right"). */
    val options: String = "",
    /** Procedures: numeric inputs, "Label:unit" separated by ";" (e.g. "Tube size:mm;Attempt:#"). */
    val inputs: String = "",
) {
    val chipLabel: String get() = shortName?.takeIf { it.isNotBlank() } ?: name
    val optionList: List<String> get() = options.split('|').map { it.trim() }.filter { it.isNotEmpty() }
    val inputList: List<Pair<String, String>>
        get() = inputs.split(';').map { it.trim() }.filter { it.isNotEmpty() }.map {
            val p = it.split(':', limit = 2)
            p[0].trim() to (p.getOrNull(1)?.trim() ?: "")
        }
}

@Serializable
@Entity(tableName = "audio_file", indices = [Index("sessionId")])
data class AudioFile(
    @PrimaryKey val id: String,
    val sessionId: String? = null,
    val path: String,
    val startElapsed: Long,
    val startWallTime: Long,
    val bootCount: Int,
    val durationMs: Long = 0,
    val sizeBytes: Long = 0,
    val finished: Boolean = false,
)
