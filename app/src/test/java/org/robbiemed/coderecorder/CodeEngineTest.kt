package org.robbiemed.coderecorder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robbiemed.coderecorder.data.EventEntity
import org.robbiemed.coderecorder.data.EventType
import org.robbiemed.coderecorder.data.Seed
import org.robbiemed.coderecorder.data.SessionEntity
import org.robbiemed.coderecorder.data.Subtype
import org.robbiemed.coderecorder.domain.CodeEngine
import org.robbiemed.coderecorder.domain.Export
import org.robbiemed.coderecorder.domain.Handoff
import org.robbiemed.coderecorder.domain.Level
import org.robbiemed.coderecorder.domain.Thresholds
import java.time.LocalDateTime
import java.time.ZoneId

private const val S = 1000L
private const val M = 60_000L

private val zone = ZoneId.of("America/Chicago")
private val start = LocalDateTime.of(2026, 12, 4, 21, 14, 5).atZone(zone).toInstant().toEpochMilli()

fun session(backdate: Long = 0, end: Long? = null, monitor: Long = 0, outcome: String? = null) = SessionEntity(
    id = "s", status = if (end == null) "RUNNING" else "ENDED", startWallTime = start, startElapsed = 1_000_000, bootCount = 1,
    zoneId = zone.id, backdateMs = backdate, endOffsetMs = end, endWallTime = end?.let { start + it }, outcome = outcome,
    monitorOffsetMs = monitor, appVersion = "test", createdWallTime = start,
)

private var n = 0
fun ev(type: String, at: Long, sub: String? = null, item: String? = null, label: String = type, dose: Double? = null, unit: String? = null,
       route: String? = null, energy: Int? = null, rhythm: String? = null, value: String? = null, deleted: Boolean = false) =
    EventEntity(
        id = "e${n++}", sessionId = "s", type = type, subtype = sub, catalogItemId = item, label = label, dose = dose, unit = unit,
        route = route, energyJ = energy, rhythm = rhythm, value = value, eventOffsetMs = at, enteredOffsetMs = at, deleted = deleted,
    )

fun epi(at: Long, deleted: Boolean = false) = ev(EventType.DRUG, at, item = Seed.EPI, label = "Epinephrine", dose = 1.0, unit = "mg", route = "IV/IO", deleted = deleted)
fun shock(at: Long, j: Int = 200) = ev(EventType.SHOCK, at, sub = Subtype.DEFIB, label = "Shock", energy = j)
fun rhythm(at: Long, r: String?) = ev(EventType.RHYTHM, at, label = "Rhythm check", rhythm = r)
fun amio(at: Long, mg: Double) = ev(EventType.DRUG, at, item = Seed.AMIO, label = "Amiodarone", dose = mg, unit = "mg", route = "IV/IO")

class CodeEngineTest {
    private val t = Thresholds()

    @Test
    fun cycleClockStartsAtCodeStartAndRestartsOnRhythmCheck() {
        val st0 = CodeEngine.compute(session(), emptyList(), 100 * S, t)
        assertEquals(1, st0.cycleNumber)
        assertEquals(100 * S, st0.cycleElapsedMs)
        assertEquals(Level.NEUTRAL, st0.cycleLevel)

        val amber = CodeEngine.compute(session(), emptyList(), 105 * S, t)
        assertEquals(Level.AMBER, amber.cycleLevel)
        val red = CodeEngine.compute(session(), emptyList(), 120 * S, t)
        assertEquals(Level.RED, red.cycleLevel)

        val st = CodeEngine.compute(session(), listOf(rhythm(130 * S, "VF")), 140 * S, t)
        assertEquals(2, st.cycleNumber)
        assertEquals(10 * S, st.cycleElapsedMs)
        assertEquals("VF", st.initialRhythm)
    }

    @Test
    fun movingRhythmCheckRecomputesCycle() {
        val r = rhythm(130 * S, "VF")
        val moved = r.copy(eventOffsetMs = 10 * S)
        val st = CodeEngine.compute(session(), listOf(moved), 140 * S, t)
        assertEquals(130 * S, st.cycleElapsedMs)
    }

    @Test
    fun undoingLastEpiRollsBackToPreviousDose() {
        val events = listOf(epi(60 * S), epi(300 * S, deleted = true))
        val st = CodeEngine.compute(session(), events, 400 * S, t)
        assertEquals(1, st.epiCount)
        assertEquals(340 * S, st.epiSinceMs)
        assertEquals(Level.RED, st.epiLevel)
    }

