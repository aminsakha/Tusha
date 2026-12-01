package com.example.tusha.data

import com.example.tusha.data.finance.*
import com.example.tusha.data.local.*
import com.example.tusha.data.repository.Ledger
import com.example.tusha.data.sms.*
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class ReportsTest {
    private val dates = month(LocalDate.of(2026, 4, 3))
    private val at = dates.startMillis

    private fun entry(id: String, amount: Long?, direction: Direction = Direction.DEBIT, status: Review = Review.CONFIRMED,
                      event: Event = Event.POSTING, time: Long = at, account: String = "one") =
        LedgerEntry(id = id, accountId = account, direction = direction, amount = amount, occurredAt = time,
            receivedAt = time, event = event, status = status, tagId = "test")

    @Test fun totalsCountOnlyApprovedNonTransferPostingsAndSeparateFees() {
        val debit = entry("send", 1000, event = Event.POL)
        val credit = entry("receive", 1000, Direction.CREDIT, account = "two")
        val rows = listOf(debit, credit, entry("fee", 17, event = Event.FEE), entry("salary", 2000, Direction.CREDIT),
            entry("pending", 11, status = Review.PENDING), entry("unknown", null, status = Review.PENDING),
            entry("rejected", 999, status = Review.REJECTED), entry("outside", 999, time = dates.endMillis))
        val ledger = Ledger(tags = listOf(Tag("test", "نمونه")),
            entries = rows, transfers = listOf(TransferLink(debit.id, credit.id)))
        val result = report(ledger, dates)
        assertEquals("۲۰۰", toman(result.totals.income))
        assertEquals("۱٫۷", toman(result.totals.expense))
        assertEquals("۱۹۸٫۳", toman(result.totals.net))
        assertEquals(66, result.coverage.percent)
        assertEquals(2, result.coverage.pending)
        assertEquals("۱٫۱", toman(result.coverage.pendingValue))
        assertEquals(1, result.coverage.unknownAmounts)
        assertEquals(result.totals.expense, result.categories.single().second)
        assertEquals(listOf("fee"), categoryExpenses(ledger, dates, "one", "test", listOf("نمونه")).map { it.id })
        assertTrue(categoryExpenses(ledger, dates, "two", "test", listOf("نمونه")).isEmpty())
        assertTrue(categoryExpenses(ledger, dates, "one", "other", listOf("نمونه")).isEmpty())
        assertEquals(result.totals, result.trend.first().second)
        assertEquals("۲۰۰", toman(report(ledger, dates, accountId = "one").totals.income))
    }

    @Test fun salaryPeriodStartsAtTehranMidnightOnTheLatestJalaliTenth() {
        val aban10 = LocalDate.of(2026, 11, 1)
        val midnight = aban10.startMillis()
        val before = salaryPeriod(localDate(midnight - 1))
        val after = salaryPeriod(localDate(midnight))

        assertEquals(LocalDate.of(2026, 10, 2), before.start)
        assertEquals(aban10, before.endExclusive)
        assertEquals(aban10, after.start)
        assertEquals(aban10.plusDays(1), after.endExclusive)
        assertFalse(midnight - 1 in after)
        assertTrue(midnight in after)

        val farvardin1 = requireNotNull(gregorian(1405, 1, 1))
        assertEquals(gregorian(1404, 12, 10), salaryPeriod(farvardin1).start)
    }

    @Test fun salaryPeriodReportExcludesEarlierAndFuturePostings() {
        val today = LocalDate.of(2026, 11, 12)
        val range = salaryPeriod(today)
        val now = today.startMillis() + 500
        val ledger = Ledger(entries = listOf(
            entry("before", 100, time = range.startMillis - 1),
            entry("payday", 1_000, Direction.CREDIT, time = range.startMillis),
            entry("now", 400, time = now),
            entry("later", 200, time = now + 1),
        ))
        val summary = report(ledger, range, throughMillis = now)
        assertEquals("۱۰۰", toman(summary.totals.income))
        assertEquals("۴۰", toman(summary.totals.expense))
        assertEquals(today, summary.trend.last().first)
    }

    @Test fun handlesEmptyCoverageAndTotalsLargerThanOneLong() {
        assertNull(report(Ledger(), dates).coverage.percent)
        val result = report(Ledger(entries = listOf(entry("a", Long.MAX_VALUE), entry("b", Long.MAX_VALUE))), dates)
        assertEquals(100, result.coverage.percent)
        assertEquals("18446744073709551614", result.totals.expense.toString())
    }
}
