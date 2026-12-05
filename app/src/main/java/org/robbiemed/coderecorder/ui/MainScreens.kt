package org.robbiemed.coderecorder.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.material3.DropdownMenu
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.robbiemed.coderecorder.domain.Precipitates
import org.robbiemed.coderecorder.data.CatalogItem
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.robbiemed.coderecorder.data.EventEntity
import org.robbiemed.coderecorder.data.EventType
import org.robbiemed.coderecorder.data.Seed
import org.robbiemed.coderecorder.data.SessionEntity
import org.robbiemed.coderecorder.domain.CodeEngine
import org.robbiemed.coderecorder.domain.CodeState
import org.robbiemed.coderecorder.domain.Fmt
import org.robbiemed.coderecorder.domain.Handoff
import org.robbiemed.coderecorder.domain.Level
import org.robbiemed.coderecorder.service.RecState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val wallFmt = DateTimeFormatter.ofPattern("HH:mm:ss")

@Composable
fun RecordButton(rec: RecState?, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    PressButton(
        modifier = modifier.heightIn(min = 56.dp),
        color = if (rec != null) Color(0xFF4A0000) else C.surface2,
        border = if (rec != null) C.rec else null,
        onTap = { onToggle() },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 14.dp)) {
            Box(Modifier.size(14.dp).clip(RoundedCornerShape(if (rec != null) 2.dp else 7.dp)).background(C.rec))
            Spacer(Modifier.width(8.dp))
            Text(if (rec != null) "Stop recording" else "Record audio", fontSize = 16.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
fun StartScreen(vm: MainViewModel, onToggleRecord: () -> Unit) {
    val active by vm.active.collectAsState()
    val events by vm.activeEvents.collectAsState()
    val rec by vm.recording.collectAsState()
    val now by vm.now.collectAsState()
    val handoffCount = Handoff.values(events).size
    Column(Modifier.fillMaxSize().background(C.bg).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Code Recorder", fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            rec?.let { RecordingDot(it.startElapsed, now) }
        }
        Text(
            // Keyed on the ticking `now` so the wall clock re-renders every tick, not only when something else changes.
            remember(now / 1000) { val w = System.currentTimeMillis(); Fmt.dateLocal(w) + "  " + wallFmt.format(Instant.ofEpochMilli(w).atZone(ZoneId.systemDefault())) },
            style = Mono, fontSize = 20.sp, color = C.dim,
        )
        PressButton(
            modifier = Modifier.fillMaxWidth().weight(1f).heightIn(min = 180.dp),
            color = C.start,
            onTap = { vm.startCode(it) },
        ) { ButtonLabel("START CODE", "one tap starts the code clock", size = 44) }
        PressButton(
            modifier = Modifier.fillMaxWidth().height(80.dp),
            color = C.neutralBtn,
            onTap = { vm.sheet.value = Sheet.Handoff },
        ) { ButtonLabel("EMS HANDOFF", if (handoffCount > 0) "$handoffCount field${if (handoffCount == 1) "" else "s"} entered" else "prehospital details") }
        RecordButton(rec, onToggleRecord, Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { vm.screen.value = Screen.Past }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Past codes", fontSize = 17.sp) }
            TextButton(onClick = { vm.screen.value = Screen.Settings }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Settings", fontSize = 17.sp) }
        }
        if (active != null && handoffCount > 0) {
            Text("Handoff entries will be part of the next code.", color = C.dim, fontSize = 13.sp)
        }
    }
}

@Composable
fun RunningScreen(vm: MainViewModel, onToggleRecord: () -> Unit) {
    val session by vm.active.collectAsState()
    val st by vm.codeState.collectAsState()
    val events by vm.activeEvents.collectAsState()
    val catalog by vm.catalog.collectAsState()
    val rec by vm.recording.collectAsState()
    val now by vm.now.collectAsState()
    val undo by vm.undo.collectAsState()
    val s = session ?: return
    val state = st ?: return
    val epiItem = catalog.firstOrNull { it.id == Seed.EPI }
    val amioItem = catalog.firstOrNull { it.id == Seed.AMIO }
    val quick = vm.quickRow(catalog)
    val lytes = vm.electrolytes(catalog)
    val nextEnergy = state.lastEnergyJ ?: vm.settings.collectAsState().value.defaultShockJ
    val amioNext = amioItem?.let { CodeEngine.nextDose(it.firstDose, it.laterDose, state.drugHistory[it.id]?.first ?: 0) }

    Box(Modifier.fillMaxSize().background(C.bg)) {
        Column(Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Header(s, state, rec, now, vm, onToggleRecord)
            ClockStrip(state, vm)
            // Primary grid, 2 rows of 3.
            Row(Modifier.fillMaxWidth().height(84.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PressButton(Modifier.weight(1f).fillMaxSize(), color = C.epi, onHold = { vm.logDrug(Seed.EPI, it, true) }, onTap = { vm.logDrug(Seed.EPI, it, false) }) {
                    ButtonLabel("EPI", epiItem?.let { Fmt.dose(it.firstDose, it.unit) })
                }
                PressButton(Modifier.weight(1f).fillMaxSize(), color = C.shock, onHold = { vm.logShock(it, true) }, onTap = { vm.logShock(it, false) }) {
                    ButtonLabel("SHOCK", "$nextEnergy J")
                }
                val paused = state.cprPausedMs
                if (paused != null && state.inArrest) {
                    // CPR is paused (rhythm/pulse check or a logged pause): this button resumes it.
                    // From 10 s hands-off it flashes red; the service beeps at the same moment.
                    val over = paused >= vm.settings.collectAsState().value.thresholds.pauseAlertMs
                    val flashOn = over && (now / 500) % 2 == 0L
                    PressButton(
                        Modifier.weight(1f).fillMaxSize(),
                        color = if (!over) C.rhythm else if (flashOn) C.start else Color(0xFF7F0000),
                        border = if (over) Color.White else null,
                        onTap = { vm.resumeCpr(it) },
                    ) { ButtonLabel("RESUME CPR", "paused ${Fmt.ago(paused)}", size = 19) }
                } else {
                    PressButton(Modifier.weight(1f).fillMaxSize(), color = C.rhythm, onTap = { vm.rhythmCheck(it) }) {
                        ButtonLabel("RHYTHM CHECK", size = 19)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().height(84.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PressButton(Modifier.weight(1f).fillMaxSize(), color = C.amio, onHold = { vm.logDrug(Seed.AMIO, it, true) }, onTap = { vm.logDrug(Seed.AMIO, it, false) }) {
                    ButtonLabel("AMIO", amioNext?.let { Fmt.dose(it, amioItem.unit) })
                }
                PressButton(Modifier.weight(1f).fillMaxSize(), color = C.neutralBtn, onTap = { vm.sheet.value = Sheet.Drugs }) {
                    ButtonLabel("DRUGS", "catalog")
                }
                PressButton(Modifier.weight(1f).fillMaxSize(), color = C.neutralBtn, onTap = { vm.sheet.value = Sheet.Events }) {
                    ButtonLabel("EVENTS", "procedures, notes")
                }
            }
            // Quick drug row.
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().height(60.dp)) {
                if (lytes.isNotEmpty()) item(key = "electrolytes") { ElectrolyteMenu(lytes, state, vm) }
                items(quick, key = { it.id }) { item ->
                    val next = CodeEngine.nextDose(item.firstDose, item.laterDose, state.drugHistory[item.id]?.first ?: 0)
                    PressButton(
                        Modifier.height(60.dp).widthIn(min = 100.dp),
                        color = C.chip,
                        onHold = { vm.logDrug(item.id, it, true) },
                        onTap = { vm.logDrug(item.id, it, false) },
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 12.dp)) {
                            Text(item.chipLabel, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            Text(if (item.numberPad) "enter dose" else Fmt.dose(next, item.unit), fontSize = 13.sp, color = C.dim, maxLines = 1)
                        }
                    }
                }
            }
            LiveLog(s, events, state, vm, Modifier.weight(1f))
            // Footer.
            Row(Modifier.fillMaxWidth().height(80.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (state.inArrest) {
                    PressButton(Modifier.weight(1f).fillMaxSize(), color = C.green, onTap = { vm.rosc(it) }) { ButtonLabel("ROSC") }
                } else {
                    PressButton(Modifier.weight(1f).fillMaxSize(), color = C.start, onTap = { vm.rearrest(it) }) { ButtonLabel("RE-ARREST") }
                }
                HoldButton(Modifier.weight(1f).fillMaxSize(), onComplete = { vm.requestEnd(it) }) {
                    ButtonLabel("END CODE", "hold 1.5 s")
                }
            }
        }
        undo?.let { u ->
            if (now < u.untilElapsed) {
                UndoBar(u, onUndo = { vm.undoEvent(u.eventId) }, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 92.dp, start = 12.dp, end = 12.dp))
            }
        }
    }
}

@Composable
private fun Header(s: SessionEntity, st: CodeState, rec: RecState?, now: Long, vm: MainViewModel, onToggleRecord: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(Fmt.duration(st.codeElapsedMs), style = Mono, fontSize = 64.sp, fontWeight = FontWeight.Bold, lineHeight = 66.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Started earlier", fontSize = 13.sp, color = C.dim)
                Spacer(Modifier.width(6.dp))
                PressButton(Modifier.height(36.dp).widthIn(min = 64.dp), color = C.surface2, onTap = { vm.backdate(1) }) { Text("−1 min", fontSize = 14.sp) }
                if (s.backdateMs > 0) {
                    Spacer(Modifier.width(6.dp))
                    PressButton(Modifier.height(36.dp).widthIn(min = 56.dp), color = C.surface2, onTap = { vm.backdate(-1) }) { Text("+1", fontSize = 14.sp) }
                    Spacer(Modifier.width(6.dp))
                    Text("${s.backdateMs / 60_000} min", fontSize = 13.sp, color = C.amber)
                }
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(wallFmt.format(Instant.now().atZone(Fmt.zone(s))), style = Mono, fontSize = 20.sp, color = C.dim)
            Spacer(Modifier.height(4.dp))
            Box(
                Modifier.clip(RoundedCornerShape(8.dp)).background(if (st.inArrest) C.start else C.green).padding(horizontal = 12.dp, vertical = 4.dp),
            ) { Text(if (st.inArrest) "ARREST" else "ROSC", fontWeight = FontWeight.Bold, fontSize = 18.sp) }
            Spacer(Modifier.height(4.dp))
            if (rec != null) {
                Row(Modifier.clickable { onToggleRecord() }.padding(4.dp)) { RecordingDot(rec.startElapsed, now) }
            } else {
                Text("● REC", fontSize = 14.sp, color = C.dim, modifier = Modifier.clickable { onToggleRecord() }.padding(6.dp))
            }
        }
    }
}

@Composable
private fun ClockTile(
    modifier: Modifier, level: Level, title: String, big: String, tag: String?, onTap: ((Long) -> Unit)? = null,
) {
    val (bg, fg) = levelColors(level)
    val content: @Composable () -> Unit = {
        Column(Modifier.fillMaxSize().padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = fg, maxLines = 1)
            Text(big, style = Mono, fontSize = 30.sp, fontWeight = FontWeight.Bold, color = fg, maxLines = 1)
            Text(tag ?: " ", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    if (onTap != null) {
        PressButton(modifier, color = bg, contentColor = fg, border = if (level == Level.RED) Color.White else null, onTap = onTap) { content() }
    } else {
        Box(modifier.clip(RoundedCornerShape(14.dp)).background(bg)) { content() }
    }
}

@Composable
private fun ClockStrip(st: CodeState, vm: MainViewModel) {
    val cfg by vm.settings.collectAsState()
    Row(Modifier.fillMaxWidth().height(100.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        // Labels name the threshold crossed, so colour is never the only signal.
        val cycleTag = when (st.cycleLevel) {
            Level.PAUSED -> "paused (ROSC)"
            Level.RED -> "≥ ${Fmt.ago(cfg.cycleLengthSec * 1000L)}"
            Level.AMBER -> "≥ ${Fmt.ago((cfg.cycleLengthSec - cfg.cyclePreAlertSec) * 1000L)}"
            else -> "tap to restart"
        }
        ClockTile(Modifier.weight(1f).fillMaxSize(), st.cycleLevel, "CYCLE ${st.cycleNumber}", Fmt.duration(st.cycleElapsedMs), cycleTag) { vm.restartCycle(it) }
        val epiTag = when (st.epiLevel) {
            Level.PAUSED -> "paused (ROSC)"
            Level.RED -> "≥ ${Fmt.ago(cfg.epiRedSec * 1000L)}"
            Level.AMBER -> "≥ ${Fmt.ago(cfg.epiAmberSec * 1000L)}"
            else -> if (st.epiSinceMs == null) "none given" else "ago"
        }
        ClockTile(Modifier.weight(1f).fillMaxSize(), st.epiLevel, "EPI x${st.epiCount}", st.epiSinceMs?.let { Fmt.ago(it) } ?: "—", epiTag)
        ClockTile(
            Modifier.weight(1f).fillMaxSize(), Level.NEUTRAL, "SHOCKS x${st.shockCount}",
            st.shockSinceMs?.let { Fmt.ago(it) } ?: "—",
            st.lastEnergyJ?.let { "last $it J" } ?: if (st.shockSinceMs != null) "ago" else "none",
        )
    }
}

@Composable
private fun LiveLog(s: SessionEntity, events: List<EventEntity>, st: CodeState, vm: MainViewModel, modifier: Modifier) {
    val last = CodeEngine.live(events).filter { it.type != EventType.HANDOFF }.takeLast(3).reversed()
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.surface)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "LOG ▸", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = C.dim,
                modifier = Modifier.clickable { vm.screen.value = Screen.Log(s.id) }.padding(vertical = 10.dp, horizontal = 4.dp),
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { vm.sheet.value = Sheet.Handoff }) { Text("EMS handoff", fontSize = 14.sp) }
        }
        if (last.isEmpty()) {
            Text("Nothing logged yet", color = C.dim, modifier = Modifier.padding(10.dp))
        }
        last.forEach { e ->
            Row(
                Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(min = 44.dp)
                    .clickable { vm.screen.value = Screen.Log(s.id) }
                    .padding(start = 10.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(Fmt.tPlus(s, e.eventOffsetMs), style = Mono, fontSize = 14.sp, color = C.dim, modifier = Modifier.width(80.dp))
                Column(Modifier.weight(1f)) {
                    Text(Fmt.describe(e), fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(Fmt.ago(st.nowOffsetMs - e.eventOffsetMs) + " ago", fontSize = 12.sp, color = C.dim)
                }
                PressButton(Modifier.height(44.dp).widthIn(min = 72.dp), color = C.surface2, onTap = { vm.undoEvent(e.id) }) {
                    Text("Undo", fontSize = 15.sp)
                }
            }
        }
    }
}

@Composable
private fun UndoBar(u: UndoInfo, onUndo: () -> Unit, modifier: Modifier) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))) {
        if (u.warning != null) {
            Text(
                "⚠ ${u.warning}", color = Color.Black, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth().background(C.amber).padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
        Row(Modifier.fillMaxWidth().background(Color(0xFFECEFF1)).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Logged: ${u.text}", color = Color.Black, fontSize = 16.sp, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            PressButton(Modifier.height(56.dp).widthIn(min = 96.dp), color = Color(0xFF0D47A1), onTap = { onUndo() }) {
                Text("UNDO", fontWeight = FontWeight.Bold, fontSize = 17.sp, textAlign = TextAlign.Center)
            }
        }
    }
}

/**
 * Quick-row chip that drops down bicarbonate, calcium and magnesium. The bicarbonate/calcium precipitation
 * warning is always at the top; a row turns amber when the other drug was given in the last 10 minutes.
 * Tap logs at the default, hold logs and opens the edit sheet, like every other drug button.
 */
@Composable
private fun ElectrolyteMenu(items: List<CatalogItem>, state: CodeState, vm: MainViewModel) {
    var open by remember { mutableStateOf(false) }
    val anyRecent = items.any { Precipitates.recentConflict(it.id, state.drugHistory, state.nowOffsetMs) != null }
    Box {
        PressButton(
            Modifier.height(60.dp).widthIn(min = 150.dp),
            color = C.chip,
            border = if (anyRecent) C.amber else null,
            onTap = { open = true },
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 12.dp)) {
                Text("Bicarb · Ca · Mg ▾", fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text("electrolytes", fontSize = 13.sp, color = C.dim, maxLines = 1)
            }
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            modifier = Modifier.width(330.dp).background(C.surface),
        ) {
            Text(
                "⚠ " + Precipitates.WARNING,
                color = Color.Black, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 8.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(C.amber).padding(10.dp),
            )
            items.forEach { item ->
                val hist = state.drugHistory[item.id]
                val next = CodeEngine.nextDose(item.firstDose, item.laterDose, hist?.first ?: 0)
                val conflict = Precipitates.recentConflict(item.id, state.drugHistory, state.nowOffsetMs)
                    ?.let { (id, ago) -> Precipitates.flag(vm.item(id)?.chipLabel ?: id, ago) }
                PressButton(
                    Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 8.dp, vertical = 4.dp),
                    color = C.chip,
                    border = if (conflict != null) C.amber else null,
                    onHold = { t -> open = false; vm.logDrug(item.id, t, true) },
                    onTap = { t -> open = false; vm.logDrug(item.id, t, false) },
                ) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(item.name, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            when {
                                conflict != null -> Text(conflict, fontSize = 13.sp, color = C.amber, fontWeight = FontWeight.Bold)
                                hist != null -> Text("last given ${Fmt.ago(state.nowOffsetMs - hist.second)} ago · x${hist.first}", fontSize = 13.sp, color = C.dim)
                            }
                        }
                        Text(if (item.numberPad) "enter dose" else Fmt.dose(next, item.unit), fontSize = 16.sp, color = C.dim)
                    }
                }
            }
        }
    }
}
