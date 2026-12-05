package org.robbiemed.coderecorder.ui

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.robbiemed.coderecorder.CodeRecorderApp
import org.robbiemed.coderecorder.data.CatalogItem
import org.robbiemed.coderecorder.data.CatalogKind
import org.robbiemed.coderecorder.data.EventEntity
import org.robbiemed.coderecorder.data.EventType
import org.robbiemed.coderecorder.data.Placement
import org.robbiemed.coderecorder.data.Seed
import org.robbiemed.coderecorder.data.SessionEntity
import org.robbiemed.coderecorder.data.SessionStatus
import org.robbiemed.coderecorder.data.Subtype
import org.robbiemed.coderecorder.data.offsetAt
import org.robbiemed.coderecorder.domain.AppSettings
import org.robbiemed.coderecorder.domain.CodeEngine
import org.robbiemed.coderecorder.domain.CodeState
import org.robbiemed.coderecorder.domain.Export
import org.robbiemed.coderecorder.domain.Fmt
import org.robbiemed.coderecorder.domain.Precipitates
import org.robbiemed.coderecorder.domain.Handoff
import org.robbiemed.coderecorder.service.CodeService
import org.robbiemed.coderecorder.service.RecorderState

sealed interface Screen {
    data object Main : Screen
    data class Summary(val sessionId: String) : Screen
    data class Log(val sessionId: String) : Screen
    data object Past : Screen
    data object Settings : Screen
    data object Catalog : Screen
}

sealed interface Sheet {
    data class Edit(val eventId: String, val numberPad: Boolean = false) : Sheet
    data class Rhythm(val eventId: String) : Sheet
    data class Shock(val eventId: String) : Sheet
    data class Procedure(val eventId: String, val itemId: String) : Sheet
    data class Infusion(val itemId: String) : Sheet
    data class Note(val pressElapsed: Long) : Sheet
    data object Drugs : Sheet
    data object Events : Sheet
    data object Handoff : Sheet
    data class Outcome(val sessionId: String, val endElapsed: Long) : Sheet
}

