package com.kormi.assistant.accessibility

import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import com.kormi.assistant.R
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import kotlin.coroutines.resume

enum class SafetyVerdict {
    ALLOW_NO_ASK,
    ASK_USER,
    HARD_BLOCK
}

data class SafetyCheckResult(
    val verdict: SafetyVerdict,
    val reasonBangla: String
)

object ActionSafetyGuard {
    private val bannedPatterns = listOf(
        "auto like", "autolike", "অটো লাইক", "সবাইকে লাইক", "লাইক দাও লুপ",
        "auto follow", "autofollow", "অটো ফলো", "ফলো করো সবাইকে", "অটো সাবস্ক্রাইব", "auto subscribe",
        "auto comment", "অটো কমেন্ট", "অটো মন্তব্য",
        "repeat view", "view loop", "watch loop", "বারবার দেখ", "ভিডিও লুপ", "অটো ভিউ"
    )

    private val deleteKeywords = listOf("delete", "remove", "clear all", "মুছে ফেল", "ডিলিট", "বাদ দাও")
    private val payKeywords = listOf("pay", "send money", "transfer", "checkout", "টাকা পাঠ", "পেমেন্ট", "কিনুন", "রিচার্জ")

    fun evaluateCommand(
        rawCommand: String,
        targetText: String = "",
        recipient: String = "",
        isTrainedRoutine: Boolean = false,
        allowedRecipients: List<String> = emptyList(),
        explicitPayFlag: Boolean = false,
        explicitDeleteFlag: Boolean = false
    ): SafetyCheckResult {
        val combined = "$rawCommand $targetText $recipient".lowercase(Locale.ROOT)

        // 1. Requirement 8: Hard block auto like/follow/comment & repeat-view loops
        if (bannedPatterns.any { combined.contains(it) }) {
            return SafetyCheckResult(
                SafetyVerdict.HARD_BLOCK,
                "নিরাপত্তা নীতি: অটো-লাইক, অটো-ফলো, অটো-কমেন্ট বা বারবার ভিডিও ভিউ করার কাজ সম্পূর্ণ নিষিদ্ধ।"
            )
        }

        // 2. Requirement 6: Always ask before paying or deleting
        if (explicitPayFlag || payKeywords.any { combined.contains(it) }) {
            return SafetyCheckResult(
                SafetyVerdict.ASK_USER,
                "এতে টাকা পাঠানো বা পেমেন্টের বিষয় আছে। আপনি কি নিশ্চিতভাবে এটি করতে চান?"
            )
        }
        if (explicitDeleteFlag || deleteKeywords.any { combined.contains(it) }) {
            return SafetyCheckResult(
                SafetyVerdict.ASK_USER,
                "এতে কোনো তথ্য বা আইটেম মুছে ফেলা (Delete) হতে পারে। আপনি কি অনুমতি দেবেন?"
            )
        }

        // 3. Requirement 6: Trained routines run without asking if recipient is allowed
        if (isTrainedRoutine) {
            if (recipient.isNotBlank()) {
                val allowed = allowedRecipients.any { it.equals(recipient.trim(), ignoreCase = true) }
                if (!allowed) {
                    return SafetyCheckResult(
                        SafetyVerdict.ASK_USER,
                        "নতুন প্রাপক '$recipient' আপনার শেখানো তালিকায় নেই। পাঠানোর আগে অনুমতি দেবেন?"
                    )
                }
            }
            return SafetyCheckResult(SafetyVerdict.ALLOW_NO_ASK, "শেখানো রুটিন অনুমোদিত।")
        }

        // 4. Requirement 6: Ask before new recipients or new actions outside trained routines
        if (recipient.isNotBlank()) {
            return SafetyCheckResult(
                SafetyVerdict.ASK_USER,
                "নতুন প্রাপক '$recipient'-কে কাজটি করার আগে আপনার অনুমতি প্রয়োজন।"
            )
        }

        return SafetyCheckResult(
            SafetyVerdict.ASK_USER,
            "নতুন কাজ: \"$rawCommand\" — স্ক্রিনে চালানোর আগে অনুমতি দেবেন?"
        )
    }

    suspend fun askOverlayConfirmation(context: Context, reasonBangla: String): Boolean {
        return suspendCancellableCoroutine { cont ->
            Handler(Looper.getMainLooper()).post {
                val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                val view = LayoutInflater.from(context).inflate(R.layout.overlay_confirm_dialog, null)
                view.findViewById<TextView>(R.id.tvConfirmReason).text = reasonBangla

                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_DIM_BEHIND,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.CENTER
                    dimAmount = 0.45f
                }

                fun closeAndResume(answer: Boolean) {
                    try {
                        wm.removeView(view)
                    } catch (_: Exception) {
                    }
                    if (cont.isActive) cont.resume(answer)
                }

                view.findViewById<Button>(R.id.btnConfirmYes).setOnClickListener { closeAndResume(true) }
                view.findViewById<Button>(R.id.btnConfirmNo).setOnClickListener { closeAndResume(false) }

                try {
                    wm.addView(view, params)
                } catch (_: Exception) {
                    if (cont.isActive) cont.resume(false)
                }

                cont.invokeOnCancellation {
                    Handler(Looper.getMainLooper()).post {
                        try {
                            wm.removeView(view)
                        } catch (_: Exception) {
                        }
                    }
                }
            }
        }
    }
}
