package com.example.tusha.data.preferences

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.map

internal val Context.tushaPreferences by preferencesDataStore("tusha")

data class Settings(
    val onboarded: Boolean = false,
    val smsEnabled: Boolean = false,
    val notifications: Boolean = true,
    val planningReminder: Boolean = true,
    val planningDay: Int = 10,
    val planningHour: Int = 9,
)

@Singleton
class SettingsStore @Inject constructor(@ApplicationContext context: Context) {
    private val store = context.tushaPreferences
    private val onboarded = booleanPreferencesKey("onboarded")
    private val sms = booleanPreferencesKey("sms_enabled")
    private val notifications = booleanPreferencesKey("review_notifications")
    private val planning = booleanPreferencesKey("planning_reminder")
    private val planningDay = intPreferencesKey("planning_day")
    private val planningHour = intPreferencesKey("planning_hour")
    private val lastPlanningAlert = intPreferencesKey("last_planning_alert")
    val settings = store.data.map {
        Settings(it[onboarded] ?: false, it[sms] ?: false, it[notifications] ?: true,
            it[planning] ?: true, it[planningDay] ?: 10, it[planningHour] ?: 9)
    }

    suspend fun finishOnboarding() { store.edit { it[onboarded] = true } }
    suspend fun enableSms(enabled: Boolean) { store.edit { it[sms] = enabled } }
    suspend fun enableNotifications(enabled: Boolean) { store.edit { it[notifications] = enabled } }
    suspend fun configurePlanning(enabled: Boolean, day: Int, hour: Int) {
        require(day in 1..31 && hour in 0..23)
        store.edit {
            it[planning] = enabled
            it[planningDay] = day
            it[planningHour] = hour
        }
    }

    suspend fun claimPlanningAlert(cycle: Int): Boolean {
        var claimed = false
        store.edit {
            if ((it[lastPlanningAlert] ?: 0) < cycle) {
                it[lastPlanningAlert] = cycle
                claimed = true
            }
        }
        return claimed
    }
}
