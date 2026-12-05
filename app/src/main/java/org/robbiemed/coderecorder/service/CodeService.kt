package org.robbiemed.coderecorder.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.robbiemed.coderecorder.CodeRecorderApp
import org.robbiemed.coderecorder.R
import org.robbiemed.coderecorder.data.AudioFile
import org.robbiemed.coderecorder.data.EventEntity
import org.robbiemed.coderecorder.data.SessionEntity
import org.robbiemed.coderecorder.data.SessionStatus
import org.robbiemed.coderecorder.data.offsetAt
import org.robbiemed.coderecorder.domain.CodeEngine
import org.robbiemed.coderecorder.domain.CodeState
import org.robbiemed.coderecorder.domain.Level
import org.robbiemed.coderecorder.ui.MainActivity
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Runs from START CODE to END CODE (type specialUse) and while recording (type microphone).
 * Keeps the clocks' alerts firing with the screen locked; all timing comes from elapsedRealtime.
 */
class CodeService : Service() {
    private val app get() = application as CodeRecorderApp
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var active: SessionEntity? = null
    private var events: List<EventEntity> = emptyList()
    private var codeRunning = false
    private var lastRunningId: String? = null

    private var recorder: MediaRecorder? = null
    private var stopJob: Job? = null
    private var player: AlertPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var savedAlarmVolume: Int? = null

    private val firedAlerts = HashSet<String>()
    private var alertsPrimed = false
    private var lastNotifKey = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel(this)
        player = AlertPlayer(this)
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CodeRecorder:code")
            .apply { setReferenceCounted(false); acquire(12 * 3600_000L) }
        observe()
        ticker()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Every start must promote to the foreground straight away.
        if (intent?.getBooleanExtra(EXTRA_CODE_RUNNING, false) == true) codeRunning = true
        goForeground()
        when (intent?.action) {
            ACTION_START_RECORDING -> startRecording()
            ACTION_STOP_RECORDING -> stopRecording()
        }
        goForeground()
        if (intent == null) {
            // Restarted by the system after the process died: carry on only if a code is running.
            scope.launch {
                val s = app.repo.dao.active()
                if (s?.status != SessionStatus.RUNNING && recorder == null) stopSelf()
            }
        }
        return START_STICKY
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observe() {
        scope.launch {
            app.repo.observeActive().flatMapLatest { s ->
                if (s == null) flowOf(null to emptyList()) else app.repo.observeEvents(s.id).map { s to it }
            }.collectLatest { (s, ev) ->
                active = s
                events = ev
                val running = s?.status == SessionStatus.RUNNING
                onSessionChanged(s, running)
            }
        }
    }

    private suspend fun onSessionChanged(s: SessionEntity?, running: Boolean) {
        val rec = RecorderState.state.value
        if (running && s != null) {
            if (lastRunningId != s.id) {
                lastRunningId = s.id
                firedAlerts.clear()
                alertsPrimed = false
                stopJob?.cancel()
                forceVolume(true)
            }
            // A recording still running from an earlier code is split so each code has its own file.
            if (rec != null && rec.sessionId != null && rec.sessionId != s.id) {
                stopRecording(keepService = true)
                startRecording()
            }
        }
        // Attach a recording started before the session existed (automatic recording at launch).
        if (s != null && rec != null && rec.sessionId == null) {
            app.repo.audio(rec.audioId)?.let { app.repo.updateAudio(it.copy(sessionId = s.id)) }
            RecorderState.set(rec.copy(sessionId = s.id))
        }
        if (codeRunning && !running) {
            // END CODE (or the session went away).
            codeRunning = false
            forceVolume(false)
            val endedId = lastRunningId
            val r = RecorderState.state.value
            if (r != null && (r.sessionId == null || r.sessionId == endedId)) {
                val min = app.settings.value.stopRecordingAfterEndMin
                stopJob?.cancel()
                stopJob = scope.launch {
                    delay(min * 60_000L)
                    stopRecording()
                }
            }
            goForeground()
            stopIfIdle()
        } else if (running) {
            codeRunning = true
            goForeground()
        } else {
            stopIfIdle()
        }
        updateNotification(force = true)
    }

    private fun ticker() {
        scope.launch {
            var tick = 0
            while (isActive) {
                val s = active
                if (s != null && s.status == SessionStatus.RUNNING) {
                    val st = CodeEngine.compute(s, events, s.offsetAt(app.time), app.settings.value.thresholds)
                    checkAlerts(st)
                    updateNotification(st = st)
                }
                if (tick % 20 == 0) persistRecordingProgress()
                tick++
                delay(250)
            }
        }
    }

