package com.example.tusha.data

import com.example.tusha.data.finance.*
import com.example.tusha.data.sms.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class SmsEngineTest {
    private val day = LocalDate.of(2026, 3, 21)
    private val at = day.startMillis() + 10 * 3_600_000L
    private val accounts = listOf(
        AccountRule("main", Bank.PASARGAD, "123.4567.00000000.1"),
        AccountRule("wepod", Bank.WEPOD, "321.456.00000000.1"),
        AccountRule("blu", Bank.BLU, null)
    )

    private fun sms(sender: String, body: String, receipt: Long = at + 20_000) =
        SmsEngine.parse(Sms("fixture", sender, body, receipt, null), accounts)

    @Test fun transactionFromUnfamiliarSenderRequiresReview() {
        val sender = "NewBank"
        val signedPosting = "123.4567.00000000.1\n-2000\n01/01_10:00\nمانده: 5000"
        assertTrue(SmsEngine.isCandidate(sender, signedPosting))
        val parsed = sms(sender, signedPosting)
        assertEquals(Evidence.VERIFY, parsed.evidence)
        assertEquals("main", parsed.accountId)
        assertEquals(Direction.DEBIT, parsed.direction)
        assertEquals(at, parsed.occurredAt)

        val otherBank = "واریز به حساب\nمبلغ: 2000 تومان\nموجودی: 8000 تومان"
        assertTrue(SmsEngine.isCandidate(sender, otherBank))
        assertEquals(Evidence.VERIFY, sms(sender, otherBank).evidence)
        assertEquals(20_000L, sms(sender, otherBank).amount)

        assertFalse(SmsEngine.isCandidate(sender, "خرید 2000 تومان با تخفیف"))
        assertFalse(SmsEngine.isCandidate(sender, "رمز پویا: 1234\n$otherBank"))
    }

    @Test fun signedXmlShapeUsesExactAccountAndKeepsYearProvenance() {
        val debit = sms("B.Pasargad", "123.4567.00000000.1\r\n−۲٬۰۰۰\r\n۰۱/۰۱_۱۰:۰۰\r\nمانده: ٥,٠٠٠")
        assertEquals(Evidence.POSTED, debit.evidence)
        assertEquals("main", debit.accountId)
        assertEquals(Direction.DEBIT, debit.direction)
        assertEquals(2_000L, debit.amount)
        assertEquals(5_000L, debit.balance)
        assertEquals(at, debit.occurredAt)
        assertEquals(setOf(Uncertainty.INFERRED_YEAR), debit.uncertainty)
        val wepod = sms("+98500019000", "321.456.00000000.1\n+3000\n01/01_10:00\nمانده: 6000")
        assertEquals(Bank.WEPOD, wepod.bank)
        assertEquals(Direction.CREDIT, wepod.direction)
        val unknown = sms("B.Pasargad", "111.456.00000000.1\n+3000\n01/01_10:00\nمانده: 6000")
        assertEquals(Evidence.VERIFY, unknown.evidence)
        assertNull(unknown.accountId)
    }

    @Test fun pasargadSubsidyUsesItsExplicitCreditAndAbbreviatedYear() {
        val parsed = sms("+98500019000", "*بانک پاسارگاد*\nیارانه نقدی مرحله 100\nواریز به: 123.4567.00000000.1\n" +
            "مبلغ: 2,000 ریال\n05/01/01_10:00\nموجودی: 5,000 ریال")
        assertEquals(Evidence.POSTED, parsed.evidence)
        assertEquals(Event.SUBSIDY, parsed.event)
        assertEquals(Direction.CREDIT, parsed.direction)
        assertEquals(2_000L, parsed.amount)
        assertEquals(at, parsed.occurredAt)
        assertTrue(Uncertainty.INFERRED_YEAR in parsed.uncertainty)
    }

    @Test fun bluXmlDebitCreditTransferAndLoan() {
        val shapes = listOf(
            Triple("برداشت پول\nمشتری عزیز، 2,000 ریال از حساب شما پرید.", Direction.DEBIT, Event.POSTING),
            Triple("واریز پول\nمشتری عزیز، 2,000 ریال به حساب شما نشست.", Direction.CREDIT, Event.POSTING),
            Triple("انتقال پل\nمشتری عزیز، 2,000 ریال از حساب شما پرید.", Direction.DEBIT, Event.POL),
            Triple("بازپرداخت وام\nمشتری عزیز، 2,000 ریال از حساب شما بابت بازپرداخت بدهی وام خرد پرید.", Direction.DEBIT, Event.LOAN),
            Triple("مشتری عزیز 2,000 ریال بابت تسویه وام نقدی بلو، از حساب شما پرید.", Direction.DEBIT, Event.LOAN),
        )
        for ((body, direction, event) in shapes) {
            val parsed = sms("+989999987641", "بلو\n$body\nموجودی: 5,000 ریال\n10:00\n1405.01.01")
            assertEquals(Evidence.POSTED, parsed.evidence)
            assertEquals("blu", parsed.accountId)
            assertEquals(direction, parsed.direction)
            assertEquals(event, parsed.event)
            assertEquals(2_000L, parsed.amount)
            assertEquals(at, parsed.occurredAt)
        }
    }

    @Test fun bluDepositAcceptsAmountImmediatelyAfterGreetingComma() {
        val body = "بلو\n\nواریز پول\n\nمشتری عزیز،20,000,000 ریال به حساب شما نشست.\n\n" +
            "موجودی: 122,485,230 ریال\n\n۲۰:۱۱\n\n۱۴۰۵.۰۹.۰۹"
        val result = sms("+989999987641", body)
        assertEquals(Evidence.POSTED, result.evidence)
        assertEquals("blu", result.accountId)
        assertEquals(Direction.CREDIT, result.direction)
        assertEquals(20_000_000L, result.amount)
        assertEquals(122_485_230L, result.balance)
        assertEquals(requireNotNull(gregorian(1405, 9, 9)).startMillis() + (20 * 60 + 11) * 60_000L, result.occurredAt)
        assertEquals(Evidence.VERIFY, sms("NewSender", body).evidence)
    }

    @Test fun wepodInstallmentUsesReceiptTimeAndRequiresReview() {
        val body = "*بانکداري ديجيتالي پاسارگاد*\n\n" +
            "اقساط قرارداد 1234 - تسهیلات سازمانی به مبلغ 47,038,160 ریال از حساب دیجیتال با موفقیت پرداخت گردید.\n\n" +
            "\u00a0تعداد اقساط باقی مانده:4\n\n\u00a0تعداد اقساط معوق: 0"
        for (sender in listOf("B.Pasargad", "NewSender")) {
            assertTrue(SmsEngine.isCandidate(sender, body))
            val result = sms(sender, body)
            assertEquals(Evidence.VERIFY, result.evidence)
            assertEquals(Event.LOAN, result.event)
            assertEquals(Direction.DEBIT, result.direction)
            assertEquals("wepod", result.accountId)
            assertEquals(47_038_160L, result.amount)
            assertEquals(at + 20_000, result.occurredAt)
            assertNull(result.balance)
        }
        assertFalse(SmsEngine.isCandidate("NewSender", body.replace("پرداخت گردید", "پرداخت نشد")))
    }

    @Test fun authorizationCannotBecomePostingAndUnknownSenderNeverMatches() {
        val body = "بلو\nبفرمایید رمز پویا\nخرید\nفروشگاه نمونه\nمبلغ: 2000 ریال\nرمز: 000000\n10:00"
        val parsed = sms("+989999987641", body)
        assertEquals(Evidence.AUTHORIZATION, parsed.evidence)
        assertEquals("فروشگاه نمونه", parsed.merchant)
        assertEquals(Evidence.UNSUPPORTED, sms("+989999999999", body).evidence)
        assertEquals(Evidence.AUTHORIZATION, sms("+9820009000",
            "پاسارگاد\nخرید\nفروشگاه نمونه\nمبلغ: 2,000\nرمز: 00000\n10:00:00").evidence)
        assertEquals(Evidence.INFORMATION, sms("B.Pasargad", "ورود به موبایل بانک در تاریخ 1405/1/1-10:00 بانک پاسارگاد").evidence)
    }

    @Test fun malformedFieldsAndUnanchoredYearRequireReview() {
        val parsed = sms("B.Pasargad", "123.4567.00000000.1\n-2,00\n01/01_25:00\nمانده: 6000")
        assertEquals(Evidence.VERIFY, parsed.evidence)
        assertNull(parsed.amount)
        assertNull(parsed.occurredAt)
        val missingYear = sms("B.Pasargad", "123.4567.00000000.1\n-2000\n01/01_10:00\nمانده: 6000", at + 180_000_000)
        assertEquals(Evidence.VERIFY, missingYear.evidence)
        assertNull(missingYear.occurredAt)
    }

    @Test fun repeatedIdenticalRowsKeepDistinctProviderIdentity() {
        val first = providerSmsKey(1, "B.Pasargad", at, "sample")
        assertEquals(first, providerSmsKey(1, "b.pasargad", at, "sample"))
        assertNotEquals(first, providerSmsKey(2, "B.Pasargad", at, "sample"))
    }

    @Test fun matchingRejectsRepeatedPostingsAndDuplicateAuthorizationEvidence() {
        val debit = Posting("a", Bank.BLU, "blu", Direction.DEBIT, 1000, at, 5000, Event.POSTING)
        val auth = Authorization("otp", Bank.BLU, "blu", 1000, at - 1_000, "نمونه")
        assertEquals(auth, Reconciliation.authorizations(listOf(debit), listOf(auth))["a"])
        assertTrue(Reconciliation.authorizations(listOf(debit, debit.copy(id = "b")), listOf(auth)).isEmpty())
        assertTrue(Reconciliation.authorizations(listOf(debit), listOf(auth, auth.copy(id = "otp2"))).isEmpty())
    }

    @Test fun gapsAreEvidenceAndInternalTransferNeedsTwoDifferentAccounts() {
        val debit = Posting("a", Bank.BLU, "blu", Direction.DEBIT, 1000, at, 4900, Event.POL)
        val previous = debit.copy(id = "before", at = at - 100_000, balance = 6000)
        assertEquals("-100", Reconciliation.balanceGap(previous, debit).toString())
        val credit = debit.copy(id = "b", accountId = "main", direction = Direction.CREDIT, event = Event.POSTING)
        assertTrue(Reconciliation.transferCandidate(debit, credit))
        assertFalse(Reconciliation.transferCandidate(debit, credit.copy(amount = 999)))
        assertFalse(Reconciliation.transferCandidate(debit, credit.copy(accountId = "blu")))
        assertFalse(Reconciliation.transferCandidate(debit, credit.copy(event = Event.FEE)))
    }

    @Test fun officialNowruzAndEsfandLeapBoundary() {
        assertEquals(LocalDate.of(2025, 3, 20), gregorian(1403, 12, 30))
        assertEquals(LocalDate.of(2025, 3, 21), gregorian(1404, 1, 1))
        assertNull(gregorian(1404, 12, 30))
        assertEquals(LocalDate.of(2025, 3, 21), month(LocalDate.of(2025, 3, 20)).endExclusive)
    }

    @Test fun monetaryPrecisionAndJalaliBoundaries() {
        assertEquals("۱٬۲۳۴٫۵", toman(12_345))
        assertEquals(12_345L, parseToman("۱٬۲۳۴٫۵"))
        assertNull(parseToman("1.55"))
        assertNull(parseToman("922337203685477581"))
        assertEquals("۱۴۰۵/۰۱/۰۱", dateLabel(day))
        assertEquals(day, gregorian(1405, 1, 1))
        assertNull(gregorian(1405, 7, 31))
        assertEquals(day, month(day).start)
        assertEquals(LocalDate.of(2026, 4, 21), month(day).endExclusive)
        assertEquals(day, week(day).start)
        assertFalse(month(day).endMillis in month(day))
    }
}
