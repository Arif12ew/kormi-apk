package com.kormi.assistant.core

import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

data class RunningStatus(
    val isRunning: Boolean = false,
    val label: String = ""
)

object ExecutionController {
    private val cancelled = AtomicBoolean(false)
    private var activeJob: Job? = null
    private val onStopListeners = mutableListOf<() -> Unit>()

    private val _status = MutableStateFlow(RunningStatus())
    val status: StateFlow<RunningStatus> = _status.asStateFlow()

    fun beginTask(label: String, job: Job? = null) {
        cancelled.set(false)
        activeJob = job
        _status.value = RunningStatus(isRunning = true, label = label)
    }

    fun updateLabel(label: String) {
        if (_status.value.isRunning) {
            _status.value = RunningStatus(isRunning = true, label = label)
        }
    }

    fun finishTask() {
        activeJob = null
        _status.value = RunningStatus(isRunning = false, label = "")
    }

    fun isCancelled(): Boolean = cancelled.get()

    fun stopAll() {
        cancelled.set(true)
        try {
            activeJob?.cancel()
        } catch (_: Exception) {
        }
        activeJob = null
        _status.value = RunningStatus(isRunning = false, label = "")
        synchronized(onStopListeners) {
            onStopListeners.forEach {
                try {
                    it()
                } catch (_: Exception) {
                }
            }
        }
    }

    fun addStopListener(listener: () -> Unit) {
        synchronized(onStopListeners) {
            onStopListeners.add(listener)
        }
    }
}
