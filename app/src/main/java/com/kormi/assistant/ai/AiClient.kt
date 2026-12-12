package com.kormi.assistant.ai

import android.content.Context
import com.kormi.assistant.core.ChatMessage
import com.kormi.assistant.core.MixedAppResolver
import com.kormi.assistant.core.SecurePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class AiDecisionResult(
    val replyBangla: String,
    val actionJson: JSONObject? = null
)

object AiClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    private const val SYSTEM_PROMPT = """
আপনি "কর্মী" — ব্যবহারকারীর নিজের ফোনের জন্য তৈরি ব্যক্তিগত বাংলা ভয়েস ও স্ক্রিন সহায়ক।
নিয়মাবলি:
১. সবসময় পরিষ্কার ও প্রাকৃতিক বাংলায় উত্তর দিন (বাংলাদেশি বাংলা)।
২. ব্যবহারকারী মিশ্র বাংলা-ইংরেজি অ্যাপের নাম বলতে পারেন (যেমন: হোয়াটসঅ্যাপ = WhatsApp, বিকাশ = bKash, ইউটিউব = YouTube)।
৩. কথা অস্পষ্ট বা দ্বিধাজনক হলে কাজ করার আগে বিনীতভাবে বাংলায় পুনরায় জিজ্ঞাসা করুন।
৪. কঠোর নিরাপত্তা নিয়ম: কখনোই অটো-লাইক, অটো-ফলো, অটো-সাবস্ক্রাইব, অটো-কমেন্ট বা বারবার ভিডিও ভিউ করার লুপ চালাবেন না।
৫. যদি স্ক্রিনে কোনো কাজ (অ্যাপ খোলা, ট্যাপ, টাইপ, স্ক্রল, বা শেখানো রুটিন চালানো) করতে বলা হয়, তাহলে বাংলা উত্তরের শেষে ```action ... ``` ব্লকে JSON দিন:
{"intent":"open_app|tap_text|type_text|scroll|run_routine|none","target":"...","text":"...","recipient":"...","isPayment":false,"isDelete":false}
সাধারণ প্রশ্নের ক্ষেত্রে কোনো action ব্লক দেবেন না, শুধু বাংলায় উত্তর দিন।
"""

    suspend fun ask(
        context: Context,
        userText: String,
        history: List<ChatMessage>,
        screenshotBase64: String? = null,
        extraContext: String = ""
    ): Result<AiDecisionResult> = withContext(Dispatchers.IO) {
        val apiKey = SecurePrefs.getApiKey(context)
        if (apiKey.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("কোনো API Key দেওয়া হয়নি। মূল স্ক্রিনের 'AI মডেল ও আপনার নিজস্ব API Key' অংশে কী দিন।")
            )
        }

        val provider = SecurePrefs.getProvider(context)
        val model = SecurePrefs.getModel(context)
        val baseUrl = SecurePrefs.getBaseUrl(context)
        val normalizedInput = MixedAppResolver.normalizeBanglaEnglishText(userText)
        val promptWithContext = buildString {
            if (extraContext.isNotBlank()) {
                append(extraContext).append("\n\n")
            }
            append("ব্যবহারকারীর কথা: ").append(normalizedInput)
        }

        try {
            val rawText = when (provider) {
                SecurePrefs.PROVIDER_GEMINI -> callGemini(apiKey, model, promptWithContext, history, screenshotBase64)
                SecurePrefs.PROVIDER_ANTHROPIC -> callAnthropic(apiKey, model, promptWithContext, history, screenshotBase64)
                else -> callOpenAiCompatible(apiKey, model, baseUrl, promptWithContext, history, screenshotBase64)
            }
            val parsedAction = extractActionJson(rawText)
            val cleanReply = rawText.replace(Regex("```action[\\s\\S]*?```"), "").trim()
            Result.success(AiDecisionResult(cleanReply.ifEmpty { rawText }, parsedAction))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun extractActionJson(text: String): JSONObject? {
        val match = Regex("```action\\s*([\\s\\S]*?)```").find(text) ?: return null
        return try {
            JSONObject(match.groupValues[1].trim())
        } catch (_: Exception) {
            null
        }
    }

    private fun callGemini(
        apiKey: String,
        model: String,
        prompt: String,
        history: List<ChatMessage>,
        screenshotBase64: String?
    ): String {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
        val contents = JSONArray()
        history.takeLast(8).forEach { msg ->
            contents.put(
                JSONObject().apply {
                    put("role", if (msg.role == "user") "user" else "model")
                    put("parts", JSONArray().put(JSONObject().put("text", msg.text)))
                }
            )
        }

        val userParts = JSONArray()
        if (!screenshotBase64.isNullOrBlank()) {
            userParts.put(
                JSONObject().put(
                    "inlineData",
                    JSONObject().apply {
                        put("mimeType", "image/jpeg")
                        put("data", screenshotBase64)
                    }
                )
            )
        }
        userParts.put(JSONObject().put("text", prompt))
        contents.put(JSONObject().put("role", "user").put("parts", userParts))

        val body = JSONObject().apply {
            put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", SYSTEM_PROMPT))))
            put("contents", contents)
        }

        val req = Request.Builder()
            .url(url)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()

        http.newCall(req).execute().use { resp ->
            val respStr = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Gemini HTTP ${resp.code}: $respStr")
            }
            val root = JSONObject(respStr)
            return root.getJSONArray("candidates")
                .getJSONObject(0)
                .getJSONObject("content")
                .getJSONArray("parts")
                .getJSONObject(0)
                .getString("text")
        }
    }

    private fun callOpenAiCompatible(
        apiKey: String,
        model: String,
        customUrl: String,
        prompt: String,
        history: List<ChatMessage>,
        screenshotBase64: String?
    ): String {
        val endpoint = customUrl.ifBlank { "https://api.openai.com/v1/chat/completions" }
        val messages = JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", SYSTEM_PROMPT))
            history.takeLast(8).forEach { msg ->
                put(JSONObject().put("role", if (msg.role == "user") "user" else "assistant").put("content", msg.text))
            }
            if (!screenshotBase64.isNullOrBlank()) {
                val contentArr = JSONArray().apply {
                    put(JSONObject().put("type", "text").put("text", prompt))
                    put(
                        JSONObject().put("type", "image_url").put(
                            "image_url",
                            JSONObject().put("url", "data:image/jpeg;base64,$screenshotBase64")
                        )
                    )
                }
                put(JSONObject().put("role", "user").put("content", contentArr))
            } else {
                put(JSONObject().put("role", "user").put("content", prompt))
            }
        }

        val body = JSONObject().apply {
            put("model", model)
            put("messages", messages)
        }

        val req = Request.Builder()
            .url(endpoint)
            .addHeader("Authorization", "Bearer $apiKey")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()

        http.newCall(req).execute().use { resp ->
            val respStr = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("AI HTTP ${resp.code}: $respStr")
            }
            val root = JSONObject(respStr)
            return root.getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .getString("content")
        }
    }

    private fun callAnthropic(
        apiKey: String,
        model: String,
        prompt: String,
        history: List<ChatMessage>,
        screenshotBase64: String?
    ): String {
        val messages = JSONArray()
        history.takeLast(8).forEach { msg ->
            messages.put(JSONObject().put("role", if (msg.role == "user") "user" else "assistant").put("content", msg.text))
        }
        val userContent = JSONArray()
        if (!screenshotBase64.isNullOrBlank()) {
            userContent.put(
                JSONObject().put("type", "image").put(
                    "source",
                    JSONObject().apply {
                        put("type", "base64")
                        put("media_type", "image/jpeg")
                        put("data", screenshotBase64)
                    }
                )
            )
        }
        userContent.put(JSONObject().put("type", "text").put("text", prompt))
        messages.put(JSONObject().put("role", "user").put("content", userContent))

        val body = JSONObject().apply {
            put("model", model)
            put("max_tokens", 1024)
            put("system", SYSTEM_PROMPT)
            put("messages", messages)
        }

        val req = Request.Builder()
            .url("https://api.anthropic.com/v1/messages")
            .addHeader("x-api-key", apiKey)
            .addHeader("anthropic-version", "2023-06-01")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()

        http.newCall(req).execute().use { resp ->
            val respStr = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Anthropic HTTP ${resp.code}: $respStr")
            }
            val root = JSONObject(respStr)
            return root.getJSONArray("content").getJSONObject(0).getString("text")
        }
    }
}
