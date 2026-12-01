package com.example.tusha.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.tusha.TushaApp
import com.example.tusha.data.sms.Review
import com.example.tusha.notification.ReviewNotifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class ReviewActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("entry") ?: return
        val app = context.applicationContext as TushaApp
        if (intent.action == ReviewNotifier.LATER) {
            app.notifier.dismiss(id)
            return
        }
        if (intent.action != ReviewNotifier.APPROVE) return
        val tag = intent.getStringExtra("tag") ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                withTimeoutOrNull(7_000) {
                    if (app.ledger.review(id, Review.CONFIRMED, tag)) app.notifier.dismiss(id)
                }
            } catch (_: Exception) {
                // A failed write leaves the posting pending for review in the Inbox.
            } finally {
                pending.finish()
            }
        }
    }
}
