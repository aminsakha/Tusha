package com.example.tusha.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.tusha.R
import com.example.tusha.data.finance.dateLabel
import com.example.tusha.data.finance.dateTimeLabel
import com.example.tusha.data.finance.DateWindow
import com.example.tusha.data.finance.persianDigits
import com.example.tusha.data.finance.toman
import com.example.tusha.data.finance.ReviewCoverage
import com.example.tusha.data.local.BankAccount
import com.example.tusha.data.local.LedgerEntry
import com.example.tusha.data.sms.Bank
import com.example.tusha.data.sms.Direction
import com.example.tusha.data.sms.Event
import com.example.tusha.data.sms.Review
import com.example.tusha.ui.theme.Sun

@Composable
fun Glyph(id: Int, description: String? = null, modifier: Modifier = Modifier) =
    Icon(painterResource(id), description, modifier)

@Composable
fun Page(
    state: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier,
    content: LazyListScope.() -> Unit,
) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth().fillMaxHeight(),
            state = state,
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
fun Panel(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainerLowest,
    spacing: androidx.compose.ui.unit.Dp = 8.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = color,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), shadowElevation = 1.dp,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(spacing), content = content)
    }
}

@Composable
fun Section(title: String, supporting: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        if (supporting != null) Text(supporting, color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun Empty(title: String, detail: String? = null) {
    Panel(color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (detail != null) Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun Coverage(coverage: ReviewCoverage, openInbox: () -> Unit) {
    val percent = coverage.percent ?: return
    if (coverage.pending == 0) return
    val tint = Sun.copy(alpha = .30f).compositeOver(MaterialTheme.colorScheme.background)
    Panel(color = tint) {
        Text("پوشش بررسی تراکنش‌ها", style = MaterialTheme.typography.titleMedium)
        LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
        val unknown = if (coverage.unknownAmounts > 0) " · ${count(coverage.unknownAmounts)} مبلغ نامشخص" else ""
        Text("${count(percent)}٪ تأیید شده · ${count(coverage.pending)} در انتظار")
        Text("${toman(coverage.pendingValue)} تومان در انتظار$unknown", style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = openInbox) { Text("رفتن به صندوق بررسی") }
    }
}

@Composable
fun <T> Select(
    label: String,
    selected: T,
    options: List<T>,
    name: (T) -> String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    highlighted: Boolean = false,
    onSelect: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(
            onClick = { expanded = true }, enabled = enabled,
            colors = if (highlighted) ButtonDefaults.outlinedButtonColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) else ButtonDefaults.outlinedButtonColors(),
            contentPadding = PaddingValues(horizontal = 12.dp), modifier = Modifier.heightIn(min = 48.dp).fillMaxWidth(),
        ) {
            Text(if (label.isBlank()) name(selected) else "$label · ${name(selected)}", Modifier.weight(1f),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(8.dp))
            Glyph(R.drawable.ic_expand_more, modifier = Modifier.align(Alignment.CenterVertically).size(20.dp))
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(text = { Text(name(option)) }, onClick = { onSelect(option); expanded = false })
            }
        }
    }
}

@Composable
fun EntryHeader(row: LedgerEntry, account: BankAccount?, detail: String? = null, emphasizeAmount: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        BankLogo(account?.bank ?: Bank.OTHER)
        Column(Modifier.weight(1f)) {
            Text(account?.name ?: "حساب نامشخص", style = MaterialTheme.typography.titleMedium)
            val supporting = detail ?: eventName(row.event, row.direction).takeIf { row.event != Event.POSTING }
            if (supporting != null) {
                Text(supporting, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.widthIn(max = 140.dp)) {
            Text(
                row.amount?.let(::toman) ?: "نامشخص",
                style = if (emphasizeAmount) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
            )
            if (row.amount != null) Text("تومان", style = MaterialTheme.typography.labelSmall)
        }
    }

    val prefix = if (row.occurredAt == null) "دریافت پیامک · " else ""
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        val (label, background, foreground) = when (row.direction) {
            Direction.DEBIT -> Triple("برداشت", colors.errorContainer, colors.onErrorContainer)
            Direction.CREDIT -> Triple("واریز", colors.secondaryContainer, colors.onSecondaryContainer)
            null -> Triple("جهت نامشخص", colors.surfaceContainer, colors.onSurfaceVariant)
        }
        Surface(color = background, contentColor = foreground, shape = MaterialTheme.shapes.small) {
            Text(label, Modifier.padding(horizontal = 9.dp, vertical = 3.dp), style = MaterialTheme.typography.labelSmall)
        }
        Text(prefix + dateTimeLabel(row.effectiveAt), style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant)
    }
}

fun count(n: Int) = n.toString().persianDigits()
fun rangeLabel(range: DateWindow) = "${dateLabel(range.start)} تا ${dateLabel(range.endExclusive.minusDays(1))}"
fun statusName(status: Review) = when (status) {
    Review.PENDING -> "در انتظار"
    Review.CONFIRMED -> "تأیید شده"
    Review.REJECTED -> "رد شده"
}

fun eventName(event: Event, direction: Direction? = null): String = when (event) {
    Event.PURCHASE -> "خرید"
    Event.POL -> "انتقال پل"
    Event.LOAN -> "بازپرداخت وام"
    Event.SUBSIDY -> "یارانه"
    Event.FEE -> "کارمزد"
    else -> when (direction) { Direction.DEBIT -> "برداشت"; Direction.CREDIT -> "واریز"; null -> "تراکنش" }
}
