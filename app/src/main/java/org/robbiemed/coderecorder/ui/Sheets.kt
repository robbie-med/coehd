package org.robbiemed.coderecorder.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.flowOf
import org.robbiemed.coderecorder.data.CatalogItem
import org.robbiemed.coderecorder.data.CatalogKind
import org.robbiemed.coderecorder.data.EventEntity
import org.robbiemed.coderecorder.data.EventType
import org.robbiemed.coderecorder.data.Placement
import org.robbiemed.coderecorder.data.Seed
import org.robbiemed.coderecorder.data.SessionEntity
import org.robbiemed.coderecorder.data.Subtype
import org.robbiemed.coderecorder.domain.CodeEngine
import org.robbiemed.coderecorder.domain.Fmt
import org.robbiemed.coderecorder.domain.Precipitates
import org.robbiemed.coderecorder.domain.Handoff

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SheetHost(vm: MainViewModel) {
    val sheet by vm.sheet.collectAsState()
    val s = sheet ?: return
    key(s) {
        val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val close = { if (vm.sheet.value == s) vm.sheet.value = null }
        ModalBottomSheet(onDismissRequest = close, sheetState = state, containerColor = C.surface, contentColor = C.text) {
            Column(Modifier.padding(horizontal = 16.dp).navigationBarsPadding()) {
                when (s) {
                    is Sheet.Edit -> EditSheet(vm, s.eventId, s.numberPad, close)
                    is Sheet.Rhythm -> RhythmSheet(vm, s.eventId, close)
                    is Sheet.Shock -> ShockSheet(vm, s.eventId, close)
                    is Sheet.Procedure -> ProcedureSheet(vm, s.eventId, s.itemId, close)
                    is Sheet.Infusion -> InfusionSheet(vm, s.itemId, close)
                    is Sheet.Note -> NoteSheet(vm, s.pressElapsed, close)
                    Sheet.Drugs -> DrugsSheet(vm)
                    Sheet.Events -> EventsSheet(vm)
                    Sheet.Handoff -> HandoffSheet(vm, close)
                    is Sheet.Outcome -> OutcomeSheet(vm, s.sessionId, s.endElapsed, close)
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun SheetTitle(text: String, sub: String? = null) {
    Text(text, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    if (sub != null) Text(sub, fontSize = 15.sp, color = C.dim)
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun rememberSession(vm: MainViewModel, id: String?): SessionEntity? {
    val flow = remember(id) { if (id == null) flowOf(null) else vm.observeSession(id) }
    return flow.collectAsState(null).value
}

// ---------------------------------------------------------------- Edit

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditSheet(vm: MainViewModel, eventId: String, numberPadFirst: Boolean, close: () -> Unit) {
    val ev by remember(eventId) { vm.observeEvent(eventId) }.collectAsState(null)
    var draft by remember { mutableStateOf<EventEntity?>(null) }
    var original by remember { mutableStateOf<EventEntity?>(null) }
    LaunchedEffect(ev) { if (draft == null && ev != null) { draft = ev; original = ev } }
    // Saved when the sheet goes away, however it is dismissed: a dismissed sheet keeps the event as edited.
    DisposableEffect(Unit) {
        onDispose {
            val d = draft
            val o = original
            if (d != null && o != null && d != o) vm.updateEvent(d)
        }
    }
    val session = rememberSession(vm, ev?.sessionId)
    val d = draft ?: return
    val s = session ?: return
    val item = vm.item(d.catalogItemId)
    var showPad by remember { mutableStateOf(numberPadFirst) }
    var doseText by remember { mutableStateOf(Fmt.num(d.dose)) }
    var showExact by remember { mutableStateOf(false) }

    Column(Modifier.verticalScroll(rememberScrollState())) {
        SheetTitle(Fmt.describe(d), if (d.deleted) "Deleted (kept in the JSON audit trail)" else null)

        when (d.type) {
            EventType.DRUG, EventType.INFUSION -> {
                if (d.type == EventType.INFUSION) {
                    SectionTitle("Infusion")
                    val names = mapOf(Subtype.INF_START to "Started", Subtype.INF_RATE to "Rate change", Subtype.INF_STOP to "Stopped")
                    ChipFlow(names.values.toList(), names[d.subtype]) { n -> draft = d.copy(subtype = names.entries.first { it.value == n }.key) }
                }
                if (d.subtype != Subtype.INF_STOP) {
                    SectionTitle(if (d.type == EventType.INFUSION) "Rate" else "Dose")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            (doseText.ifEmpty { "—" }) + " " + (d.unit ?: ""), style = Mono, fontSize = 34.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        if (!showPad) TextButton(onClick = { showPad = true }) { Text("Change", fontSize = 17.sp) }
                    }
                    if (showPad) {
                        NumberPad(doseText) { t ->
                            doseText = t
                            draft = d.copy(dose = t.toDoubleOrNull())
                        }
                    }
                    SectionTitle("Unit")
                    ChipFlow((listOfNotNull(item?.unit) + Seed.units).distinct(), d.unit) { draft = d.copy(unit = it) }
                }
                SectionTitle("Route")
                ChipFlow((listOfNotNull(item?.route) + Seed.routes).distinct(), d.route) { draft = d.copy(route = it) }
            }
            EventType.SHOCK -> {
                SectionTitle("Type")
                val names = mapOf(Subtype.DEFIB to "Defibrillation", Subtype.DSED to "Double sequential", Subtype.SYNC to "Sync cardioversion", Subtype.PACING to "Pacing")
                ChipFlow(names.values.toList(), names[d.subtype ?: Subtype.DEFIB]) { n ->
                    val sub = names.entries.first { it.value == n }.key
                    draft = d.copy(subtype = sub, label = when (sub) { Subtype.DEFIB -> "Shock"; Subtype.DSED -> "Double sequential defibrillation"; else -> n })
                }
                if (d.subtype == Subtype.PACING) {
                    SectionTitle("Rate and current")
                    CommitTextField(d.value.orEmpty(), "e.g. Rate 70/min, 80 mA") { draft = draft?.copy(value = it.ifBlank { null }) }
                } else {
                    SectionTitle("Energy")
                    ChipFlow((listOf(50, 100) + Seed.energies).map { "$it J" }, d.energyJ?.let { "$it J" }) { draft = d.copy(energyJ = it.removeSuffix(" J").toInt()) }
                }
            }
            EventType.RHYTHM -> {
                SectionTitle("Rhythm")
                ChipFlow(Seed.rhythms, d.rhythm) { draft = d.copy(rhythm = if (d.rhythm == it) null else it) }
                SectionTitle("POCUS")
                val opts = listOf("POCUS cardiac activity yes", "POCUS cardiac activity no")
                ChipFlow(listOf("Cardiac activity", "No cardiac activity"), when (d.value) { opts[0] -> "Cardiac activity"; opts[1] -> "No cardiac activity"; else -> null }) {
                    val v = if (it == "Cardiac activity") opts[0] else opts[1]
                    draft = d.copy(value = if (d.value == v) null else v)
                }
            }
            EventType.NOTE -> {
                SectionTitle("Note")
                CommitTextField(d.note.orEmpty(), "Note") { draft = draft?.copy(note = it) }
            }
            else -> {
                item?.optionList?.takeIf { it.isNotEmpty() }?.let { opts ->
                    SectionTitle("Choice")
                    ChipFlow(opts, d.value) { draft = d.copy(value = if (d.value == it) null else it) }
                }
                SectionTitle(if (d.type == EventType.HANDOFF) "Value" else "Details")
                CommitTextField(d.value.orEmpty(), "Details") { draft = draft?.copy(value = it.ifBlank { null }) }
            }
        }
        if (d.type != EventType.NOTE) {
            SectionTitle("Note")
            CommitTextField(d.note.orEmpty(), "Optional note") { draft = draft?.copy(note = it.ifBlank { null }) }
        }

        SectionTitle("Time")
        Text("${Fmt.wall(s, d.eventOffsetMs, monitor = false)}   ${Fmt.tPlus(s, d.eventOffsetMs)}", style = Mono, fontSize = 22.sp)
        Spacer(Modifier.height(6.dp))
        Text("Happened earlier", fontSize = 14.sp, color = C.dim)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("−30 s" to -30_000L, "−1 min" to -60_000L, "−2 min" to -120_000L, "−5 min" to -300_000L, "+30 s" to 30_000L, "+1 min" to 60_000L).forEach { (l, ms) ->
                BigChip(l) { draft = draft?.let { it.copy(eventOffsetMs = it.eventOffsetMs + ms) } }
            }
            BigChip("Exact time", selected = showExact) { showExact = !showExact }
        }
        if (showExact) {
            Spacer(Modifier.height(8.dp))
            listOf("Hour" to 3_600_000L, "Minute" to 60_000L, "Second" to 1_000L).forEach { (l, ms) ->
                Stepper(l, Fmt.wall(s, d.eventOffsetMs, monitor = false), { draft = draft?.let { it.copy(eventOffsetMs = it.eventOffsetMs - ms) } }, { draft = draft?.let { it.copy(eventOffsetMs = it.eventOffsetMs + ms) } })
                Spacer(Modifier.height(4.dp))
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PressButton(Modifier.weight(1f).height(64.dp), color = if (d.deleted) C.green else C.start, onTap = {
                draft = d.copy(deleted = !d.deleted)
                close()
            }) { ButtonLabel(if (d.deleted) "RESTORE" else "DELETE", size = 18) }
            PressButton(Modifier.weight(1f).height(64.dp), color = C.epi, onTap = { close() }) { ButtonLabel("DONE", size = 18) }
        }
    }
}

/** Text field that reports every change; callers keep the value in their draft. */
@Composable
fun CommitTextField(initial: String, label: String, numeric: Boolean = false, autoFocus: Boolean = false, onChange: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    val cb by rememberUpdatedState(onChange)
    val fr = remember { FocusRequester() }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it; cb(it) },
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth().focusRequester(fr),
        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 18.sp),
        keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Decimal else KeyboardType.Text, imeAction = ImeAction.Done),
        singleLine = numeric,
    )
    if (autoFocus) LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
}

// ---------------------------------------------------------------- Rhythm / shock / procedure

@Composable
fun RhythmSheet(vm: MainViewModel, eventId: String, close: () -> Unit) {
    val ev by remember(eventId) { vm.observeEvent(eventId) }.collectAsState(null)
    val e = ev ?: return
    val st by vm.codeState.collectAsState()
    val paused = st?.cprPausedMs
    SheetTitle(e.label.ifBlank { "Rhythm check" }, if (paused != null) "CPR paused ${Fmt.ago(paused)}" else "Pick the rhythm, or swipe down to leave it unspecified")
    SectionTitle("POCUS (optional)")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BigChip("Cardiac activity", e.value?.endsWith("yes") == true) { vm.setPocus(e.id, if (e.value?.endsWith("yes") == true) null else true) }
        BigChip("No activity", e.value?.endsWith("no") == true) { vm.setPocus(e.id, if (e.value?.endsWith("no") == true) null else false) }
    }
    SectionTitle("Rhythm")
    Seed.rhythms.chunked(2).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
            row.forEach { r ->
                val color = when (r) { "VF", "pVT" -> C.shock; Seed.PULSE_PRESENT -> C.green; else -> C.neutralBtn }
                PressButton(Modifier.weight(1f).height(76.dp), color = color, border = if (e.rhythm == r) C.text else null, onTap = {
                    vm.setRhythm(e.id, r)
                    close()
                }) { ButtonLabel(r, if (r == Seed.PULSE_PRESENT) "logs ROSC" else null) }
            }
        }
    }
    if (paused != null) {
        Spacer(Modifier.height(4.dp))
        PressButton(Modifier.fillMaxWidth().height(76.dp), color = Color(0xFFECEFF1), contentColor = Color.Black, onTap = { vm.resumeCpr(it) }) {
            ButtonLabel("RESUME CPR", "starts the next cycle")
        }
    }
}

