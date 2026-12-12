package com.kormi.assistant.teach

import android.content.Context
import com.kormi.assistant.accessibility.ActionSafetyGuard
import com.kormi.assistant.accessibility.KormiAccessibilityService
import com.kormi.assistant.accessibility.SafetyVerdict
import com.kormi.assistant.core.ExecutionController
import com.kormi.assistant.core.MixedAppResolver
import kotlinx.coroutines.delay

object RoutinePlayer {

    suspend fun replayRoutine(
        context: Context,
        routine: SavedRoutine,
        overrideRecipient: String = "",
        onProgress: (String) -> Unit
    ): String {
        val svc = KormiAccessibilityService.instance
            ?: return "অটো অ্যাকশন চালানোর আগে Accessibility সার্ভিস চালু করুন।"

        ExecutionController.beginTask("রুটিন চলছে: ${routine.name}")
        try {
            for (step in routine.steps) {
                if (ExecutionController.isCancelled()) {
                    return "ব্যবহারকারীর নির্দেশে রুটিন থামানো হয়েছে।"
                }

                // Evaluate safety: trained routine runs without asking IF recipient is in allowedRecipients and not pay/delete/banned
                val activeRecipient = overrideRecipient.ifBlank { "" }
                val check = ActionSafetyGuard.evaluateCommand(
                    rawCommand = "${step.actionType} ${step.targetText} ${step.typedText}",
                    targetText = step.targetText,
                    recipient = activeRecipient,
                    isTrainedRoutine = true,
                    allowedRecipients = routine.allowedRecipients
                )

                if (check.verdict == SafetyVerdict.HARD_BLOCK) {
                    return check.reasonBangla
                }

                if (check.verdict == SafetyVerdict.ASK_USER) {
                    val approved = ActionSafetyGuard.askOverlayConfirmation(context, check.reasonBangla)
                    if (!approved || ExecutionController.isCancelled()) {
                        return "অনুমতি না দেওয়ায় রুটিন থামানো হয়েছে।"
                    }
                }

                val label = "ধাপ ${step.stepIndex}/${routine.steps.size}: ${step.actionType}"
                ExecutionController.updateLabel(label)
                onProgress(label)

                when (step.actionType) {
                    "APP_SWITCH" -> {
                        if (step.appPackage.isNotBlank()) {
                            MixedAppResolver.launchApp(context, step.appPackage)
                            delay(1400)
                        }
                    }
                    "TAP" -> {
                        val clicked = if (step.targetText.isNotBlank() || step.viewId.isNotBlank()) {
                            svc.tapByTextOrId(step.targetText, step.viewId)
                        } else {
                            false
                        }
                        if (!clicked && (step.x > 0 || step.y > 0)) {
                            svc.tapAt(step.x.toFloat(), step.y.toFloat())
                        }
                        delay(900)
                    }
                    "TYPE" -> {
                        val textToType = step.typedText.ifBlank { step.targetText }
                        if (textToType.isNotBlank()) {
                            svc.typeIntoFocusedOrEditable(textToType)
                            delay(800)
                        }
                    }
                    "SCROLL" -> {
                        svc.scrollDirection("down")
                        delay(850)
                    }
                }
            }
            return "'${routine.name}' রুটিনটি সফলভাবে সম্পন্ন হয়েছে।"
        } finally {
            ExecutionController.finishTask()
        }
    }
}
