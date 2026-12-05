package org.robbiemed.coderecorder

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.robbiemed.coderecorder.data.AndroidTime
import org.robbiemed.coderecorder.data.AppDatabase
import org.robbiemed.coderecorder.data.Repository
import org.robbiemed.coderecorder.domain.SettingsStore
import org.robbiemed.coderecorder.service.RecorderState

class CodeRecorderApp : Application() {
    lateinit var repo: Repository
        private set
    lateinit var settings: SettingsStore
        private set
    lateinit var time: AndroidTime
        private set
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        instance = this
        time = AndroidTime(this)
        settings = SettingsStore(this)
        repo = Repository(AppDatabase.build(this), time, filesDir)
        appScope.launch {
            val prefs = getSharedPreferences("catalog", MODE_PRIVATE)
            val v = repo.seedCatalog(prefs.getInt("seedVersion", 1))
            prefs.edit().putInt("seedVersion", v).apply()
            repo.housekeeping(settings.value.audioRetentionDays, RecorderState.state.value?.audioId)
        }
    }

    companion object {
        lateinit var instance: CodeRecorderApp
            private set
    }
}