@Composable
fun ShockSheet(vm: MainViewModel, eventId: String, close: () -> Unit) {
    val ev by remember(eventId) { vm.observeEvent(eventId) }.collectAsState(null)
    val e = ev ?: return
    SheetTitle("Shock logged", "Pick the energy")
    Seed.energies.chunked(3).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
            row.forEach { j ->
                PressButton(Modifier.weight(1f).height(76.dp), color = C.shock, border = if (e.energyJ == j) C.text else null, onTap = {
                    vm.setShockEnergy(e.id, j)
                    close()
                }) { ButtonLabel("$j J") }
            }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
    TextButton(onClick = { vm.sheet.value = Sheet.Edit(e.id) }) { Text("More: double sequential, cardioversion, pacing, time, note", fontSize = 16.sp) }
}

@Composable
fun ProcedureSheet(vm: MainViewModel, eventId: String, itemId: String, close: () -> Unit) {
    val ev by remember(eventId) { vm.observeEvent(eventId) }.collectAsState(null)
    val e = ev ?: return
    val item = vm.item(itemId) ?: return
    SheetTitle(item.name, "Logged. Add details or swipe down.")
    if (item.optionList.isNotEmpty()) {
        ChipFlow(item.optionList, null) {
            if (item.id == Seed.P_CPR_PAUSE && it in Seed.CHECK_REASONS) {
                vm.pauseToCheck(e.id, it) // opens the rhythm/pulse check sheet
            } else {
                vm.setProcedureOption(e.id, it)
                if (item.inputList.isEmpty()) close()
            }
        }
    }
    if (item.inputList.isNotEmpty()) {
        val values = remember { mutableStateListOf(*Array(item.inputList.size) { "" }) }
        item.inputList.forEachIndexed { i, (label, unit) ->
            Spacer(Modifier.height(8.dp))
            CommitTextField("", if (unit.isBlank() || unit == "#") label else "$label ($unit)", numeric = true, autoFocus = i == 0) { values[i] = it }
        }
        Spacer(Modifier.height(12.dp))
        PressButton(Modifier.fillMaxWidth().height(64.dp), color = C.epi, onTap = {
            vm.setProcedureInputs(e.id, item.inputList, values.toList())
            close()
        }) { ButtonLabel("SAVE", size = 18) }
    }
}