    @Test
    fun epiLevels() {
        assertEquals(Level.NEUTRAL, CodeEngine.compute(session(), emptyList(), 10 * M, t).epiLevel)
        assertNull(CodeEngine.compute(session(), emptyList(), 10 * M, t).epiSinceMs)
        assertEquals(Level.NEUTRAL, CodeEngine.compute(session(), listOf(epi(0)), 179 * S, t).epiLevel)
        assertEquals(Level.AMBER, CodeEngine.compute(session(), listOf(epi(0)), 180 * S, t).epiLevel)
        assertEquals(Level.RED, CodeEngine.compute(session(), listOf(epi(0)), 300 * S, t).epiLevel)
    }

    @Test
    fun twentyFiveEpiDosesNoCap() {
        val events = (0 until 25).map { epi(it * 10 * S) }
        assertEquals(25, CodeEngine.compute(session(), events, 300 * S, t).epiCount)
    }

    @Test
    fun roscPausesAndRearrestStartsNewCycle() {
        val rosc = ev(EventType.STATE, 200 * S, sub = Subtype.ROSC, label = "ROSC")
        val st = CodeEngine.compute(session(), listOf(epi(10 * S), rosc), 600 * S, t)
        assertFalse(st.inArrest)
        assertEquals(Level.PAUSED, st.cycleLevel)
        assertEquals(Level.PAUSED, st.epiLevel)
        val re = ev(EventType.STATE, 700 * S, sub = Subtype.REARREST, label = "Re-arrest")
        val st2 = CodeEngine.compute(session(), listOf(epi(10 * S), rosc, re), 710 * S, t)
        assertTrue(st2.inArrest)
        assertEquals(2, st2.cycleNumber)
        assertEquals(10 * S, st2.cycleElapsedMs)
    }

    @Test
    fun pulsePresentPausesWithoutCountingACycle() {
        val st = CodeEngine.compute(session(), listOf(rhythm(130 * S, Seed.PULSE_PRESENT)), 140 * S, t)
        assertFalse(st.inArrest)
        assertEquals(1, st.cycles)
    }

    @Test
    fun backdateExtendsCodeClockAndFirstCycle() {
        val st = CodeEngine.compute(session(backdate = 3 * M), emptyList(), 30 * S, t)
        assertEquals(3 * M + 30 * S, st.codeElapsedMs)
        assertEquals(3 * M + 30 * S, st.cycleElapsedMs)
    }

    @Test
    fun totalsAndShocks() {
        val events = listOf(shock(10 * S, 200), amio(20 * S, 300.0), shock(130 * S, 360), amio(140 * S, 150.0),
            ev(EventType.SHOCK, 150 * S, sub = Subtype.PACING, label = "Pacing"))
        val st = CodeEngine.compute(session(), events, 200 * S, t)
        assertEquals(2, st.shockCount)
        assertEquals(360, st.lastEnergyJ)
        assertEquals(450.0, st.amioTotalMg, 0.001)
        assertEquals(70 * S, st.shockSinceMs)
    }

    @Test
    fun firstThenLaterDose() {
        assertEquals(300.0, CodeEngine.nextDose(300.0, 150.0, 0)!!, 0.0)
        assertEquals(150.0, CodeEngine.nextDose(300.0, 150.0, 1)!!, 0.0)
        assertEquals(1.0, CodeEngine.nextDose(1.0, null, 7)!!, 0.0)
    }

    @Test
    fun infusionsTrackRunningState() {
        val start = ev(EventType.INFUSION, 10 * S, sub = Subtype.INF_START, item = "norepi_inf", label = "Norepinephrine infusion", dose = 10.0, unit = "mcg/min")
        val stop = ev(EventType.INFUSION, 20 * S, sub = Subtype.INF_STOP, item = "norepi_inf", label = "Norepinephrine infusion")
        assertTrue(CodeEngine.compute(session(), listOf(start), 15 * S, t).runningInfusions.containsKey("norepi_inf"))
        assertFalse(CodeEngine.compute(session(), listOf(start, stop), 25 * S, t).runningInfusions.containsKey("norepi_inf"))
    }
}

