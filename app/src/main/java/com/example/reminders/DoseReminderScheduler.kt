package com.example.reminders

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.R
import com.example.data.DAY_NAMES
import com.example.data.Medicine
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

data class CachedReminder(
    val id: String,
    val name: String,
    val dosage: String,
    val instruction: String,
    val hour: Int,
    val minute: Int,
    val ampm: String,
    val days: List<String>,
) {
    fun hour24(): Int {
        val h12 = hour.coerceIn(1, 12) % 12
        return if (ampm == "PM") h12 + 12 else h12
    }
}

class DoseReminderScheduler(private val context: Context) {
    private val appContext = context.applicationContext
    private val alarmManager =
        appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private val prefs =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                appContext.getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = appContext.getString(R.string.notification_channel_desc)
                enableVibration(true)
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun syncReminders(medicines: List<Medicine>) {
        ensureNotificationChannel()
        val previousIds = loadCachedReminders().map { it.id }.toSet()
        val activeReminders = medicines
            .filter { it.enabled && it.id.isNotBlank() && it.days.isNotEmpty() }
            .map { med ->
                CachedReminder(
                    id = med.id,
                    name = med.name,
                    dosage = med.dosage,
                    instruction = med.instruction,
                    hour = med.hour.toInt().coerceIn(1, 12),
                    minute = med.minute.toInt().coerceIn(0, 59),
                    ampm = if (med.ampm == "PM") "PM" else "AM",
                    days = med.days,
                )
            }

        val currentIds = activeReminders.map { it.id }.toSet()
        (previousIds - currentIds).forEach { removedId ->
            cancelReminder(removedId)
        }

        saveCachedReminders(activeReminders)
        activeReminders.forEach { reminder ->
            scheduleNext(reminder)
        }
    }

    fun clearAllReminders() {
        loadCachedReminders().forEach { cancelReminder(it.id) }
        prefs.edit().remove(KEY_REMINDERS).apply()
    }

    fun rescheduleAllFromCache() {
        ensureNotificationChannel()
        loadCachedReminders().forEach { scheduleNext(it) }
    }

    fun scheduleNextById(medicineId: String) {
        val reminder = loadCachedReminders().firstOrNull { it.id == medicineId } ?: return
        scheduleNext(reminder)
    }

    fun cancelReminder(medicineId: String) {
        val pending = buildAlarmPendingIntent(
            id = medicineId,
            name = "",
            dosage = "",
            instruction = "",
        )
        alarmManager.cancel(pending)
        pending.cancel()
    }

    private fun scheduleNext(reminder: CachedReminder) {
        val triggerAtMillis = computeNextTriggerMillis(reminder) ?: return
        val pending = buildAlarmPendingIntent(
            id = reminder.id,
            name = reminder.name,
            dosage = reminder.dosage,
            instruction = reminder.instruction,
        )
        try {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAtMillis,
                pending,
            )
        } catch (_: SecurityException) {
            // Gracefully ignore if device policy blocks alarm scheduling
        }
    }

    private fun buildAlarmPendingIntent(
        id: String,
        name: String,
        dosage: String,
        instruction: String,
    ): PendingIntent {
        val intent = Intent(appContext, DoseAlarmReceiver::class.java).apply {
            action = ACTION_TRIGGER_DOSE
            putExtra(EXTRA_MED_ID, id)
            putExtra(EXTRA_MED_NAME, name)
            putExtra(EXTRA_MED_DOSAGE, dosage)
            putExtra(EXTRA_MED_INSTRUCTION, instruction)
        }
        return PendingIntent.getBroadcast(
            appContext,
            id.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun computeNextTriggerMillis(reminder: CachedReminder): Long? {
        if (reminder.days.isEmpty()) return null
        val now = Calendar.getInstance()
        val hour24 = reminder.hour24()

        for (dayOffset in 0..7) {
            val candidate = Calendar.getInstance().apply {
                add(Calendar.DAY_OF_YEAR, dayOffset)
                set(Calendar.HOUR_OF_DAY, hour24)
                set(Calendar.MINUTE, reminder.minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val dayIdx = (candidate.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY).coerceIn(0, 6)
            val dayName = DAY_NAMES[dayIdx]
            if (dayName in reminder.days && candidate.timeInMillis > now.timeInMillis + 1500L) {
                return candidate.timeInMillis
            }
        }
        return null
    }

    private fun saveCachedReminders(reminders: List<CachedReminder>) {
        val array = JSONArray()
        reminders.forEach { r ->
            array.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("name", r.name)
                    put("dosage", r.dosage)
                    put("instruction", r.instruction)
                    put("hour", r.hour)
                    put("minute", r.minute)
                    put("ampm", r.ampm)
                    put("days", JSONArray(r.days))
                }
            )
        }
        prefs.edit().putString(KEY_REMINDERS, array.toString()).apply()
    }

    private fun loadCachedReminders(): List<CachedReminder> {
        val raw = prefs.getString(KEY_REMINDERS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val daysArray = obj.optJSONArray("days") ?: JSONArray()
                    val days = List(daysArray.length()) { idx -> daysArray.getString(idx) }
                    add(
                        CachedReminder(
                            id = obj.getString("id"),
                            name = obj.getString("name"),
                            dosage = obj.getString("dosage"),
                            instruction = obj.optString("instruction", "None"),
                            hour = obj.optInt("hour", 8),
                            minute = obj.optInt("minute", 0),
                            ampm = obj.optString("ampm", "AM"),
                            days = days,
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        const val CHANNEL_ID = "dose_reminders_channel"
        const val ACTION_TRIGGER_DOSE = "com.example.reminders.ACTION_TRIGGER_DOSE"
        const val ACTION_MARK_TAKEN = "com.example.reminders.ACTION_MARK_TAKEN"
        const val EXTRA_MED_ID = "extra_med_id"
        const val EXTRA_MED_NAME = "extra_med_name"
        const val EXTRA_MED_DOSAGE = "extra_med_dosage"
        const val EXTRA_MED_INSTRUCTION = "extra_med_instruction"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
        private const val PREFS_NAME = "dose_reminder_cache"
        private const val KEY_REMINDERS = "active_reminders"
    }
}
