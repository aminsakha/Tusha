package com.example.tusha.ui.planning

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.tusha.R
import com.example.tusha.data.finance.*
import com.example.tusha.data.planning.*
import com.example.tusha.ui.components.*
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Duration
import java.time.LocalDate

private val steps = listOf(
    "موجودی اولیه" to "مبلغی را که برای این دوره در اختیار دارید وارد کنید.",
    "قسط‌های این ماه" to "مبلغ هر تعهد را وارد کنید و وضعیت پرداخت را مشخص کنید.",
    "پس‌انداز" to "مبلغ دلخواهتان را برای پس‌انداز کنار بگذارید.",
    "خلاصهٔ برنامه" to "تقسیم بودجه و سهم روزانهٔ خود را مرور کنید.",
)
private val commitmentColor = Color(0xFFF59AA3)
private val savingsColor = Color(0xFFF4D77E)
private val spendingColor = Color(0xFF8FD3B2)
private val planColors = listOf(commitmentColor, savingsColor, spendingColor)

private val ColorScheme.allocationOutline: Color
    get() = if (surface.luminance() < 0.1f) surface else onSurfaceVariant

@Composable
private fun AllocationMarker(color: Color) {
    Box(
        Modifier.size(11.dp)
            .background(color, CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.allocationOutline, CircleShape),
    )
}

@Composable
fun MonthlyPlanningCard(
    plan: MonthlyPlan?,
    cycle: PlanningCycle,
    today: LocalDate,
    open: () -> Unit,
    upcoming: (() -> Unit)?,
    history: (() -> Unit)?,
) {
    Panel(spacing = 12.dp) {
        val dates = dateLabel(cycle.start) + " تا " + dateLabel(cycle.end.minusDays(1))
        val completed = plan?.completed
        when {
            completed != null -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { Section("برنامه‌ریزی ماهانه", dates) }
                    TextButton(open) { Text("ویرایش برنامه") }
                }
                PlanOverview(plan, completed, today)
            }
            plan != null -> {
                Section("برنامه‌ریزی ماهانه", dates)
                Text("پیش‌نویس ذخیره شده است.", style = MaterialTheme.typography.bodyMedium)
                FilledTonalButton(open, Modifier.fillMaxWidth()) { Text("ادامهٔ برنامه") }
            }
            else -> {
                Section("برنامه‌ریزی ماهانه", dates)
                Text("قسط‌ها، پس‌انداز و بودجهٔ این ماه را مشخص کنید.", style = MaterialTheme.typography.bodyMedium)
                FilledTonalButton(open, Modifier.fillMaxWidth()) { Text("شروع برنامه") }
            }
        }
        upcoming?.let { TextButton(it) { Text("برنامهٔ دورهٔ بعد") } }
        history?.let { TextButton(it) { Text("برنامه‌های گذشته") } }
    }
}

@Composable
fun PlanningHistory(plans: List<MonthlyPlan>, today: LocalDate) {
    val cycle = planningCycle(today)
    Page {
        plans.filter { it.cycle < cycle.id && it.completed != null }.forEach { plan ->
            item(key = plan.cycle) {
                val start = LocalDate.ofEpochDay(plan.startsOn)
                val end = LocalDate.ofEpochDay(plan.endsOn)
                Panel {
                    Section(dateLabel(start) + " تا " + dateLabel(end.minusDays(1)))
                    PlanOverview(plan, requireNotNull(plan.completed), start)
                }
            }
        }
    }
}