class ExportTest {
    private fun sample(): Pair<SessionEntity, List<EventEntity>> {
        val s = session(end = 38 * M + 35 * S, outcome = "ROSC, to cath lab")
        val events = listOf(
            rhythm(15 * S, "VF"), shock(26 * S), epi(57 * S), rhythm(2 * M + 16 * S, "VF"), shock(2 * M + 24 * S),
            amio(2 * M + 43 * S, 300.0), epi(5 * M, deleted = true),
            ev(EventType.HANDOFF, -60 * S, sub = Handoff.WITNESSED, label = "Witnessed", value = "Yes"),
            ev(EventType.HANDOFF, -60 * S, sub = Handoff.WITNESS_BY, label = "Witnessed by", value = "Bystander"),
            ev(EventType.HANDOFF, -60 * S, sub = Handoff.BYSTANDER_CPR, label = "Bystander CPR", value = "Yes"),
            ev(EventType.HANDOFF, -60 * S, sub = Handoff.EMS_RHYTHM, label = "EMS rhythm", value = "VF"),
            ev(EventType.HANDOFF, -60 * S, sub = Handoff.EMS_SHOCKS, label = "shocks", value = "2"),
            ev(EventType.HANDOFF, -60 * S, sub = Handoff.ARREST_TIME, label = "Arrest", value = (start - 16 * M - 5 * S).toString()),
        )
        return s to events
    }

    @Test
    fun plainTextMatchesSpecShape() {
        val (s, events) = sample()
        val text = Export.plainText(s, events, emptyList())
        val lines = text.lines()
        assertEquals("CODE RECORD 04DEC2026", lines[0])
        assertEquals("Start 21:14:05  End 21:52:40  Duration 38:35", lines[1])
        assertEquals("Outcome: ROSC, to cath lab", lines[2])
        assertEquals("Epinephrine x1  Shocks x2  Amiodarone 300 mg  Cycles 3", lines[3])
        assertTrue(text, text.contains("21:14:05  T+00:00  Code start\n"))
        assertTrue(text, text.contains("21:14:20  T+00:15  Rhythm check: VF\n"))
        assertTrue(text, text.contains("21:14:31  T+00:26  Shock 200 J\n"))
        assertTrue(text, text.contains("21:15:02  T+00:57  Epinephrine 1 mg IV/IO\n"))
        assertTrue(text, text.contains("21:16:48  T+02:43  Amiodarone 300 mg IV/IO\n"))
        assertTrue(text, text.contains("Arrest 20:58, witnessed by bystander, bystander CPR yes"))
        assertTrue(text, text.contains("EMS rhythm VF, shocks x2"))
        // Deleted events and handoff fields stay out of the timeline.
        assertFalse(text, text.contains("T+05:00"))
        assertFalse(text, text.contains("EMS: "))
        assertFalse(text, text.contains("**"))
    }

    @Test
    fun monitorOffsetShiftsEveryTime() {
        val (s, events) = sample()
        val text = Export.plainText(s.copy(monitorOffsetMs = 47 * S), events, emptyList())
        assertTrue(text, text.contains("Start 21:14:52  End 21:53:27"))
        assertTrue(text, text.contains("21:14:52  T+00:00  Code start"))
        assertTrue(text, text.contains("21:15:49  T+00:57  Epinephrine"))
        assertTrue(text, text.contains("monitor clock (+0:47)"))
    }

    @Test
    fun csvKeepsDeletedRowsAndJsonRoundTrips() {
        val (s, events) = sample()
        val csv = Export.csv(s, events, emptyList())
        assertEquals(events.size + 1, csv.trimEnd().lines().size)
        assertTrue(csv.contains(",true,"))
        val json = Export.buildJson(s, events, emptyList(), emptyList(), Seed.catalog(), start)
        val back = Export.parseJson(json)
        assertEquals(events.size, back.events.size)
        assertEquals(s, back.session)
        assertTrue(back.events.any { it.event.deleted })
    }

    @Test
    fun timelineColumnsAlignPastOneHour() {
        val s = session(end = 70 * M)
        val text = Export.plainText(s, listOf(epi(10 * S), epi(65 * M)), emptyList())
        val tl = text.lines().dropWhile { it != "Timeline" }.drop(1).filter { it.isNotBlank() }
        val col = tl.map { Regex("""^\S+  \S+\s+""").find(it)!!.value.length }.distinct()
        assertEquals(tl.toString(), 1, col.size)
    }
}

class OggTest {
    @Test
    fun readsDurationFromLastPage() {
        val f = java.io.File.createTempFile("oggtest", ".ogg")
        fun page(granule: Long) = ByteArray(27).also { b ->
            "OggS".forEachIndexed { i, c -> b[i] = c.code.toByte() }
            for (k in 0 until 8) b[6 + k] = ((granule shr (8 * k)) and 0xFF).toByte()
        }
        f.writeBytes(page(0) + ByteArray(100) + page(48_000L * 20) + ByteArray(50))
        assertEquals(20_000L, org.robbiemed.coderecorder.data.oggDurationMs(f))
        f.delete()
    }
}

