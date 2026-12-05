package org.robbiemed.coderecorder.ui

import android.Manifest
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.robbiemed.coderecorder.CodeRecorderApp
import org.robbiemed.coderecorder.data.SessionStatus
import org.robbiemed.coderecorder.service.RecorderState

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    private var autoRecordChecked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        autoRecordChecked = savedInstanceState != null
        setContent { CodeTheme { Root(vm) } }
        // While a code runs: screen on, portrait locked, visible over the lock screen.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(vm.active, vm.settings) { s, cfg -> (s?.status == SessionStatus.RUNNING) to cfg.keepScreenOn }.collect { (running, keepOn) ->
                    if (running && keepOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    requestedOrientation = if (running) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    setShowWhenLocked(running)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        vm.resumeServiceIfRunning()
        // Automatic recording starts when the app opens (visible, so Android allows the microphone service).
        if (!autoRecordChecked) {
            autoRecordChecked = true
            val app = application as CodeRecorderApp
            if (app.settings.value.autoRecord && RecorderState.state.value == null &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            ) {
                vm.startRecording()
            }
        }
    }
}

@Composable
private fun Root(vm: MainViewModel) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val screen by vm.screen.collectAsState()
    val active by vm.active.collectAsState()
    val sheet by vm.sheet.collectAsState()
    val rec by vm.recording.collectAsState()
    val now by vm.now.collectAsState()
    val cfg by vm.settings.collectAsState()

    // RECORD_AUDIO is asked only when audio is first turned on.
    var afterMicGrant by remember { mutableStateOf<(() -> Unit)?>(null) }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) afterMicGrant?.invoke() else Toast.makeText(ctx, "Microphone permission is needed to record", Toast.LENGTH_LONG).show()
        afterMicGrant = null
    }
    fun withMic(action: () -> Unit) {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) action()
        else {
            afterMicGrant = action
            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    val toggleRecord = { if (rec != null) vm.stopRecording() else withMic { vm.startRecording() } }
    val onAutoRecord: (Boolean) -> Unit = { on ->
        if (on) withMic { vm.updateSettings { it.copy(autoRecord = true) } } else vm.updateSettings { it.copy(autoRecord = false) }
    }

    // Notifications: asked once, on the start screen, never during a code.
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(active?.status) {
        if (Build.VERSION.SDK_INT >= 33 && !cfg.notificationsAsked && active?.status != SessionStatus.RUNNING) {
            vm.updateSettings { it.copy(notificationsAsked = true) }
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val text = runCatching { ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }.getOrNull()
            if (text == null) Toast.makeText(ctx, "Could not read the file", Toast.LENGTH_LONG).show()
            else vm.importJson(text) { err -> Toast.makeText(ctx, err ?: "Imported", Toast.LENGTH_LONG).show() }
        }
    }

    BackHandler(enabled = sheet == null && screen != Screen.Main) {
        vm.screen.value = when (val s = screen) {
            is Screen.Log -> if (active?.id == s.sessionId && active?.status == SessionStatus.RUNNING) Screen.Main else Screen.Summary(s.sessionId)
            Screen.Catalog -> Screen.Settings
            is Screen.Summary -> Screen.Past
            else -> Screen.Main
        }
    }

    Box(Modifier.fillMaxSize().background(C.bg)) {
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            when (val s = screen) {
                Screen.Main -> if (active?.status == SessionStatus.RUNNING) RunningScreen(vm, toggleRecord) else StartScreen(vm, toggleRecord)
                is Screen.Summary -> SummaryScreen(vm, s.sessionId)
                is Screen.Log -> LogScreen(vm, s.sessionId)
                Screen.Past -> PastScreen(vm) { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }
                Screen.Settings -> SettingsScreen(vm, onAutoRecord)
                Screen.Catalog -> CatalogScreen(vm)
            }
        }
        // Recording indicator on every screen (the running and start screens show their own).
        val r = rec
        val mainShowsOwn = screen == Screen.Main
        if (r != null && !mainShowsOwn) {
            Box(
                Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(8.dp).clip(RoundedCornerShape(12.dp))
                    .background(Color(0xCC000000)).padding(horizontal = 8.dp, vertical = 4.dp),
            ) { RecordingDot(r.startElapsed, now) }
        }
        SheetHost(vm)
    }
}