    private fun checkAlerts(st: CodeState) {
        val cfg = app.settings.value
        val due = mutableListOf<Pair<String, Alert>>()
        if (st.inArrest) {
            if (st.cycleLevel == Level.AMBER || st.cycleLevel == Level.RED) due += "c${st.cycleStartOffsetMs}a" to Alert.CYCLE_PRE
            if (st.cycleLevel == Level.RED) due += "c${st.cycleStartOffsetMs}r" to Alert.CYCLE_END
            val epi = st.lastEpiOffsetMs
            if (epi != null && (st.epiLevel == Level.AMBER || st.epiLevel == Level.RED)) due += "e${epi}a" to Alert.EPI_AMBER
            if (epi != null && st.epiLevel == Level.RED) due += "e${epi}r" to Alert.EPI_RED
            // CPR paused: beep at 10 s hands-off, then every 10 s until compressions resume.
            val since = st.cprPausedSinceOffsetMs
            val pausedMs = st.cprPausedMs
            val step = app.settings.value.thresholds.pauseAlertMs
            if (since != null && pausedMs != null && pausedMs >= step) due += "p$since#${pausedMs / step}" to Alert.CPR_PAUSED
        }
        if (!alertsPrimed) {
            // Restored mid-code: don't replay thresholds already crossed.
            alertsPrimed = true
            firedAlerts += due.map { it.first }
            return
        }
        val fresh = due.filter { it.first !in firedAlerts }
        if (fresh.isEmpty()) return
        firedAlerts += fresh.map { it.first }
        // If two levels of one clock cross together, only the higher one sounds.
        val cycle = fresh.map { it.second }.filter { it == Alert.CYCLE_PRE || it == Alert.CYCLE_END }.maxByOrNull { it.ordinal }
        val epi = fresh.map { it.second }.filter { it == Alert.EPI_AMBER || it == Alert.EPI_RED }.maxByOrNull { it.ordinal }
        cycle?.let { player?.play(it, cfg.cycleTones, cfg.vibration) }
        epi?.let { player?.play(it, cfg.epiTones, cfg.vibration) }
        if (fresh.any { it.second == Alert.CPR_PAUSED }) player?.play(Alert.CPR_PAUSED, cfg.cycleTones, cfg.vibration)
    }

    private fun forceVolume(on: Boolean) {
        val am = getSystemService(AudioManager::class.java) ?: return
        runCatching {
            if (on && app.settings.value.forceMaxVolume && savedAlarmVolume == null) {
                savedAlarmVolume = am.getStreamVolume(AudioManager.STREAM_ALARM)
                am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
            } else if (!on) {
                savedAlarmVolume?.let { am.setStreamVolume(AudioManager.STREAM_ALARM, it, 0) }
                savedAlarmVolume = null
            }
        }
    }

    // --- Recording ---

