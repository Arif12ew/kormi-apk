package com.kormi.assistant.overlay

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.kormi.assistant.MainActivity
import com.kormi.assistant.R
import com.kormi.assistant.ai.AiClient
import com.kormi.assistant.core.ChatRepository
import com.kormi.assistant.core.ExecutionController
import com.kormi.assistant.core.MixedAppResolver
import com.kormi.assistant.core.SecurePrefs
import com.kormi.assistant.stage.StageBridge
import com.kormi.assistant.ui.ChatActivity
import com.kormi.assistant.voice.BanglaVoiceManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs

class OverlayBubbleService : Service() {

    companion object {
        private const val CHANNEL_ID = "kormi_bubble_channel"
        private const val NOTIF_ID = 1001
        @Volatile
        var isRunning: Boolean = false
            private set
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var windowManager: WindowManager
    private lateinit var bubbleView: View
    private lateinit var layoutParams: WindowManager.LayoutParams
    private lateinit var voiceManager: BanglaVoiceManager

    private lateinit var layoutRunning: LinearLayout
    private lateinit var tvRunningText: TextView
    private lateinit var layoutVoiceCard: LinearLayout
    private lateinit var ivListeningIcon: ImageView
    private lateinit var tvListeningState: TextView
    private lateinit var etHeardText: EditText

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        ChatRepository.ensureLoaded(this)
        createNotificationChannel()
        startForeground(NOTIF_ID, buildNotification())

        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        bubbleView = LayoutInflater.from(this).inflate(R.layout.overlay_bubble, null)

        val (savedX, savedY) = SecurePrefs.getBubblePosition(this)
        layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = savedX
            y = savedY
        }

        bindViews()
        initVoiceManager()
        observeExecutionStatus()

