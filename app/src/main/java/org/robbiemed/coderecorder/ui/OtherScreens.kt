package org.robbiemed.coderecorder.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.rememberCoroutineScope
import org.robbiemed.coderecorder.BuildConfig
import org.robbiemed.coderecorder.data.CatalogItem
import org.robbiemed.coderecorder.data.CatalogKind
import org.robbiemed.coderecorder.data.EventEntity
import org.robbiemed.coderecorder.data.Placement
import org.robbiemed.coderecorder.data.SessionStatus
import org.robbiemed.coderecorder.domain.AppSettings
import org.robbiemed.coderecorder.domain.Export
import org.robbiemed.coderecorder.domain.Fmt
import org.robbiemed.coderecorder.service.Alert
import org.robbiemed.coderecorder.service.AlertPlayer
import java.util.UUID

@Composable
fun TopBar(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 56.dp)) { Text("‹ Back", fontSize = 18.sp) }
        Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

// ---------------------------------------------------------------- Summary

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SummaryScreen(vm: MainViewModel, sessionId: String) {
    val session by remember(sessionId) { vm.observeSession(sessionId) }.collectAsState(null)
    val events by remember(sessionId) { vm.observeEvents(sessionId) }.collectAsState(emptyList())
    val audio by remember(sessionId) { vm.observeAudio(sessionId) }.collectAsState(emptyList())
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirmDelete by remember { mutableStateOf(false) }
    val s = session ?: return
    val text = Export.plainText(s, events, audio)
    val st = Export.state(s, events)
    val stem = Export.fileStem(s)

    FullScreenColumn {
        TopBar("Code summary", onBack = { vm.screen.value = if (s.status == SessionStatus.RUNNING) Screen.Main else Screen.Past })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
            Text(s.outcome ?: if (s.status == SessionStatus.RUNNING) "Code running" else "Outcome not recorded", fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text(
                "Duration " + Fmt.duration((s.endOffsetMs ?: 0) + s.backdateMs) + "   Epi x${st.epiCount}   Shocks x${st.shockCount}   Cycles ${st.cycles}",
                fontSize = 16.sp, color = C.dim,
            )
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PressButton(Modifier.height(60.dp).widthIn(min = 140.dp), color = C.epi, onTap = {
                    Share.copy(ctx, text)
                    Toast.makeText(ctx, "Copied as plain text", Toast.LENGTH_SHORT).show()
                }) { ButtonLabel("COPY TEXT", size = 17) }
                PressButton(Modifier.height(60.dp).widthIn(min = 110.dp), color = C.neutralBtn, onTap = {
                    Share.send(ctx, listOf(Share.writeExport(ctx, "$stem.txt", text)), "text/plain", "Code record")
                }) { ButtonLabel("TEXT", "share", size = 17) }
                PressButton(Modifier.height(60.dp).widthIn(min = 110.dp), color = C.neutralBtn, onTap = {
                    Share.send(ctx, listOf(Share.writeExport(ctx, "$stem.csv", Export.csv(s, events, audio))), "text/csv", "Code record CSV")
                }) { ButtonLabel("CSV", "share", size = 17) }
                PressButton(Modifier.height(60.dp).widthIn(min = 110.dp), color = C.neutralBtn, onTap = {
                    scope.launch {
                        val json = withContext(Dispatchers.IO) {
                            Export.buildJson(s, vm.repo.events(s.id), vm.repo.revisions(s.id), vm.repo.audioFor(s.id), vm.repo.catalog(), System.currentTimeMillis())
                        }
                        Share.send(ctx, listOf(Share.writeExport(ctx, "$stem.json", json)), "application/json", "Code record JSON")
                    }
                }) { ButtonLabel("JSON", "share", size = 17) }
                if (audio.isNotEmpty()) {
                    PressButton(Modifier.height(60.dp).widthIn(min = 110.dp), color = C.neutralBtn, onTap = {
                        Share.send(ctx, audio.map { Share.fileUri(ctx, it.path) }, "audio/ogg", "Code audio")
                    }) { ButtonLabel("AUDIO", "${audio.size} file${if (audio.size == 1) "" else "s"}", size = 17) }
                }
            }
            SectionTitle("Monitor clock offset")
            Text("Shifts exported times to match the defibrillator printout. JSON keeps both.", fontSize = 13.sp, color = C.dim)
            Text(Fmt.signedOffset(s.monitorOffsetMs), style = Mono, fontSize = 28.sp, modifier = Modifier.padding(vertical = 4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("−1 min" to -60_000L, "−10 s" to -10_000L, "−1 s" to -1_000L, "+1 s" to 1_000L, "+10 s" to 10_000L, "+1 min" to 60_000L, "Reset" to null).forEach { (l, ms) ->
                    PressButton(Modifier.height(52.dp).widthIn(min = 64.dp), color = C.surface2, onTap = {
                        vm.setMonitorOffset(s.id, if (ms == null) 0 else s.monitorOffsetMs + ms)
                    }) { Text(l, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 10.dp)) }
                }
            }
            SectionTitle("Record")
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(C.surface).horizontalScroll(rememberScrollState()).padding(10.dp)) {
                Text(text, style = Mono, fontSize = 13.sp, lineHeight = 18.sp)
            }
            Spacer(Modifier.height(12.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PressButton(Modifier.height(56.dp).widthIn(min = 120.dp), color = C.surface2, onTap = { vm.screen.value = Screen.Log(s.id) }) { ButtonLabel("EDIT LOG", size = 16) }
                if (s.status == SessionStatus.ENDED) {
                    PressButton(Modifier.height(56.dp).widthIn(min = 120.dp), color = C.surface2, onTap = { vm.reopen(s.id) }) { ButtonLabel("REOPEN CODE", size = 16) }
                }
                PressButton(Modifier.height(56.dp).widthIn(min = 120.dp), color = C.surface2, onTap = { confirmDelete = true }) { ButtonLabel("DELETE", size = 16) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this code?") },
            text = { Text("Removes its events and audio from this phone. This cannot be undone.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; vm.deleteSession(s.id) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

// ---------------------------------------------------------------- Full log

@Composable
fun LogScreen(vm: MainViewModel, sessionId: String) {
    val session by remember(sessionId) { vm.observeSession(sessionId) }.collectAsState(null)
    val events by remember(sessionId) { vm.observeEvents(sessionId) }.collectAsState(emptyList())
    val audio by remember(sessionId) { vm.observeAudio(sessionId) }.collectAsState(emptyList())
    var showDeleted by remember { mutableStateOf(false) }
    val s = session ?: return
    val back = { vm.screen.value = if (s.status == SessionStatus.RUNNING) Screen.Main else Screen.Summary(s.id) }
    val rows = events.filter { showDeleted || !it.deleted }.sortedWith(compareBy<EventEntity>({ it.eventOffsetMs }, { it.enteredOffsetMs }))
    FullScreenColumn {
        TopBar("Full log", onBack = back) {
            TextButton(onClick = { showDeleted = !showDeleted }) { Text(if (showDeleted) "Hide deleted" else "Show deleted") }
        }
        Text("Tap a row to edit dose, details or time. Sorted by event time.", fontSize = 13.sp, color = C.dim, modifier = Modifier.padding(horizontal = 12.dp))
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
            items(rows, key = { it.id }) { e ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(10.dp)).background(C.surface)
                        .clickable { vm.sheet.value = Sheet.Edit(e.id) }.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.width(96.dp)) {
                        Text(Fmt.wall(s, e.eventOffsetMs, monitor = false), style = Mono, fontSize = 14.sp)
                        Text(Fmt.tPlus(s, e.eventOffsetMs), style = Mono, fontSize = 13.sp, color = C.dim)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(Fmt.describe(e), fontSize = 16.sp, color = if (e.deleted) C.dim else C.text, fontWeight = if (e.deleted) FontWeight.Normal else FontWeight.Medium)
                        val meta = listOfNotNull(
                            if (e.deleted) "deleted" else null,
                            if (e.revision > 1) "edited (rev ${e.revision})" else null,
                            Fmt.audioOffset(s, audio, e.eventOffsetMs),
                        )
                        if (meta.isNotEmpty()) Text(meta.joinToString(" · "), fontSize = 12.sp, color = C.amber)
                    }
                    PressButton(Modifier.height(48.dp).widthIn(min = 80.dp), color = C.surface2, onTap = {
                        if (e.deleted) vm.restoreEvent(e.id) else vm.undoEvent(e.id)
                    }) { Text(if (e.deleted) "Restore" else "Delete", fontSize = 15.sp) }
                }
            }
            item { Spacer(Modifier.height(32.dp)) }
        }
    }
}

// ---------------------------------------------------------------- Past codes

@Composable
fun PastScreen(vm: MainViewModel, onImport: () -> Unit) {
    val past by vm.past.collectAsState()
    FullScreenColumn {
        TopBar("Past codes", onBack = { vm.screen.value = Screen.Main }) {
            TextButton(onClick = onImport) { Text("Import JSON") }
        }
        if (past.isEmpty()) Text("No codes recorded yet.", color = C.dim, modifier = Modifier.padding(16.dp))
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
            items(past, key = { it.id }) { s ->
                val startWall = s.startWallTime - s.backdateMs
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(10.dp)).background(C.surface)
                        .clickable { vm.screen.value = if (s.status == SessionStatus.RUNNING) Screen.Main else Screen.Summary(s.id) }
                        .padding(14.dp),
                ) {
                    Text(Fmt.date(s, startWall) + "  " + Fmt.wallHm(s, startWall), style = Mono, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(
                        if (s.status == SessionStatus.RUNNING) "Running now" else "Duration ${Fmt.duration((s.endOffsetMs ?: 0) + s.backdateMs)} · ${s.outcome ?: "outcome not recorded"}",
                        fontSize = 15.sp, color = C.dim,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Settings

@Composable
private fun SwitchRow(label: String, checked: Boolean, sub: String? = null, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 17.sp)
            if (sub != null) Text(sub, fontSize = 13.sp, color = C.dim)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

private fun mmss(sec: Int) = Fmt.ago(sec * 1000L)

@Composable
fun SettingsScreen(vm: MainViewModel, onAutoRecord: (Boolean) -> Unit) {
    val cfg by vm.settings.collectAsState()
    val ctx = LocalContext.current
    var confirmReset by remember { mutableStateOf(false) }
    fun set(t: (AppSettings) -> AppSettings) = vm.updateSettings(t)
    FullScreenColumn {
        TopBar("Settings", onBack = { vm.screen.value = Screen.Main })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            SectionTitle("Audio")
            SwitchRow("Record audio automatically", cfg.autoRecord, "Starts when the app opens, before START CODE") { onAutoRecord(it) }
            Stepper("Stop recording after END CODE", "${cfg.stopRecordingAfterEndMin} min", { set { it.copy(stopRecordingAfterEndMin = (it.stopRecordingAfterEndMin - 1).coerceAtLeast(0)) } }, { set { it.copy(stopRecordingAfterEndMin = it.stopRecordingAfterEndMin + 1) } })
            Stepper("Audio retention", "${cfg.audioRetentionDays} d", { set { it.copy(audioRetentionDays = (it.audioRetentionDays - 1).coerceAtLeast(1)) } }, { set { it.copy(audioRetentionDays = it.audioRetentionDays + 1) } })

            SectionTitle("CPR cycle clock")
            Stepper("Cycle length", mmss(cfg.cycleLengthSec), { set { it.copy(cycleLengthSec = (it.cycleLengthSec - 15).coerceAtLeast(30)) } }, { set { it.copy(cycleLengthSec = it.cycleLengthSec + 15) } })
            Stepper("Pre-alert before end", "${cfg.cyclePreAlertSec} s", { set { it.copy(cyclePreAlertSec = (it.cyclePreAlertSec - 5).coerceAtLeast(0)) } }, { set { it.copy(cyclePreAlertSec = (it.cyclePreAlertSec + 5).coerceAtMost(it.cycleLengthSec)) } })
            SwitchRow("Cycle tones", cfg.cycleTones) { v -> set { it.copy(cycleTones = v) } }

            SectionTitle("Epinephrine clock")
            Stepper("Amber at", mmss(cfg.epiAmberSec), { set { it.copy(epiAmberSec = (it.epiAmberSec - 15).coerceAtLeast(15)) } }, { set { it.copy(epiAmberSec = (it.epiAmberSec + 15).coerceAtMost(it.epiRedSec)) } })
            Stepper("Red at", mmss(cfg.epiRedSec), { set { it.copy(epiRedSec = (it.epiRedSec - 15).coerceAtLeast(it.epiAmberSec)) } }, { set { it.copy(epiRedSec = it.epiRedSec + 15) } })
            SwitchRow("Epinephrine tones", cfg.epiTones) { v -> set { it.copy(epiTones = v) } }

            SectionTitle("Alerts")
            Text("Built-in chime (CC0) on the alarm stream: silent mode does not mute it.", fontSize = 13.sp, color = C.dim)
            SwitchRow("Force maximum alarm volume during a code", cfg.forceMaxVolume, "Otherwise follows the alarm volume") { v -> set { it.copy(forceMaxVolume = v) } }
            SwitchRow("Vibration", cfg.vibration) { v -> set { it.copy(vibration = v) } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Cycle" to Alert.CYCLE_END, "Epi" to Alert.EPI_RED).forEach { (l, a) ->
                    PressButton(Modifier.height(52.dp).widthIn(min = 120.dp), color = C.surface2, onTap = {
                        val p = AlertPlayer(ctx.applicationContext)
                        // SoundPool loads asynchronously; give it a moment.
                        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ p.play(a, true, cfg.vibration) }, 400)
                        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ p.release() }, 4000)
                    }) { Text("Test $l tone", fontSize = 15.sp) }
                }
            }

            SectionTitle("Defaults")
            Stepper("Default shock energy", "${cfg.defaultShockJ} J", {
                set { s -> s.copy(defaultShockJ = listOf(120, 150, 200, 300, 360).lastOrNull { it < s.defaultShockJ } ?: s.defaultShockJ) }
            }, { set { s -> s.copy(defaultShockJ = listOf(120, 150, 200, 300, 360).firstOrNull { it > s.defaultShockJ } ?: s.defaultShockJ) } })
            Stepper("Undo window", "${cfg.undoWindowSec} s", { set { it.copy(undoWindowSec = (it.undoWindowSec - 1).coerceAtLeast(3)) } }, { set { it.copy(undoWindowSec = it.undoWindowSec + 1) } })
            PressButton(Modifier.fillMaxWidth().height(56.dp).padding(top = 6.dp), color = C.surface2, onTap = { vm.screen.value = Screen.Catalog }) {
                Text("Drug catalog, quick row and events list", fontSize = 16.sp)
            }

            SectionTitle("Display")
            SwitchRow("Keep screen on during a code", cfg.keepScreenOn) { v -> set { it.copy(keepScreenOn = v) } }
            Text("Theme: dark, high contrast", fontSize = 15.sp, color = C.dim, modifier = Modifier.padding(vertical = 8.dp))

            Spacer(Modifier.height(12.dp))
            TextButton(onClick = { confirmReset = true }) { Text("Reset settings to defaults") }
            SectionTitle("About")
            Text(
                "Code Recorder ${BuildConfig.VERSION_NAME}. A timer and event logger: no CPR feedback, no treatment directives. " +
                    "It supplements the official code record and does not replace it. No network access, no analytics, " +
                    "no patient identifiers. Drug defaults are documentation shortcuts, not dosing guidance: check them against " +
                    "current ACLS guidance and your ED's stock before clinical use.",
                fontSize = 13.sp, color = C.dim,
            )
            Spacer(Modifier.height(32.dp))
        }
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset settings?") },
            text = { Text("Timing thresholds and defaults go back to the shipped values. The catalog is not changed.") },
            confirmButton = { TextButton(onClick = { confirmReset = false; vm.resetSettings() }) { Text("Reset") } },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
        )
    }
}

