package com.kormi.assistant.stage

import android.content.Context
import com.kormi.assistant.screen.ScreenCaptureManager
import org.json.JSONObject

// Stage 2: Bubble, Chat, Bangla Voice + MediaProjection Screen Capture
object StageBridge {
    fun stageBadgeText(): String = "ধাপ ২: বাবল, চ্যাট, বাংলা ভয়েস ও স্ক্রিন দেখা (MediaProjection)"
    fun hasScreenCapture(): Boolean = true
    fun hasAccessibility(): Boolean = false
    fun hasTeachMode(): Boolean = false

    fun isScreenPermissionReady(): Boolean = ScreenCaptureManager.hasActiveProjection()
    fun requestScreenPermission(context: Context, onResult: (Boolean) -> Unit) {
        ScreenCaptureManager.requestPermission(context, onResult)
    }

    suspend fun captureScreenIfReady(context: Context): String? {
        return ScreenCaptureManager.captureScreenBase64(context)
    }

    fun isAccessibilityReady(): Boolean = false
    fun openRoutinesScreen(context: Context) {}
    fun isTeachRecording(): Boolean = false
    fun getRoutineContextSummary(context: Context): String = ""
    suspend fun tryDirectRoutineMatch(context: Context, userText: String): String? = null
    suspend fun executeAiAction(context: Context, rawCommand: String, action: JSONObject): String =
        "অটো ট্যাপ/টাইপ ধাপ ৩-এ যুক্ত হবে।"
    fun releaseAll() {
        ScreenCaptureManager.release()
    }
}
