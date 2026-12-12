package com.kormi.assistant.teach

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class RoutineStep(
    val stepIndex: Int,
    val appPackage: String,
    val actionType: String, // "APP_SWITCH" | "TAP" | "TYPE" | "SCROLL"
    val targetText: String,
    val viewId: String,
    val x: Int,
    val y: Int,
    val typedText: String = "",
    val spokenNote: String = ""
)

data class SavedRoutine(
    val id: String,
    val name: String,
    val spokenNotes: List<String>,
    val allowedRecipients: List<String>,
    val steps: List<RoutineStep>,
    val scheduleTimeHHmm: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

object RoutineStore {
    private const val FILE_NAME = "kormi_routines.json"

    @Synchronized
    fun listRoutines(context: Context): List<SavedRoutine> {
        val file = File(context.applicationContext.filesDir, FILE_NAME)
        if (!file.exists()) return emptyList()
        return parseRoutinesJson(file.readText(Charsets.UTF_8))
    }

    fun parseRoutinesJson(rawJson: String): List<SavedRoutine> {
        return try {
            val trimmed = rawJson.trim()
            val arr = if (trimmed.startsWith("{")) {
                JSONArray().put(JSONObject(trimmed))
            } else {
                JSONArray(trimmed)
            }
            val out = mutableListOf<SavedRoutine>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val notesArr = o.optJSONArray("spokenNotes") ?: JSONArray()
                val notes = (0 until notesArr.length()).map { notesArr.getString(it) }
                val recArr = o.optJSONArray("allowedRecipients") ?: JSONArray()
                val recs = (0 until recArr.length()).map { recArr.getString(it) }
                val stepsArr = o.optJSONArray("steps") ?: JSONArray()
                val steps = (0 until stepsArr.length()).map { idx ->
                    val s = stepsArr.getJSONObject(idx)
                    RoutineStep(
                        stepIndex = s.optInt("stepIndex", idx + 1),
                        appPackage = s.optString("appPackage", ""),
                        actionType = s.optString("actionType", "TAP"),
                        targetText = s.optString("targetText", ""),
                        viewId = s.optString("viewId", ""),
                        x = s.optInt("x", 0),
                        y = s.optInt("y", 0),
                        typedText = s.optString("typedText", ""),
                        spokenNote = s.optString("spokenNote", "")
                    )
                }
                out.add(
                    SavedRoutine(
                        id = o.optString("id", "rt_${System.currentTimeMillis()}_$i"),
                        name = o.optString("name", "নামহীন রুটিন"),
                        spokenNotes = notes,
                        allowedRecipients = recs,
                        steps = steps,
                        scheduleTimeHHmm = o.optString("scheduleTimeHHmm", ""),
                        createdAt = o.optLong("createdAt", System.currentTimeMillis())
                    )
                )
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun saveRoutine(context: Context, routine: SavedRoutine) {
        val existing = listRoutines(context).filterNot { it.id == routine.id }
        persist(context, listOf(routine) + existing)
    }

    @Synchronized
    fun deleteRoutine(context: Context, id: String) {
        val filtered = listRoutines(context).filterNot { it.id == id }
        persist(context, filtered)
    }

    @Synchronized
    fun exportAllAsJson(context: Context): String {
        return toJsonArray(listRoutines(context)).toString(2)
    }

    @Synchronized
    fun importAndMergeJson(context: Context, rawJson: String): Int {
        val incoming = parseRoutinesJson(rawJson)
        if (incoming.isEmpty()) return 0
        val existing = listRoutines(context).toMutableList()
        for (r in incoming) {
            existing.removeAll { it.id == r.id || it.name.equals(r.name, ignoreCase = true) }
            existing.add(0, r)
        }
        persist(context, existing)
        return incoming.size
    }

    fun findByCommand(context: Context, command: String): SavedRoutine? {
        val lower = command.trim().lowercase()
        return listRoutines(context).firstOrNull { r ->
            val nameLower = r.name.lowercase()
            lower.contains(nameLower) || nameLower.contains(lower)
        }
    }

    private fun toJsonArray(list: List<SavedRoutine>): JSONArray {
        val arr = JSONArray()
        list.forEach { r ->
            val notesArr = JSONArray().apply { r.spokenNotes.forEach { put(it) } }
            val recArr = JSONArray().apply { r.allowedRecipients.forEach { put(it) } }
            val stepsArr = JSONArray().apply {
                r.steps.forEach { s ->
                    put(
                        JSONObject().apply {
                            put("stepIndex", s.stepIndex)
                            put("appPackage", s.appPackage)
                            put("actionType", s.actionType)
                            put("targetText", s.targetText)
                            put("viewId", s.viewId)
                            put("x", s.x)
                            put("y", s.y)
                            put("typedText", s.typedText)
                            put("spokenNote", s.spokenNote)
                        }
                    )
                }
            }
            arr.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("name", r.name)
                    put("spokenNotes", notesArr)
                    put("allowedRecipients", recArr)
                    put("steps", stepsArr)
                    put("scheduleTimeHHmm", r.scheduleTimeHHmm)
                    put("createdAt", r.createdAt)
                }
            )
        }
        return arr
    }

    private fun persist(context: Context, list: List<SavedRoutine>) {
        File(context.applicationContext.filesDir, FILE_NAME)
            .writeText(toJsonArray(list).toString(), Charsets.UTF_8)
    }
}