    private fun hasMic() = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun startRecording() {
        if (recorder != null || !hasMic()) return
        stopJob?.cancel()
        val dir = File(filesDir, "audio").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val id = UUID.randomUUID().toString()
        val file = File(dir, "rec_${stamp}_${id.take(8)}.ogg")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else @Suppress("DEPRECATION") MediaRecorder()
        // Promote with the microphone type before touching the mic.
        recordingFlag = true
        goForeground()
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.OGG)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.OPUS)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(48_000)
            r.setAudioEncodingBitRate(24_000)
            r.setOutputFile(file.absolutePath)
            r.prepare()
            r.start()
        } catch (t: Throwable) {
            runCatching { r.release() }
            file.delete()
            recordingFlag = false
            goForeground()
            stopIfIdle()
            return
        }
        val startEl = app.time.elapsed()
        recorder = r
        val sid = active?.id
        val row = AudioFile(
            id = id, sessionId = sid, path = file.absolutePath, startElapsed = startEl,
            startWallTime = app.time.wall(), bootCount = app.time.bootCount(),
        )
        RecorderState.set(RecState(id, startEl, sid, file.absolutePath))
        scope.launch { app.repo.insertAudio(row) }
        updateNotification(force = true)
    }

    private var recordingFlag = false

    private fun stopRecording(keepService: Boolean = false) {
        stopJob?.cancel()
        val r = recorder ?: return
        recorder = null
        runCatching { r.stop() }
        runCatching { r.release() }
        val rec = RecorderState.state.value
        RecorderState.set(null)
        recordingFlag = false
        if (rec != null) {
            val dur = app.time.elapsed() - rec.startElapsed
            val size = File(rec.path).length()
            scope.launch {
                app.repo.audio(rec.audioId)?.let { app.repo.updateAudio(it.copy(durationMs = dur, sizeBytes = size, finished = true)) }
            }
        }
        if (!keepService) {
            goForeground()
            stopIfIdle()
        }
        updateNotification(force = true)
    }

    private fun persistRecordingProgress() {
        val rec = RecorderState.state.value ?: return
        val dur = app.time.elapsed() - rec.startElapsed
        val size = File(rec.path).length()
        scope.launch { app.repo.audio(rec.audioId)?.let { app.repo.updateAudio(it.copy(durationMs = dur, sizeBytes = size)) } }
    }

    // --- Foreground plumbing ---

    private fun foregroundTypes(): Int {
        var t = 0
        if (Build.VERSION.SDK_INT >= 34 && codeRunning) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        if (Build.VERSION.SDK_INT >= 30 && recordingFlag) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        if (Build.VERSION.SDK_INT >= 34 && t == 0) t = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        return t
    }

    private fun goForeground() {
        runCatching { ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(null), foregroundTypes()) }
    }

    private fun stopIfIdle() {
        if (!codeRunning && recorder == null) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun updateNotification(st: CodeState? = null, force: Boolean = false) {
        val s = active
        val state = st ?: s?.takeIf { it.status == SessionStatus.RUNNING }?.let {
            CodeEngine.compute(it, events, it.offsetAt(app.time), app.settings.value.thresholds)
        }
        val key = listOf(
            state?.inArrest, state?.epiCount, state?.shockCount, state?.cycleNumber, s?.backdateMs, recorder != null, codeRunning,
        ).joinToString()
        if (!force && key == lastNotifKey) return
        lastNotifKey = key
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification(state))
    }

    private fun buildNotification(st: CodeState?): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val recording = recorder != null
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(open)
        if (codeRunning && st != null) {
            b.setContentTitle(if (st.inArrest) "Code running · ARREST" else "Code running · ROSC")
            b.setContentText(
                "Cycle ${st.cycleNumber} · Epi x${st.epiCount} · Shocks x${st.shockCount}" + if (recording) " · Recording" else "",
            )
            b.setUsesChronometer(true)
            b.setShowWhen(true)
            b.setWhen(app.time.wall() - st.codeElapsedMs)
        } else if (recording) {
            b.setContentTitle("Recording audio")
            b.setContentText("Code Recorder is using the microphone")
            RecorderState.state.value?.let {
                b.setUsesChronometer(true)
                b.setShowWhen(true)
                b.setWhen(app.time.wall() - (app.time.elapsed() - it.startElapsed))
            }
        } else {
            b.setContentTitle("Code Recorder")
            b.setContentText(if (codeRunning) "Code running" else "Starting")
        }
        if (recording) {
            val stop = PendingIntent.getService(
                this, 1, Intent(this, CodeService::class.java).setAction(ACTION_STOP_RECORDING),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            b.addAction(0, "Stop recording", stop)
        }
        return b.build()
    }

    override fun onDestroy() {
        stopRecording(keepService = true)
        forceVolume(false)
        scope.cancel()
        player?.release()
        runCatching { wakeLock?.release() }
        super.onDestroy()
    }

    companion object {
        const val CHANNEL = "code"
        const val NOTIF_ID = 1
        const val ACTION_SYNC = "org.robbiemed.coderecorder.SYNC"
        const val ACTION_START_RECORDING = "org.robbiemed.coderecorder.START_RECORDING"
        const val ACTION_STOP_RECORDING = "org.robbiemed.coderecorder.STOP_RECORDING"
        const val EXTRA_CODE_RUNNING = "codeRunning"

        fun createChannel(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Code in progress", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Shows while a code or a recording is running"
                    setShowBadge(false)
                },
            )
        }

        private fun send(context: Context, action: String, codeRunning: Boolean = false) {
            val i = Intent(context, CodeService::class.java).setAction(action).putExtra(EXTRA_CODE_RUNNING, codeRunning)
            runCatching { ContextCompat.startForegroundService(context, i) }
        }

        /** Call on START CODE and whenever the app opens with a code running. */
        fun syncCode(context: Context) = send(context, ACTION_SYNC, codeRunning = true)
        fun startRecording(context: Context) = send(context, ACTION_START_RECORDING)
        fun stopRecording(context: Context) {
            if (RecorderState.state.value == null) return
            send(context, ACTION_STOP_RECORDING)
        }
    }
}
