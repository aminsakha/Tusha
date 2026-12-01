package com.example.tusha

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.mutableStateOf
import com.example.tusha.notification.ReviewNotifier
import com.example.tusha.notification.PlanningReminder
import com.example.tusha.ui.TushaViewModel
import com.example.tusha.ui.planning.PlanningViewModel
import com.example.tusha.data.finance.localDate
import java.time.LocalDate
import com.example.tusha.ui.navigation.TushaNavigation
import com.example.tusha.ui.theme.TushaTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val viewModel by viewModels<TushaViewModel>()
    private val planning by viewModels<PlanningViewModel>()
    private val target = mutableStateOf<String?>(null)
    private val planningDate = mutableStateOf<LocalDate?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.BLACK),
        )
        if (savedInstanceState == null) readTarget(intent)
        setContent {
            TushaTheme {
                TushaNavigation(viewModel, planning, target.value, planningDate.value) {
                    target.value = null
                    planningDate.value = null
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.catchUpSms()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readTarget(intent)
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshPlanningReminder()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) planning.pauseQuotes()
    }

    private fun readTarget(intent: Intent) {
        when (intent.action) {
            ReviewNotifier.OPEN_REVIEW -> {
                planningDate.value = null
                target.value = intent.getStringExtra("entry")
            }
            PlanningReminder.OPEN_PLANNING -> {
                target.value = null
                val today = localDate(System.currentTimeMillis())
                val day = intent.getLongExtra(PlanningReminder.PLAN_DATE, today.toEpochDay())
                planningDate.value = if (day in today.minusDays(31).toEpochDay()..today.plusDays(31).toEpochDay())
                    LocalDate.ofEpochDay(day) else today
            }
        }
    }
}