data class UndoInfo(val eventId: String, val text: String, val untilElapsed: Long, val warning: String? = null)

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as CodeRecorderApp
    val repo = app.repo
    private val time = app.time

    val settings: StateFlow<AppSettings> = app.settings.flow
    val recording = RecorderState.state

    val screen = MutableStateFlow<Screen>(Screen.Main)
    val sheet = MutableStateFlow<Sheet?>(null)
    val undo = MutableStateFlow<UndoInfo?>(null)

    val active: StateFlow<SessionEntity?> = repo.observeActive().stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val activeEvents: StateFlow<List<EventEntity>> = active
        .flatMapLatest { s -> if (s == null) flowOf(emptyList()) else repo.observeEvents(s.id) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val catalog: StateFlow<List<CatalogItem>> = repo.observeCatalog().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val past = repo.observePast().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    /** elapsedRealtime, ticking for the clocks. */
    val now: StateFlow<Long> = flow {
        while (currentCoroutineContext().isActive) {
            emit(SystemClock.elapsedRealtime())
            delay(200)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SystemClock.elapsedRealtime())

    val codeState: StateFlow<CodeState?> = combine(active, activeEvents, now, settings) { s, ev, n, cfg ->
        if (s == null || s.status != SessionStatus.RUNNING) null
        else CodeEngine.compute(s, ev, s.offsetAt(time, n), cfg.thresholds)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun observeEvent(id: String): Flow<EventEntity?> = repo.observeEvent(id)
    fun observeSession(id: String) = repo.observeSession(id)
    fun observeEvents(id: String) = repo.observeEvents(id)
    fun observeAudio(id: String) = repo.observeAudio(id)

    fun item(id: String?): CatalogItem? = catalog.value.firstOrNull { it.id == id }

    // --- helpers ---

    private suspend fun running(): SessionEntity? = active.value?.takeIf { it.status == SessionStatus.RUNNING }
        ?: repo.dao.active()?.takeIf { it.status == SessionStatus.RUNNING }

    private fun logged(e: EventEntity, open: Sheet? = null, warning: String? = null) {
        undo.value = UndoInfo(e.id, Fmt.describe(e), SystemClock.elapsedRealtime() + settings.value.undoWindowSec * 1000L, warning)
        if (open != null) sheet.value = open
    }

    private fun launchLog(block: suspend (SessionEntity) -> Unit) = viewModelScope.launch {
        val s = running() ?: return@launch
        block(s)
    }

    // --- START / END ---

    fun startCode(pressElapsed: Long) = viewModelScope.launch {
        repo.startCode(pressElapsed)
        CodeService.syncCode(app)
        screen.value = Screen.Main
    }

    /** Called when the app opens: make sure a running code has its service. */
    fun resumeServiceIfRunning() = viewModelScope.launch {
        if (repo.dao.active()?.status == SessionStatus.RUNNING) CodeService.syncCode(app)
    }

    fun requestEnd(pressElapsed: Long) = viewModelScope.launch {
        val s = running() ?: return@launch
        sheet.value = Sheet.Outcome(s.id, pressElapsed)
    }

    fun endCode(sessionId: String, endElapsed: Long, outcome: String, death: Boolean) = viewModelScope.launch {
        val s = repo.session(sessionId) ?: return@launch
        if (death) {
            val hasTod = CodeEngine.live(repo.events(sessionId)).any { it.type == EventType.STATE && it.subtype == Subtype.TOD }
            if (!hasTod) repo.log(s, EventEntity(id = "", sessionId = "", type = EventType.STATE, subtype = Subtype.TOD, label = "Time of death", eventOffsetMs = 0, enteredOffsetMs = 0), endElapsed)
        }
        repo.endCode(sessionId, endElapsed, outcome)
        sheet.value = null
        undo.value = null
        screen.value = Screen.Summary(sessionId)
    }

    fun reopen(sessionId: String) = viewModelScope.launch {
        repo.reopen(sessionId)
        CodeService.syncCode(app)
        screen.value = Screen.Main
    }

    fun backdate(minutes: Int) = viewModelScope.launch {
        val s = running() ?: return@launch
        repo.updateSession(s.copy(backdateMs = (s.backdateMs + minutes * 60_000L).coerceAtLeast(0)))
    }

    // --- Primary buttons ---

    private fun drugTemplate(item: CatalogItem, dose: Double?) = EventEntity(
        id = "", sessionId = "", type = EventType.DRUG, catalogItemId = item.id, label = item.name,
        dose = dose, unit = item.unit, route = item.route, eventOffsetMs = 0, enteredOffsetMs = 0,
    )

    /** Logs a catalog drug. Hold opens the edit sheet; number-pad drugs always open it (event already logged). */
    fun logDrug(itemId: String, pressElapsed: Long, hold: Boolean) = launchLog { s ->
        val item = item(itemId) ?: repo.catalog().firstOrNull { it.id == itemId } ?: return@launchLog
        if (item.kind == CatalogKind.INFUSION) {
            val runningInf = codeState.value?.runningInfusions?.get(item.id)
            if (runningInf == null) {
                val e = repo.log(s, infusionTemplate(item, Subtype.INF_START), pressElapsed)
                logged(e, Sheet.Edit(e.id, numberPad = true))
            } else {
                sheet.value = Sheet.Infusion(item.id)
            }
            return@launchLog
        }
        val prior = repo.priorDoses(s.id, item.id)
        val dose = if (item.numberPad) null else CodeEngine.nextDose(item.firstDose, item.laterDose, prior)
        val e = repo.log(s, drugTemplate(item, dose), pressElapsed)
        // Bicarbonate/calcium: flag it if the other was logged recently (never blocks the dose).
        val warning = codeState.value?.let { st -> Precipitates.recentConflict(item.id, st.drugHistory, e.eventOffsetMs) }
            ?.let { (otherId, ago) -> Precipitates.flag(item(otherId)?.name ?: otherId, ago) }
        logged(e, if (item.numberPad || dose == null) Sheet.Edit(e.id, numberPad = true) else if (hold) Sheet.Edit(e.id) else null, warning)
    }

    private fun infusionTemplate(item: CatalogItem, subtype: String) = EventEntity(
        id = "", sessionId = "", type = EventType.INFUSION, subtype = subtype, catalogItemId = item.id, label = item.name,
        unit = item.unit, route = item.route, eventOffsetMs = 0, enteredOffsetMs = 0,
    )

    fun infusionAction(itemId: String, subtype: String, pressElapsed: Long) = launchLog { s ->
        val item = item(itemId) ?: return@launchLog
        val e = repo.log(s, infusionTemplate(item, subtype), pressElapsed)
        logged(e, if (subtype == Subtype.INF_STOP) null else Sheet.Edit(e.id, numberPad = true))
        if (subtype == Subtype.INF_STOP) sheet.value = null
    }

    fun logShock(pressElapsed: Long, hold: Boolean) = launchLog { s ->
        val energy = codeState.value?.lastEnergyJ ?: settings.value.defaultShockJ
        val e = repo.log(
            s,
            EventEntity(id = "", sessionId = "", type = EventType.SHOCK, subtype = Subtype.DEFIB, label = "Shock", energyJ = energy, eventOffsetMs = 0, enteredOffsetMs = 0),
            pressElapsed,
        )
        logged(e, if (hold) Sheet.Shock(e.id) else null)
    }

    fun rhythmCheck(pressElapsed: Long) = launchLog { s ->
        val e = repo.log(s, EventEntity(id = "", sessionId = "", type = EventType.RHYTHM, label = "Rhythm check", eventOffsetMs = 0, enteredOffsetMs = 0), pressElapsed)
        logged(e, Sheet.Rhythm(e.id))
    }

    fun setRhythm(eventId: String, rhythm: String) = viewModelScope.launch {
        val e = repo.event(eventId) ?: return@launch
        repo.update(e.copy(rhythm = rhythm))
        if (rhythm == Seed.PULSE_PRESENT) {
            val s = repo.session(e.sessionId) ?: return@launch
            val hasRoscAfter = CodeEngine.live(repo.events(s.id)).any { CodeEngine.isRosc(it) && it.eventOffsetMs >= e.eventOffsetMs }
            if (!hasRoscAfter) {
                val r = repo.logAtOffset(s, stateTemplate(Subtype.ROSC, "ROSC"), e.eventOffsetMs)
                logged(r)
            }
        }
    }

    fun setPocus(eventId: String, activity: Boolean?) = viewModelScope.launch {
        val e = repo.event(eventId) ?: return@launch
        repo.update(e.copy(value = activity?.let { if (it) "POCUS cardiac activity yes" else "POCUS cardiac activity no" }))
    }

    fun setShockEnergy(eventId: String, energy: Int) = viewModelScope.launch {
        val e = repo.event(eventId) ?: return@launch
        repo.update(e.copy(energyJ = energy))
    }

    private fun stateTemplate(subtype: String, label: String, value: String? = null) = EventEntity(
        id = "", sessionId = "", type = EventType.STATE, subtype = subtype, label = label, value = value, eventOffsetMs = 0, enteredOffsetMs = 0,
    )

    fun rosc(pressElapsed: Long) = launchLog { s -> logged(repo.log(s, stateTemplate(Subtype.ROSC, "ROSC"), pressElapsed)) }
    fun rearrest(pressElapsed: Long) = launchLog { s -> logged(repo.log(s, stateTemplate(Subtype.REARREST, "Re-arrest"), pressElapsed)) }
    fun restartCycle(pressElapsed: Long) = launchLog { s -> logged(repo.log(s, stateTemplate(Subtype.CYCLE, "CPR cycle clock restarted"), pressElapsed)) }

    /** Compressions resumed after a rhythm/pulse check or a logged pause; starts the next cycle after a check. */
    fun resumeCpr(pressElapsed: Long) = launchLog { s ->
        logged(repo.log(s, stateTemplate(Subtype.CPR_RESUME, "CPR resumed"), pressElapsed))
        if (sheet.value is Sheet.Rhythm) sheet.value = null
    }

    /** EVENTS → CPR paused → Rhythm check / Pulse check: the pause becomes a check and opens the check sheet. */
    fun pauseToCheck(eventId: String, reason: String) = viewModelScope.launch {
        val e = repo.event(eventId) ?: return@launch
        repo.update(e.copy(type = EventType.RHYTHM, catalogItemId = null, label = reason, value = null))
        sheet.value = Sheet.Rhythm(e.id)
    }

    /** EVENTS sheet item: logged on the tap, then a detail sheet if it has choices. */
    fun logProcedure(itemId: String, pressElapsed: Long) = launchLog { s ->
        val item = item(itemId) ?: return@launchLog
        val needsDetail = item.optionList.isNotEmpty() || item.inputList.isNotEmpty()
        val template = when (item.id) {
            Seed.P_ROSC -> stateTemplate(Subtype.ROSC, "ROSC")
            Seed.P_REARREST -> stateTemplate(Subtype.REARREST, "Re-arrest")
            Seed.P_TOD -> stateTemplate(Subtype.TOD, "Time of death")
            Seed.P_TRANSFER -> stateTemplate(Subtype.TRANSFER, "Transfer")
            Seed.P_SYNC -> EventEntity(id = "", sessionId = "", type = EventType.SHOCK, subtype = Subtype.SYNC, label = item.name, eventOffsetMs = 0, enteredOffsetMs = 0)
            Seed.P_PACING -> EventEntity(id = "", sessionId = "", type = EventType.SHOCK, subtype = Subtype.PACING, label = item.name, eventOffsetMs = 0, enteredOffsetMs = 0)
            Seed.P_DSED -> EventEntity(id = "", sessionId = "", type = EventType.SHOCK, subtype = Subtype.DSED, label = item.name, eventOffsetMs = 0, enteredOffsetMs = 0)
            else -> EventEntity(id = "", sessionId = "", type = EventType.PROCEDURE, label = item.name, eventOffsetMs = 0, enteredOffsetMs = 0)
        }.copy(catalogItemId = item.id)
        val e = repo.log(s, template, pressElapsed)
        logged(e, if (needsDetail) Sheet.Procedure(e.id, item.id) else null)
        if (!needsDetail) sheet.value = null
    }

    fun setProcedureOption(eventId: String, option: String) = viewModelScope.launch {
        val e = repo.event(eventId) ?: return@launch
        val next = if (e.type == EventType.SHOCK && e.subtype == Subtype.SYNC) {
            e.copy(energyJ = option.filter { it.isDigit() }.toIntOrNull())
        } else if (e.type == EventType.STATE && e.subtype == Subtype.TRANSFER) {
            e.copy(value = "to " + if (option.all { it.isUpperCase() }) option else option.lowercase())
        } else {
            e.copy(value = option)
        }
        repo.update(next)
    }

    fun setProcedureInputs(eventId: String, inputs: List<Pair<String, String>>, values: List<String>) = viewModelScope.launch {
        val e = repo.event(eventId) ?: return@launch
        val parts = inputs.zip(values).filter { it.second.isNotBlank() }.map { (spec, v) ->
            val (label, unit) = spec
            val withUnit = when {
                unit == "#" || unit.isBlank() -> v
                unit.startsWith("/") -> v + unit
                else -> "$v $unit"
            }
            val l = label.replaceFirstChar { it.lowercase() }
            if (inputs.size == 1) withUnit else if (unit == "#") "$l $v" else "$l $withUnit"
        }
        val text = parts.joinToString(", ").ifBlank { null }
        repo.update(e.copy(value = text))
    }

    fun saveNote(pressElapsed: Long, earlierMs: Long, text: String) = viewModelScope.launch {
        if (text.isBlank()) return@launch
        val s = running() ?: repo.ensureSession()
        val e = repo.log(s, EventEntity(id = "", sessionId = "", type = EventType.NOTE, label = "Note", note = text.trim(), eventOffsetMs = 0, enteredOffsetMs = 0), pressElapsed - earlierMs)
        logged(e)
    }

    // --- Handoff ---

    fun setHandoff(key: String, value: String?) = viewModelScope.launch {
        val s = repo.ensureSession()
        val existing = Handoff.values(repo.events(s.id))[key]
        val v = value?.trim()?.ifBlank { null }
        when {
            existing != null && v == null -> repo.setDeleted(existing.id, true)
            existing != null -> if (existing.value != v) repo.update(existing.copy(value = v))
            v != null -> repo.log(
                s,
                EventEntity(id = "", sessionId = "", type = EventType.HANDOFF, subtype = key, label = Handoff.labels[key] ?: key, value = v, eventOffsetMs = 0, enteredOffsetMs = 0),
            )
        }
    }

    // --- Undo / edit ---

    fun undoEvent(id: String) = viewModelScope.launch {
        repo.setDeleted(id, true)
        if (undo.value?.eventId == id) undo.value = null
    }

    fun restoreEvent(id: String) = viewModelScope.launch { repo.setDeleted(id, false) }
    fun updateEvent(e: EventEntity) = viewModelScope.launch { repo.update(e) }
    fun dismissUndo() {
        undo.value = null
    }

    fun setMonitorOffset(sessionId: String, ms: Long) = viewModelScope.launch {
        repo.session(sessionId)?.let { repo.updateSession(it.copy(monitorOffsetMs = ms)) }
    }

    fun deleteSession(id: String) = viewModelScope.launch {
        repo.deleteSession(id)
        screen.value = Screen.Past
    }

    fun importJson(text: String, onDone: (String?) -> Unit) = viewModelScope.launch {
        val r = runCatching { repo.import(Export.parseJson(text)) }
        onDone(r.exceptionOrNull()?.let { "Import failed: ${it.message}" })
    }

    // --- Recording ---

    fun startRecording() = CodeService.startRecording(app)
    fun stopRecording() = CodeService.stopRecording(app)

    // --- Settings & catalog ---

    fun updateSettings(transform: (AppSettings) -> AppSettings) = app.settings.update(transform)
    fun resetSettings() = app.settings.reset()

    fun saveCatalogItem(item: CatalogItem) = viewModelScope.launch { repo.upsertCatalog(listOf(item)) }
    fun deleteCatalogItem(id: String) = viewModelScope.launch { repo.deleteCatalogItem(id) }
    fun resetCatalog() = viewModelScope.launch { repo.resetCatalog() }

    /** Moves an item up or down among the items shown with it, renumbering that list. */
    fun moveCatalogItem(list: List<CatalogItem>, index: Int, delta: Int) = viewModelScope.launch {
        val target = index + delta
        if (index !in list.indices || target !in list.indices) return@launch
        val m = list.toMutableList()
        val it = m.removeAt(index)
        m.add(target, it)
        val base = list.minOf { c -> c.sortOrder }
        repo.upsertCatalog(m.mapIndexed { i, c -> c.copy(sortOrder = base + i) })
    }

    fun quickRow(items: List<CatalogItem>) = items.filter { it.placement == Placement.QUICK && !it.hidden && it.kind != CatalogKind.PROCEDURE }
    fun electrolytes(items: List<CatalogItem>) = items.filter { it.placement == Placement.ELECTROLYTES && !it.hidden && it.kind != CatalogKind.PROCEDURE }
}
