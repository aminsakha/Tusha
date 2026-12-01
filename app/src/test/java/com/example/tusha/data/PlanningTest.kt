package com.example.tusha.data

import com.example.tusha.data.finance.*
import com.example.tusha.data.planning.*
import com.example.tusha.ui.planning.PlanningEditor
import java.math.BigDecimal
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class PlanningTest {
    private val now = Instant.parse("2026-12-01T10:00:00Z")

    @Test fun commitmentProviderIdsRemainCompatibleWithSavedPlans() {
        val converter = PlanConverters()
        val legacy = """{"initial":1000,"commitments":{"BLU":{"amount":100},"WEPOD":{"amount":200,"paid":true},"PASARGAD":{"amount":300}}}"""
        val saved = requireNotNull(converter.decode(legacy))
        assertEquals(Commitment(100), saved.commitments[Provider.BLU])
        assertEquals(Commitment(200, paid = true), saved.commitments[Provider.WEPOD])
        assertEquals(Commitment(300), saved.commitments[Provider.PASARGAD])

        val updated = saved.copy(commitments = saved.commitments + mapOf(
            Provider.SNAPP_PAY to Commitment(20),
            Provider.DIGI_PAY to Commitment(30),
            Provider.MELLAT_LOAN to Commitment(40),
            Provider.TAPSI_PAY to Commitment(50),
            Provider.CHARITY to Commitment(60),
        ))
        val encoded = requireNotNull(converter.encode(updated))
        for (id in listOf("snapp_pay", "digi_pay", "mellat_loan", "tapsi_pay", "charity", "BLU", "WEPOD", "PASARGAD")) {
            assertTrue(id, "\"$id\"" in encoded)
        }
        assertEquals(updated, converter.decode(encoded))
    }

    @Test fun amountsKeepLegacyRialPrecisionAndRejectOverflow() {
        assertEquals(3_000_000L, parseWholeToman("۳,٠٠٠٬000"))
        assertEquals(30_000_004L, parseToman(normalizeAmount("۳٬۰۰۰٬۰۰۰٫۴")))
        assertEquals(0L, parseWholeToman("۰"))
        assertNull(parseToman("0"))
        assertNull(parseWholeToman(""))
        assertNull(parseWholeToman("-1"))
        assertNull(parseWholeToman("1.2"))
        assertNull(parseWholeToman("9223372036854775808"))
        assertEquals(Long.MAX_VALUE, parseWholeToman(Long.MAX_VALUE.toString()))
        assertEquals("سه میلیون تومان", amountWords(3_000_000))
        assertEquals("دویست و نود و یک هزار و چهار و پنج دهم تومان", amountWords(291_004, 5))
        assertEquals("صفر تومان", amountWords(0))
    }

    @Test fun amountSeparatorsMapCursorInBothDirections() {
        val raw = "1234567.8"
        val display = amountDisplay(raw)
        assertEquals("1,234,567.8", display)
        val (toDisplay, toRaw) = amountOffsets(raw, display)
        assertArrayEquals(intArrayOf(0, 1, 3, 4, 5, 7, 8, 9, 10, 11), toDisplay)
        assertEquals(1, toRaw[2])
        assertEquals(4, toRaw[6])
        assertTrue(raw.indices.all { toRaw[toDisplay[it]] == it })
        assertEquals("1.2.3", amountDisplay("1.2.3"))
    }

    @Test fun commitmentsAndSavingsNeverOverflowAndDailyAmountUsesRemainingDays() {
        val today = requireNotNull(gregorian(1405, 9, 20))
        val cycle = planningCycle(today)
        val values = PlanValues(1_000, mapOf(Provider.BLU to Commitment(200, true)), savings = 200)
        val plan = MonthlyPlan(cycle.id, cycle.start.toEpochDay(), cycle.end.toEpochDay(), values, completed = values)
        assertTrue(plan.isValid())
        assertEquals(800L, values.available)
        assertEquals(600L, values.spending)
        assertEquals(30L, plan.daily(today, values))
        assertEquals(0L, plan.daily(cycle.end, values))
        val excessive = PlanValues(Long.MAX_VALUE, mapOf(
            Provider.BLU to Commitment(Long.MAX_VALUE), Provider.WEPOD to Commitment(1),
        ))
        assertEquals(1L.toBigInteger(), excessive.shortfall)
        assertEquals(0L, excessive.available)
        assertEquals(0L, excessive.spending)
        assertEquals(0L, plan.daily(today, excessive))
        val overBudgetPlan = plan.copy(draft = excessive, completed = excessive)
        assertTrue(overBudgetPlan.isValid())
        assertTrue(PlanningEditor(overBudgetPlan.copy(step = 1)).canContinue)
        assertTrue(PlanningEditor(overBudgetPlan.copy(step = 2)).canContinue)
        assertTrue(PlanningEditor(overBudgetPlan.copy(step = 3)).canContinue)
        assertFalse(overBudgetPlan.copy(draft = excessive.copy(savings = 1)).isValid())
        assertFalse(PlanningEditor(plan.copy(step = 2), savings = "801").canContinue)
        assertTrue(PlanningEditor(plan.copy(step = 2), savings = "").canContinue)
    }

    @Test fun stepJumpsPreserveEnteredValuesAndRespectPrerequisites() {
        val cycle = planningCycle(requireNotNull(gregorian(1405, 9, 20)))
        val values = PlanValues(2_000, mapOf(Provider.BLU to Commitment(500, paid = true)), savings = 200)
        val plan = MonthlyPlan(cycle.id, cycle.start.toEpochDay(), cycle.end.toEpochDay(), values, step = 1)
        val editor = PlanningEditor(plan)
        assertTrue(editor.canJumpTo(0))
        assertTrue(editor.isStepCompleted(0))
        assertFalse(editor.canJumpTo(2))
        assertFalse(editor.isStepCompleted(1))

        val revisited = editor.copy(plan = plan.copy(step = 0, furthestStep = 3))
        assertTrue(revisited.canJumpTo(3))
        assertTrue(revisited.isStepCompleted(2))
        assertEquals(values, revisited.plan.draft)
        assertFalse(revisited.copy(initial = "").canJumpTo(1))
        val invalidCommitment = revisited.copy(amounts = mapOf(Provider.BLU to "invalid"))
        assertTrue(invalidCommitment.canJumpTo(1))
        assertFalse(invalidCommitment.canJumpTo(2))
        assertFalse(revisited.copy(savings = "1501").canJumpTo(3))
    }

    @Test fun reminderPreservesTehranTimeAcrossJalaliYearAndSupportsCustomDay() {
        val farvardin = requireNotNull(gregorian(1405, 1, 10))
        val due = farvardin.atTime(9, 0).atZone(Tehran).toInstant()
        assertEquals(due, reminderTime(due.minusSeconds(1), 10, 9))
        val next = requireNotNull(gregorian(1405, 2, 10)).atTime(9, 0).atZone(Tehran).toInstant()
        assertEquals(next, reminderTime(due, 10, 9))
        assertEquals(140412, planningCycle(farvardin.minusDays(1)).id)
        assertEquals(140501, planningCycle(farvardin).id)
        assertEquals(farvardin.plusDays(12).atTime(17, 0).atZone(Tehran).toInstant(), reminderTime(due, 22, 17))
        val esfandEnd = requireNotNull(gregorian(1405, 12, 29)).atTime(9, 0).atZone(Tehran).toInstant()
        assertEquals(esfandEnd, reminderTime(esfandEnd.minusSeconds(1), 31, 9))
    }

    @Test fun usdResolverUsesThresholdsFallbackAndTieBreak() {
        val tgju = MarketQuote(BigDecimal("100"), "TGJU", now.minusSeconds(1800), now)
        val navasan = MarketQuote(BigDecimal("101"), "Navasan", now, now)
        assertEquals(BigDecimal("100.5"), resolveUsd(tgju, navasan)?.price)
        assertEquals(navasan, resolveUsd(tgju.copy(publishedAt = now.minusSeconds(1801)), navasan))
        assertEquals(navasan, resolveUsd(tgju.copy(price = BigDecimal("98")), navasan))
        val other = navasan.copy(price = BigDecimal("102"), publishedAt = tgju.publishedAt)
        assertEquals(tgju, resolveUsd(tgju, other))
        assertEquals(navasan, resolveUsd(null, navasan))
        assertNull(resolveUsd(null, null))
        assertEquals(BigDecimal("0.50"), tgju.equivalent(50, 2))
    }

    @Test fun feedParsersNormalizeUnitsAndValidateTimestamps() {
        val tgju = parseQuote(MarketProvider.TGJU,
            """{"current":{"price_dollar_rl":{"p":"2,950,000","ts":"2026-11-30 00:00:00"}}}""", now)
        assertEquals(0, BigDecimal("295000").compareTo(tgju.price))
        assertEquals(Instant.parse("2026-11-29T20:30:00Z"), tgju.publishedAt)
        val nav = """{"usd_sell":{"value":"297800","timestamp":${now.epochSecond}}}"""
        assertEquals(BigDecimal("297800"), parseQuote(MarketProvider.NAVASAN, nav, now).price)
        assertTrue(runCatching { parseQuote(MarketProvider.NAVASAN, nav, now.minusSeconds(301)) }.isFailure)
        val gold = parseQuote(MarketProvider.WALLEX,
            """{"result":{"carats_18":"26186764.58437153375022103622"}}""", now)
        assertEquals(BigDecimal("26186764.58437153375022103622"), gold.price)
        assertNull(gold.publishedAt)
        assertEquals(now, gold.retrievedAt)
        assertTrue(runCatching {
            parseQuote(MarketProvider.WALLEX, """{"result":{"carats_18":"0"}}""", now)
        }.isFailure)
    }

    @Test fun sessionRunsOnceConcurrentlyRetriesOnlyFailuresAndCancelsOnExit() = runBlocking {
        withTimeout(3_000) {
            val starts = MarketProvider.entries.associateWith { AtomicInteger() }
            val ready = CompletableDeferred<Unit>()
            val retryStarted = CompletableDeferred<Unit>()
            val cancelled = CompletableDeferred<Unit>()
            val session = MarketSession(this, fetch = { provider ->
                val attempt = starts.getValue(provider).incrementAndGet()
                if (starts.values.all { it.get() > 0 }) ready.complete(Unit)
                ready.await()
                if (provider == MarketProvider.NAVASAN) {
                    if (attempt > 1) retryStarted.complete(Unit)
                    try {
                        awaitCancellation()
                    } finally {
                        if (attempt > 1) cancelled.complete(Unit)
                    }
                }
                MarketQuote(BigDecimal.ONE, provider.label, now, now)
            }, timeoutMillis = 200, providers = MarketProvider.entries)
            try {
                session.quotes.first { map -> map.values.none { it == QuoteState.Loading } }
                assertEquals(QuoteState.Failed, session.quotes.value[MarketProvider.NAVASAN])
                assertTrue(session.quotes.value[MarketProvider.TGJU] is QuoteState.Ready)
                session.retry(MarketProvider.entries)
                session.retry(MarketProvider.entries)
                retryStarted.await()
                assertEquals(2, starts.getValue(MarketProvider.NAVASAN).get())
                assertEquals(1, starts.getValue(MarketProvider.TGJU).get())
                assertEquals(1, starts.getValue(MarketProvider.WALLEX).get())
            } finally {
                session.close()
            }
            cancelled.await()
        }
        Unit
    }
}
