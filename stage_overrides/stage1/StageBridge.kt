package com.kormi.assistant.stage

import android.content.Context
import org.json.JSONObject

// Stage 1: Bubble, Chat & Bangla Voice only (no screen capture, accessibility, or teach mode yet)
object StageBridge {
    fun stageBadgeText(): String = "ধাপ ১: ভাসমান বাবল, চ্যাট ও বাংলা ভয়েস"
    fun hasScreenCapture(): Boolean = false
    fun hasAccessibility(): Boolean = false
    fun hasTeachMode(): Boolean = false

    fun isScreenPermissionReady(): Boolean = false
    fun requestScreenPermission(context: Context, onResult: (Boolean) -> Unit) = onResult(false)
    suspend fun captureScreenIfReady(context: Context): String? = null
    fun isAccessibilityReady(): Boolean = false
    fun openRoutinesScreen(context: Context) {}
    fun isTeachRecording(): Boolean = false
    fun getRoutineContextSummary(context: Context): String = ""
    suspend fun tryDirectRoutineMatch(context: Context, userText: String): String? = null
    suspend fun executeAiAction(context: Context, rawCommand: String, action: JSONObject): String =
        "স্ক্রিন অটোমেশন ধাপ ৩-এ যুক্ত হবে। এখন শুধু চ্যাট, ভয়েস ও অ্যাপ খোলা চালু আছে।"
    fun releaseAll() {}
}
