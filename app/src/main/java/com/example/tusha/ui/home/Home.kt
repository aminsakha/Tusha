package com.example.tusha.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.example.tusha.R
import com.example.tusha.data.finance.*
import com.example.tusha.data.planning.MonthlyPlan
import com.example.tusha.data.planning.PlanningCycle
import com.example.tusha.data.planning.planningCycle
import com.example.tusha.data.repository.Ledger
import com.example.tusha.ui.components.*
import com.example.tusha.ui.reports.Categories
import com.example.tusha.ui.reports.Trend
import com.example.tusha.ui.planning.MonthlyPlanningCard
import com.example.tusha.ui.theme.Lime
import java.math.BigInteger
import kotlinx.coroutines.delay

@Composable
fun Home(
    ledger: Ledger,
    state: LazyListState,
    plans: List<MonthlyPlan>? = emptyList(),
    openPlanning: (PlanningCycle) -> Unit = {},
    planningHistory: () -> Unit = {},
    inbox: () -> Unit,
) {
    var now by remember(ledger) { mutableLongStateOf(System.currentTimeMillis()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { now = System.currentTimeMillis() }
    LaunchedEffect(ledger) {
        while (true) {
            val time = System.currentTimeMillis()
            now = time
            delay(60_000L - time % 60_000L)
        }
    }
    val today = localDate(now)
    val range = remember(today) { salaryPeriod(today) }
    val cycle = remember(today) { planningCycle(today) }
    val summary = remember(ledger, range, now) { report(ledger, range, throughMillis = now) }
    Page(state) {
        item { SummaryCard(summary.totals, rangeLabel(range), "دورهٔ مالی جاری") }
        item {
            if (plans == null) Panel { Section("برنامه‌ریزی ماهانه"); LinearProgressIndicator(Modifier.fillMaxWidth()) }
            else {
                val next = planningCycle(cycle.end)
                MonthlyPlanningCard(
                    plans.firstOrNull { it.cycle == cycle.id }, cycle, today, { openPlanning(cycle) },
                    upcoming = if (plans.any { it.cycle == next.id }) ({ openPlanning(next) }) else null,
                    history = planningHistory.takeIf { plans.any { it.cycle < cycle.id && it.completed != null } },
                )
            }
        }
        if (ledger.pending.isNotEmpty()) item {
            Surface(
                onClick = inbox, color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), shadowElevation = 1.dp,
            ) {
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Glyph(R.drawable.ic_inbox)
                    Column(Modifier.weight(1f)) {
                        Text("صندوق بررسی", style = MaterialTheme.typography.titleMedium)
                        Text("${count(ledger.pending.size)} مورد در انتظار", style = MaterialTheme.typography.bodySmall)
                    }
                    Text("›", style = MaterialTheme.typography.headlineSmall)
                }
            }
        }
        if (summary.coverage.pending > 0) item { Coverage(summary.coverage, inbox) }
        item {
            Panel {
                Section("روند دورهٔ جاری", "گردش‌های تأییدشده · تومان")
                Trend(summary.trend)
            }
        }
        item {
            Panel {
                Section("هزینه‌ها به تفکیک دسته")
                Categories(summary.categories)
            }
        }
    }
}

@Composable
fun SummaryCard(totals: Totals, dates: String, period: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = Color(0xFF17392A),
        contentColor = Color(0xFFF7FAF5),
        shape = MaterialTheme.shapes.extraLarge,
        shadowElevation = 3.dp,
    ) {
        Column(
            Modifier.fillMaxWidth().drawWithCache {
                val w = size.width
                val h = size.height
                val base = Brush.linearGradient(listOf(Color(0xFF3C774D), Color(0xFF122B21)))
                val middle = Path().apply {
                    moveTo(0f, 0f)
                    lineTo(w * .49f, 0f)
                    cubicTo(w * .34f, h * .08f, w * .36f, h * .29f, w * .19f, h * .34f)
                    cubicTo(w * .10f, h * .37f, w * .06f, h * .44f, 0f, h * .57f)
                    close()
                }
                val highlight = Path().apply {
                    moveTo(0f, 0f)
                    lineTo(w * .35f, 0f)
                    cubicTo(w * .22f, h * .09f, w * .25f, h * .24f, w * .10f, h * .29f)
                    quadraticTo(w * .04f, h * .33f, 0f, h * .39f)
                    close()
                }
                onDrawBehind {
                    drawRect(base)
                    drawPath(middle, Color(0xFF78A74F).copy(alpha = .30f))
                    drawPath(highlight, Brush.horizontalGradient(
                        listOf(Color(0xFF82AC50), Color(0xFFA4CC69)), endX = w * .35f,
                    ))
                }
            }.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(period, style = MaterialTheme.typography.titleLarge)
                Text(dates, style = MaterialTheme.typography.labelMedium, color = Color(0xFFE2EEE4))
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("خالص گردش", style = MaterialTheme.typography.labelLarge, color = Color(0xFFE2EEE4))
                val unitStyle = MaterialTheme.typography.titleMedium.toSpanStyle()
                Text(
                    buildAnnotatedString {
                        append(summaryAmount(totals.net))
                        withStyle(unitStyle) { append(" تومان") }
                    },
                    style = MaterialTheme.typography.headlineLarge,
                )
            }
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AmountTile("درآمد", totals.income, income = true, modifier = Modifier.weight(1f).fillMaxHeight())
                AmountTile("هزینه", totals.expense, income = false, modifier = Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

@Composable
private fun AmountTile(label: String, amount: BigInteger, income: Boolean, modifier: Modifier) {
    Surface(
        modifier,
        shape = MaterialTheme.shapes.medium,
        color = Color.White.copy(alpha = .14f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = .28f)),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(if (income) R.drawable.ic_notification else R.drawable.ic_receipt_long),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = if (income) Lime else Color(0xFFF3A8BE),
                )
                Text(label, style = MaterialTheme.typography.labelMedium)
            }
            Text("${summaryAmount(amount)} تومان", style = MaterialTheme.typography.titleMedium)
        }
    }
}

private val thousandTomansInRials = BigInteger.valueOf(10_000L)

private fun summaryAmount(rials: BigInteger): String {
    val (millions, thousands) = rials.abs().divide(thousandTomansInRials)
        .divideAndRemainder(BigInteger.valueOf(1_000L))
    val parts = buildList {
        if (millions.signum() > 0) add("${toman(millions * BigInteger.TEN)} میلیون")
        if (thousands.signum() > 0) add("${thousands.toString().persianDigits()} هزار")
    }
    if (parts.isEmpty()) return "۰"
    return (if (rials.signum() < 0) "−" else "") + parts.joinToString(" و ")
}
