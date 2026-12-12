package com.kormi.assistant.teach

import android.content.Context
import com.kormi.assistant.accessibility.KormiAccessibilityService

object TeachModeRecorder {
    @Volatile
    var isRecording: Boolean = false
        private set

    private val recordedSteps = mutableListOf<RoutineStep>()
    private val spokenNotes = mutableListOf<String>()
    private var lastEventTime = 0L

    fun startRecording(onStepAdded: (Int) -> Unit) {
        recordedSteps.clear()
        spokenNotes.clear()
        isRecording = true

        KormiAccessibilityService.onRecordedEvent = { pkg, eventType, targetText, viewId, cx, cy ->
            if (!isRecording) return@onRecordedEvent
            val now = System.currentTimeMillis()
            if (eventType == "APP_SWITCH" && recordedSteps.lastOrNull()?.appPackage == pkg) {
                return@onRecordedEvent
            }
            if (now - lastEventTime < 220 && recordedSteps.lastOrNull()?.actionType == eventType) {
                return@onRecordedEvent
            }
            lastEventTime = now
            val step = RoutineStep(
                stepIndex = recordedSteps.size + 1,
                appPackage = pkg,
                actionType = eventType,
                targetText = targetText,
                viewId = viewId,
                x = cx,
                y = cy,
                typedText = if (eventType == "TYPE") targetText else ""
            )
            recordedSteps.add(step)
            onStepAdded(recordedSteps.size)
        }
    }

    fun addSpokenNote(note: String) {
        val clean = note.trim()
        if (clean.isNotEmpty()) {
            spokenNotes.add(clean)
        }
    }

    fun getCurrentStepCount(): Int = recordedSteps.size

    fun stopAndSave(
        context: Context,
        routineName: String,
        allowedRecipientsCsv: String,
        scheduleHHmm: String
    ): SavedRoutine {
        isRecording = false
        KormiAccessibilityService.onRecordedEvent = null

        val recipients = allowedRecipientsCsv
            .split(",", "،")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val routine = SavedRoutine(
            id = "rt_${System.currentTimeMillis()}",
            name = routineName.trim().ifEmpty { "আমার রুটিন ${System.currentTimeMillis() % 1000}" },
            spokenNotes = spokenNotes.toList(),
            allowedRecipients = recipients,
            steps = recordedSteps.toList(),
            scheduleTimeHHmm = scheduleHHmm.trim()
        )
        RoutineStore.saveRoutine(context, routine)
        return routine
    }

    fun cancelRecording() {
        isRecording = false
        KormiAccessibilityService.onRecordedEvent = null
        recordedSteps.clear()
        spokenNotes.clear()
    }
}
