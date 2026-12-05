package org.robbiemed.coderecorder.domain

import org.robbiemed.coderecorder.data.EventEntity
import org.robbiemed.coderecorder.data.EventType
import org.robbiemed.coderecorder.data.Seed
import org.robbiemed.coderecorder.data.SessionEntity
import org.robbiemed.coderecorder.data.Subtype

data class Thresholds(
    val cycleLengthMs: Long = 120_000,
    val cyclePreAlertMs: Long = 15_000,
    val epiAmberMs: Long = 180_000,
    val epiRedMs: Long = 300_000,
)

enum class Level { NEUTRAL, AMBER, RED, PAUSED }

/** Everything shown on the running screen, derived from the event log. Nothing here is stored. */
data class CodeState(
    /** Now, as ms from the START CODE tap. */
    val nowOffsetMs: Long,
    /** Code clock: now minus the (backdated) code start. */
    val codeElapsedMs: Long,
    val inArrest: Boolean,
    val cycleNumber: Int,
    val cycleStartOffsetMs: Long,
    val cycleElapsedMs: Long,
    val cycleLevel: Level,
    val cycles: Int,
    val epiCount: Int,
    val lastEpiOffsetMs: Long?,
    val epiSinceMs: Long?,
    val epiLevel: Level,
    val shockCount: Int,
    val lastShockOffsetMs: Long?,
    val shockSinceMs: Long?,
    val lastEnergyJ: Int?,
    val amioTotalMg: Double,
    val lidoTotalMg: Double,
    val initialRhythm: String?,
    /** catalogItemId -> (dose count, last offset) for "last given X ago". */
    val drugHistory: Map<String, Pair<Int, Long>>,
    /** Infusions currently running: catalogItemId -> last START/RATE event. */
    val runningInfusions: Map<String, EventEntity>,
)

object CodeEngine {
    /** Live (non-deleted) events in time order. */
    fun live(events: List<EventEntity>): List<EventEntity> =
        events.filter { !it.deleted }.sortedWith(compareBy({ it.eventOffsetMs }, { it.enteredOffsetMs }))

    fun isShock(e: EventEntity) = e.type == EventType.SHOCK && e.subtype != Subtype.PACING
    fun isEpi(e: EventEntity) = e.type == EventType.DRUG && e.catalogItemId == Seed.EPI
    fun isRosc(e: EventEntity) = e.type == EventType.STATE && e.subtype == Subtype.ROSC
    fun isRearrest(e: EventEntity) = e.type == EventType.STATE && e.subtype == Subtype.REARREST

    fun compute(session: SessionEntity, events: List<EventEntity>, nowOffsetMs: Long, t: Thresholds): CodeState {
        val log = live(events)
        val codeStart = -session.backdateMs
        val endOffset = session.endOffsetMs
        val now = if (endOffset != null) endOffset else nowOffsetMs

        var inArrest = true
        var cycleStart = codeStart
        var cycles = 1
        var epiCount = 0
        var lastEpi: Long? = null
        var shockCount = 0
        var lastShock: Long? = null
        var lastEnergy: Int? = null
        var amio = 0.0
        var lido = 0.0
        var initialRhythm: String? = null
        val history = HashMap<String, Pair<Int, Long>>()
        val infusions = LinkedHashMap<String, EventEntity>()

        for (e in log) {
            when (e.type) {
                EventType.STATE -> when (e.subtype) {
                    Subtype.ROSC -> inArrest = false
                    Subtype.REARREST -> if (!inArrest) {
                        inArrest = true
                        cycleStart = e.eventOffsetMs
                        cycles++
                    }
                    Subtype.CYCLE -> if (inArrest) {
                        cycleStart = e.eventOffsetMs
                        cycles++
                    }
                }
                EventType.RHYTHM -> {
                    if (initialRhythm == null && e.rhythm != null && e.eventOffsetMs >= codeStart) initialRhythm = e.rhythm
                    if (e.rhythm == Seed.PULSE_PRESENT) {
                        inArrest = false
                    } else if (inArrest) {
                        cycleStart = e.eventOffsetMs
                        cycles++
                    }
                }
                EventType.SHOCK -> if (isShock(e)) {
                    shockCount++
                    lastShock = e.eventOffsetMs
                    if (e.subtype != Subtype.SYNC && e.subtype != Subtype.DSED && e.energyJ != null) lastEnergy = e.energyJ
                }
                EventType.DRUG -> {
                    val id = e.catalogItemId
                    if (id != null) {
                        val prev = history[id]
                        history[id] = ((prev?.first ?: 0) + 1) to e.eventOffsetMs
                    }
                    if (isEpi(e)) {
                        epiCount++
                        lastEpi = e.eventOffsetMs
                    }
                    if (id == Seed.AMIO && e.dose != null) amio += toMg(e.dose, e.unit)
                    if (id == Seed.LIDO && e.dose != null) lido += toMg(e.dose, e.unit)
                }
                EventType.INFUSION -> {
                    val id = e.catalogItemId ?: e.label
                    if (e.subtype == Subtype.INF_STOP) infusions.remove(id) else infusions[id] = e
                }
            }
        }

        val cycleElapsed = (now - cycleStart).coerceAtLeast(0)
        val cycleLevel = when {
            !inArrest -> Level.PAUSED
            cycleElapsed >= t.cycleLengthMs -> Level.RED
            cycleElapsed >= t.cycleLengthMs - t.cyclePreAlertMs -> Level.AMBER
            else -> Level.NEUTRAL
        }
        val epiSince = lastEpi?.let { (now - it).coerceAtLeast(0) }
        val epiLevel = when {
            !inArrest -> Level.PAUSED
            epiSince == null -> Level.NEUTRAL
            epiSince >= t.epiRedMs -> Level.RED
            epiSince >= t.epiAmberMs -> Level.AMBER
            else -> Level.NEUTRAL
        }
        // The cycle number counts cycles started; during ROSC it holds the last one.
        return CodeState(
            nowOffsetMs = now,
            codeElapsedMs = now - codeStart,
            inArrest = inArrest,
            cycleNumber = cycles,
            cycleStartOffsetMs = cycleStart,
            cycleElapsedMs = cycleElapsed,
            cycleLevel = cycleLevel,
            cycles = cycles,
            epiCount = epiCount,
            lastEpiOffsetMs = lastEpi,
            epiSinceMs = epiSince,
            epiLevel = epiLevel,
            shockCount = shockCount,
            lastShockOffsetMs = lastShock,
            shockSinceMs = lastShock?.let { (now - it).coerceAtLeast(0) },
            lastEnergyJ = lastEnergy,
            amioTotalMg = amio,
            lidoTotalMg = lido,
            initialRhythm = initialRhythm,
            drugHistory = history,
            runningInfusions = infusions,
        )
    }

    private fun toMg(dose: Double, unit: String?): Double = when (unit?.lowercase()) {
        "g" -> dose * 1000
        "mcg" -> dose / 1000
        else -> dose
    }

    /** Dose for the next one-tap log of a drug: first dose if none given yet, later dose after. */
    fun nextDose(first: Double?, later: Double?, priorLiveDoses: Int): Double? =
        if (priorLiveDoses == 0) first else (later ?: first)
}
