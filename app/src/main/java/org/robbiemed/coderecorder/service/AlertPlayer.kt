package org.robbiemed.coderecorder.service

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import org.robbiemed.coderecorder.R

enum class Alert(val res: Int, val pattern: LongArray) {
    CYCLE_PRE(R.raw.cycle_pre, longArrayOf(0, 350)),
    CYCLE_END(R.raw.cycle_end, longArrayOf(0, 300, 150, 300)),
    EPI_AMBER(R.raw.epi_amber, longArrayOf(0, 600)),
    EPI_RED(R.raw.epi_red, longArrayOf(0, 600, 200, 600)),
    CPR_PAUSED(R.raw.pause_beep, longArrayOf(0, 150, 100, 150)),
}

/** Alert tones on the alarm stream (silent mode and the ringer do not mute it) plus vibration. */
class AlertPlayer(private val context: Context) {
    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()
    private val pool = SoundPool.Builder().setMaxStreams(2).setAudioAttributes(attrs).build()
    private val ids = Alert.entries.associateWith { pool.load(context, it.res, 1) }

    private val vibrator: Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") context.getSystemService(Vibrator::class.java)

    fun play(alert: Alert, sound: Boolean, vibrate: Boolean) {
        if (sound) ids[alert]?.let { pool.play(it, 1f, 1f, 1, 0, 1f) }
        if (vibrate) vibrate(alert.pattern)
    }

    fun vibrate(pattern: LongArray) {
        val v = vibrator ?: return
        val effect = VibrationEffect.createWaveform(pattern, -1)
        if (Build.VERSION.SDK_INT >= 33) {
            v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(effect, attrs)
        }
    }

    fun release() = pool.release()
}