@Composable
fun InfusionSheet(vm: MainViewModel, itemId: String, close: () -> Unit) {
    val st by vm.codeState.collectAsState()
    val item = vm.item(itemId) ?: return
    val running = st?.runningInfusions?.get(itemId)
    SheetTitle(item.name, running?.let { "Running " + Fmt.dose(it.dose, it.unit).ifEmpty { "(rate not entered)" } + ", set ${Fmt.ago((st?.nowOffsetMs ?: 0) - it.eventOffsetMs)} ago" })
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PressButton(Modifier.weight(1f).height(80.dp), color = C.epi, onTap = { vm.infusionAction(itemId, Subtype.INF_RATE, it) }) { ButtonLabel("RATE CHANGE") }
        PressButton(Modifier.weight(1f).height(80.dp), color = C.start, onTap = { vm.infusionAction(itemId, Subtype.INF_STOP, it); close() }) { ButtonLabel("STOP") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NoteSheet(vm: MainViewModel, pressElapsed: Long, close: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var earlier by remember { mutableStateOf(0L) }
    SheetTitle("Note")
    CommitTextField("", "Free text", autoFocus = true) { text = it }
    SectionTitle("Happened")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Now" to 0L, "30 s ago" to 30_000L, "1 min ago" to 60_000L, "2 min ago" to 120_000L, "5 min ago" to 300_000L, "10 min ago" to 600_000L).forEach { (l, ms) ->
            BigChip(l, earlier == ms) { earlier = ms }
        }
    }
    Spacer(Modifier.height(12.dp))
    PressButton(Modifier.fillMaxWidth().height(64.dp), color = C.epi, enabled = text.isNotBlank(), onTap = {
        vm.saveNote(pressElapsed, earlier, text)
        close()
    }) { ButtonLabel("SAVE NOTE", size = 18) }
}

