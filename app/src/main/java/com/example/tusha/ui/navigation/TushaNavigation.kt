package com.example.tusha.ui.navigation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.example.tusha.R
import com.example.tusha.data.repository.Ledger
import com.example.tusha.data.finance.DateWindow
import com.example.tusha.data.finance.localDate
import com.example.tusha.data.planning.PlanningCycle
import com.example.tusha.data.planning.planningCycle
import com.example.tusha.ui.TushaViewModel
import com.example.tusha.ui.components.Glyph
import com.example.tusha.ui.components.count
import com.example.tusha.ui.home.Home
import com.example.tusha.ui.inbox.Inbox
import com.example.tusha.ui.onboarding.Onboarding
import com.example.tusha.ui.planning.PlanningScreen
import com.example.tusha.ui.planning.PlanningHistory
import com.example.tusha.ui.planning.PlanningViewModel
import com.example.tusha.ui.reports.ReportsScreen
import com.example.tusha.ui.reports.CategoryExpensesScreen
import com.example.tusha.ui.settings.AccountsScreen
import com.example.tusha.ui.settings.SettingsScreen
import com.example.tusha.ui.tags.TagsScreen
import com.example.tusha.ui.theme.TushaTheme
import com.example.tusha.ui.transactions.EntryEditor
import com.example.tusha.ui.transactions.Transactions
import kotlinx.serialization.Serializable
import java.time.LocalDate

@Serializable private data object HomeKey : NavKey
@Serializable private data object HistoryKey : NavKey
@Serializable private data object InboxKey : NavKey
@Serializable private data object ReportsKey : NavKey
@Serializable private data object SettingsKey : NavKey
@Serializable private data object TagsKey : NavKey
@Serializable private data object AccountsKey : NavKey
@Serializable private data object PlanningHistoryKey : NavKey
@Serializable private data class EntryKey(val id: String? = null) : NavKey
@Serializable private data class PlanningKey(val cycle: Int, val start: Long, val end: Long) : NavKey {
    constructor(cycle: PlanningCycle) : this(cycle.id, cycle.start.toEpochDay(), cycle.end.toEpochDay())
    fun period() = PlanningCycle(cycle, LocalDate.ofEpochDay(start), LocalDate.ofEpochDay(end))
}
@Serializable private data class CategoryExpensesKey(
    val title: String,
    val categories: List<String>,
    val start: Long,
    val endExclusive: Long,
    val accountId: String?,
    val tagId: String?,
) : NavKey

private data class Tab(val route: NavKey, val title: String, val icon: Int)