@Composable
fun PlanningScreen(cycle: PlanningCycle, vm: PlanningViewModel, finish: () -> Unit) {
    val editor by vm.editor.collectAsStateWithLifecycle()
    val plans by vm.plans.collectAsStateWithLifecycle()
    val quotes by vm.quotes.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val saving by vm.saving.collectAsStateWithLifecycle()
    val current = editor?.takeIf { it.plan.cycle == cycle.id }
    if (current == null) {
        if (error) Page {
            item {
                Panel {
                    Text("بارگذاری برنامه ممکن نشد.")
                    TextButton({ vm.retryLoad(cycle) }) { Text("تلاش دوباره") }
                }
            }
        } else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }

    val step = current.plan.step
    BackHandler(enabled = step > 0 || saving) { vm.back() }
    val values = current.plan.draft
    val shortfall = values.shortfall
    val overBudget = shortfall.signum() > 0
    val today = localDate(System.currentTimeMillis())
    val focus = LocalFocusManager.current
    val previousCycle = remember(cycle) { planningCycle(cycle.start.minusDays(1)).id }
    val previous = plans?.firstOrNull { it.cycle == previousCycle }?.completed
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow).imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PlanningStepper(current, saving) {
            if (it != step) {
                focus.clearFocus()
                vm.jumpTo(it)
            }
        }
        AnimatedContent(
            targetState = step,
            modifier = Modifier.weight(1f),
            transitionSpec = { fadeIn(tween(160, delayMillis = 35)) togetherWith fadeOut(tween(90)) },
            label = "Planning step",
        ) { displayedStep ->
            Page {
                item { PlanningHeading(displayedStep) }
                when (displayedStep) {
                    0 -> item {
                        Panel {
                            TushaAmountTextField(
                                current.initial, vm::initial, "موجودی اولیه", Modifier.fillMaxWidth(),
                                textStyle = MaterialTheme.typography.headlineMedium,
                            )
                        }
                    }
                    1 -> {
                        item {
                            Panel {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically) {
                                            AllocationMarker(commitmentColor)
                                            Text("مجموع تعهدات", style = MaterialTheme.typography.labelMedium)
                                        }
                                        Text("${groupedToman(values.total)} تومان", style = MaterialTheme.typography.titleSmall)
                                    }
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        val color = if (overBudget) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                                        Text(if (overBudget) "کسری بودجه" else "مانده پس از تعهدات",
                                            style = MaterialTheme.typography.labelMedium, color = color)
                                        val balance = if (overBudget) groupedToman(shortfall) else groupedToman(values.available)
                                        Text("$balance تومان", style = MaterialTheme.typography.titleSmall, color = color)
                                    }
                                }
                            }
                        }
                        Provider.entries.filter { it != Provider.PASARGAD || it in values.commitments }.forEach { provider ->
                            item(key = provider.name) { CommitmentCard(provider, current, previous, vm) }
                        }
                    }
                    2 -> {
                        item { Savings(current, vm) }
                        item { MarketCards(quotes, values.savings, vm::retry) }
                    }
                    3 -> item { Panel { PlanOverview(current.plan, values, today) } }
                }
            }
        }
        Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 4.dp) {
            Column(
                Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (error) {
                    Text("ذخیرهٔ برنامه ممکن نشد.", color = MaterialTheme.colorScheme.error)
                    TextButton(vm::retrySave) { Text("تلاش دوباره") }
                }
                if (step == 1) {
                    val initial = values.initial ?: 0L
                    Row(
                        Modifier.align(Alignment.CenterHorizontally).padding(bottom = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AllocationMarker(commitmentColor)
                        Text(
                            if (initial > 0) "تعهدات · ${percent(values.total.toBigDecimal(), initial)} از موجودی اولیه"
                            else "موجودی اولیه صفر است.",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (overBudget) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Button(
                    onClick = {
                        focus.clearFocus()
                        if (step == 3) vm.finish(finish) else vm.next()
                    },
                    enabled = current.canContinue && !saving,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    shape = CircleShape,
                ) {
                    Text(
                        if (step == 3) "تأیید برنامه" else "ادامه",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun PlanningHeading(step: Int) {
    val (title, description) = steps[step]
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(description, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
    }
}

@Composable
private fun PlanningStepper(editor: PlanningEditor, saving: Boolean, onStep: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val targetSize = 48.dp
    val unlocked = steps.indices.map(editor::canJumpTo)
    Row(
        Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 20.dp)
            .selectableGroup()
            .drawBehind {
                val inset = targetSize.toPx() / 2f
                val between = (size.width - 2f * inset) / steps.lastIndex
                val rtl = layoutDirection == LayoutDirection.Rtl
                fun center(index: Int): Offset {
                    val x = inset + between * index
                    return Offset(if (rtl) size.width - x else x, size.height / 2f)
                }
                for (index in 0 until steps.lastIndex) {
                    drawLine(
                        if (unlocked[index + 1]) colors.primary else colors.outlineVariant,
                        center(index), center(index + 1), strokeWidth = 2.dp.toPx(),
                    )
                }
            },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        steps.forEachIndexed { index, (title, _) ->
            val active = editor.plan.step == index
            val available = unlocked[index]
            val completed = available && editor.isStepCompleted(index)
            val background = when {
                active -> colors.primary
                completed -> colors.secondaryContainer
                available -> colors.surfaceContainerLowest
                else -> colors.surfaceContainerHighest
            }
            val foreground = when {
                active -> colors.onPrimary
                completed -> colors.onSecondaryContainer
                available -> colors.primary
                else -> colors.onSurfaceVariant
            }
            val label = "مرحلهٔ ${count(index + 1)} از ${count(steps.size)}، $title"
            Box(
                Modifier.size(targetSize)
                    .semantics(mergeDescendants = true) {
                        contentDescription = label
                        stateDescription = when {
                            active -> "در حال انجام"
                            !available -> "قفل"
                            completed -> "تکمیل‌شده"
                            else -> "قابل انتخاب"
                        }
                    }
                    .selectable(selected = active, enabled = available && !saving, role = Role.Tab,
                        onClick = { onStep(index) }),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    modifier = Modifier.size(32.dp).clearAndSetSemantics {},
                    shape = CircleShape,
                    color = background,
                    contentColor = foreground,
                    border = BorderStroke(1.dp, if (available) colors.primary else colors.outlineVariant),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (completed && !active) Glyph(R.drawable.ic_check, modifier = Modifier.size(18.dp))
                        else Text(count(index + 1), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun CommitmentCard(provider: Provider, editor: PlanningEditor, previous: PlanValues?, vm: PlanningViewModel) {
    val saved = editor.plan.draft.commitments[provider]
    val value = editor.amounts[provider].orEmpty()
    val skipped = saved?.skipped == true
    val lastPayment = previous?.commitments?.get(provider)?.takeUnless { it.skipped }
    val colors = MaterialTheme.colorScheme
    Panel(spacing = 10.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            val charity = provider == Provider.CHARITY
            Surface(
                modifier = Modifier.size(44.dp),
                shape = MaterialTheme.shapes.small,
                color = if (charity) colors.secondaryContainer else Color.White,
                contentColor = colors.onSecondaryContainer,
                border = BorderStroke(1.dp, colors.outlineVariant),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (charity) Glyph(provider.logo, modifier = Modifier.size(24.dp))
                    else Image(painterResource(provider.logo), null, Modifier.size(34.dp))
                }
            }
            Text(provider.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        TushaAmountTextField(
            value, { vm.amount(provider, it) },
            if (skipped) "برای این دوره رد شده است" else "مبلغ این ماه",
            Modifier.fillMaxWidth(), enabled = !skipped,
        )
        HorizontalDivider(color = colors.outlineVariant)
        val paid = saved?.paid == true
        val paymentState: @Composable () -> Unit = {
            FilterChip(
                selected = paid,
                onClick = { vm.paid(provider, !paid) },
                enabled = saved != null && !skipped && parseWholeToman(value) != null,
                label = { Text(if (paid) "پرداخت شده" else "پرداخت نشده") },
                leadingIcon = {
                    Glyph(if (paid) R.drawable.ic_check else R.drawable.ic_radio_button_unchecked, modifier = Modifier.size(16.dp))
                },
                shape = CircleShape,
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = colors.secondaryContainer,
                    selectedLabelColor = colors.onSecondaryContainer,
                    selectedLeadingIconColor = colors.onSecondaryContainer,
                ),
            )
        }
        val skipAction: @Composable () -> Unit = {
            TextButton({ vm.toggleSkip(provider) }) { Text(if (skipped) "بازگرداندن" else "رد کردن") }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth >= 300.dp && LocalDensity.current.fontScale <= 1.15f) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PreviousPayment(lastPayment, Modifier.weight(1f))
                    VerticalDivider(Modifier.height(32.dp), color = colors.outlineVariant)
                    paymentState()
                    skipAction()
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    PreviousPayment(lastPayment)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        paymentState()
                        skipAction()
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviousPayment(commitment: Commitment?, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text("ماه گذشته", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            commitment?.let { "${groupedToman(it.amount)} تومان" } ?: "ثبت نشده",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (commitment == null) FontWeight.Normal else FontWeight.Bold,
        )
    }
}

@Composable
private fun Savings(editor: PlanningEditor, vm: PlanningViewModel) {
    val values = editor.plan.draft
    val initial = values.initial ?: 0L
    val limit = values.available
    val ratio = if (initial == 0L) 0f else (values.savings.toDouble() / initial).toFloat().coerceIn(0f, 1f)
    Panel(spacing = 10.dp) {
        Text("پس‌انداز اختیاری است.", style = MaterialTheme.typography.bodyMedium)
        TushaAmountTextField(editor.savings, vm::savings, "مبلغ پس‌انداز", Modifier.fillMaxWidth())
        if (parseWholeToman(editor.savings)?.let { it > limit } == true) {
            Text("حداکثر پس‌انداز ${groupedToman(limit)} تومان است.", color = MaterialTheme.colorScheme.error)
        }
        Slider(
            value = ratio,
            onValueChange = { fraction ->
                val amount = initial.toBigDecimal().multiply(fraction.toString().toBigDecimal())
                    .setScale(0, RoundingMode.HALF_UP).longValueExact()
                vm.savings(amount.coerceAtMost(limit).toString())
            },
            enabled = limit > 0,
            modifier = Modifier.semantics { contentDescription = "مبلغ پس‌انداز" },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            AllocationMarker(savingsColor)
            Text("${percent(values.savings, initial)} از موجودی اولیه")
        }
        if (limit < initial) {
            Text(
                "سقف پس‌انداز پس از تعهدات · ${groupedToman(limit)} تومان",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        HorizontalDivider()
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            AllocationMarker(spendingColor)
            Text("بودجهٔ قابل خرج", style = MaterialTheme.typography.titleMedium)
        }
        Text("${groupedToman(values.spending)} تومان", style = MaterialTheme.typography.headlineSmall)
    }
}

@Composable
private fun MarketCards(
    quotes: Map<MarketProvider, QuoteState>,
    savings: Long,
    retry: (List<MarketProvider>) -> Unit,
) {
    val gold = listOf(MarketProvider.WALLEX)
    val usd = publicMarketProviders.filterNot { it == MarketProvider.WALLEX }
    fun ready(provider: MarketProvider) = (quotes[provider] as? QuoteState.Ready)?.quote
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        QuoteCard("طلای ۱۸ عیار", "گرم", 3, savings, ready(gold.first()), gold, quotes, retry)
        QuoteCard("دلار آمریکا", "دلار", 2, savings, resolveUsd(ready(MarketProvider.TGJU), ready(MarketProvider.NAVASAN)), usd, quotes, retry)
    }
}

@Composable
private fun QuoteCard(
    title: String,
    unit: String,
    decimals: Int,
    savings: Long,
    quote: MarketQuote?,
    providers: List<MarketProvider>,
    quotes: Map<MarketProvider, QuoteState>,
    retry: (List<MarketProvider>) -> Unit,
) {
    val loading = providers.any { quotes[it] == null || quotes[it] == QuoteState.Loading }
    val failed = providers.filter { quotes[it] == QuoteState.Failed }
    Panel {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (quote != null) {
            val rounded = quote.price.setScale(2, RoundingMode.HALF_UP)
            val price = (if (rounded.signum() > 0) rounded else quote.price).stripTrailingZeros()
            val unitPrice = groupedToman(price.toBigInteger()) + price.toPlainString().substringAfter('.', "")
                .takeIf(String::isNotEmpty)?.persianDigits()?.let { "٫$it" }.orEmpty()
            Text("هر $unit · $unitPrice تومان")
            val quantity = quote.equivalent(savings, decimals).stripTrailingZeros().toPlainString()
                .replace('.', '٫').persianDigits()
            Text("معادل تقریبی پس‌انداز · $quantity $unit")
            val published = quote.publishedAt
            val time = published ?: quote.retrievedAt
            val timeLabel = when {
                published == null -> "زمان دریافت"
                Duration.between(published, quote.retrievedAt) > Duration.ofMinutes(30) -> "آخرین نرخ ثبت‌شده"
                else -> "زمان ثبت نرخ"
            }
            Text("${quote.source} · $timeLabel ${dateTimeLabel(time.toEpochMilli())}",
                style = MaterialTheme.typography.bodySmall)
        }
        if (loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("در حال دریافت نرخ", style = MaterialTheme.typography.bodySmall)
        }
        if (failed.isNotEmpty()) {
            Text("دریافت نرخ از ${failed.joinToString("، ") { it.label }} ممکن نشد.", style = MaterialTheme.typography.bodySmall)
            TextButton({ retry(failed) }) { Text("تلاش دوباره") }
        }
    }
}

@Composable
private fun PlanOverview(plan: MonthlyPlan, values: PlanValues, today: LocalDate) {
    val initial = values.initial ?: 0L
    val amounts = listOf(values.total, values.savings.toBigInteger(), values.spending.toBigInteger())
    val labels = listOf("تعهدات", "پس‌انداز", "بودجهٔ قابل خرج")
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = colors.surfaceContainerLow,
        contentColor = colors.onSurface,
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text("موجودی اولیه", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            Text("${groupedToman(initial)} تومان", style = MaterialTheme.typography.titleMedium)
        }
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(132.dp)) {
            val stroke = 15.dp.toPx()
            val outlinedStroke = stroke + 2.dp.toPx()
            val diameter = size.width - outlinedStroke
            val offset = Offset(outlinedStroke / 2, outlinedStroke / 2)
            val arc = Size(diameter, diameter)
            if (initial > 0L) {
                drawArc(colors.allocationOutline, 0f, 360f, false, offset, arc, style = Stroke(outlinedStroke))
            }
            drawArc(colors.outlineVariant, 0f, 360f, false, offset, arc, style = Stroke(stroke))
            if (initial > 0L) {
                var start = -90f
                for ((index, amount) in amounts.withIndex()) {
                    val sweep = (360.0 * amount.toDouble() / initial).coerceAtMost(360.0).toFloat()
                    if (sweep > 0f) drawArc(planColors[index], start, sweep, false, offset, arc, style = Stroke(stroke))
                    start += sweep
                }
            }
        }
    }
    amounts.forEachIndexed { index, amount ->
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AllocationMarker(planColors[index])
            Text(labels[index], Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Column(Modifier.weight(1.3f), horizontalAlignment = Alignment.End) {
                Text(
                    "${groupedToman(amount)} تومان",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.End,
                )
                if (initial > 0L) {
                    Text(
                        "${percent(amount.toBigDecimal(), initial)} از موجودی اولیه",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        textAlign = TextAlign.End,
                    )
                }
            }
        }
    }
    HorizontalDivider()
    val shortfall = values.shortfall
    if (shortfall.signum() > 0) {
        Text("کسری بودجه · ${groupedToman(shortfall)} تومان", color = colors.error,
            style = MaterialTheme.typography.titleSmall)
    }
    Text("سهم روزانه تا دورهٔ بعد", style = MaterialTheme.typography.titleSmall)
    Text("${groupedToman(plan.daily(today, values))} تومان", style = MaterialTheme.typography.titleLarge)
}

private fun percent(part: Long, total: Long): String = percent(part.toBigDecimal(), total)

private fun percent(part: BigDecimal, total: Long): String {
    val value = if (total == 0L) BigDecimal.ZERO else
        part.movePointRight(2).divide(total.toBigDecimal(), 1, RoundingMode.HALF_UP)
    return value.stripTrailingZeros().toPlainString().replace('.', '٫').persianDigits() + "٪"
}