// ---------------------------------------------------------------- Catalog editor

@Composable
fun CatalogScreen(vm: MainViewModel) {
    val catalog by vm.catalog.collectAsState()
    var tab by remember { mutableStateOf(0) }
    var editing by remember { mutableStateOf<CatalogItem?>(null) }
    var confirmReset by remember { mutableStateOf(false) }
    val list = catalog.filter { if (tab == 0) it.kind != CatalogKind.PROCEDURE else it.kind == CatalogKind.PROCEDURE }
    FullScreenColumn {
        TopBar("Catalog", onBack = { vm.screen.value = Screen.Settings }) {
            TextButton(onClick = {
                editing = CatalogItem(
                    id = "u_" + UUID.randomUUID().toString().take(8),
                    kind = if (tab == 0) CatalogKind.BOLUS else CatalogKind.PROCEDURE,
                    name = "", group = if (tab == 0) "Drugs" else "Other",
                    unit = if (tab == 0) "mg" else null, route = if (tab == 0) "IV/IO" else null,
                    sortOrder = (catalog.maxOfOrNull { it.sortOrder } ?: 0) + 1,
                )
            }) { Text("Add") }
        }
        Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BigChip("Drugs", tab == 0) { tab = 0 }
            BigChip("Events", tab == 1) { tab = 1 }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { confirmReset = true }) { Text("Restore defaults") }
        }
        Text(
            if (tab == 0) "Quick row = drugs placed on the quick row, in this order. Arrows reorder." else "Grouped as shown in the EVENTS sheet. Arrows reorder.",
            fontSize = 13.sp, color = C.dim, modifier = Modifier.padding(12.dp),
        )
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
            items(list, key = { it.id }) { item ->
                val idx = list.indexOf(item)
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(10.dp)).background(C.surface)
                        .clickable { editing = item }.padding(start = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                        Text(item.name, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = if (item.hidden) C.dim else C.text)
                        val meta = listOfNotNull(
                            item.group,
                            when (item.placement) { Placement.PRIMARY -> "primary button"; Placement.QUICK -> "quick row"; Placement.ELECTROLYTES -> "electrolytes menu"; else -> null },
                            if (item.kind != CatalogKind.PROCEDURE) (if (item.numberPad) "number pad" else Fmt.dose(item.firstDose, item.unit) + (item.laterDose?.let { " then " + Fmt.num(it) } ?: "")) else null,
                            if (item.hidden) "hidden" else null,
                        )
                        Text(meta.joinToString(" · "), fontSize = 12.sp, color = C.dim)
                    }
                    TextButton(onClick = { vm.moveCatalogItem(list, idx, -1) }, enabled = idx > 0) { Text("▲", fontSize = 18.sp) }
                    TextButton(onClick = { vm.moveCatalogItem(list, idx, 1) }, enabled = idx < list.size - 1) { Text("▼", fontSize = 18.sp) }
                }
            }
            item { Spacer(Modifier.height(32.dp)) }
        }
    }
    editing?.let { item -> CatalogEditDialog(item, isNew = catalog.none { it.id == item.id }, onSave = { vm.saveCatalogItem(it); editing = null }, onDelete = { vm.deleteCatalogItem(item.id); editing = null }, onDismiss = { editing = null }) }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Restore the default catalog?") },
            text = { Text("Your added, renamed and reordered items are replaced by the shipped list. Logged events are not changed.") },
            confirmButton = { TextButton(onClick = { confirmReset = false; vm.resetCatalog() }) { Text("Restore") } },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CatalogEditDialog(item: CatalogItem, isNew: Boolean, onSave: (CatalogItem) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var d by remember { mutableStateOf(item) }
    var first by remember { mutableStateOf(Fmt.num(item.firstDose)) }
    var later by remember { mutableStateOf(Fmt.num(item.laterDose)) }
    val isDrug = d.kind != CatalogKind.PROCEDURE
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "New item" else "Edit item") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(d.name, { d = d.copy(name = it) }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(d.group, { d = d.copy(group = it) }, label = { Text("Group") }, singleLine = true)
                if (isDrug) {
                    OutlinedTextField(d.shortName.orEmpty(), { d = d.copy(shortName = it.ifBlank { null }) }, label = { Text("Quick-row label") }, singleLine = true)
                    Text("Kind", fontSize = 13.sp, color = C.dim)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(CatalogKind.BOLUS, CatalogKind.INFUSION, CatalogKind.FLUID).forEach { k -> BigChip(k, d.kind == k, height = 44.dp) { d = d.copy(kind = k) } }
                    }
                    OutlinedTextField(first, { first = it }, label = { Text("First dose") }, singleLine = true)
                    OutlinedTextField(later, { later = it }, label = { Text("Later doses (blank = same)") }, singleLine = true)
                    OutlinedTextField(d.unit.orEmpty(), { d = d.copy(unit = it.ifBlank { null }) }, label = { Text("Unit") }, singleLine = true)
                    OutlinedTextField(d.route.orEmpty(), { d = d.copy(route = it.ifBlank { null }) }, label = { Text("Route") }, singleLine = true)
                    if (d.placement != Placement.PRIMARY) {
                        Text("Placement", fontSize = 13.sp, color = C.dim)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            BigChip("Quick row", d.placement == Placement.QUICK, height = 44.dp) { d = d.copy(placement = Placement.QUICK) }
                            BigChip("Electrolytes menu", d.placement == Placement.ELECTROLYTES, height = 44.dp) { d = d.copy(placement = Placement.ELECTROLYTES) }
                            BigChip("Catalog", d.placement == Placement.CATALOG, height = 44.dp) { d = d.copy(placement = Placement.CATALOG) }
                        }
                    }
                    SwitchRow("Number pad instead of a default", d.numberPad) { d = d.copy(numberPad = it) }
                    SwitchRow("Favorite (top of the catalog)", d.favorite) { d = d.copy(favorite = it) }
                } else {
                    OutlinedTextField(d.options, { d = d.copy(options = it) }, label = { Text("Choices, separated by |") })
                    OutlinedTextField(d.inputs, { d = d.copy(inputs = it) }, label = { Text("Numbers, e.g. Tube size:mm;Attempt:#") })
                }
                if (d.placement != Placement.PRIMARY) SwitchRow("Hidden", d.hidden) { d = d.copy(hidden = it) }
            }
        },
        confirmButton = {
            TextButton(enabled = d.name.isNotBlank(), onClick = {
                onSave(d.copy(name = d.name.trim(), firstDose = first.toDoubleOrNull(), laterDose = later.toDoubleOrNull()))
            }) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (!isNew && d.placement != Placement.PRIMARY) TextButton(onClick = onDelete) { Text("Delete") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}
