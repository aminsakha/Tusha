package com.example.tusha.worker

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Telephony
import androidx.core.content.ContextCompat
import androidx.work.*
import com.example.tusha.TushaApp
import com.example.tusha.data.finance.localDate
import com.example.tusha.data.finance.salaryPeriod
import com.example.tusha.data.local.RawSms
import com.example.tusha.data.sms.SmsEngine
import com.example.tusha.data.sms.providerSmsKey
import com.example.tusha.data.sms.smsDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

class SmsScanWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = applicationContext as TushaApp
        if (!canReadSms(app) || !app.settings.settings.first().smsEnabled) {
            return@withContext Result.failure(workDataOf("permission" to false))
        }
        val now = System.currentTimeMillis()
        val liveDigest = inputData.getString("digest")
        try {
            val cutoff = if (liveDigest == null) salaryPeriod(localDate(now)).startMillis
            else now - TimeUnit.HOURS.toMillis(2)
            val messages = readInbox(app, cutoff, now).filter {
                liveDigest == null || smsDigest(it.sender, it.body) == liveDigest
            }
            if (liveDigest != null && messages.isEmpty() && runAttemptCount < 2) return@withContext Result.retry()

            val notificationCutoff = now - TimeUnit.MINUTES.toMillis(5)
            var processed = 0
            var actionable = 0
            for (batch in messages.chunked(100)) {
                actionable += app.ledger.ingest(batch).size
                processed += batch.size
                if (liveDigest != null && app.settings.settings.first().notifications) {
                    batch.filter { it.receivedAt >= notificationCutoff }
                        .forEach { app.notifier.show(it.id) }
                }
                setProgress(workDataOf("processed" to processed, "total" to messages.size))
            }
            Result.success(workDataOf("processed" to messages.size, "total" to messages.size, "new" to actionable))
        } catch (e: CancellationException) {
            throw e
        } catch (_: SecurityException) {
            Result.failure(workDataOf("permission" to false))
        } catch (_: Exception) {
            if (runAttemptCount < 2) Result.retry() else Result.failure()
        }
    }

    private fun readInbox(context: Context, cutoff: Long, now: Long): List<RawSms> {
        val inbox = Telephony.Sms.Inbox.CONTENT_URI
        val columns = arrayOf("_id", "address", "body", "date", "date_sent")
        return checkNotNull(context.contentResolver.query(
            inbox, columns, "date BETWEEN ? AND ?", arrayOf(cutoff.toString(), now.toString()), "date ASC, _id ASC",
        )).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val sender = cursor.getString(1) ?: continue
                    val body = cursor.getString(2)?.takeIf(String::isNotBlank) ?: continue
                    if (!SmsEngine.isCandidate(sender, body)) continue
                    val at = cursor.getLong(3).takeIf { it > 0 } ?: continue
                    add(RawSms(providerSmsKey(cursor.getLong(0), sender, at, body), sender, body, at,
                        cursor.getLong(4).takeIf { it > 0 }))
                }
            }
        }
    }

    companion object {
        const val IMPORT = "initial-or-manual-sms-import"
        const val PERIODIC = "periodic-sms-catchup"

        fun import(context: Context) = WorkManager.getInstance(context).enqueueUniqueWork(
            IMPORT, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<SmsScanWorker>().build(),
        )

        fun live(context: Context, digest: String, sent: Long) = WorkManager.getInstance(context).enqueueUniqueWork(
            "live-sms-$digest-$sent", ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<SmsScanWorker>()
                .setInputData(workDataOf("digest" to digest))
                .apply {
                    if (android.os.Build.VERSION.SDK_INT >= 31) {
                        setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    }
                }
                .build(),
        )

        fun schedule(context: Context) = WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SmsScanWorker>(30, TimeUnit.MINUTES)
                .setInitialDelay(30, TimeUnit.MINUTES)
                .build(),
        )

        fun canReadSms(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
    }
}
