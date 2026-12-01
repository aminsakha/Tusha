package com.example.tusha

import android.app.Application
import com.example.tusha.data.repository.LedgerRepository
import com.example.tusha.data.preferences.SettingsStore
import com.example.tusha.notification.ReviewNotifier
import com.example.tusha.notification.PlanningReminder
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class TushaApp : Application() {
    @Inject lateinit var ledger: LedgerRepository
    @Inject lateinit var settings: SettingsStore
    @Inject lateinit var notifier: ReviewNotifier
    @Inject lateinit var planningReminder: PlanningReminder
}
