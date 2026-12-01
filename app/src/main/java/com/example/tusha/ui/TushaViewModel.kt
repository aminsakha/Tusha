package com.example.tusha.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.example.tusha.data.local.BankAccount
import com.example.tusha.data.local.RawSms
import com.example.tusha.data.local.Tag
import com.example.tusha.data.preferences.SettingsStore
import com.example.tusha.data.repository.BackupFiles
import com.example.tusha.data.repository.EntryFields
import com.example.tusha.data.repository.Ledger
import com.example.tusha.data.repository.LedgerRepository
import com.example.tusha.data.sms.Direction
import com.example.tusha.data.sms.Review
import com.example.tusha.notification.ReviewNotifier
import com.example.tusha.notification.PlanningReminder
import com.example.tusha.worker.SmsScanWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class TushaViewModel @Inject constructor(
    private val app: Application,
    private val repository: LedgerRepository,
    private val settingsStore: SettingsStore,
    private val notifier: ReviewNotifier,
    private val files: BackupFiles,
    private val planningReminder: PlanningReminder,
) : AndroidViewModel(app) {
    val message = MutableStateFlow<String?>(null)
    val ledger = repository.ledger.catch {
        message.value = "خواندن اطلاعات ممکن نشد."
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Ledger())
    val settings = settingsStore.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val sync = WorkManager.getInstance(app).getWorkInfosForUniqueWorkFlow(SmsScanWorker.IMPORT)
        .map { jobs -> jobs.firstOrNull { !it.state.isFinished } ?: jobs.lastOrNull() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val recovery = WorkManager.getInstance(app).getWorkInfosForUniqueWorkFlow(SmsScanWorker.PERIODIC)
        .map { it.firstOrNull() }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val saving = MutableStateFlow(false)

    fun catchUpSms() {
        if (!SmsScanWorker.canReadSms(app)) return
        viewModelScope.launch {
            if (settingsStore.settings.first().smsEnabled) SmsScanWorker.import(app)
        }
    }

    fun sync() = run {
        check(SmsScanWorker.canReadSms(app))
        settingsStore.enableSms(true)
        SmsScanWorker.import(app)
        SmsScanWorker.schedule(app)
    }

    fun finishOnboarding() = run {
        settingsStore.finishOnboarding()
        refreshPlanningReminder()
    }

    fun refreshPlanningReminder() {
        viewModelScope.launch {
            try {
                planningReminder.schedule()
            } catch (_: java.io.IOException) {
                message.value = "زمان‌بندی یادآور برنامه ممکن نشد."
            }
        }
    }

    fun configurePlanning(enabled: Boolean, day: Int, hour: Int) = run {
        settingsStore.configurePlanning(enabled, day, hour)
        planningReminder.schedule()
    }

    fun canSchedulePlanningExactly() = planningReminder.canScheduleExactly()

    fun notifications(enabled: Boolean) = run {
        settingsStore.enableNotifications(enabled)
        if (!enabled) ledger.value.pending.forEach { notifier.dismiss(it.id) }
    }

    fun review(id: String, status: Review, tagId: String? = null) = run {
        check(repository.review(id, status, tagId))
        if (status != Review.PENDING) notifier.dismiss(id)
    }

    fun later(id: String) {
        notifier.dismiss(id)
        message.value = "برای بررسی بعدی در صندوق ماند."
    }

    fun save(id: String?, fields: EntryFields, approve: Boolean, onSaved: () -> Unit) = run {
        repository.saveEntry(id, fields, approve)
        if (id != null) notifier.dismiss(id)
        onSaved()
    }

    fun saveTag(tag: Tag, onSaved: () -> Unit) = run { repository.saveTag(tag); onSaved() }
    fun moveTag(id: String, targetId: String) = run { repository.moveTag(id, targetId) }
    fun archiveTag(id: String) = run("بایگانی دسته ممکن نشد.") { repository.archiveTag(id) }
    fun createTag(name: String, direction: Direction, onCreated: (String) -> Unit) = run {
        onCreated(repository.findOrCreateTag(name, direction))
    }

    fun saveAccount(account: BankAccount, onSaved: () -> Unit) = run { repository.saveAccount(account); onSaved() }
    fun link(a: String, b: String, onSaved: () -> Unit) = run { repository.link(a, b); onSaved() }
    fun unlink(id: String) = run { repository.unlink(id) }
    fun reprocess() = run { repository.reprocess(); message.value = "پیامک‌ها دوباره بررسی شدند." }
    suspend fun evidence(id: String): RawSms? = repository.evidence(id)

    fun export(uri: Uri, password: String) = run {
        files.export(uri, password)
        message.value = "نسخهٔ پشتیبان رمزگذاری‌شده ذخیره شد."
    }

    fun exportCsv(uri: Uri) = run {
        files.exportCsv(uri)
        message.value = "فایل تراکنش‌های تأییدشده ذخیره شد."
    }

    fun restore(uri: Uri, password: String) = run("بازیابی ممکن نشد. رمز، فایل و خالی‌بودن دفتر را بررسی کنید.") {
        files.restore(uri, password)
        message.value = "نسخهٔ پشتیبان بازیابی شد."
    }

    private fun run(error: String = "انجام عملیات ممکن نشد. ورودی‌ها را بررسی کنید.", action: suspend () -> Unit) {
        if (saving.value) return
        saving.value = true
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message.value = error
            } finally {
                saving.value = false
            }
        }
    }
}

fun WorkInfo?.isSyncing(): Boolean = this != null && !state.isFinished