private val tabs = listOf(
    Tab(HomeKey, "خانه", R.drawable.ic_home),
    Tab(HistoryKey, "تراکنش‌ها", R.drawable.ic_history),
    Tab(InboxKey, "صندوق بررسی", R.drawable.ic_inbox),
    Tab(ReportsKey, "گزارش‌ها", R.drawable.ic_reports),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TushaNavigation(vm: TushaViewModel, planning: PlanningViewModel, targetEntry: String?,
                    planningDate: LocalDate?, clearTarget: () -> Unit) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val ledger by vm.ledger.collectAsStateWithLifecycle()
    val sync by vm.sync.collectAsStateWithLifecycle()
    val recovery by vm.recovery.collectAsStateWithLifecycle()
    val plans by planning.plans.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            if (vm.message.value == it) vm.message.value = null
        }
    }
    val preferences = settings
    if (preferences == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val latestPreferences by rememberUpdatedState(preferences)
    val stack = rememberNavBackStack(HomeKey)
    val tabStates = rememberSaveableStateHolder()
    val current = stack.last()
    val showTabs = preferences.onboarded && tabs.any { it.route == current }
    fun select(route: NavKey) {
        if (stack.last() == route) return
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
        if (route != HomeKey) stack.add(route)
    }
    fun pop() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    fun push(route: NavKey) { if (stack.last() != route) stack.add(route) }
    fun back() {
        if (stack.last() !is PlanningKey || !planning.back()) pop()
    }
    LaunchedEffect(current) {
        if (current is PlanningKey) planning.start(current.period()) else planning.close()
    }
    LaunchedEffect(targetEntry, planningDate, preferences.onboarded) {
        if (planningDate != null && preferences.onboarded) {
            val cycle = planningCycle(planningDate)
            val route = PlanningKey(cycle)
            if (stack.last() != route) {
                select(HomeKey)
                push(route)
            }
            clearTarget()
        } else if (targetEntry != null && preferences.onboarded) {
            select(InboxKey)
            push(EntryKey(targetEntry))
            clearTarget()
        }
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            val step = if (current is PlanningKey) {
                val editor by planning.editor.collectAsStateWithLifecycle()
                editor?.plan?.takeIf { it.cycle == current.cycle }?.step
            } else null
            val savingPlan = if (current is PlanningKey) planning.saving.collectAsStateWithLifecycle().value else false
            val title = when (current) {
                SettingsKey -> "تنظیمات"
                TagsKey -> "دسته‌بندی‌ها"
                AccountsKey -> "حساب‌ها"
                is CategoryExpensesKey -> "تراکنش‌های دسته"
                is PlanningKey -> ""
                PlanningHistoryKey -> "برنامه‌های گذشته"
                is EntryKey -> if (current.id == null) "ثبت تراکنش" else "جزئیات تراکنش"
                HomeKey -> "توشا"
                else -> tabs.first { it.route == current }.title
            }
            TopAppBar(
                title = { if (title.isNotEmpty()) Text(title, style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    if (current is PlanningKey) {
                        if (step != null && step > 0) {
                            OutlinedButton(
                                onClick = { planning.back() },
                                enabled = !savingPlan,
                                modifier = Modifier.padding(start = 16.dp),
                                shape = MaterialTheme.shapes.small,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            ) { Text("مرحله قبل") }
                        }
                    } else if (stack.size > 1 && !showTabs) {
                        IconButton(onClick = ::back) { Glyph(R.drawable.ic_back, "بازگشت") }
                    }
                },
                actions = {
                    if (showTabs) IconButton(onClick = { push(SettingsKey) }) { Glyph(R.drawable.ic_settings, "تنظیمات") }
                    if (current is PlanningKey) {
                        TextButton(
                            onClick = ::pop,
                            enabled = !savingPlan,
                            contentPadding = PaddingValues(horizontal = 10.dp),
                        ) {
                            Glyph(R.drawable.ic_close, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("خروج")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = if (current is PlanningKey) MaterialTheme.colorScheme.surfaceContainerLow
                    else MaterialTheme.colorScheme.surface,
                ),
            )
        },
        bottomBar = {
            if (showTabs) NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                tabs.forEach { tab ->
                    NavigationBarItem(
                        selected = current == tab.route, onClick = { select(tab.route) },
                        icon = {
                            BadgedBox(badge = {
                                if (tab.route == InboxKey && ledger.pending.isNotEmpty()) {
                                    Badge { Text(count(ledger.pending.size)) }
                                }
                            }) { Glyph(tab.icon) }
                        },
                        label = { Text(tab.title, maxLines = 1, style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }
        },
    ) { insets ->
        NavDisplay(
            backStack = stack,
            modifier = Modifier.padding(insets).consumeWindowInsets(insets).fillMaxSize(),
            onBack = ::back,
            entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator()),
            entryProvider = { route ->
                NavEntry(route) {
                    when (route) {
                        HomeKey -> if (latestPreferences.onboarded) tabStates.SaveableStateProvider("home") {
                            Home(ledger, rememberLazyListState(), plans,
                                openPlanning = { push(PlanningKey(it)) },
                                planningHistory = { push(PlanningHistoryKey) }) { select(InboxKey) }
                        } else Onboarding(vm, sync)
                        HistoryKey -> tabStates.SaveableStateProvider("history") {
                            Transactions(ledger, rememberLazyListState(), { push(EntryKey()) }) { push(EntryKey(it)) }
                        }
                        InboxKey -> tabStates.SaveableStateProvider("inbox") {
                            Inbox(ledger, rememberLazyListState(), vm) { push(EntryKey(it)) }
                        }
                        ReportsKey -> tabStates.SaveableStateProvider("reports") {
                            ReportsScreen(ledger, rememberLazyListState(), inbox = { select(InboxKey) }) { name, categories, dates, account, tag ->
                                push(CategoryExpensesKey(name, categories, dates.start.toEpochDay(),
                                    dates.endExclusive.toEpochDay(), account, tag))
                            }
                        }
                        is CategoryExpensesKey -> CategoryExpensesScreen(
                            ledger, route.title, route.categories,
                            DateWindow(LocalDate.ofEpochDay(route.start), LocalDate.ofEpochDay(route.endExclusive)),
                            route.accountId, route.tagId,
                        ) { push(EntryKey(it)) }
                        SettingsKey -> SettingsScreen(latestPreferences, vm, sync, recovery, { push(AccountsKey) }, { push(TagsKey) })
                        AccountsKey -> AccountsScreen(ledger, vm)
                        TagsKey -> TagsScreen(ledger, vm)
                        is EntryKey -> EntryEditor(route.id, ledger.entries.firstOrNull { it.id == route.id }, ledger, vm, ::pop)
                        is PlanningKey -> PlanningScreen(route.period(), planning) { if (stack.last() == route) pop() }
                        PlanningHistoryKey -> PlanningHistory(plans.orEmpty(), localDate(System.currentTimeMillis()))
                    }
                }
            },
        )
    }
}

@Preview(showBackground = true, locale = "fa")
@Composable
private fun EmptyHomePreview() {
    TushaTheme { Surface { Home(Ledger(), rememberLazyListState()) {} } }
}
