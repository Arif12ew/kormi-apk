package com.kormi.assistant.teach

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.kormi.assistant.core.ChatRepository
import java.util.Calendar
import java.util.concurrent.TimeUnit

class RoutineScheduleWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val routineId = inputData.getString("routine_id") ?: return Result.failure()
        val routine = RoutineStore.listRoutines(applicationContext).firstOrNull { it.id == routineId }
            ?: return Result.failure()

        val msg = RoutinePlayer.replayRoutine(applicationContext, routine) {}
        ChatRepository.appendMessage(applicationContext, "assistant", "নির্ধারিত রুটিন (${routine.name}): $msg")
        return Result.success()
    }
}

object RoutineScheduler {
    fun scheduleDaily(context: Context, routine: SavedRoutine): String {
        val parts = routine.scheduleTimeHHmm.split(":")
        if (parts.size != 2) return "সঠিক সময় দিন (যেমন 09:00)"
        val hour = parts[0].toIntOrNull() ?: return "সঠিক ঘণ্টা দিন"
        val minute = parts[1].toIntOrNull() ?: return "সঠিক মিনিট দিন"

        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            if (before(now)) add(Calendar.DAY_OF_YEAR, 1)
        }
        val initialDelayMinutes = ((target.timeInMillis - now.timeInMillis) / 60000L).coerceAtLeast(1L)

        val req = PeriodicWorkRequestBuilder<RoutineScheduleWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(initialDelayMinutes, TimeUnit.MINUTES)
            .setInputData(Data.Builder().putString("routine_id", routine.id).build())
            .build()

        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            "kormi_routine_${routine.id}",
            ExistingPeriodicWorkPolicy.UPDATE,
            req
        )
        return "প্রতিদিন ${routine.scheduleTimeHHmm}-এ চালানোর জন্য শিডিউল করা হয়েছে।"
    }
}
