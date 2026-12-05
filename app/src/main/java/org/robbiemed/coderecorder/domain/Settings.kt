package org.robbiemed.coderecorder.domain

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Every timing threshold and default is adjustable; these are the shipped values. */
data class AppSettings(
    val autoRecord: Boolean = false,
    val stopRecordingAfterEndMin: Int = 5,
    val audioRetentionDays: Int = 7,
    val cycleLengthSec: Int = 120,
    val cyclePreAlertSec: Int = 15,
    val cycleTones: Boolean = true,
    val epiAmberSec: Int = 180,
    val epiRedSec: Int = 300,
    val epiTones: Boolean = true,
    val forceMaxVolume: Boolean = false,
    val vibration: Boolean = true,
    val defaultShockJ: Int = 200,
    val undoWindowSec: Int = 8,
    val keepScreenOn: Boolean = true,
    val darkTheme: Boolean = true,
    val notificationsAsked: Boolean = false,
) {
    val thresholds: Thresholds
        get() = Thresholds(
            cycleLengthMs = cycleLengthSec * 1000L,
            cyclePreAlertMs = cyclePreAlertSec * 1000L,
            epiAmberMs = epiAmberSec * 1000L,
            epiRedMs = epiRedSec * 1000L,
        )
}

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _flow = MutableStateFlow(read())
    val flow: StateFlow<AppSettings> = _flow.asStateFlow()
    val value: AppSettings get() = _flow.value

    private fun read(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            autoRecord = prefs.getBoolean("autoRecord", d.autoRecord),
            stopRecordingAfterEndMin = prefs.getInt("stopRecordingAfterEndMin", d.stopRecordingAfterEndMin),
            audioRetentionDays = prefs.getInt("audioRetentionDays", d.audioRetentionDays),
            cycleLengthSec = prefs.getInt("cycleLengthSec", d.cycleLengthSec),
            cyclePreAlertSec = prefs.getInt("cyclePreAlertSec", d.cyclePreAlertSec),
            cycleTones = prefs.getBoolean("cycleTones", d.cycleTones),
            epiAmberSec = prefs.getInt("epiAmberSec", d.epiAmberSec),
            epiRedSec = prefs.getInt("epiRedSec", d.epiRedSec),
            epiTones = prefs.getBoolean("epiTones", d.epiTones),
            forceMaxVolume = prefs.getBoolean("forceMaxVolume", d.forceMaxVolume),
            vibration = prefs.getBoolean("vibration", d.vibration),
            defaultShockJ = prefs.getInt("defaultShockJ", d.defaultShockJ),
            undoWindowSec = prefs.getInt("undoWindowSec", d.undoWindowSec),
            keepScreenOn = prefs.getBoolean("keepScreenOn", d.keepScreenOn),
            darkTheme = prefs.getBoolean("darkTheme", d.darkTheme),
            notificationsAsked = prefs.getBoolean("notificationsAsked", d.notificationsAsked),
        )
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        val s = transform(_flow.value)
        prefs.edit()
            .putBoolean("autoRecord", s.autoRecord)
            .putInt("stopRecordingAfterEndMin", s.stopRecordingAfterEndMin)
            .putInt("audioRetentionDays", s.audioRetentionDays)
            .putInt("cycleLengthSec", s.cycleLengthSec)
            .putInt("cyclePreAlertSec", s.cyclePreAlertSec)
            .putBoolean("cycleTones", s.cycleTones)
            .putInt("epiAmberSec", s.epiAmberSec)
            .putInt("epiRedSec", s.epiRedSec)
            .putBoolean("epiTones", s.epiTones)
            .putBoolean("forceMaxVolume", s.forceMaxVolume)
            .putBoolean("vibration", s.vibration)
            .putInt("defaultShockJ", s.defaultShockJ)
            .putInt("undoWindowSec", s.undoWindowSec)
            .putBoolean("keepScreenOn", s.keepScreenOn)
            .putBoolean("darkTheme", s.darkTheme)
            .putBoolean("notificationsAsked", s.notificationsAsked)
            .apply()
        _flow.value = s
    }

    fun reset() = update { AppSettings(notificationsAsked = it.notificationsAsked) }
}
