package com.kormi.assistant.ui

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.kormi.assistant.R
import com.kormi.assistant.ai.AiClient
import com.kormi.assistant.core.ChatMessage
import com.kormi.assistant.core.ChatRepository
import com.kormi.assistant.core.ExecutionController
import com.kormi.assistant.core.MixedAppResolver
import com.kormi.assistant.core.SecurePrefs
import com.kormi.assistant.stage.StageBridge
import com.kormi.assistant.voice.BanglaVoiceManager
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class ChatActivity : AppCompatActivity() {

    private lateinit var rvHistory: RecyclerView
    private lateinit var adapter: ChatAdapter
    private lateinit var etInput: EditText
    private lateinit var layoutVoiceReview: LinearLayout
    private lateinit var ivChatListeningIcon: android.widget.ImageView
    private lateinit var tvVoiceReviewLabel: TextView
    private lateinit var etVoiceTranscript: EditText
    private lateinit var layoutRunningBar: LinearLayout
    private lateinit var tvRunningStatus: TextView
    private lateinit var voiceManager: BanglaVoiceManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_chat)
        ChatRepository.ensureLoaded(this)

        rvHistory = findViewById(R.id.rvChatHistory)
        etInput = findViewById(R.id.etChatInput)
        layoutVoiceReview = findViewById(R.id.layoutVoiceReview)
        ivChatListeningIcon = findViewById(R.id.ivChatListeningIcon)
        tvVoiceReviewLabel = findViewById(R.id.tvVoiceReviewLabel)
        etVoiceTranscript = findViewById(R.id.etVoiceTranscript)
        layoutRunningBar = findViewById(R.id.layoutRunningBar)
        tvRunningStatus = findViewById(R.id.tvRunningStatus)

        adapter = ChatAdapter()
        rvHistory.layoutManager = LinearLayoutManager(this).apply { stackFromEnd = true }
        rvHistory.adapter = adapter

        val switchHandsFree = findViewById<SwitchCompat>(R.id.switchChatHandsFree)
        switchHandsFree.isChecked = SecurePrefs.isHandsFree(this)
        switchHandsFree.setOnCheckedChangeListener { _, checked ->
            SecurePrefs.setHandsFree(this, checked)
        }

        val btnScreenPeek = findViewById<Button>(R.id.btnScreenPeek)
        if (StageBridge.hasScreenCapture()) {
            btnScreenPeek.visibility = View.VISIBLE
            btnScreenPeek.setOnClickListener { captureAndAnalyzeScreen() }
        }

        val btnTeachToggle = findViewById<Button>(R.id.btnTeachToggle)
        if (StageBridge.hasTeachMode()) {
            btnTeachToggle.visibility = View.VISIBLE
            btnTeachToggle.setOnClickListener { StageBridge.openRoutinesScreen(this) }
        }

        voiceManager = BanglaVoiceManager(
            context = this,
            onListeningChanged = { listening, label ->
                layoutVoiceReview.visibility = View.VISIBLE
                tvVoiceReviewLabel.text = label
                ivChatListeningIcon.setColorFilter(
                    Color.parseColor(if (listening) "#DC2626" else "#0F766E")
                )
            },
            onPartialResult = { partial ->
                etVoiceTranscript.setText(partial)
            },
            onFinalTranscript = { text, isUnsure ->
                layoutVoiceReview.visibility = View.VISIBLE
                etVoiceTranscript.setText(text)
                if (isUnsure) {
                    tvVoiceReviewLabel.text = "নিশ্চিত নই — অনুগ্রহ করে ঠিক করে দিন বা আবার বলুন:"
                    voiceManager.speakBangla("ঠিক বুঝতে পারিনি। দয়া করে লেখা দেখে ঠিক করে দিন বা আবার বলুন।")
                } else if (SecurePrefs.isHandsFree(this)) {
                    layoutVoiceReview.visibility = View.GONE
                    sendCommand(text, captureScreen = false)
                } else {
                    tvVoiceReviewLabel.text = "আমি শুনলাম (প্রয়োজনে ঠিক করে পাঠান):"
                }
            },
            onVoiceError = { err ->
                layoutVoiceReview.visibility = View.VISIBLE
                tvVoiceReviewLabel.text = err
            },
            onTtsFinished = {
                if (SecurePrefs.isHandsFree(this) && !ExecutionController.isCancelled()) {
                    voiceManager.startListening()
                }
            }
        )

        findViewById<Button>(R.id.btnMinimizeToBubble).setOnClickListener {
            finish() // Returns directly to previous app while floating bubble remains active
        }

        findViewById<Button>(R.id.btnChatVoiceTest).setOnClickListener {
            voiceManager.runVoiceTest()
        }

        findViewById<Button>(R.id.btnChatClear).setOnClickListener {
            ChatRepository.clearHistory(this)
        }

        findViewById<Button>(R.id.btnChatStop).setOnClickListener {
            ExecutionController.stopAll()
            voiceManager.stopListening()
            voiceManager.stopSpeaking()
        }

        findViewById<ImageButton>(R.id.btnChatMic).setOnClickListener {
            if (voiceManager.isCurrentlyListening()) {
                voiceManager.stopListening()
            } else {
                layoutVoiceReview.visibility = View.VISIBLE
                etVoiceTranscript.setText("")
                voiceManager.startListening()
            }
        }

        findViewById<Button>(R.id.btnVoiceConfirmSend).setOnClickListener {
            val edited = etVoiceTranscript.text.toString().trim()
            if (edited.isNotEmpty()) {
                layoutVoiceReview.visibility = View.GONE
                sendCommand(edited, captureScreen = false)
            }
        }

        findViewById<Button>(R.id.btnVoiceRetry).setOnClickListener {
            etVoiceTranscript.setText("")
            voiceManager.startListening()
        }

        findViewById<Button>(R.id.btnVoiceCancel).setOnClickListener {
            voiceManager.stopListening()
            layoutVoiceReview.visibility = View.GONE
        }

        findViewById<Button>(R.id.btnChatSend).setOnClickListener {
            val txt = etInput.text.toString().trim()
            if (txt.isNotEmpty()) {
                etInput.setText("")
                sendCommand(txt, captureScreen = false)
            }
        }

        lifecycleScope.launch {
            ChatRepository.messages.collectLatest { list ->
                adapter.submit(list)
                if (list.isNotEmpty()) rvHistory.scrollToPosition(list.size - 1)
            }
        }

        lifecycleScope.launch {
            ExecutionController.status.collectLatest { st ->
                layoutRunningBar.visibility = if (st.isRunning) View.VISIBLE else View.GONE
                tvRunningStatus.text = st.label
            }
        }
    }

    private fun captureAndAnalyzeScreen() {
        if (!StageBridge.isScreenPermissionReady()) {
            StageBridge.requestScreenPermission(this) { granted ->
                if (granted) {
                    sendCommand("এখন ফোনের স্ক্রিনে কী দেখা যাচ্ছে সংক্ষেপে বাংলায় বলো।", captureScreen = true)
                } else {
                    Toast.makeText(this, "স্ক্রিন দেখার অনুমতি দেওয়া হয়নি।", Toast.LENGTH_SHORT).show()
                }
            }
            return
        }
        sendCommand("এখন ফোনের স্ক্রিনে কী দেখা যাচ্ছে সংক্ষেপে বাংলায় বলো।", captureScreen = true)
    }

    private fun sendCommand(text: String, captureScreen: Boolean) {
        ChatRepository.appendMessage(this, "user", text, hasScreenshot = captureScreen)
        val job = lifecycleScope.launch {
            ExecutionController.beginTask("কর্মী কাজ করছে...")
            try {
                val routineOutcome = StageBridge.tryDirectRoutineMatch(this@ChatActivity, text)
                if (routineOutcome != null) {
                    ChatRepository.appendMessage(this@ChatActivity, "assistant", routineOutcome)
                    voiceManager.speakBangla(routineOutcome)
                    return@launch
                }

                val lower = text.lowercase()
                if (!captureScreen && (lower.contains("খোল") || lower.contains("open"))) {
                    val app = MixedAppResolver.resolveAppFromCommand(this@ChatActivity, text)
                    if (app != null && MixedAppResolver.launchApp(this@ChatActivity, app.packageName)) {
                        val msg = "${app.displayNameBn} খোলা হয়েছে।"
                        ChatRepository.appendMessage(this@ChatActivity, "assistant", msg)
                        voiceManager.speakBangla(msg)
                        return@launch
                    }
                }

                val screenshot = if (captureScreen || StageBridge.isScreenPermissionReady()) {
                    StageBridge.captureScreenIfReady(this@ChatActivity)
                } else {
                    null
                }

                val result = AiClient.ask(
                    context = this@ChatActivity,
                    userText = text,
                    history = ChatRepository.messages.value,
                    screenshotBase64 = screenshot,
                    extraContext = StageBridge.getRoutineContextSummary(this@ChatActivity)
                )

                result.onSuccess { decision ->
                    var reply = decision.replyBangla
                    if (decision.actionJson != null) {
                        val actionRes = StageBridge.executeAiAction(this@ChatActivity, text, decision.actionJson)
                        if (actionRes.isNotBlank()) reply = "$reply\n$actionRes"
                    }
                    ChatRepository.appendMessage(this@ChatActivity, "assistant", reply, hasScreenshot = screenshot != null)
                    voiceManager.speakBangla(reply)
                }.onFailure { err ->
                    val errText = err.message ?: "AI সংযোগে সমস্যা হয়েছে।"
                    ChatRepository.appendMessage(this@ChatActivity, "assistant", errText)
                    voiceManager.speakBangla(errText)
                }
            } finally {
                ExecutionController.finishTask()
            }
        }
        ExecutionController.beginTask("কর্মী উত্তর তৈরি করছে...", job)
    }

    override fun onDestroy() {
        voiceManager.release()
        super.onDestroy()
    }

    private class ChatAdapter : RecyclerView.Adapter<ChatAdapter.Holder>() {
        private var items: List<ChatMessage> = emptyList()

        fun submit(newItems: List<ChatMessage>) {
            items = newItems
            notifyDataSetChanged()
        }

        class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val root: LinearLayout = view as LinearLayout
            val card: LinearLayout = view.findViewById(R.id.cardMessage)
            val sender: TextView = view.findViewById(R.id.tvSender)
            val body: TextView = view.findViewById(R.id.tvMessageBody)
            val time: TextView = view.findViewById(R.id.tvMessageTime)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_chat_message, parent, false)
            return Holder(v)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val item = items[position]
            val isUser = item.role == "user"
            holder.root.gravity = if (isUser) Gravity.END else Gravity.START
            val bubbleBg = GradientDrawable().apply {
                setColor(if (isUser) Color.parseColor("#0F766E") else Color.parseColor("#FFFFFF"))
                val r = 44f
                val tail = 12f
                cornerRadii = if (isUser) {
                    floatArrayOf(r, r, r, r, tail, tail, r, r)
                } else {
                    floatArrayOf(r, r, r, r, r, r, tail, tail)
                }
                if (!isUser) setStroke(2, Color.parseColor("#E2E8F0"))
            }
            holder.card.background = bubbleBg
            holder.sender.setTextColor(if (isUser) Color.parseColor("#CCFBF1") else Color.parseColor("#0F766E"))
            holder.body.setTextColor(if (isUser) Color.WHITE else Color.parseColor("#0F172A"))
            holder.time.setTextColor(if (isUser) Color.parseColor("#99F6E4") else Color.parseColor("#64748B"))

            holder.sender.text = if (isUser) "আপনি" else "কর্মী"
            holder.body.text = if (item.hasScreenshot) "[স্ক্রিন দেখা হয়েছে]\n${item.text}" else item.text
            holder.time.text = item.formattedTime()
        }
    }
}
