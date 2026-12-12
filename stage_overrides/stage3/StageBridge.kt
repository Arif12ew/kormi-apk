package com.kormi.assistant.stage

import android.content.Context
import com.kormi.assistant.accessibility.ActionSafetyGuard
import com.kormi.assistant.accessibility.KormiAccessibilityService
import com.kormi.assistant.accessibility.SafetyVerdict
import com.kormi.assistant.core.ExecutionController
import com.kormi.assistant.core.MixedAppResolver
import com.kormi.assistant.screen.ScreenCaptureManager
import kotlinx.coroutines.delay
import org.json.JSONObject

// Stage 3: Bubble + Screen Capture + Accessibility Actions & Safety Guard
object StageBridge {
    fun stageBadgeText(): String = "ধাপ ৩: অটো ট্যাপ/টাইপ/স্ক্রল ও নিরাপত্তা নীতি"
    fun hasScreenCapture(): Boolean = true
    fun hasAccessibility(): Boolean = true
    fun hasTeachMode(): Boolean = false

    fun isScreenPermissionReady(): Boolean = ScreenCaptureManager.hasActiveProjection()
    fun requestScreenPermission(context: Context, onResult: (Boolean) -> Unit) {
        ScreenCaptureManager.requestPermission(context, onResult)
    }

    suspend fun captureScreenIfReady(context: Context): String? {
        return ScreenCaptureManager.captureScreenBase64(context)
    }

    fun isAccessibilityReady(): Boolean = KormiAccessibilityService.instance != null
    fun openRoutinesScreen(context: Context) {}
    fun isTeachRecording(): Boolean = false
    fun getRoutineContextSummary(context: Context): String = ""
    suspend fun tryDirectRoutineMatch(context: Context, userText: String): String? = null

    suspend fun executeAiAction(context: Context, rawCommand: String, action: JSONObject): String {
        val intent = action.optString("intent", "none")
        if (intent == "none" || intent.isBlank()) return ""

        val target = action.optString("target", "")
        val text = action.optString("text", "")
        val recipient = action.optString("recipient", "")
        val isPay = action.optBoolean("isPayment", false)
        val isDelete = action.optBoolean("isDelete", false)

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
    }
}
