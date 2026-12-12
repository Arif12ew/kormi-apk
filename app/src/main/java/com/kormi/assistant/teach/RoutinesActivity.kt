package com.kormi.assistant.teach

import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.kormi.assistant.R
import com.kormi.assistant.accessibility.KormiAccessibilityService
import com.kormi.assistant.voice.BanglaVoiceManager
import kotlinx.coroutines.launch

class RoutinesActivity : AppCompatActivity() {

    private lateinit var tvTeachStatus: TextView
    private lateinit var etRoutineName: EditText
    private lateinit var etAllowedRecipients: EditText
    private lateinit var etScheduleTime: EditText
    private lateinit var lvRoutines: ListView
    private var voiceManager: BanglaVoiceManager? = null
    private var routines: List<SavedRoutine> = emptyList()

    private val importJsonLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            val raw = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val count = RoutineStore.importAndMergeJson(this, raw)
            if (count > 0) {
                tvTeachStatus.text = "$count টি ট্রেনিং রুটিন সফলভাবে আপলোড হয়েছে।"
                refreshList()
            } else {
                tvTeachStatus.text = "ফাইলটিতে সঠিক ট্রেনিং JSON পাওয়া যায়নি।"
            }
        } catch (_: Exception) {
            tvTeachStatus.text = "ট্রেনিং ফাইল পড়তে সমস্যা হয়েছে।"
        }
    }

    private val exportJsonLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            val json = RoutineStore.exportAllAsJson(this)
            contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(json) }
            tvTeachStatus.text = "সব ট্রেনিং রুটিন ডাউনলোড/সংরক্ষণ করা হয়েছে।"
        } catch (_: Exception) {
            tvTeachStatus.text = "ট্রেনিং ফাইল সংরক্ষণ করা যায়নি।"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_routines)

        tvTeachStatus = findViewById(R.id.tvTeachStatus)
        etRoutineName = findViewById(R.id.etRoutineName)
        etAllowedRecipients = findViewById(R.id.etAllowedRecipients)
        etScheduleTime = findViewById(R.id.etScheduleTime)
        lvRoutines = findViewById(R.id.lvRoutines)

        voiceManager = BanglaVoiceManager(
            context = this,
            onListeningChanged = { _, label -> tvTeachStatus.text = "নোট: $label" },
            onPartialResult = { partial -> tvTeachStatus.text = "শুনছি: $partial" },
            onFinalTranscript = { text, _ ->
                TeachModeRecorder.addSpokenNote(text)
                tvTeachStatus.text = "ভয়েস নোট যোগ হয়েছে: \"$text\""
            },
            onVoiceError = { err -> Toast.makeText(this, err, Toast.LENGTH_SHORT).show() }
        )

        findViewById<Button>(R.id.btnRoutinesBack).setOnClickListener { finish() }

        findViewById<Button>(R.id.btnStartTeachRecording).setOnClickListener {
            if (KormiAccessibilityService.instance == null) {
                Toast.makeText(this, "প্রথমে মূল স্ক্রিন থেকে Accessibility অনুমতি চালু করুন।", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            TeachModeRecorder.startRecording { count ->
                runOnUiThread {
                    tvTeachStatus.text = "টিচ মোড চলছে — রেকর্ডকৃত ধাপ: $count (অন্য অ্যাপে গিয়ে কাজ করে দেখান)"
                }
            }
            tvTeachStatus.text = "টিচ মোড চালু হয়েছে! এখন অন্য অ্যাপে গিয়ে ধাপগুলো করুন।"
        }

        findViewById<Button>(R.id.btnAddSpokenNote).setOnClickListener {
            voiceManager?.startListening()
        }

        findViewById<Button>(R.id.btnSaveTeachRoutine).setOnClickListener {
            val saved = TeachModeRecorder.stopAndSave(
                context = this,
                routineName = etRoutineName.text.toString(),
                allowedRecipientsCsv = etAllowedRecipients.text.toString(),
                scheduleHHmm = etScheduleTime.text.toString()
            )
            var schedInfo = ""
            if (saved.scheduleTimeHHmm.isNotBlank()) {
                schedInfo = " (${RoutineScheduler.scheduleDaily(this, saved)})"
            }
            tvTeachStatus.text = "রুটিন '${saved.name}' সংরক্ষিত (${saved.steps.size} ধাপ)$schedInfo"
            etRoutineName.setText("")
            refreshList()
        }

        findViewById<Button>(R.id.btnImportTraining).setOnClickListener {
            importJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
        }

        findViewById<Button>(R.id.btnExportTraining).setOnClickListener {
            exportJsonLauncher.launch("kormi-training-routines.json")
        }

        lvRoutines.setOnItemClickListener { _, _, position, _ ->
            val r = routines.getOrNull(position) ?: return@setOnItemClickListener
            AlertDialog.Builder(this)
                .setTitle(r.name)
                .setMessage(
                    "ধাপ সংখ্যা: ${r.steps.size}\n" +
                        "অনুমোদিত প্রাপক: ${r.allowedRecipients.joinToString(", ").ifEmpty { "নেই" }}\n" +
                        "ভয়েস নোট: ${r.spokenNotes.joinToString(" | ").ifEmpty { "নেই" }}\n" +
                        "শিডিউল: ${r.scheduleTimeHHmm.ifEmpty { "শুধু কমান্ডে" }}"
                )
                .setPositiveButton("এখন চালান") { _, _ ->
                    lifecycleScope.launch {
                        val res = RoutinePlayer.replayRoutine(this@RoutinesActivity, r) { status ->
                            runOnUiThread { tvTeachStatus.text = status }
                        }
                        Toast.makeText(this@RoutinesActivity, res, Toast.LENGTH_LONG).show()
                    }
                }
                .setNegativeButton("মুছে ফেলুন") { _, _ ->
                    RoutineStore.deleteRoutine(this, r.id)
                    refreshList()
                }
                .setNeutralButton("বন্ধ", null)
                .show()
        }

        refreshList()
    }

    private fun refreshList() {
        routines = RoutineStore.listRoutines(this)
        val labels = routines.map { r ->
            "${r.name} · ${r.steps.size} ধাপ · প্রাপক: ${r.allowedRecipients.joinToString(", ").ifEmpty { "সাধারণ" }}"
        }
        lvRoutines.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, labels)
    }

    override fun onDestroy() {
        voiceManager?.release()
        super.onDestroy()
    }
}
