package org.robbiemed.coderecorder.data

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import org.robbiemed.coderecorder.BuildConfig
import org.robbiemed.coderecorder.domain.CodeEngine
import org.robbiemed.coderecorder.domain.Export
import org.robbiemed.coderecorder.domain.SessionExport
import java.io.File
import java.time.ZoneId
import java.util.UUID

/** Time source. Intervals come from elapsedRealtime; wall time is only for display. */
interface TimeSource {
    fun elapsed(): Long
    fun wall(): Long
    fun bootCount(): Int
}

class AndroidTime(private val context: Context) : TimeSource {
    override fun elapsed() = SystemClock.elapsedRealtime()
    override fun wall() = System.currentTimeMillis()
    override fun bootCount(): Int = runCatching { Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT) }.getOrDefault(-1)
}

/** Offset from the START CODE tap for something that happened at [elapsedAt] (an elapsedRealtime reading). */
fun SessionEntity.offsetAt(time: TimeSource, elapsedAt: Long = time.elapsed()): Long {
    return if (bootCount == time.bootCount() && elapsedAt >= 0) {
        elapsedAt - startElapsed
    } else {
        // Rebooted mid-code: elapsedRealtime restarted, fall back to wall time.
        (time.wall() - (time.elapsed() - elapsedAt)) - startWallTime
    }
}

class Repository(private val db: AppDatabase, private val time: TimeSource, private val filesDir: File) {
    val dao = db.dao()

    fun observeActive(): Flow<SessionEntity?> = dao.observeActive()
    fun observeSession(id: String) = dao.observeSession(id)
    fun observeEvents(id: String) = dao.observeEvents(id)
    fun observePast() = dao.observePast()
    fun observeCatalog() = dao.observeCatalog()
    fun observeAudio(id: String) = dao.observeAudio(id)
    fun observeEvent(id: String) = dao.observeEvent(id)

    /** Seeds the catalog on first run; later versions only add default items the install has never had. */
    suspend fun seedCatalog(installedVersion: Int): Int {
        if (dao.catalogCount() == 0) {
            dao.upsertCatalog(Seed.catalog())
        } else if (installedVersion < Seed.VERSION) {
            val have = dao.catalog().map { it.id }.toSet()
            val base = (dao.catalog().maxOfOrNull { it.sortOrder } ?: 0) + 1
            dao.upsertCatalog(Seed.catalog().filter { it.id !in have }.mapIndexed { i, c -> c.copy(sortOrder = base + i) })
            if (installedVersion < 3) {
                // Move the default electrolytes into the menu unless the user already placed them elsewhere.
                val moved = dao.catalog().filter {
                    it.id in Seed.ELECTROLYTE_IDS && (it.placement == Placement.QUICK || it.id == "cagluc" && it.placement == Placement.CATALOG)
                }.map { it.copy(placement = Placement.ELECTROLYTES) }
                if (moved.isNotEmpty()) dao.upsertCatalog(moved)
            }
        }
        return Seed.VERSION
    }

    private fun newSession(status: String, elapsedAt: Long): SessionEntity {
        val wallAt = time.wall() - (time.elapsed() - elapsedAt)
        return SessionEntity(
            id = UUID.randomUUID().toString(),
            status = status,
            startWallTime = wallAt,
            startElapsed = elapsedAt,
            bootCount = time.bootCount(),
            zoneId = ZoneId.systemDefault().id,
            appVersion = BuildConfig.VERSION_NAME,
            createdWallTime = time.wall(),
        )
    }

    /** The active session, creating a PENDING one (for handoff before START CODE) if none. */
    suspend fun ensureSession(): SessionEntity = db.withTransaction {
        dao.active() ?: newSession(SessionStatus.PENDING, time.elapsed()).also { dao.insertSession(it) }
    }

