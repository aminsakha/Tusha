package com.example.tusha.notification

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.tusha.MainActivity
import com.example.tusha.R
import com.example.tusha.data.finance.toman
import com.example.tusha.data.repository.LedgerRepository
import com.example.tusha.data.sms.Direction
import com.example.tusha.receiver.ReviewActionReceiver
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import androidx.core.net.toUri

@Singleton
class ReviewNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val ledger: LedgerRepository,
) {
    private val manager = NotificationManagerCompat.from(context)

    suspend fun show(rawId: String) {
        if (!manager.areNotificationsEnabled()) return
        val (entry, account) = ledger.notificationEntry(rawId) ?: return
        val id = entry.id
        val amount = entry.amount ?: return
        val transactionDirection = entry.direction ?: return
        val channel = reviewChannel()
        val public = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_review_alert)
            .setContentTitle("توشا")
            .setContentText("تراکنش آمادهٔ بررسی است")
            .build()
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java)
                .setAction(OPEN_REVIEW)
                .setData("tusha://review/$id".toUri())
                .putExtra("entry", id)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val direction = if (transactionDirection == Direction.DEBIT) "برداشت از" else "واریز به"
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_review_alert)
            .setContentTitle("${toman(amount)} تومان")
            .setContentText("$direction ${account.name}")
            .setContentIntent(open)
            .setPublicVersion(public)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
        for (tag in ledger.notificationTags(transactionDirection)) {
            notification.addAction(
                NotificationCompat.Action.Builder(0, tag.name, action(id, tag.id))
                    .setAuthenticationRequired(true).build()
            )
        }
        notification.addAction(
            NotificationCompat.Action.Builder(0, "بعداً", action(id, null))
                .setAuthenticationRequired(true).build()
        )
        try {
            manager.notify(id, NOTIFICATION_ID, notification.build())
            ledger.markNotified(id)
            if (!ledger.isPending(id)) dismiss(id)
        } catch (_: SecurityException) {
            // Permission can be revoked while the message is processing.
        }
    }

    fun dismiss(id: String) = manager.cancel(id, NOTIFICATION_ID)

    private fun reviewChannel(): String {
        val notifications = context.getSystemService(NotificationManager::class.java)
        if (notifications.getNotificationChannel(CHANNEL) != null) return CHANNEL

        val legacy = notifications.getNotificationChannel(LEGACY_CHANNEL)
        if (legacy != null && (
                legacy.importance != NotificationManager.IMPORTANCE_DEFAULT ||
                    legacy.sound != Settings.System.DEFAULT_NOTIFICATION_URI ||
                    legacy.shouldVibrate() ||
                    legacy.shouldShowLights() ||
                    (Build.VERSION.SDK_INT >= 29 && legacy.hasUserSetImportance()) ||
                    (Build.VERSION.SDK_INT >= 30 && legacy.hasUserSetSound())
                )
        ) return LEGACY_CHANNEL

        val sound = context.resources.getResourceEntryName(R.raw.review_chime)
        val channel = NotificationChannel(CHANNEL, "هشدار تراکنش بانکی", NotificationManager.IMPORTANCE_HIGH)
        channel.setSound(
            "android.resource://${context.packageName}/raw/$sound".toUri(),
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
        )
        notifications.createNotificationChannel(channel)
        return CHANNEL
    }

    private fun action(id: String, tag: String?): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(context, ReviewActionReceiver::class.java)
            .setAction(if (tag == null) LATER else APPROVE)
            .setData("tusha://action/$id/${tag ?: "later"}".toUri())
            .putExtra("entry", id)
            .putExtra("tag", tag),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        const val OPEN_REVIEW = "com.example.tusha.OPEN_REVIEW"
        const val APPROVE = "com.example.tusha.APPROVE"
        const val LATER = "com.example.tusha.LATER"
        private const val LEGACY_CHANNEL = "review"
        private const val CHANNEL = "bank_review_alerts"
        private const val NOTIFICATION_ID = 1
    }
}
