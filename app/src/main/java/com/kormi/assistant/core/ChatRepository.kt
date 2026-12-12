package com.kormi.assistant.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ChatMessage(
    val id: String,
    val role: String, // "user" | "assistant" | "system"
    val text: String,
    val timestamp: Long,
    val hasScreenshot: Boolean = false
) {
    fun formattedTime(): String {
        val fmt = SimpleDateFormat("hh:mm a", Locale("bn", "BD"))
        return fmt.format(Date(timestamp))
    }
}

object ChatRepository {
    private const val FILE_NAME = "kormi_chat_history.json"
    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()
    private var loaded = false

    @Synchronized
    fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        val file = File(context.applicationContext.filesDir, FILE_NAME)
        if (!file.exists()) {
            _messages.value = listOf(
                ChatMessage(
                    id = "welcome",
                    role = "assistant",
                    text = "আসসালামু আলাইকুম! আমি কর্মী। বাবলের মাইকে ট্যাপ করে বাংলায় কথা বলুন অথবা এখানে টাইপ করুন।",
                    timestamp = System.currentTimeMillis()
                )
            )
            persist(context)
            return
        }
        try {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            val list = mutableListOf<ChatMessage>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    ChatMessage(
                        id = obj.optString("id", "m_$i"),
                        role = obj.optString("role", "assistant"),
                        text = obj.optString("text", ""),
                        timestamp = obj.optLong("timestamp", System.currentTimeMillis()),
                        hasScreenshot = obj.optBoolean("hasScreenshot", false)
                    )
                )
            }
            _messages.value = list
        } catch (_: Exception) {
            _messages.value = emptyList()
        }
    }

    @Synchronized
    fun appendMessage(
        context: Context,
        role: String,
        text: String,
        hasScreenshot: Boolean = false
    ): ChatMessage {
        ensureLoaded(context)
        val msg = ChatMessage(
            id = "msg_${System.currentTimeMillis()}_${(100..999).random()}",
            role = role,
            text = text,
            timestamp = System.currentTimeMillis(),
            hasScreenshot = hasScreenshot
        )
        val updated = (_messages.value + msg).takeLast(200)
        _messages.value = updated
        persist(context)
        return msg
    }

    @Synchronized
    fun clearHistory(context: Context) {
        _messages.value = listOf(
            ChatMessage(
                id = "cleared_${System.currentTimeMillis()}",
                role = "assistant",
                text = "চ্যাট ইতিহাস পরিষ্কার করা হয়েছে। নতুন নির্দেশ দিন।",
                timestamp = System.currentTimeMillis()
            )
        )
        persist(context)
    }

    private fun persist(context: Context) {
        try {
            val arr = JSONArray()
            _messages.value.forEach { m ->
                arr.put(
                    JSONObject().apply {
                        put("id", m.id)
                        put("role", m.role)
                        put("text", m.text)
                        put("timestamp", m.timestamp)
                        put("hasScreenshot", m.hasScreenshot)
                    }
                )
            }
            File(context.applicationContext.filesDir, FILE_NAME)
                .writeText(arr.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }
}