    /** START CODE. [pressElapsed] is the elapsedRealtime of the first touch. */
    suspend fun startCode(pressElapsed: Long): SessionEntity = db.withTransaction {
        val active = dao.active()
        when {
            active == null -> newSession(SessionStatus.RUNNING, pressElapsed).also { dao.insertSession(it) }
            active.status == SessionStatus.RUNNING -> active
            else -> {
                // Rebase the pending session on the START CODE tap; handoff entries end up at negative offsets.
                val delta = active.offsetAt(time, pressElapsed)
                dao.shiftEvents(active.id, delta)
                val fresh = newSession(SessionStatus.RUNNING, pressElapsed)
                val started = active.copy(
                    status = SessionStatus.RUNNING,
                    startElapsed = fresh.startElapsed,
                    startWallTime = fresh.startWallTime,
                    bootCount = fresh.bootCount,
                    zoneId = fresh.zoneId,
                )
                dao.updateSession(started)
                started
            }
        }
    }

    suspend fun session(id: String) = dao.session(id)
    suspend fun events(id: String) = dao.events(id)
    suspend fun event(id: String) = dao.event(id)
    suspend fun audioFor(id: String) = dao.audioFor(id)
    suspend fun revisions(id: String) = dao.revisions(id)
    suspend fun catalog() = dao.catalog()

    private suspend fun writeRevision(e: EventEntity) {
        dao.insertRevision(EventRevision(e.id, e.revision, e.sessionId, Export.snapshot(e), time.wall()))
    }

    /**
     * Writes an event before anything confirms it. [template] supplies the content; ids and offsets are set here.
     * [pressElapsed] is when the user first touched the control.
     */
    suspend fun log(session: SessionEntity, template: EventEntity, pressElapsed: Long = time.elapsed()): EventEntity =
        db.withTransaction {
            val e = template.copy(
                id = UUID.randomUUID().toString(),
                sessionId = session.id,
                eventOffsetMs = session.offsetAt(time, pressElapsed),
                enteredOffsetMs = session.offsetAt(time),
                revision = 1,
                deleted = false,
            )
            dao.insertEvent(e)
            writeRevision(e)
            e
        }

    /** Writes an event at a known offset (e.g. the ROSC implied by "Pulse present" on a rhythm check). */
    suspend fun logAtOffset(session: SessionEntity, template: EventEntity, offsetMs: Long): EventEntity =
        db.withTransaction {
            val e = template.copy(
                id = UUID.randomUUID().toString(),
                sessionId = session.id,
                eventOffsetMs = offsetMs,
                enteredOffsetMs = session.offsetAt(time),
                revision = 1,
                deleted = false,
            )
            dao.insertEvent(e)
            writeRevision(e)
            e
        }

    suspend fun update(e: EventEntity): EventEntity = db.withTransaction {
        val current = dao.event(e.id) ?: return@withTransaction e
        if (current.copy(revision = 0) == e.copy(revision = 0)) return@withTransaction current
        val next = e.copy(revision = current.revision + 1)
        dao.updateEventRow(next)
        writeRevision(next)
        next
    }

    suspend fun setDeleted(id: String, deleted: Boolean) {
        val e = dao.event(id) ?: return
        if (e.deleted != deleted) update(e.copy(deleted = deleted))
    }

    /** Live doses of a catalog item already given in this session. */
    suspend fun priorDoses(sessionId: String, catalogItemId: String): Int =
        CodeEngine.live(dao.events(sessionId)).count { it.catalogItemId == catalogItemId && (it.type == EventType.DRUG) }

    suspend fun updateSession(s: SessionEntity) = dao.updateSession(s)

    suspend fun endCode(sessionId: String, endElapsed: Long, outcome: String) {
        val s = dao.session(sessionId) ?: return
        val off = s.offsetAt(time, endElapsed)
        dao.updateSession(s.copy(status = SessionStatus.ENDED, endOffsetMs = off, endWallTime = s.startWallTime + off, outcome = outcome))
    }

    suspend fun reopen(sessionId: String) {
        val s = dao.session(sessionId) ?: return
        db.withTransaction {
            // Only one running code at a time.
            dao.active()?.takeIf { it.id != sessionId && it.status == SessionStatus.PENDING }?.let { dao.deleteSessionCascade(it.id) }
            dao.updateSession(s.copy(status = SessionStatus.RUNNING, endOffsetMs = null, endWallTime = null))
        }
    }

