package com.example.tusha.ui.transactions

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.tusha.R
import com.example.tusha.data.finance.*
import com.example.tusha.data.local.LedgerEntry
import com.example.tusha.data.local.Tag
import com.example.tusha.data.repository.EntryFields
import com.example.tusha.data.repository.Ledger
import com.example.tusha.data.repository.LedgerRepository
import com.example.tusha.data.sms.*
import com.example.tusha.ui.TushaViewModel
import com.example.tusha.ui.components.*
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

@Composable
fun Transactions(ledger: Ledger, state: LazyListState, add: () -> Unit, open: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var account by rememberSaveable { mutableStateOf<String?>(null) }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    var status by rememberSaveable { mutableStateOf<Review?>(Review.CONFIRMED) }
    var start by rememberSaveable { mutableStateOf<Long?>(null) }
    var end by rememberSaveable { mutableStateOf<Long?>(null) }
    var picker by rememberSaveable { mutableStateOf(false) }
    val range = start?.let { s -> end?.let { DateWindow(LocalDate.ofEpochDay(s), LocalDate.ofEpochDay(it)) } }
    val search = normalizeBankText(query).trim()
    val rows = remember(ledger, search, account, tag, status, range) {
        ledger.entries.filter { row ->
            (account == null || row.accountId == account) &&
                (tag == null || row.tagId == tag) &&
                (status == null || row.status == status) &&
                (range == null || row.effectiveAt in range) &&
                (search.isEmpty() || listOfNotNull(ledger.account(row), ledger.tagsById[row.tagId]?.name,
                    ledger.merchant(row), row.note, row.amount?.let(::toman), eventName(row.event, row.direction))
                    .any { normalizeBankText(it).contains(search, ignoreCase = true) } ||
                    row.amount?.let { normalizeBankText(toman(it)).replace(",", "").contains(search.replace(",", "")) } == true)
        }
    }
    Page(state) {
        item {
            Button(onClick = add, modifier = Modifier.fillMaxWidth()) {
                Glyph(R.drawable.ic_add)
                Spacer(Modifier.width(6.dp))
                Text("ثبت تراکنش")
            }
        }
        item {
            TushaTextField(query, { query = it }, label = { Text("جست‌وجوی تراکنش‌ها") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        item { LedgerFilters(ledger, account, tag, { account = it }, { tag = it }) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Select("", status, listOf(null) + Review.entries, { it?.let(::statusName) ?: "همهٔ وضعیت‌ها" },
                    Modifier.weight(1f)) { status = it }
                OutlinedButton(onClick = { picker = true }, modifier = Modifier.weight(1f)) { Text("بازهٔ تاریخ") }
            }
            if (range != null) TextButton(onClick = { start = null; end = null }) { Text("${rangeLabel(range)} · پاک کردن") }
        }
        if (rows.isEmpty()) item { Empty("تراکنشی پیدا نشد") }
        items(rows, key = { it.id }) { row ->
            BankCard(ledger.bank(row), onClick = { open(row.id) }) {
                EntryHeader(row, ledger.accountsById[row.accountId], ledger.merchant(row))
                row.note?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                val label = ledger.tagsById[row.tagId]?.name
                val detail = listOfNotNull(label, statusName(row.status), "انتقال داخلی".takeIf { row.id in ledger.transferred })
                Text(detail.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
    if (picker) ChooseRange(range, { picker = false }) {
        start = it.start.toEpochDay(); end = it.endExclusive.toEpochDay(); picker = false
    }
}

@Composable
fun LedgerFilters(ledger: Ledger, account: String?, tag: String?, onAccount: (String?) -> Unit, onTag: (String?) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Select("", account, listOf(null) + ledger.accounts.map { it.id },
            { ledger.accountsById[it]?.name ?: "همهٔ حساب‌ها" }, Modifier.weight(1f), onSelect = onAccount)
        Select("", tag, listOf(null) + ledger.tags.map { it.id },
            { ledger.tagsById[it]?.name ?: "همهٔ دسته‌ها" }, Modifier.weight(1f), onSelect = onTag)
    }
}

@Composable
fun EntryEditor(id: String?, row: LedgerEntry?, ledger: Ledger, vm: TushaViewModel, close: () -> Unit) {
    if (id != null && row == null) {
        Page { item { Empty("تراکنش پیدا نشد") } }
        return
    }
    val now = remember { System.currentTimeMillis() }
    val initialAt = if (row == null) now else row.occurredAt
    val initialClock = initialAt?.let { Instant.ofEpochMilli(it).atZone(Tehran) }
    var dateDay by rememberSaveable(id) { mutableStateOf(initialClock?.toLocalDate()?.toEpochDay()) }
    val date = dateDay?.let(LocalDate::ofEpochDay)
    var time by rememberSaveable(id) {
        mutableStateOf(initialClock?.let { String.format(Locale.ROOT, "%02d:%02d", it.hour, it.minute).persianDigits() }.orEmpty())
    }
    var amount by rememberSaveable(id) { mutableStateOf(normalizeAmount(row?.amount?.let(::toman).orEmpty())) }
    var merchant by rememberSaveable(id) { mutableStateOf(row?.let(ledger::merchant).orEmpty()) }
    var note by rememberSaveable(id) { mutableStateOf(row?.note.orEmpty()) }
    var account by rememberSaveable(id) { mutableStateOf(row?.accountId ?: if (row == null) "5-cash" else null) }
    var direction by rememberSaveable(id) { mutableStateOf(row?.direction ?: if (row == null) Direction.DEBIT else null) }
    var tag by rememberSaveable(id) { mutableStateOf(row?.tagId) }
    var event by rememberSaveable(id) { mutableStateOf(row?.event ?: Event.POSTING) }
    var datePicker by rememberSaveable(id) { mutableStateOf(false) }
    var showDetails by rememberSaveable(id) {
        mutableStateOf(row == null || row.rawId == null || row.needsVerification || row.direction == null ||
            row.accountId == null || row.amount == null || row.occurredAt == null)
    }
    var showEvidence by rememberSaveable(id) { mutableStateOf(false) }
    var undo by rememberSaveable(id) { mutableStateOf(false) }
    val busy by vm.saving.collectAsStateWithLifecycle()
    val raw by produceState<com.example.tusha.data.local.RawSms?>(null, id, showEvidence) {
        if (id != null && showEvidence) value = vm.evidence(id)
    }
    val clock = runCatching { LocalTime.parse(latinDigits(time)) }.getOrNull()
    val instant = date?.let { d -> clock?.let { t -> d.atTime(t) } }?.let { local ->
        Tehran.rules.getValidOffsets(local).singleOrNull()?.let { offset -> local.toInstant(offset).toEpochMilli() }
    }
    val at = if (instant != null && initialAt != null && instant == initialAt / 60_000 * 60_000) initialAt else instant
    val availableTags = remember(ledger.tags, direction, row) {
        ledger.tags.filter { it.canAssign(direction, row) }
    }
    val selectedTag = tag?.takeIf { id -> availableTags.any { it.id == id } }
    val fields = account?.let { accountId ->
        direction?.let { d -> parseToman(amount)?.let { value ->
            at?.let { EntryFields(accountId, d, value, it, selectedTag, event, merchant, note) }
        } }
    }
    val balanceGap = remember(ledger, row) { row?.let { gap(ledger, it) } }
    val approved = row?.status == Review.CONFIRMED
    Column(Modifier.fillMaxSize().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Page(modifier = Modifier.weight(1f)) {
            if (row != null) item {
                BankCard(ledger.bank(row)) {
                    EntryHeader(row, ledger.accountsById[row.accountId], statusName(row.status), emphasizeAmount = true)
                    row.balance?.let { Text("ماندهٔ اعلام‌شده · ${toman(it)} تومان") }
                    if (row.needsVerification) Text("پیش از تأیید، جزئیات پیامک را بررسی کنید.", color = MaterialTheme.colorScheme.error)
                    if (balanceGap != null && balanceGap.signum() != 0) {
                        Text("اختلاف مانده با گردش قبلی · ${toman(balanceGap)} تومان", color = MaterialTheme.colorScheme.error)
                    }
                    if (id in ledger.transferred) {
                        Text("انتقال داخلی پیوندخورده")
                        TextButton(onClick = { vm.unlink(requireNotNull(id)) }, enabled = !busy) { Text("برداشتن پیوند") }
                    }
                    if (row.rawId != null) {
                        TextButton(onClick = { showEvidence = !showEvidence }) { Text(if (showEvidence) "بستن پیامک" else "مشاهدهٔ پیامک اصلی") }
                        if (showEvidence) raw?.let { Text(it.body, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
            item {
                Column {
                    TextButton(onClick = { showDetails = !showDetails }) {
                        Text(if (showDetails) "بستن جزئیات" else "ویرایش جزئیات")
                    }
                    AnimatedVisibility(visible = showDetails) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            TushaAmountTextField(amount, { amount = it }, "مبلغ",
                                modifier = Modifier.fillMaxWidth(), fractional = true)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                for (option in Direction.entries) {
                                    FilterChip(
                                        selected = direction == option,
                                        onClick = {
                                            direction = option
                                            if (ledger.tagsById[tag]?.canAssign(option, row) != true) tag = null
                                        },
                                        enabled = !busy,
                                        label = { Text(if (option == Direction.DEBIT) "برداشت" else "واریز") },
                                    )
                                }
                            }
                            Select("حساب", account, ledger.accounts.map { it.id },
                                { ledger.accountsById[it]?.name ?: "انتخاب حساب" }, enabled = !busy) { account = it }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { datePicker = true }, modifier = Modifier.weight(1f)) {
                                    Text(date?.let(::dateLabel) ?: "انتخاب تاریخ")
                                }
                                TushaTextField(time, { time = it.take(5) }, label = { Text("ساعت تهران") },
                                    placeholder = { Text("۱۴:۳۰") }, singleLine = true, modifier = Modifier.weight(1f),
                                    textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text))
                            }
                            Select("نوع گردش", event, LedgerRepository.financialEvents.toList(), { eventName(it, direction) }) { event = it }
                            TushaTextField(merchant, { merchant = it.take(80) },
                                label = { Text("پذیرنده (اختیاری)") },
                                singleLine = true, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
            if (row?.status != Review.REJECTED) item {
                EntryCategories(direction, availableTags, selectedTag, busy, onSelect = { tag = it }, onCreate = vm::createTag)
            }
            if (row?.status != Review.REJECTED || note.isNotEmpty()) item {
                TushaTextField(
                    value = note,
                    onValueChange = { note = it.take(120) },
                    label = { Text("توضیح (اختیاری)") },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                    readOnly = row?.status == Review.REJECTED,
                    maxLines = 3,
                )
            }
            item {
                if (row?.status == Review.REJECTED) {
                    OutlinedButton(onClick = { undo = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text("بازگرداندن به صندوق")
                    }
                } else {
                    if (!approved) OutlinedButton(onClick = { fields?.let { vm.save(id, it, false, close) } },
                        enabled = fields != null && !busy, modifier = Modifier.fillMaxWidth()) { Text("ذخیره برای بررسی بعدی") }
                    if (approved) TextButton(onClick = { undo = true }, enabled = !busy) { Text("لغو تأیید") }
                }
            }
        }
        if (row?.status != Review.REJECTED) {
            Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 4.dp) {
                Column(
                    Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val hint = when {
                        fields == null -> "جزئیات تراکنش را تکمیل کنید."
                        selectedTag == null -> "یک دسته برای تراکنش انتخاب کنید."
                        else -> ledger.tagsById[selectedTag]?.name
                    }
                    if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall)
                    Button(
                        onClick = { fields?.let { vm.save(id, it, !approved, close) } },
                        enabled = !busy && fields != null && selectedTag != null,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (approved) "ذخیرهٔ تغییرات" else "ثبت و تأیید")
                    }
                }
            }
        }
    }
    if (datePicker) ChooseDate(date, { datePicker = false }) { dateDay = it.toEpochDay(); datePicker = false }
    if (undo && id != null) AlertDialog(
        onDismissRequest = { undo = false }, title = { Text("بازگشت به صندوق بررسی") },
        text = { Text("این گردش تا تأیید دوباره در گزارش‌ها محاسبه نمی‌شود.") },
        confirmButton = { TextButton(onClick = { vm.review(id, Review.PENDING); undo = false }) { Text("بازگرداندن") } },
        dismissButton = { TextButton(onClick = { undo = false }) { Text("انصراف") } },
    )
}

private fun gap(ledger: Ledger, row: LedgerEntry): java.math.BigInteger? {
    val date = row.occurredAt ?: return null
    val others = ledger.entries.filter { it.id != row.id && it.accountId == row.accountId && it.status != Review.REJECTED }
    if (others.any { it.occurredAt == date }) return null
    val previous = others.filter { (it.occurredAt ?: Long.MAX_VALUE) < date }.maxByOrNull { it.effectiveAt } ?: return null
    if (others.count { it.occurredAt == previous.occurredAt } > 1) return null
    return Reconciliation.balanceGap(previous.posting(ledger.bank(previous)), row.posting(ledger.bank(row)))
}
