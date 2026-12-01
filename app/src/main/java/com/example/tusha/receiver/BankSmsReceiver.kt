package com.example.tusha.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.example.tusha.data.sms.SmsEngine
import com.example.tusha.data.sms.smsDigest
import com.example.tusha.worker.SmsScanWorker
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BankSmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION || !SmsScanWorker.canReadSms(context)) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent).filterNotNull()
        val sender = parts.firstOrNull()?.originatingAddress ?: return
        if (parts.any { it.originatingAddress != sender }) return
        val body = parts.joinToString("") { it.messageBody.orEmpty() }
        if (body.isBlank() || !SmsEngine.isCandidate(sender, body)) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                SmsScanWorker.live(context.applicationContext, smsDigest(sender, body), parts.first().timestampMillis)
                    .result.get(8, TimeUnit.SECONDS)
            } catch (_: Exception) {
                // A persisted periodic scan also reads the provider inbox.
            } finally {
                pending.finish()
            }
        }
    }
}
