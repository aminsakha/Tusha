package com.example.tusha.ui.reports

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.tusha.R
import com.example.tusha.data.finance.*
import com.example.tusha.data.repository.Ledger
import com.example.tusha.ui.components.*
import com.example.tusha.ui.home.SummaryCard
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Composable
fun ReportsScreen(
    ledger: Ledger,
    state: LazyListState,
    inbox: () -> Unit,
    openCategory: (String, List<String>, DateWindow, String?, String?) -> Unit,
) {
    var weekly by rememberSaveable { mutableStateOf(false) }
    var weeklyTrend by rememberSaveable { mutableStateOf(false) }
    var account by rememberSaveable { mutableStateOf<String?>(null) }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    var start by rememberSaveable { mutableStateOf<Long?>(null) }
    var end by rememberSaveable { mutableStateOf<Long?>(null) }
    var offset by rememberSaveable { mutableIntStateOf(0) }
    var picker by rememberSaveable { mutableStateOf(false) }
    val today = LocalDate.now(Tehran)
    val custom = start?.let { s -> end?.let { DateWindow(LocalDate.ofEpochDay(s), LocalDate.ofEpochDay(it)) } }
    val anchor = if (weekly) today.minusWeeks(offset.toLong()) else {
        jalali(today).copyJalali(day = 1).minusMonths(offset).toGregorianDate()
    }
    val dates = custom ?: if (weekly) week(anchor) else month(anchor)
    val requiresWeeklyBuckets = ChronoUnit.DAYS.between(dates.start, dates.endExclusive) > 42
    val weeklyBuckets = weeklyTrend || requiresWeeklyBuckets
    val summary = remember(ledger, dates, account, tag, weeklyBuckets) { report(ledger, dates, account, tag, weeklyBuckets) }
    val chartValues = summary.trend.takeLast(104)
    Page(state) {
        item {
            Panel(spacing = 14.dp) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("فیلترهای گزارش", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    if (account != null || tag != null) {
                        TextButton(onClick = { account = null; tag = null }) { Text("پاک کردن فیلترها") }
                    }
                }
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    val selected = if (custom != null) 2 else if (weekly) 0 else 1
                    listOf("هفتگی", "ماهانه", "بازهٔ دلخواه").forEachIndexed { index, label ->
                        SegmentedButton(
                            selected = selected == index,
                            onClick = {
                                if (index == 2) picker = true
                                else {
                                    weekly = index == 0
                                    start = null
                                    end = null
                                    offset = 0
                                }
                            },
                            shape = SegmentedButtonDefaults.itemShape(index, 3),
                            colors = SegmentedButtonDefaults.colors(
                                activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                            icon = {},
                        ) { Text(label, textAlign = TextAlign.Center) }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (custom == null) OutlinedIconButton(onClick = { offset++ }, enabled = offset < 1200) {
                        Glyph(R.drawable.ic_back, "دورهٔ قبل")
                    }
                    Text(rangeLabel(dates), Modifier.weight(1f).padding(horizontal = 4.dp),
                        style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
                    if (custom == null) OutlinedIconButton(onClick = { offset-- }, enabled = offset > 0) {
                        Glyph(R.drawable.ic_back, "دورهٔ بعد", Modifier.scale(-1f, 1f))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("حساب", style = MaterialTheme.typography.labelMedium)
                        Select("", account, listOf(null) + ledger.accounts.map { it.id },
                            { ledger.accountsById[it]?.name ?: "همهٔ حساب‌ها" },
                            highlighted = account != null) { account = it }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("دسته‌بندی", style = MaterialTheme.typography.labelMedium)
                        Select("", tag, listOf(null) + ledger.tags.map { it.id },
                            { ledger.tagsById[it]?.name ?: "همهٔ دسته‌ها" },
                            highlighted = tag != null) { tag = it }
                    }
                }
            }
        }
        item { SummaryCard(summary.totals, rangeLabel(dates), "درآمد و هزینه") }
        if (summary.coverage.pending > 0) item { Coverage(summary.coverage, inbox) }
        item {
            Panel {
                Section(if (weeklyBuckets) "روند هفتگی" else "روند روزانه", "تومان")
                FilterChip(weeklyBuckets, onClick = { weeklyTrend = !weeklyTrend },
                    label = { Text("گروه‌بندی هفتگی") },
                    enabled = !requiresWeeklyBuckets)

                if (chartValues.size != summary.trend.size) Text("نمایش ${count(chartValues.size)} هفتهٔ پایانی")
                Trend(chartValues)
            }
        }
        item {
            Panel {
                Section("سهم دسته‌ها از هزینه")
                Categories(summary.categories) { name, categories ->
                    openCategory(name, categories, dates, account, tag)
                }
            }
        }
    }
    if (picker) ChooseRange(dates, { picker = false }) {
        start = it.start.toEpochDay(); end = it.endExclusive.toEpochDay(); picker = false
    }
}

@Composable
fun CategoryExpensesScreen(
    ledger: Ledger,
    title: String,
    categories: List<String>,
    dates: DateWindow,
    accountId: String?,
    tagId: String?,
    openEntry: (String) -> Unit,
) {
    val rows = remember(ledger, categories, dates, accountId, tagId) {
        categoryExpenses(ledger, dates, accountId, tagId, categories)
    }
    val total = remember(rows) { rows.sumOf { (it.amount ?: 0L).toBigInteger() } }
    Page {
        item {
            Panel {
                Section(title, rangeLabel(dates))
                Text(ledger.accountsById[accountId]?.name ?: "همهٔ حساب‌ها",
                    style = MaterialTheme.typography.bodySmall)
                Text("${toman(total)} تومان", style = MaterialTheme.typography.headlineSmall)
                Text("${count(rows.size)} تراکنش", style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (rows.isEmpty()) item { Empty("تراکنشی پیدا نشد") }
        items(rows, key = { it.id }) { row ->
            BankCard(ledger.bank(row), onClick = { openEntry(row.id) }) {
                EntryHeader(row, ledger.accountsById[row.accountId], ledger.merchant(row))
                if (categories.size > 1) {
                    Text(ledger.expenseCategoryName(row), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
