package com.example.tusha.data.finance

import com.example.tusha.data.local.LedgerEntry
import com.example.tusha.data.repository.Ledger
import com.example.tusha.data.sms.Direction
import com.example.tusha.data.sms.Review
import java.math.BigInteger
import java.time.LocalDate

data class Totals(val income: BigInteger, val expense: BigInteger) {
    val net: BigInteger get() = income - expense
}

data class ReviewCoverage(val approved: Int, val pending: Int, val pendingValue: BigInteger, val unknownAmounts: Int) {
    val percent: Int? get() = (approved + pending).takeIf { it > 0 }?.let { (100L * approved / it).toInt() }
}

data class Report(
    val totals: Totals,
    val coverage: ReviewCoverage,
    val categories: List<Pair<String, BigInteger>>,
    val merchants: List<Pair<String, BigInteger>>,
    val trend: List<Pair<LocalDate, Totals>>,
)

fun report(
    ledger: Ledger,
    dates: DateWindow,
    accountId: String? = null,
    tagId: String? = null,
    weeklyTrend: Boolean = false,
    throughMillis: Long = Long.MAX_VALUE,
): Report {
    val entries = reportEntries(ledger, dates, accountId, tagId, throughMillis)
    val approved = entries.filter { it.status == Review.CONFIRMED }
    val pending = entries.filter { it.status == Review.PENDING }
    val counted = approved.filter(ledger::countsInReport)
    val debits = counted.filter { it.direction == Direction.DEBIT }
    val trendBuckets = counted.groupBy { entry ->
        val day = localDate(entry.effectiveAt)
        if (weeklyTrend) week(day).start else day
    }
    val first = if (weeklyTrend) week(dates.start).start else dates.start
    val trend = generateSequence(first) { if (weeklyTrend) it.plusWeeks(1) else it.plusDays(1) }
        .takeWhile { it < dates.endExclusive }.map { it to totals(trendBuckets[it].orEmpty()) }.toList()
    return Report(
        totals(counted),
        ReviewCoverage(approved.size, pending.size, sum(pending), pending.count { it.amount == null }),
        ranked(debits, ledger::expenseCategoryName),
        ranked(debits) { ledger.merchant(it) }.take(8),
        trend,
    )
}

internal fun Ledger.expenseCategoryName(entry: LedgerEntry) =
    tagsById[entry.tagId]?.name ?: "بدون دسته"

internal fun categoryExpenses(
    ledger: Ledger,
    dates: DateWindow,
    accountId: String?,
    tagId: String?,
    categories: List<String>,
): List<LedgerEntry> = reportEntries(ledger, dates, accountId, tagId).filter {
    ledger.countsInReport(it) && it.direction == Direction.DEBIT && ledger.expenseCategoryName(it) in categories
}

private fun Ledger.countsInReport(entry: LedgerEntry) =
    entry.status == Review.CONFIRMED && entry.id !in transferred

private fun reportEntries(
    ledger: Ledger,
    dates: DateWindow,
    accountId: String?,
    tagId: String?,
    throughMillis: Long = Long.MAX_VALUE,
) = ledger.entries.filter {
    it.effectiveAt in dates && it.effectiveAt <= throughMillis &&
        (accountId == null || it.accountId == accountId) &&
        (tagId == null || it.tagId == tagId || it.status == Review.PENDING && it.tagId == null)
}

private fun totals(entries: List<LedgerEntry>) = Totals(
    sum(entries.filter { it.direction == Direction.CREDIT }),
    sum(entries.filter { it.direction == Direction.DEBIT }),
)

private fun sum(entries: List<LedgerEntry>): BigInteger = entries.sumOf { BigInteger.valueOf(it.amount ?: 0) }

private fun ranked(entries: List<LedgerEntry>, name: (LedgerEntry) -> String?) =
    entries.groupBy(name).mapNotNull { (key, group) -> key?.let { it to sum(group) } }
        .sortedByDescending { it.second }