    suspend fun deleteSession(id: String) {
        dao.audioFor(id).forEach { deleteAudio(it) }
        dao.deleteSessionCascade(id)
    }

    suspend fun deleteAudio(a: AudioFile) {
        runCatching { File(a.path).delete() }
        dao.deleteAudioRow(a.id)
    }

    /** Housekeeping at launch: expired audio, orphaned files and stale pending sessions. */
    suspend fun housekeeping(retentionDays: Int, activeAudioId: String?) {
        val cutoff = time.wall() - retentionDays * 24L * 3600_000L
        val rows = dao.allAudio()
        rows.filter { it.id != activeAudioId && it.startWallTime < cutoff }.forEach { deleteAudio(it) }
        // Recordings cut off by a killed process: the Ogg is playable up to its last page; take the duration from it.
        dao.allAudio().filter { !it.finished && it.id != activeAudioId }.forEach { a ->
            val f = File(a.path)
            val dur = oggDurationMs(f) ?: a.durationMs
            dao.updateAudio(a.copy(finished = true, durationMs = dur, sizeBytes = f.length()))
        }
        val known = dao.allAudio().map { File(it.path).name }.toSet()
        File(filesDir, "audio").listFiles()?.filter { it.name !in known }?.forEach { it.delete() }
        dao.stalePending(time.wall() - 24L * 3600_000L).forEach { dao.deleteSessionCascade(it.id) }
    }

    // Audio rows
    suspend fun insertAudio(a: AudioFile) = dao.insertAudio(a)
    suspend fun updateAudio(a: AudioFile) = dao.updateAudio(a)
    suspend fun audio(id: String) = dao.audio(id)

    // Catalog
    suspend fun upsertCatalog(items: List<CatalogItem>) = dao.upsertCatalog(items)
    suspend fun deleteCatalogItem(id: String) = dao.deleteCatalogItem(id)
    suspend fun resetCatalog() {
        dao.catalog().forEach { dao.deleteCatalogItem(it.id) }
        dao.upsertCatalog(Seed.catalog())
    }

    /** Re-import a JSON export as a new ended session (fresh ids, so it never collides). */
    suspend fun import(exp: SessionExport): String = db.withTransaction {
        val sid = UUID.randomUUID().toString()
        dao.insertSession(exp.session.copy(id = sid, status = SessionStatus.ENDED, createdWallTime = time.wall()))
        for (ee in exp.events) {
            val eid = UUID.randomUUID().toString()
            dao.insertEvent(ee.event.copy(id = eid, sessionId = sid))
            for (r in ee.revisions) {
                val snap = r.snapshot.copy(id = eid, sessionId = sid)
                dao.insertRevision(EventRevision(eid, r.revision, sid, Export.snapshot(snap), runCatching { java.time.Instant.parse(r.changedAt).toEpochMilli() }.getOrDefault(0)))
            }
        }
        sid
    }
}

/** Duration of an Ogg Opus file from the granule position of its last page (48 kHz), or null. */
fun oggDurationMs(f: File): Long? = runCatching {
    if (!f.exists() || f.length() < 28) return null
    java.io.RandomAccessFile(f, "r").use { raf ->
        val tail = minOf(raf.length(), 64 * 1024L)
        val buf = ByteArray(tail.toInt())
        raf.seek(raf.length() - tail)
        raf.readFully(buf)
        var i = buf.size - 27
        while (i >= 0) {
            if (buf[i] == 'O'.code.toByte() && buf[i + 1] == 'g'.code.toByte() && buf[i + 2] == 'g'.code.toByte() && buf[i + 3] == 'S'.code.toByte()) {
                var gp = 0L
                for (k in 7 downTo 0) gp = (gp shl 8) or (buf[i + 6 + k].toLong() and 0xFF)
                if (gp > 0) return gp * 1000 / 48_000
            }
            i--
        }
        null
    }
}.getOrNull()
