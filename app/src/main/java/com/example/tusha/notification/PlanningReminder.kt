package com.example.tusha.notification

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.tusha.MainActivity
import com.example.tusha.R
import com.example.tusha.TushaApp
import com.example.tusha.data.finance.Tehran
import com.example.tusha.data.planning.planningCycle
import com.example.tusha.data.planning.reminderTime
import com.example.tusha.data.preferences.SettingsStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.time.Duration
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

@Singleton
class PlanningReminder @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: SettingsStore,
) {
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val lock = Mutex()

    fun canScheduleExactly(): Boolean = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()

    suspend fun schedule() = update(null)

    suspend fun update(delivery: Long?) = lock.withLock {
        val settings = store.settings.first()
        if (!settings.onboarded || !settings.planningReminder) {
            for (id in listOf(EXACT, FALLBACK)) alarms.cancel(alarm(id, 0))
            return@withLock
        }
        val now = Instant.now()
        val date = now.atZone(Tehran).toLocalDate()
        val cycle = planningCycle(date, settings.planningDay)
        val due = cycle.start.atTime(settings.planningHour, 0).atZone(Tehran).toInstant()
        val dueToday = date == cycle.start && now >= due
        val scheduledDelivery = delivery == due.toEpochMilli()
        val recovering = delivery == null && Duration.between(due, now) <= Duration.ofHours(2)
        if (dueToday && (scheduledDelivery || recovering) &&
            notifications.areNotificationsEnabled() && store.claimPlanningAlert(cycle.id)
        ) {
            show(date.plusDays((10 - settings.planningDay).coerceAtLeast(0).toLong()))
        }
        val next = reminderTime(now, settings.planningDay, settings.planningHour).toEpochMilli()
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, alarm(FALLBACK, next))
        if (canScheduleExactly()) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, alarm(EXACT, next))
            } catch (_: SecurityException) {
                // Inexact backup remains scheduled if access is revoked.
            }
        }
    }

    private fun alarm(id: Int, at: Long) = PendingIntent.getBroadcast(
        context, id, Intent(context, PlanningReminderReceiver::class.java)
            .setAction(DELIVER).putExtra(ALARM_TIME, at),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun show(planDate: LocalDate) {
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, "برنامه‌ریزی ماهانه", NotificationManager.IMPORTANCE_DEFAULT),
        )
        val open = PendingIntent.getActivity(
            context, EXACT, Intent(context, MainActivity::class.java).setAction(OPEN_PLANNING)
                .putExtra(PLAN_DATE, planDate.toEpochDay())
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val body = "بیا قسط‌هات، پس‌اندازت و خرج این ماه رو بچینیم."
        try {
            notifications.notify(EXACT, NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_review_alert)
                .setContentTitle("حقوق اومده! 💸")
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build())
        } catch (_: SecurityException) {
            // Notification permission may change before delivery.
        }
    }

    companion object {
        const val OPEN_PLANNING = "com.example.tusha.OPEN_PLANNING"
        const val DELIVER = "com.example.tusha.DELIVER_PLANNING"
        const val ALARM_TIME = "planning_at"
        const val PLAN_DATE = "plan_date"
        private const val CHANNEL = "monthly_planning"
        private const val EXACT = 20
        private const val FALLBACK = 21
    }
}

class PlanningReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val reminder = (context.applicationContext as TushaApp).planningReminder
        val delivery = intent.takeIf { it.action == PlanningReminder.DELIVER }
            ?.getLongExtra(PlanningReminder.ALARM_TIME, 0L)
        CoroutineScope(Dispatchers.IO).launch {
            try {
                withTimeoutOrNull(8_000) { reminder.update(delivery) }
            } catch (_: java.io.IOException) {
                // Settings will be read again the next time scheduling is requested.
            } finally {
                pending.finish()
            }
        }
    }
}
