package com.kormi.assistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import com.kormi.assistant.core.SecurePrefs
import com.kormi.assistant.overlay.OverlayBubbleService
import com.kormi.assistant.stage.StageBridge
import com.kormi.assistant.ui.ChatActivity
import com.kormi.assistant.voice.BanglaVoiceManager

class MainActivity : AppCompatActivity() {

    private lateinit var tvVoiceStatus: TextView
    private lateinit var btnToggleBubble: Button
    private lateinit var voiceManager: BanglaVoiceManager

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val micGranted = results[Manifest.permission.RECORD_AUDIO] == true || hasMicPermission()
        Toast.makeText(
            this,
            if (micGranted) "মাইক্রোফোন অনুমতি পাওয়া গেছে!" else "ভয়েস ব্যবহারের জন্য মাইক্রোফোন অনুমতি প্রয়োজন।",
            Toast.LENGTH_SHORT
        ).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        findViewById<TextView>(R.id.tvStageBadge).text = StageBridge.stageBadgeText()
        tvVoiceStatus = findViewById(R.id.tvVoiceStatus)
        btnToggleBubble = findViewById(R.id.btnToggleBubble)

        voiceManager = BanglaVoiceManager(
            context = this,
            onListeningChanged = { _, label -> tvVoiceStatus.text = label },
            onPartialResult = {},
            onFinalTranscript = { text, _ ->
                tvVoiceStatus.text = "টেস্ট সফল! আপনি বলেছেন: \"$text\""
                voiceManager.speakBangla("আপনি বলেছেন: $text")
            },
            onVoiceError = { err -> tvVoiceStatus.text = err }
        )

        setupBubbleControls()
        setupVoiceControls()
        setupPermissions()
        setupAiConfiguration()
    }

    private fun setupBubbleControls() {
        btnToggleBubble.setOnClickListener {
            if (OverlayBubbleService.isRunning) {
                stopService(Intent(this, OverlayBubbleService::class.java))
                updateBubbleButtonLabel(false)
            } else {
                if (!Settings.canDrawOverlays(this)) {
                    Toast.makeText(this, "প্রথমে 'সব অ্যাপের উপরে ভাসার অনুমতি' দিন।", Toast.LENGTH_LONG).show()
                    openOverlayPermission()
                    return@setOnClickListener
                }
                val svcIntent = Intent(this, OverlayBubbleService::class.java)
                ContextCompat.startForegroundService(this, svcIntent)
                updateBubbleButtonLabel(true)
            }
        }

        findViewById<Button>(R.id.btnOpenChat).setOnClickListener {
            startActivity(Intent(this, ChatActivity::class.java))
        }

        val btnRoutines = findViewById<Button>(R.id.btnOpenRoutines)
        if (StageBridge.hasTeachMode()) {
            btnRoutines.visibility = View.VISIBLE
            btnRoutines.setOnClickListener { StageBridge.openRoutinesScreen(this) }
        }
    }

    private fun setupVoiceControls() {
        val switchHandsFree = findViewById<SwitchCompat>(R.id.switchHandsFree)
        switchHandsFree.isChecked = SecurePrefs.isHandsFree(this)
        switchHandsFree.setOnCheckedChangeListener { _, isChecked ->
            SecurePrefs.setHandsFree(this, isChecked)
        }

        findViewById<Button>(R.id.btnVoiceTest).setOnClickListener {
            tvVoiceStatus.text = voiceManager.getVoiceDiagnostics()
            voiceManager.runVoiceTest()
        }
    }

    private fun setupPermissions() {
        findViewById<Button>(R.id.btnPermOverlay).setOnClickListener { openOverlayPermission() }

        findViewById<Button>(R.id.btnPermMic).setOnClickListener {
            val reqs = mutableListOf(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                reqs.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            permLauncher.launch(reqs.toTypedArray())
        }

        findViewById<Button>(R.id.btnPermBattery).setOnClickListener {
            try {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                    startActivity(
                        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                            data = Uri.parse("package:$packageName")
                        }
                    )
                } else {
                    Toast.makeText(this, "ব্যাটারি অপটিমাইজেশন আগে থেকেই বন্ধ আছে।", Toast.LENGTH_SHORT).show()
                }
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }

        val btnScreen = findViewById<Button>(R.id.btnPermScreen)
        if (StageBridge.hasScreenCapture()) {
            btnScreen.visibility = View.VISIBLE
            btnScreen.setOnClickListener {
                StageBridge.requestScreenPermission(this) { ok ->
                    Toast.makeText(
                        this,
                        if (ok) "স্ক্রিন দেখার অনুমতি চালু হয়েছে!" else "স্ক্রিন দেখার অনুমতি বাতিল করা হয়েছে।",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }

        val btnAcc = findViewById<Button>(R.id.btnPermAccessibility)
        if (StageBridge.hasAccessibility()) {
            btnAcc.visibility = View.VISIBLE
            btnAcc.setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                Toast.makeText(
                    this,
                    "Installed apps / Downloaded apps থেকে 'কর্মী' চালু করুন।",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun setupAiConfiguration() {
        val spinner = findViewById<Spinner>(R.id.spinnerProvider)
        val providers = listOf("Google Gemini", "OpenAI / Compatible", "Anthropic Claude")
        val providerKeys = listOf(
            SecurePrefs.PROVIDER_GEMINI,
            SecurePrefs.PROVIDER_OPENAI_COMPAT,
            SecurePrefs.PROVIDER_ANTHROPIC
        )
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, providers)
        val savedProvIndex = providerKeys.indexOf(SecurePrefs.getProvider(this)).coerceAtLeast(0)
        spinner.setSelection(savedProvIndex)

        val etModel = findViewById<EditText>(R.id.etModelName)
        val etBaseUrl = findViewById<EditText>(R.id.etBaseUrl)
        val etApiKey = findViewById<EditText>(R.id.etApiKey)
        val tvStatus = findViewById<TextView>(R.id.tvAiSaveStatus)

        etModel.setText(SecurePrefs.getModel(this))
        etBaseUrl.setText(SecurePrefs.getBaseUrl(this))
        val existingKey = SecurePrefs.getApiKey(this)
        if (existingKey.isNotEmpty()) {
            etApiKey.setText(existingKey)
            tvStatus.text = "সংরক্ষিত API Key পাওয়া গেছে।"
        }

        findViewById<Button>(R.id.btnSaveAiConfig).setOnClickListener {
            val prov = providerKeys[spinner.selectedItemPosition]
            SecurePrefs.saveAiConfig(
                this,
                prov,
                etModel.text.toString(),
                etBaseUrl.text.toString()
            )
            SecurePrefs.saveApiKey(this, etApiKey.text.toString())
            tvStatus.text = "মডেল ও API Key নিরাপদভাবে সংরক্ষিত হয়েছে।"
        }
    }

    private fun openOverlayPermission() {
        startActivity(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
        )
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun updateBubbleButtonLabel(running: Boolean) {
        btnToggleBubble.setText(if (running) R.string.btn_stop_bubble else R.string.btn_start_bubble)
    }

    override fun onResume() {
        super.onResume()
        updateBubbleButtonLabel(OverlayBubbleService.isRunning)
        tvVoiceStatus.text = voiceManager.getVoiceDiagnostics()
    }

    override fun onDestroy() {
        voiceManager.release()
        super.onDestroy()
    }
}