// ---------------------------------------------------------------- Drugs catalog

@Composable
private fun DrugRow(item: CatalogItem, info: String, sub: String?, vm: MainViewModel) {
    PressButton(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = 3.dp),
        color = C.chip,
        onHold = if (item.kind == CatalogKind.INFUSION) null else { t -> vm.sheet.value = null; vm.logDrug(item.id, t, true) },
        onTap = { t -> vm.sheet.value = null; vm.logDrug(item.id, t, false) },
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(item.name, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                if (sub != null) Text(sub, fontSize = 13.sp, color = C.amber)
            }
            Text(info, fontSize = 15.sp, color = C.dim)
        }
    }
}

@Composable
fun DrugsSheet(vm: MainViewModel) {
    val catalog by vm.catalog.collectAsState()
    val st by vm.codeState.collectAsState()
    var q by remember { mutableStateOf("") }
    val drugs = catalog.filter { it.kind != CatalogKind.PROCEDURE && !it.hidden }
    val now = st?.nowOffsetMs ?: 0
    fun info(i: CatalogItem): String = when {
        i.kind == CatalogKind.INFUSION -> if (st?.runningInfusions?.containsKey(i.id) == true) "change / stop" else "start, enter rate"
        i.numberPad -> "enter ${i.unit ?: "dose"}"
        else -> listOf(Fmt.dose(CodeEngine.nextDose(i.firstDose, i.laterDose, st?.drugHistory?.get(i.id)?.first ?: 0), i.unit), i.route.orEmpty()).joinToString(" ")
    }
    fun sub(i: CatalogItem): String? {
        st?.let { s -> Precipitates.recentConflict(i.id, s.drugHistory, now) }?.let { (id, ago) -> return "⚠ " + Precipitates.flag(vm.item(id)?.chipLabel ?: id, ago) }
        st?.runningInfusions?.get(i.id)?.let { return "running " + Fmt.dose(it.dose, it.unit).ifEmpty { "(rate not entered)" } }
        val h = st?.drugHistory?.get(i.id) ?: return null
        return "last given ${Fmt.ago(now - h.second)} ago · x${h.first}"
    }
    SheetTitle("Drugs", "Tap logs at the default. Hold to log and edit.")
    OutlinedTextField(q, { q = it }, label = { Text("Search") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(6.dp))
    LazyColumn(Modifier.fillMaxHeight(0.85f)) {
        if (q.isNotBlank()) {
            items(drugs.filter { it.name.contains(q, true) || it.chipLabel.contains(q, true) }, key = { it.id }) { DrugRow(it, info(it), sub(it), vm) }
        } else {
            val recent = st?.drugHistory?.entries?.sortedByDescending { it.value.second }?.mapNotNull { e -> drugs.firstOrNull { it.id == e.key } }.orEmpty()
            val fav = drugs.filter { it.favorite || it.placement == Placement.QUICK || it.placement == Placement.ELECTROLYTES || it.placement == Placement.PRIMARY }
            val top = (recent.take(5) + fav).distinctBy { it.id }
            item { SectionTitle("Favorites and recent") }
            items(top, key = { "top_" + it.id }) { DrugRow(it, info(it), sub(it), vm) }
            drugs.groupBy { it.group }.forEach { (group, list) ->
                item { SectionTitle(group) }
                items(list, key = { it.id }) { DrugRow(it, info(it), sub(it), vm) }
            }
        }
    }
}

// ---------------------------------------------------------------- Events (procedures)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EventsSheet(vm: MainViewModel) {
    val catalog by vm.catalog.collectAsState()
    var q by remember { mutableStateOf("") }
    val procs = catalog.filter { it.kind == CatalogKind.PROCEDURE && !it.hidden }
    SheetTitle("Events", "Tap logs it now; details come after.")
    OutlinedTextField(q, { q = it }, label = { Text("Search") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(6.dp))
    Column(Modifier.fillMaxHeight(0.85f).verticalScroll(rememberScrollState())) {
        PressButton(Modifier.fillMaxWidth().height(60.dp), color = C.neutralBtn, onTap = { vm.sheet.value = Sheet.Note(it) }) {
            ButtonLabel("FREE-TEXT NOTE", size = 18)
        }
        val shown = if (q.isBlank()) procs else procs.filter { it.name.contains(q, true) || it.group.contains(q, true) }
        shown.groupBy { it.group }.forEach { (group, list) ->
            SectionTitle(group)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                list.forEach { item ->
                    PressButton(Modifier.heightIn(min = 60.dp).widthIn(min = 96.dp), color = C.chip, onTap = { vm.logProcedure(item.id, it) }) {
                        Text(item.name, fontSize = 17.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- EMS handoff

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HandoffSheet(vm: MainViewModel, close: () -> Unit) {
    val events by vm.activeEvents.collectAsState()
    val session by vm.active.collectAsState()
    val vals = Handoff.values(events).mapValues { it.value.value }
    fun toggle(key: String, v: String) = vm.setHandoff(key, if (vals[key] == v) null else v)

    Column(Modifier.fillMaxHeight(0.9f).verticalScroll(rememberScrollState())) {
        SheetTitle("EMS handoff", "Every field is optional and is logged when entered.")

        SectionTitle("Arrest time")
        val arrest = vals[Handoff.ARREST_TIME]?.toLongOrNull()
        val nowWall = System.currentTimeMillis()
        Text(
            if (arrest == null) "Not set" else {
                val label = session?.let { Fmt.wallHm(it, arrest) } ?: Fmt.hmsLocal(arrest).take(5)
                "$label  (${(nowWall - arrest) / 60_000} min ago)"
            },
            style = Mono, fontSize = 22.sp,
        )
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(5, 10, 15, 20, 30, 45, 60).forEach { m ->
                BigChip("$m min ago") { vm.setHandoff(Handoff.ARREST_TIME, (nowWall - m * 60_000L).toString()) }
            }
        }
        if (arrest != null) {
            Spacer(Modifier.height(6.dp))
            Stepper("Adjust clock time", session?.let { Fmt.wallHm(it, arrest) } ?: "", {
                vm.setHandoff(Handoff.ARREST_TIME, (arrest - 60_000L).toString())
            }, { vm.setHandoff(Handoff.ARREST_TIME, (arrest + 60_000L).toString()) })
            TextButton(onClick = { vm.setHandoff(Handoff.ARREST_TIME, null) }) { Text("Clear arrest time") }
        }

        SectionTitle("Witnessed")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Yes", "No").forEach { BigChip(it, vals[Handoff.WITNESSED] == it) { toggle(Handoff.WITNESSED, it) } }
            Spacer(Modifier.widthIn(min = 8.dp))
            listOf("EMS", "Bystander").forEach { BigChip(it, vals[Handoff.WITNESS_BY] == it) { toggle(Handoff.WITNESS_BY, it) } }
        }
        SectionTitle("Bystander CPR")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Yes", "No").forEach { BigChip(it, vals[Handoff.BYSTANDER_CPR] == it) { toggle(Handoff.BYSTANDER_CPR, it) } }
        }
        SectionTitle("AED used")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Yes", "No").forEach { BigChip(it, vals[Handoff.AED] == it) { toggle(Handoff.AED, it) } }
        }
        SectionTitle("EMS initial rhythm")
        ChipFlow(Handoff.rhythms, vals[Handoff.EMS_RHYTHM]) { toggle(Handoff.EMS_RHYTHM, it) }

        SectionTitle("Prehospital counts")
        val shocks = vals[Handoff.EMS_SHOCKS]?.toIntOrNull()
        Stepper("Shocks", shocks?.toString() ?: "—", { vm.setHandoff(Handoff.EMS_SHOCKS, ((shocks ?: 1) - 1).coerceAtLeast(0).toString()) }, { vm.setHandoff(Handoff.EMS_SHOCKS, ((shocks ?: 0) + 1).toString()) })
        Spacer(Modifier.height(6.dp))
        val epi = vals[Handoff.EMS_EPI]?.toIntOrNull()
        Stepper("Epinephrine doses", epi?.toString() ?: "—", { vm.setHandoff(Handoff.EMS_EPI, ((epi ?: 1) - 1).coerceAtLeast(0).toString()) }, { vm.setHandoff(Handoff.EMS_EPI, ((epi ?: 0) + 1).toString()) })

        SectionTitle("Other prehospital meds")
        HandoffText(vm, Handoff.EMS_MEDS, vals[Handoff.EMS_MEDS].orEmpty(), "Free text")

        SectionTitle("Airway placed")
        ChipFlow(Handoff.airways, vals[Handoff.AIRWAY]) { toggle(Handoff.AIRWAY, it) }
        SectionTitle("Access placed (pick all)")
        val access = Handoff.accessSet(vals[Handoff.ACCESS])
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Handoff.accesses.forEach { o -> BigChip(o, o in access) { vm.setHandoff(Handoff.ACCESS, Handoff.toggleAccess(vals[Handoff.ACCESS], o)) } }
        }
        SectionTitle("ROSC in the field")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Yes", "No").forEach { BigChip(it, vals[Handoff.FIELD_ROSC] == it) { toggle(Handoff.FIELD_ROSC, it) } }
        }
        SectionTitle("Note")
        HandoffText(vm, Handoff.NOTE, vals[Handoff.NOTE].orEmpty(), "Free text")

        Spacer(Modifier.height(12.dp))
        PressButton(Modifier.fillMaxWidth().height(64.dp), color = C.epi, onTap = { close() }) { ButtonLabel("DONE", size = 18) }
    }
}

/** Free-text handoff field: saved when the field is left or the sheet closes. */
@Composable
private fun HandoffText(vm: MainViewModel, key: String, initial: String, label: String) {
    var text by remember { mutableStateOf(initial) }
    DisposableEffect(Unit) { onDispose { if (text != initial) vm.setHandoff(key, text) } }
    OutlinedTextField(
        value = text, onValueChange = { text = it }, label = { Text(label) }, modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { vm.setHandoff(key, text) }),
    )
}

