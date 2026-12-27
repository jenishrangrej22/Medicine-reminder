package com.example.reminders

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.DateKeys
import com.example.data.DoseRepository
import com.example.data.DoseStatus
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class DoseAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val medId = intent.getStringExtra(DoseReminderScheduler.EXTRA_MED_ID).orEmpty()
        if (medId.isBlank()) return

        when (intent.action) {
            DoseReminderScheduler.ACTION_MARK_TAKEN -> {
                val notificationId =
                    intent.getIntExtra(DoseReminderScheduler.EXTRA_NOTIFICATION_ID, medId.hashCode())
                NotificationManagerCompat.from(context).cancel(notificationId)
                val uid = Firebase.auth.currentUser?.uid ?: return
                val pendingResult = goAsync()
                val appContext = context.applicationContext
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        val repo = DoseRepository(appContext)
                        repo.setDoseStatus(
                            userId = uid,
                            medicineId = medId,
                            dateKey = DateKeys.todayKey(),
                            status = DoseStatus.TAKEN,
                        )
                    } finally {
                        pendingResult.finish()
                    }
                }
            }

            DoseReminderScheduler.ACTION_TRIGGER_DOSE -> {
                val medName = intent.getStringExtra(DoseReminderScheduler.EXTRA_MED_NAME).orEmpty()
                val dosage = intent.getStringExtra(DoseReminderScheduler.EXTRA_MED_DOSAGE).orEmpty()
                val instruction =
                    intent.getStringExtra(DoseReminderScheduler.EXTRA_MED_INSTRUCTION).orEmpty()
                val scheduler = DoseReminderScheduler(context)
                scheduler.ensureNotificationChannel()

                if (canPostNotifications(context) && medName.isNotBlank()) {
                    val notificationId = medId.hashCode()
                    val openIntent = Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                    val openPending = PendingIntent.getActivity(
                        context,
                        notificationId,
                        openIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )

                    val takeIntent = Intent(context, DoseAlarmReceiver::class.java).apply {
                        action = DoseReminderScheduler.ACTION_MARK_TAKEN
                        putExtra(DoseReminderScheduler.EXTRA_MED_ID, medId)
                        putExtra(DoseReminderScheduler.EXTRA_NOTIFICATION_ID, notificationId)
                    }
                    val takePending = PendingIntent.getBroadcast(
                        context,
                        notificationId + 1,
                        takeIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )

                    val body = if (instruction.isNotBlank() && instruction != "None") {
                        context.getString(R.string.notification_body, dosage, instruction)
                    } else {
                        context.getString(R.string.notification_body_no_instr, dosage)
                    }

                    val notification = NotificationCompat.Builder(
                        context,
                        DoseReminderScheduler.CHANNEL_ID,
                    )
                        .setSmallIcon(R.drawable.ic_notification_pill)
                        .setContentTitle(context.getString(R.string.notification_title, medName))
                        .setContentText(body)
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .setAutoCancel(true)
                        .setContentIntent(openPending)
                        .addAction(
                            0,
                            context.getString(R.string.notification_action_take),
                            takePending,
                        )
                        .build()

                    NotificationManagerCompat.from(context).notify(notificationId, notification)
                }

                // Queue the next recurring occurrence for this prescription
                scheduler.scheduleNextById(medId)
            }
        }
    }

    private fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }
}