class DsedTest {
    @Test
    fun dsedCountsAsShockButDoesNotSetNextEnergy() {
        val events = listOf(shock(10_000, 200), ev(EventType.SHOCK, 130_000, sub = Subtype.DSED, label = "Double sequential defibrillation", energy = 360))
        val st = CodeEngine.compute(session(), events, 140_000, Thresholds())
        assertEquals(2, st.shockCount)
        assertEquals(200, st.lastEnergyJ)
        assertEquals("Double sequential defibrillation 360 J", org.robbiemed.coderecorder.domain.Fmt.describe(events[1]))
    }
}

class PrecipitatesTest {
    private val p = org.robbiemed.coderecorder.domain.Precipitates

    @Test
    fun bicarbFlagsRecentCalciumBothWays() {
        val hist = mapOf("cacl" to (1 to 60_000L))
        assertEquals("cacl" to 80_000L, p.recentConflict("bicarb", hist, 140_000))
        assertEquals("bicarb" to 30_000L, p.recentConflict("cagluc", mapOf("bicarb" to (1 to 110_000L)), 140_000))
    }

    @Test
    fun noFlagOutsideWindowOrForOtherDrugs() {
        val hist = mapOf("cacl" to (1 to 0L), "bicarb" to (1 to 0L))
        assertEquals(null, p.recentConflict("bicarb", hist, p.WINDOW_MS + 1))
        assertEquals(null, p.recentConflict("mag", hist, 1_000))
        assertEquals(null, p.recentConflict("epi", hist, 1_000))
    }
}

class CprPauseTest {
    private fun resume(at: Long) = ev(EventType.STATE, at, sub = Subtype.CPR_RESUME, label = "CPR resumed")
    private fun pause(at: Long) = ev(EventType.PROCEDURE, at, label = "CPR paused").copy(catalogItemId = "cpr_pause")

    @Test
    fun rhythmCheckPausesAndResumeStartsTheNextCycle() {
        val check = ev(EventType.RHYTHM, 120_000, label = "Rhythm check", rhythm = "VF")
        val paused = CodeEngine.compute(session(), listOf(check), 127_000, Thresholds())
        assertEquals(120_000L, paused.cprPausedSinceOffsetMs)
        assertEquals(7_000L, paused.cprPausedMs)
        assertEquals(2, paused.cycleNumber)

        val resumed = CodeEngine.compute(session(), listOf(check, resume(130_000)), 140_000, Thresholds())
        assertEquals(null, resumed.cprPausedSinceOffsetMs)
        assertEquals(130_000L, resumed.cycleStartOffsetMs)
        assertEquals(10_000L, resumed.cycleElapsedMs)
        assertEquals(2, resumed.cycleNumber)
    }

    @Test
    fun forgottenResumeStillRunsTheCycleFromTheCheck() {
        val check = ev(EventType.RHYTHM, 120_000, label = "Rhythm check")
        val st = CodeEngine.compute(session(), listOf(check), 240_000, Thresholds())
        assertEquals(Level.RED, st.cycleLevel)
    }

    @Test
    fun otherPauseDoesNotRestartTheCycle() {
        val st = CodeEngine.compute(session(), listOf(pause(50_000)), 55_000, Thresholds())
        assertEquals(5_000L, st.cprPausedMs)
        val after = CodeEngine.compute(session(), listOf(pause(50_000), resume(60_000)), 70_000, Thresholds())
        assertEquals(null, after.cprPausedMs)
        assertEquals(0L, after.cycleStartOffsetMs)
        assertEquals(1, after.cycleNumber)
    }

    @Test
    fun pulsePresentEndsThePause() {
        val check = ev(EventType.RHYTHM, 120_000, label = "Pulse check", rhythm = "Pulse present")
        val st = CodeEngine.compute(session(), listOf(check), 125_000, Thresholds())
        assertEquals(null, st.cprPausedMs)
        assertEquals(false, st.inArrest)
        assertEquals("Pulse check: Pulse present", org.robbiemed.coderecorder.domain.Fmt.describe(check))
    }
}

class HandoffAccessTest {
    private val h = org.robbiemed.coderecorder.domain.Handoff

    @Test
    fun accessIsMultiSelect() {
        var v: String? = null
        v = h.toggleAccess(v, "IO humerus")
        v = h.toggleAccess(v, "IV")
        assertEquals("IV, IO humerus", v)
        v = h.toggleAccess(v, "IO humerus")
        assertEquals("IV", v)
        v = h.toggleAccess(v, "IV")
        assertEquals(null, v)
    }

    @Test
    fun noneExcludesSites() {
        assertEquals("None", h.toggleAccess("IV, IO left tibia", "None"))
        assertEquals("IV", h.toggleAccess("None", "IV"))
    }
}