        windowManager.addView(bubbleView, layoutParams)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun bindViews() {
        val ivBubble = bubbleView.findViewById<ImageView>(R.id.ivBubbleMain)
        val btnMic = bubbleView.findViewById<ImageButton>(R.id.btnBubbleMic)
        layoutRunning = bubbleView.findViewById(R.id.layoutOverlayRunning)
        tvRunningText = bubbleView.findViewById(R.id.tvOverlayRunningText)
        layoutVoiceCard = bubbleView.findViewById(R.id.layoutBubbleVoiceCard)
        ivListeningIcon = bubbleView.findViewById(R.id.ivBubbleListeningIcon)
        tvListeningState = bubbleView.findViewById(R.id.tvBubbleListeningState)
        etHeardText = bubbleView.findViewById(R.id.etBubbleHeardText)

        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f

        ivBubble.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = layoutParams.x
                    startY = layoutParams.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    layoutParams.x = startX + (event.rawX - touchX).toInt()
                    layoutParams.y = startY + (event.rawY - touchY).toInt()
                    windowManager.updateViewLayout(bubbleView, layoutParams)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val dx = abs(event.rawX - touchX)
                    val dy = abs(event.rawY - touchY)
                    SecurePrefs.saveBubblePosition(this, layoutParams.x, layoutParams.y)
                    if (dx < 14 && dy < 14) {
                        openFullChat()
                    }
                    true
                }
                else -> false
            }
        }

        btnMic.setOnClickListener {
            if (voiceManager.isCurrentlyListening()) {
                voiceManager.stopListening()
            } else {
                showVoiceCard(focusable = false)
                tvListeningState.text = "শুনছি (বাংলা bn-BD)..."
                etHeardText.setText("")
                voiceManager.startListening()
            }
        }

        bubbleView.findViewById<Button>(R.id.btnBubbleConfirmSend).setOnClickListener {
            val text = etHeardText.text.toString().trim()
            if (text.isNotEmpty()) {
                hideVoiceCard()
                handleVoiceOrTextCommand(text)
            }
        }

        bubbleView.findViewById<Button>(R.id.btnBubbleRetry).setOnClickListener {
            showVoiceCard(focusable = false)
            etHeardText.setText("")
            voiceManager.startListening()
        }

        bubbleView.findViewById<Button>(R.id.btnBubbleDismissVoice).setOnClickListener {
            voiceManager.stopListening()
            hideVoiceCard()
        }

        bubbleView.findViewById<Button>(R.id.btnOverlayStop).setOnClickListener {
            ExecutionController.stopAll()
            voiceManager.stopListening()
            voiceManager.stopSpeaking()
        }

        ExecutionController.addStopListener {
            voiceManager.stopSpeaking()
        }
    }

    private fun initVoiceManager() {
        voiceManager = BanglaVoiceManager(
            context = this,
            onListeningChanged = { listening, label ->
                tvListeningState.text = label
                ivListeningIcon.setColorFilter(
                    android.graphics.Color.parseColor(if (listening) "#DC2626" else "#0F766E")
                )
                if (listening) showVoiceCard(focusable = false)
            },
            onPartialResult = { partial ->
                etHeardText.setText(partial)
            },
            onFinalTranscript = { text, isUnsure ->
                showVoiceCard(focusable = true)
                etHeardText.setText(text)
                if (isUnsure) {
                    tvListeningState.text = "নিশ্চিত নই — ঠিক করে দিন বা আবার বলুন:"
                    voiceManager.speakBangla("আমি ঠিক বুঝতে পারিনি। আপনি কি বললেন তা দেখে ঠিক করে দিন বা আবার বলুন।")
                } else if (SecurePrefs.isHandsFree(this)) {
                    tvListeningState.text = "হ্যান্ডস-ফ্রি: চালানো হচ্ছে..."
                    hideVoiceCard()
                    handleVoiceOrTextCommand(text)
                } else {
                    tvListeningState.text = "আমি শুনলাম (প্রয়োজনে ঠিক করুন):"
                }
            },
            onVoiceError = { err ->
                showVoiceCard(focusable = true)
                tvListeningState.text = err
            },
            onTtsFinished = {
                if (SecurePrefs.isHandsFree(this) && !ExecutionController.isCancelled()) {
                    showVoiceCard(focusable = false)
                    voiceManager.startListening()
                }
            }
        )
    }

    private fun observeExecutionStatus() {
        serviceScope.launch {
            ExecutionController.status.collectLatest { st ->
                if (st.isRunning) {
                    layoutRunning.visibility = View.VISIBLE
                    tvRunningText.text = st.label
                } else {
                    layoutRunning.visibility = View.GONE
                }
            }
        }
    }

    private fun handleVoiceOrTextCommand(commandText: String) {
        ChatRepository.appendMessage(this, "user", commandText)
        val job = serviceScope.launch {
            ExecutionController.beginTask("কর্মী ভাবছে...")
            try {
                // 1. Stage 4: Check trained routine replay first
                val routineOutcome = StageBridge.tryDirectRoutineMatch(this@OverlayBubbleService, commandText)
                if (routineOutcome != null) {
                    ChatRepository.appendMessage(this@OverlayBubbleService, "assistant", routineOutcome)
                    voiceManager.speakBangla(routineOutcome)
                    return@launch
                }

                // 2. Quick local open-app check for mixed Bangla-English commands (e.g. "হোয়াটসঅ্যাপ খোলো")
                val lower = commandText.lowercase()
                if (lower.contains("খোল") || lower.contains("open") || lower.contains("চালু কর")) {
                    val app = MixedAppResolver.resolveAppFromCommand(this@OverlayBubbleService, commandText)
                    if (app != null && MixedAppResolver.launchApp(this@OverlayBubbleService, app.packageName)) {
                        val msg = "${app.displayNameBn} খোলা হয়েছে।"
                        ChatRepository.appendMessage(this@OverlayBubbleService, "assistant", msg)
                        voiceManager.speakBangla(msg)
                        return@launch
                    }
                }

                // 3. Stage 2 optional screenshot if screen permission is active
                val screenshot = StageBridge.captureScreenIfReady(this@OverlayBubbleService)
                val extra = StageBridge.getRoutineContextSummary(this@OverlayBubbleService)
                val result = AiClient.ask(
                    context = this@OverlayBubbleService,
                    userText = commandText,
                    history = ChatRepository.messages.value,
                    screenshotBase64 = screenshot,
                    extraContext = extra
                )

                result.onSuccess { decision ->
                    var reply = decision.replyBangla
                    if (decision.actionJson != null) {
                        val actionNote = StageBridge.executeAiAction(
                            this@OverlayBubbleService,
                            commandText,
                            decision.actionJson
                        )
                        if (actionNote.isNotBlank()) {
                            reply = "$reply\n$actionNote"
                        }
                    }
                    ChatRepository.appendMessage(
                        this@OverlayBubbleService,
                        "assistant",
                        reply,
                        hasScreenshot = screenshot != null
                    )
                    voiceManager.speakBangla(reply)
                }.onFailure { err ->
                    val msg = err.message ?: "AI উত্তর পাওয়া যায়নি।"
                    ChatRepository.appendMessage(this@OverlayBubbleService, "assistant", msg)
                    voiceManager.speakBangla(msg)
                }
            } finally {
                ExecutionController.finishTask()
            }
        }
        ExecutionController.beginTask("কর্মী কাজ করছে...", job)
    }

    private fun showVoiceCard(focusable: Boolean) {
        layoutVoiceCard.visibility = View.VISIBLE
        layoutParams.flags = if (focusable) {
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        try {
            windowManager.updateViewLayout(bubbleView, layoutParams)
        } catch (_: Exception) {
        }
    }

    private fun hideVoiceCard() {
        layoutVoiceCard.visibility = View.GONE
        layoutParams.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        try {
            windowManager.updateViewLayout(bubbleView, layoutParams)
        } catch (_: Exception) {
        }
    }

    private fun openFullChat() {
        val intent = Intent(this, ChatActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "কর্মী ভাসমান বাবল",
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("কর্মী বাংলা সহায়ক চালু আছে")
            .setContentText("যেকোনো অ্যাপের উপরে ভাসমান বাবল ব্যবহার করুন")
            .setSmallIcon(R.drawable.ic_kormi_bubble)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        isRunning = false
        ExecutionController.stopAll()
        StageBridge.releaseAll()
        voiceManager.release()
        serviceScope.cancel()
        try {
            windowManager.removeView(bubbleView)
        } catch (_: Exception) {
        }
        super.onDestroy()
    }
}
