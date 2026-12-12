package com.kormi.assistant.stage

import android.content.Context
import android.content.Intent
import com.kormi.assistant.accessibility.ActionSafetyGuard
import com.kormi.assistant.accessibility.KormiAccessibilityService
import com.kormi.assistant.accessibility.SafetyVerdict
import com.kormi.assistant.core.ExecutionController
import com.kormi.assistant.core.MixedAppResolver
import com.kormi.assistant.screen.ScreenCaptureManager
import com.kormi.assistant.teach.RoutinePlayer
import com.kormi.assistant.teach.RoutineStore
import com.kormi.assistant.teach.RoutinesActivity
import com.kormi.assistant.teach.TeachModeRecorder
import kotlinx.coroutines.delay
import org.json.JSONObject

object StageBridge {
    fun stageBadgeText(): String = "ধাপ ৪ (সম্পূর্ণ): বাবল, স্ক্রিন, অ্যাকশন ও টিচ মোড"
    fun hasScreenCapture(): Boolean = true
    fun hasAccessibility(): Boolean = true
    fun hasTeachMode(): Boolean = true

    fun isScreenPermissionReady(): Boolean = ScreenCaptureManager.hasActiveProjection()
    fun requestScreenPermission(context: Context, onResult: (Boolean) -> Unit) {
        ScreenCaptureManager.requestPermission(context, onResult)
    }

    suspend fun captureScreenIfReady(context: Context): String? {
        return ScreenCaptureManager.captureScreenBase64(context)
    }

    fun isAccessibilityReady(): Boolean = KormiAccessibilityService.instance != null

    fun openRoutinesScreen(context: Context) {
        context.startActivity(Intent(context, RoutinesActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }

    fun isTeachRecording(): Boolean = TeachModeRecorder.isRecording

    fun getRoutineContextSummary(context: Context): String {
        val list = RoutineStore.listRoutines(context)
        if (list.isEmpty()) return ""
        return "সংরক্ষিত রুটিনসমূহ: " + list.joinToString(", ") {
            "${it.name} (অনুমোদিত প্রাপক: ${it.allowedRecipients.joinToString("/").ifEmpty { "সব" }})"
        }
    }

    suspend fun tryDirectRoutineMatch(context: Context, userText: String): String? {
        val matched = RoutineStore.findByCommand(context, userText) ?: return null
        return RoutinePlayer.replayRoutine(context, matched) {}
    }

    suspend fun executeAiAction(context: Context, rawCommand: String, action: JSONObject): String {
        val intent = action.optString("intent", "none")
        if (intent == "none" || intent.isBlank()) return ""

        val target = action.optString("target", "")
        val text = action.optString("text", "")
        val recipient = action.optString("recipient", "")
        val isPay = action.optBoolean("isPayment", false)
        val isDelete = action.optBoolean("isDelete", false)

        if (intent == "run_routine") {
            val matched = RoutineStore.findByCommand(context, target.ifBlank { rawCommand })
            if (matched != null) {
                return RoutinePlayer.replayRoutine(context, matched, overrideRecipient = recipient) {}
            }
        }

        val safety = ActionSafetyGuard.evaluateCommand(
            rawCommand = rawCommand,
            targetText = "$target $text",
            recipient = recipient,
            isTrainedRoutine = false,
            explicitPayFlag = isPay,
            explicitDeleteFlag = isDelete
        )

        if (safety.verdict == SafetyVerdict.HARD_BLOCK) {
            return safety.reasonBangla
        }
        if (safety.verdict == SafetyVerdict.ASK_USER) {
            val approved = ActionSafetyGuard.askOverlayConfirmation(context, safety.reasonBangla)
            if (!approved || ExecutionController.isCancelled()) {
                return "অনুমতি না দেওয়ায় কাজটি বাতিল করা হয়েছে।"
            }
        }

        ExecutionController.beginTask("কাজ চলছে: $intent")
        return try {
            when (intent) {
                "open_app" -> {
                    val resolved = MixedAppResolver.resolveAppFromCommand(context, "$target $rawCommand")
                    if (resolved != null && MixedAppResolver.launchApp(context, resolved.packageName)) {
                        "${resolved.displayNameBn} খোলা হয়েছে।"
                    } else {
                        "অ্যাপটি ফোনে খুঁজে পাওয়া যায়নি।"
                    }
                }
                "tap_text" -> {
                    val svc = KormiAccessibilityService.instance
                        ?: return "ট্যাপ করতে Accessibility অনুমতি চালু করুন।"
                    delay(400)
                    if (svc.tapByTextOrId(target)) "'$target' এ ট্যাপ করা হয়েছে।" else "'$target' খুঁজে পাওয়া যায়নি।"
                }
                "type_text" -> {
                    val svc = KormiAccessibilityService.instance
                        ?: return "টাইপ করতে Accessibility অনুমতি চালু করুন।"
                    if (svc.typeIntoFocusedOrEditable(text)) "লেখা হয়েছে: $text" else "টাইপ করার ঘর পাওয়া যায়নি।"
                }
                "scroll" -> {
                    val svc = KormiAccessibilityService.instance
                        ?: return "স্ক্রল করতে Accessibility অনুমতি চালু করুন।"
                    svc.scrollDirection(target.ifBlank { "down" })
                    "স্ক্রল করা হয়েছে।"
                }
                else -> ""
            }
        } finally {
            ExecutionController.finishTask()
        }
    }

    fun releaseAll() {
        ScreenCaptureManager.release()
        TeachModeRecorder.cancelRecording()
    }
}
