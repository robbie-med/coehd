package org.robbiemed.coderecorder.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The recording in progress, if any. Shared by the service and the UI (same process). */
data class RecState(val audioId: String, val startElapsed: Long, val sessionId: String?, val path: String)

object RecorderState {
    private val _state = MutableStateFlow<RecState?>(null)
    val state: StateFlow<RecState?> = _state.asStateFlow()
    internal fun set(s: RecState?) {
        _state.value = s
    }
}
