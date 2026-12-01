package com.example.tusha.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.tusha.data.finance.startMillis
import com.example.tusha.data.local.BankAccount
import com.example.tusha.data.local.LedgerDb
import com.example.tusha.data.local.RawSms
import com.example.tusha.data.repository.EntryFields
import com.example.tusha.data.repository.LedgerRepository
import com.example.tusha.data.sms.Bank
import com.example.tusha.data.sms.Direction
import com.example.tusha.data.sms.Event
import com.example.tusha.data.sms.Review
import com.example.tusha.data.sms.providerSmsKey
import java.time.LocalDate
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LedgerPersistenceTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: LedgerDb
    private lateinit var ledger: LedgerRepository
    private val at = LocalDate.of(2026, 3, 21).startMillis() + 36_000_000
    private val account = BankAccount("1-main", "حساب نمونه", Bank.PASARGAD, "123.4567.00000000.1")
    private val sender = "B.Pasargad"
    private val body = "${account.identifier}\n-2000\n01/01_10:00\nمانده: 5000"

    @Before fun setup() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(context, LedgerDb::class.java).build()
        ledger = LedgerRepository(db, context)
        ledger.saveAccount(account)
    }

    @After fun close() = db.close()

    private fun raw(row: Long) = RawSms(providerSmsKey(row, sender, at, body), sender, body, at, at)

    @Test fun concurrentImportsAreIdempotentAndDistinctDeliveriesSurvive() = runBlocking {
        coroutineScope {
            val one = async { ledger.ingest(listOf(raw(1), raw(2))) }
            val two = async { ledger.ingest(listOf(raw(1))) }
            one.await()
            two.await()
        }
        val rows = ledger.ledger.first().entries
        assertEquals(2, rows.size)
        assertEquals(2, rows.map { it.rawId }.distinct().size)
        assertTrue(rows.all { it.status == Review.PENDING })
    }

    @Test fun invalidApprovalLeavesPostingUntouched() = runBlocking {
        val id = ledger.ingest(listOf(raw(1))).single()
        assertFalse(ledger.review(id, Review.CONFIRMED, "missing"))
        assertEquals(Review.PENDING, ledger.ledger.first().entries.single().status)
        assertNull(ledger.ledger.first().entries.single().tagId)
        assertTrue(ledger.review(id, Review.CONFIRMED, "food"))
        val approved = ledger.ledger.first().entries.single()
        assertEquals(Review.CONFIRMED, approved.status)
        assertEquals("food", approved.tagId)
    }

    @Test fun configuringAnAccountReprocessesStoredMessages() = runBlocking {
        val dao = db.ledger()
        val wepod = dao.accounts().single { it.id == "3-wepod" }
        val identifier = "345.678.00000000.3"
        assertNull(wepod.identifier)
        dao.insertRaw(raw(1).copy(body = "$identifier\n-2000\n01/01_10:00\nمانده: 5000"))
        ledger.saveAccount(wepod.copy(identifier = identifier))
        val posting = ledger.ledger.first().pending.single()
        assertEquals(wepod.id, posting.accountId)
        assertFalse(posting.needsVerification)
    }

    @Test fun depositApprovalRequiresACompatibleCategory() = runBlocking {
        val fields = EntryFields(account.id, Direction.CREDIT, 2_000L, at, null, Event.POSTING, null)
        ledger.saveEntry(null, fields, confirm = false)
        val posting = ledger.ledger.first().pending.single()

        assertEquals(setOf("credit-salary", "credit-refund"),
            ledger.notificationTags(Direction.CREDIT).map { it.id }.toSet())
        assertFalse(ledger.review(posting.id, Review.CONFIRMED, "food"))
        assertTrue(runCatching {
            ledger.saveEntry(posting.id, fields.copy(tagId = "food"), confirm = true)
        }.isFailure)
        assertEquals(Review.PENDING, ledger.ledger.first().entries.single().status)
        val first = ledger.notificationTags(Direction.CREDIT).first()
        val custom = ledger.findOrCreateTag("واریز آزمایشی", Direction.CREDIT)
        ledger.moveTag(custom, first.id)
        assertEquals(custom, ledger.notificationTags(Direction.CREDIT).first().id)
        assertEquals(custom, ledger.ledger.first().tags.first { it.direction == Direction.CREDIT }.id)
        assertTrue(ledger.review(posting.id, Review.CONFIRMED, custom))
        assertEquals(custom, ledger.ledger.first().entries.single().tagId)
    }

    @Test fun parserReprocessingPreservesConfirmedAndRejectedDecisions() = runBlocking {
        val (confirmed, rejected) = ledger.ingest(listOf(raw(1), raw(2)))
        assertTrue(ledger.review(confirmed, Review.CONFIRMED, "food"))
        assertTrue(ledger.review(rejected, Review.REJECTED))
        ledger.saveAccount(account.copy(identifier = "123.4567.00000001.1"))
        ledger.reprocess()
        assertTrue(ledger.ingest(listOf(raw(1), raw(2))).isEmpty())
        val entries = ledger.ledger.first().entries.associateBy { it.id }
        assertEquals(Review.CONFIRMED, entries.getValue(confirmed).status)
        assertEquals("food", entries.getValue(confirmed).tagId)
        assertEquals(Review.REJECTED, entries.getValue(rejected).status)
        assertEquals(body, ledger.evidence(confirmed)?.body)
    }

    @Test fun transactionNoteIsIndependentOfMerchantAndCanBeCleared() = runBlocking {
        val id = ledger.ingest(listOf(raw(1))).single()
        val fields = EntryFields(account.id, Direction.DEBIT, 2_000L, at, "food", Event.POSTING,
            merchant = "فروشگاه", note = "  خرید برای سفر  ")
        ledger.saveEntry(id, fields, confirm = true)
        ledger.reprocess()

        val saved = ledger.ledger.first().entries.single()
        assertEquals(Review.CONFIRMED, saved.status)
        assertEquals("food", saved.tagId)
        assertEquals("فروشگاه", saved.merchant)
        assertEquals("خرید برای سفر", saved.note)

        ledger.saveEntry(id, fields.copy(note = " "), confirm = false)
        val cleared = ledger.ledger.first().entries.single()
        assertNull(cleared.note)
        assertEquals(saved.merchant, cleared.merchant)
    }
}