// ---------------------------------------------------------------- Outcome

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OutcomeSheet(vm: MainViewModel, sessionId: String, endElapsed: Long, close: () -> Unit) {
    var outcome by remember { mutableStateOf<String?>(null) }
    var dest by remember { mutableStateOf<String?>(null) }
    val st by vm.codeState.collectAsState()
    if (outcome == null && st?.inArrest == false) LaunchedEffect(Unit) { outcome = "ROSC" }
    SheetTitle("End code", "The end time is when the hold completed. Pick the outcome.")
    SectionTitle("Outcome")
    ChipFlow(listOf("ROSC", "Death", "Ongoing CPR", "Other"), outcome) { outcome = if (outcome == it) null else it }
    if (outcome != "Death") {
        SectionTitle("Destination")
        ChipFlow(listOf("Cath lab", "ICU", "OR", "CT", "Other hospital"), dest) { dest = if (dest == it) null else it }
    }
    val text = buildString {
        append(outcome ?: "Not recorded")
        if (outcome != "Death" && dest != null) append(", to ").append(if (dest!!.all { it.isUpperCase() }) dest else dest!!.lowercase())
    }
    Spacer(Modifier.height(8.dp))
    Text("Outcome: $text", fontSize = 17.sp)
    if (outcome == "Death") Text("Time of death is logged at the end time unless already logged.", fontSize = 14.sp, color = C.dim)
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PressButton(Modifier.weight(1f).height(64.dp), color = C.surface2, onTap = { close() }) { ButtonLabel("KEEP RUNNING", size = 16) }
        PressButton(Modifier.weight(1f).height(64.dp), color = C.start, onTap = { vm.endCode(sessionId, endElapsed, text, outcome == "Death") }) {
            ButtonLabel("END CODE", size = 18)
        }
    }
}
