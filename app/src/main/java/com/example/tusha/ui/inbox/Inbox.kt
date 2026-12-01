package com.example.tusha.ui.inbox

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.tusha.data.finance.dateTimeLabel
import com.example.tusha.data.finance.toman
import com.example.tusha.data.local.LedgerEntry
import com.example.tusha.data.repository.Ledger
import com.example.tusha.data.sms.Direction
import com.example.tusha.data.sms.Reconciliation
import com.example.tusha.data.sms.Review
import com.example.tusha.ui.TushaViewModel
import com.example.tusha.ui.components.*

@Composable
fun Inbox(ledger: Ledger, state: LazyListState, vm: TushaViewModel, open: (String) -> Unit) {
    val busy by vm.saving.collectAsStateWithLifecycle()
    var reject by rememberSaveable { mutableStateOf<String?>(null) }
    var linkDebit by rememberSaveable { mutableStateOf<String?>(null) }
    var linkCredit by rememberSaveable { mutableStateOf<String?>(null) }
    val pairs = remember(ledger) { candidates(ledger) }
    Page(state) {
        item { Section("${count(ledger.pending.size)} تراکنش در انتظار", "هر مورد را جداگانه بررسی و دسته‌بندی کنید.") }
        if (ledger.pending.isEmpty()) {
            item { Empty("صندوق بررسی خالی است", "پیامک‌های مالی تازه پس از شناسایی اینجا ظاهر می‌شوند.") }
        }
        items(ledger.pending, key = { it.id }) { row ->
            BankCard(ledger.bank(row)) {
                EntryHeader(row, ledger.accountsById[row.accountId], ledger.merchant(row))
                if (row.needsVerification) {
                    Text("نیاز به بررسی پیامک و تکمیل اطلاعات", color = MaterialTheme.colorScheme.error)
                }
                val favorites = ledger.tags.filter { it.isFavoriteFor(row.direction) }
                if (!row.needsVerification && favorites.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        favorites.forEach { tag ->
                            SuggestionChip(onClick = { vm.review(row.id, Review.CONFIRMED, tag.id) },
                                enabled = !busy, label = { Text(tag.name) })
                        }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { open(row.id) }) { Text(if (row.needsVerification) "بررسی جزئیات" else "ویرایش و تأیید") }
                    TextButton(onClick = { reject = row.id }, enabled = !busy) { Text("رد") }
                    TextButton(onClick = { vm.later(row.id) }) { Text("بعداً") }
                }
            }
        }
        if (pairs.isNotEmpty()) {
            item { Section("انتقال‌های احتمالی", "پس از تطبیق دو حساب، انتقال را پیوند دهید.") }
            items(pairs, key = { (a, b) -> "${a.id}:${b.id}" }) { (a, b) ->
                Panel(color = MaterialTheme.colorScheme.tertiaryContainer) {
                    Text("${toman(requireNotNull(a.amount))} تومان", style = MaterialTheme.typography.titleLarge)
                    TransferAccount(ledger, a, "برداشت")
                    TransferAccount(ledger, b, "واریز")
                    TextButton(onClick = { linkDebit = a.id; linkCredit = b.id }, enabled = !busy) { Text("پیوند انتقال") }
                }
            }
        }
    }
    reject?.let { id ->
        AlertDialog(onDismissRequest = { reject = null }, title = { Text("رد تراکنش؟") },
            text = { Text("این مورد از صندوق خارج می‌شود و می‌توانید آن را از تاریخچه بازگردانید.") },
            confirmButton = { TextButton(onClick = { vm.review(id, Review.REJECTED); reject = null }) { Text("رد تراکنش") } },
            dismissButton = { TextButton(onClick = { reject = null }) { Text("انصراف") } })
    }
    val debit = linkDebit
    val credit = linkCredit
    if (debit != null && credit != null) {
        val dismiss = { linkDebit = null; linkCredit = null }
        AlertDialog(onDismissRequest = dismiss, title = { Text("تأیید انتقال بین حساب‌ها") },
            text = { Text("هر دو گردش در تاریخچه می‌مانند. مبلغ اصلی انتقال از درآمد و هزینه حذف می‌شود.") },
            confirmButton = { Button(onClick = { vm.link(debit, credit, dismiss) }, enabled = !busy) { Text("تأیید پیوند") } },
            dismissButton = { TextButton(onClick = dismiss) { Text("انصراف") } })
    }
}

@Composable
private fun TransferAccount(ledger: Ledger, entry: LedgerEntry, direction: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        BankLogo(ledger.bank(entry), size = 32.dp)
        Column {
            Text("$direction · ${ledger.account(entry)}", style = MaterialTheme.typography.labelLarge)
            Text(dateTimeLabel(entry.effectiveAt), style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun candidates(ledger: Ledger): List<Pair<LedgerEntry, LedgerEntry>> {
    val available = ledger.entries.filter { it.status == Review.CONFIRMED && it.id !in ledger.transferred && it.amount != null }
    val credits = available.filter { it.direction == Direction.CREDIT }.groupBy { it.amount }
    return available.filter { it.direction == Direction.DEBIT }.flatMap { debit ->
        val source = debit.posting(ledger.bank(debit))
        credits[debit.amount].orEmpty().filter { Reconciliation.transferCandidate(source, it.posting(ledger.bank(it))) }
            .map { debit to it }
    }
}
