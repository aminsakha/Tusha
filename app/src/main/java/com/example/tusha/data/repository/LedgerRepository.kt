package com.example.tusha.data.repository

import com.example.tusha.data.planning.MonthlyPlan

import android.content.Context
import androidx.room.withTransaction
import com.example.tusha.R
import com.example.tusha.data.local.*
import com.example.tusha.data.sms.*
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.map

data class Ledger(
    val accounts: List<BankAccount> = emptyList(),
    val tags: List<Tag> = emptyList(),
    val entries: List<LedgerEntry> = emptyList(),
    val transfers: List<TransferLink> = emptyList(),
    val merchants: Map<String, String> = emptyMap(),
) {
    val accountsById = accounts.associateBy { it.id }
    val tagsById = tags.associateBy { it.id }
    val transferred = transfers.flatMap { listOf(it.debitId, it.creditId) }.toSet()
    val pending = entries.filter { it.status == Review.PENDING }
    fun bank(entry: LedgerEntry) = accountsById[entry.accountId]?.bank ?: Bank.OTHER
    fun merchant(entry: LedgerEntry) = entry.merchant ?: merchants[entry.id].takeUnless { entry.edited }
    fun account(entry: LedgerEntry) = accountsById[entry.accountId]?.name ?: "حساب نامشخص"
}

data class EntryFields(
    val accountId: String,
    val direction: Direction,
    val amount: Long,
    val at: Long,
    val tagId: String?,
    val event: Event,
    val merchant: String?,
    val note: String? = null,
)

@Singleton
class LedgerRepository @Inject constructor(
    private val db: LedgerDb,
    @ApplicationContext context: Context,
) {
    val plans = db.plans().observe()
    suspend fun plan(cycle: Int) = db.plans().find(cycle)
    suspend fun savePlan(plan: MonthlyPlan) = db.plans().save(plan)
    internal val dao = db.ledger()
    private val defaultAccounts = listOf(
        BankAccount("1-main", context.getString(R.string.account_pasargad_main), Bank.PASARGAD),
        BankAccount("2-cheque", context.getString(R.string.account_pasargad_cheque), Bank.PASARGAD),
        BankAccount("3-wepod", context.getString(R.string.account_wepod), Bank.WEPOD),
        BankAccount("4-blu", context.getString(R.string.account_blu), Bank.BLU),
        BankAccount("5-cash", context.getString(R.string.account_cash), Bank.CASH),
    )

    val ledger = db.invalidationTracker.createFlow("BankAccount", "Tag", "postings", "TransferLink", "SmsInterpretation")
        .map {
            db.withTransaction {
                ensureDefaults()
                val entries = dao.entries()
                val merchants = dao.authorizations().associate { it.rawId to it.merchant }
                Ledger(dao.accounts(), dao.tags(), entries, dao.transfers(), entries.mapNotNull {
                    val merchant = merchants[it.authorizationId] ?: return@mapNotNull null
                    it.id to merchant
                }.toMap())
            }
        }

    suspend fun ingest(messages: List<RawSms>): List<String> = db.withTransaction {
        ensureDefaults()
        val accounts = dao.accounts().map(BankAccount::rule)
        val inserted = mutableListOf<String>()
        var added = false
        for (raw in messages) {
            if (!SmsEngine.isCandidate(raw.sender, raw.body)) continue
            val alreadyStored = dao.insertRaw(raw) == -1L
            if (alreadyStored && dao.interpretation(raw.id)?.version == SmsEngine.VERSION) continue
            val id = interpret(raw, accounts)
            if (id != null) inserted.add(id)
            added = true
        }
        if (added) reconcileAuthorizations()
        inserted
    }

    suspend fun reprocess(): Unit = db.withTransaction {
        ensureDefaults()
        reprocessMessages()
    }

    suspend fun review(id: String, decision: Review, tagId: String? = null): Boolean =
        db.withTransaction {
            val row = dao.entry(id) ?: return@withTransaction false
            if (row.status == decision || decision != Review.PENDING && row.status != Review.PENDING) return@withTransaction false
            if (decision == Review.CONFIRMED && (
                    row.needsVerification || row.amount == null || row.direction == null ||
                        row.accountId == null || row.occurredAt == null || tagId == null
                    )) return@withTransaction false
            if (decision == Review.CONFIRMED && dao.tags().none {
                    it.id == tagId && !it.archived && it.supports(row.direction)
                }) return@withTransaction false
            if (decision != Review.CONFIRMED) dao.unlink(id)
            dao.updateEntry(row.copy(status = decision, tagId = tagId ?: row.tagId))
            if (decision == Review.REJECTED || row.status == Review.REJECTED) reconcileAuthorizations()
            true
        }

    suspend fun saveEntry(id: String?, fields: EntryFields, confirm: Boolean): Unit = db.withTransaction {
        ensureDefaults()
        val existing = id?.let { requireNotNull(dao.entry(it)) }
        require(fields.amount > 0 && fields.at > 0 && dao.accounts().any { it.id == fields.accountId })
        require(fields.event in financialEvents)
        require(fields.tagId == null || dao.tags().any {
            it.id == fields.tagId && it.canAssign(fields.direction, existing)
        })
        require(!confirm || fields.tagId != null)
        require(!confirm || existing?.status != Review.REJECTED)
        val original = existing ?: LedgerEntry(
            id = UUID.randomUUID().toString(), accountId = null, direction = null, amount = null,
            occurredAt = null, receivedAt = System.currentTimeMillis(), event = Event.POSTING,
        )
        val materialChanged = original.accountId != fields.accountId || original.direction != fields.direction ||
            original.amount != fields.amount || original.occurredAt != fields.at || original.event != fields.event
        if (materialChanged) dao.unlink(original.id)
        val updated = original.copy(
            accountId = fields.accountId, direction = fields.direction, amount = fields.amount,
            occurredAt = fields.at, event = fields.event, tagId = fields.tagId,
            merchant = fields.merchant?.trim()?.takeIf(String::isNotEmpty),
            note = fields.note?.trim()?.takeIf(String::isNotEmpty),
            status = if (confirm) Review.CONFIRMED else original.status,
            edited = true, needsVerification = false,
            inferredYear = original.inferredYear && original.occurredAt == fields.at,
            balance = original.balance.takeUnless { materialChanged },
        )
        require(updated.status != Review.CONFIRMED || updated.tagId != null)
        if (existing == null) dao.insertEntry(updated) else dao.updateEntry(updated)
        reconcileAuthorizations()
    }

    suspend fun saveAccount(account: BankAccount): Unit = db.withTransaction {
        ensureDefaults()
        val name = account.name.trim()
        require(name.isNotEmpty() && name.length <= 60)
        val identifier = account.identifier?.let { normalizeBankText(it).trim().uppercase().ifBlank { null } }
        if (identifier != null) require(when (account.bank) {
            Bank.PASARGAD, Bank.WEPOD -> dottedAccountNumber.matches(identifier)
            Bank.BLU -> Regex("""IR[0-9]{24}""").matches(identifier)
            else -> false
        })
        val accounts = dao.accounts()
        val previous = accounts.firstOrNull { it.id == account.id }
        require(previous == null || previous.bank == account.bank)
        require(account.bank != Bank.BLU || accounts.none { it.bank == Bank.BLU && it.id != account.id })
        dao.upsertAccount(account.copy(name = name, identifier = identifier))
        if (identifier != previous?.identifier) reprocessMessages()
    }

    suspend fun saveTag(tag: Tag): Unit = db.withTransaction {
        ensureDefaults()
        val name = tag.name.trim()
        require(name.isNotEmpty() && name.length <= 40)
        val tags = dao.tags()
        require(tags.none {
            it.id != tag.id && !it.archived && !tag.archived && it.name == name &&
                (tag.direction == null || it.supports(tag.direction))
        })
        val previous = tags.firstOrNull { it.id == tag.id && it.direction == tag.direction }
        dao.upsertTag(tag.copy(name = name, favorite = tag.favorite && !tag.archived,
            displayOrder = previous?.displayOrder ?: Int.MAX_VALUE))
    }

    suspend fun archiveTag(id: String): Unit = db.withTransaction {
        val tag = dao.tags().firstOrNull { it.id == id && !it.archived } ?: return@withTransaction
        dao.upsertTag(tag.copy(archived = true, favorite = false))
    }

    suspend fun moveTag(id: String, targetId: String): Unit = db.withTransaction {
        val tags = dao.tags()
        val source = tags.firstOrNull { it.id == id } ?: return@withTransaction
        val group = tags.filter { it.direction == source.direction }.toMutableList()
        val targetIndex = group.indexOfFirst { it.id == targetId }
        if (targetIndex < 0 || id == targetId) return@withTransaction
        group.remove(source)
        group.add(targetIndex, source)
        group.forEachIndexed { index, tag ->
            if (tag.displayOrder != index) dao.setTagOrder(tag.id, index)
        }
    }

    suspend fun findOrCreateTag(name: String, direction: Direction): String = db.withTransaction {
        ensureDefaults()
        val trimmed = name.trim()
        require(trimmed.isNotEmpty() && trimmed.length <= 40)
        val matching = dao.tags().firstOrNull { !it.archived && it.supports(direction) && it.name == trimmed }
        if (matching != null) return@withTransaction matching.id

        val tag = Tag(UUID.randomUUID().toString(), trimmed, direction = direction)
        dao.upsertTag(tag)
        tag.id
    }

    suspend fun link(aId: String, bId: String): Unit = db.withTransaction {
        val a = requireNotNull(dao.entry(aId))
        val b = requireNotNull(dao.entry(bId))
        val accounts = dao.accounts().associateBy { it.id }
        require(a.status == Review.CONFIRMED && b.status == Review.CONFIRMED)
        require(Reconciliation.transferCandidate(a.posting(accounts[a.accountId]?.bank ?: Bank.OTHER),
            b.posting(accounts[b.accountId]?.bank ?: Bank.OTHER)))
        val entryIds = setOf(aId, bId)
        require(dao.transfers().none { it.debitId in entryIds || it.creditId in entryIds })
        val pair = if (a.direction == Direction.DEBIT) TransferLink(aId, bId) else TransferLink(bId, aId)
        dao.insertTransfer(pair)
    }

    suspend fun unlink(id: String) = db.withTransaction { dao.unlink(id) }

    suspend fun evidence(id: String): RawSms? = db.withTransaction { dao.entry(id)?.rawId?.let { dao.raw(it) } }

    suspend fun notificationEntry(rawId: String): Pair<LedgerEntry, BankAccount>? = db.withTransaction {
        val entry = dao.entryForRaw(rawId)?.takeIf {
            it.status == Review.PENDING && !it.needsVerification && !it.notificationSent
        } ?: return@withTransaction null
        val account = dao.accounts().firstOrNull { it.id == entry.accountId } ?: return@withTransaction null
        entry to account
    }

    suspend fun markNotified(id: String) = dao.markNotified(id)
    suspend fun isPending(id: String) = dao.entry(id)?.status == Review.PENDING

    suspend fun notificationTags(direction: Direction) =
        dao.tags().filter { !it.archived && it.supports(direction) }.take(2)

    private suspend fun ensureDefaults() {
        val tags = dao.tags()
        val missing = defaultTags.filter { preset ->
            tags.none { it.id == preset.id || it.name == preset.name && it.supports(preset.direction) }
        }
        if (missing.isNotEmpty()) dao.upsertTags(missing)

        val accounts = dao.accounts()
        if (accounts.isEmpty()) dao.upsertAccounts(defaultAccounts)
    }

    private suspend fun reprocessMessages() {
        val accounts = dao.accounts().map(BankAccount::rule)
        for (raw in dao.rawMessages()) interpret(raw, accounts)
        reconcileAuthorizations()
    }

    private suspend fun interpret(raw: RawSms, accounts: List<AccountRule>): String? {
        val parsed = SmsEngine.parse(raw.message(), accounts)
        dao.upsertInterpretation(SmsInterpretation(
            raw.id, parsed.bank, parsed.evidence, parsed.pattern, SmsEngine.VERSION, parsed.unit, parsed.occurredAt,
            parsed.amount, parsed.merchant, parsed.uncertainty.joinToString(",") { it.name },
        ))
        val existing = dao.entryForRaw(raw.id)
        if (existing?.let { it.status != Review.PENDING || it.edited } == true) return null
        if (parsed.evidence != Evidence.POSTED && parsed.evidence != Evidence.VERIFY) {
            if (existing != null) dao.updateEntry(existing.copy(needsVerification = true))
            return null
        }
        val row = LedgerEntry(
            id = existing?.id ?: UUID.randomUUID().toString(), rawId = raw.id, accountId = parsed.accountId,
            direction = parsed.direction, amount = parsed.amount, occurredAt = parsed.occurredAt,
            receivedAt = raw.receivedAt, balance = parsed.balance, event = parsed.event, tagId = existing?.tagId,
            needsVerification = parsed.evidence == Evidence.VERIFY,
            inferredYear = Uncertainty.INFERRED_YEAR in parsed.uncertainty,
            authorizationId = existing?.authorizationId,
            notificationSent = existing?.notificationSent ?: false,
        )
        if (existing == null) dao.insertEntry(row) else dao.updateEntry(row)
        return row.id.takeIf { existing == null }
    }

    private suspend fun reconcileAuthorizations() {
        val accounts = dao.accounts().associateBy { it.id }
        val allEntries = dao.entries()
        val entries = allEntries.filter { it.rawId != null && !it.needsVerification && it.status != Review.REJECTED }
        val authorizations = dao.authorizations().mapNotNull {
            Authorization(it.rawId, it.bank, null, it.amount ?: return@mapNotNull null,
                it.occurredAt ?: return@mapNotNull null, it.merchant)
        }
        val links = Reconciliation.authorizations(entries.map { it.posting(accounts[it.accountId]?.bank ?: Bank.OTHER) }, authorizations)
        val old = entries.mapNotNull { row -> row.authorizationId?.let { row.id to it } }.toMap()
        val proposed = links.mapValues { it.value.id }
        if (old == proposed && allEntries.none { it.status == Review.REJECTED && it.authorizationId != null }) return
        dao.clearAuthorizationLinks()
        proposed.forEach { (id, rawId) -> dao.linkAuthorization(id, rawId) }
    }

    companion object {
        val financialEvents = setOf(Event.POSTING, Event.PURCHASE, Event.POL, Event.LOAN, Event.SUBSIDY, Event.FEE)
        private val defaultTags = listOf(
            Tag("food", "خوراک", true), Tag("shopping", "خرید", true),
            Tag("transit", "رفت‌وآمد", true), Tag("fee", "کارمزد"), Tag("other", "سایر"),
            Tag("debit-health", "سلامت و درمان", direction = Direction.DEBIT),
            Tag("debit-home", "خانه و قبض‌ها", direction = Direction.DEBIT),
            Tag("debit-education", "آموزش", direction = Direction.DEBIT),
            Tag("debit-entertainment", "تفریح و اشتراک‌ها", direction = Direction.DEBIT),
            Tag("debit-gifts", "هدیه و کمک", direction = Direction.DEBIT),
            Tag("credit-salary", "حقوق و دستمزد", favorite = true, direction = Direction.CREDIT),
            Tag("credit-side-income", "درآمد جانبی", direction = Direction.CREDIT),
            Tag("credit-refund", "بازگشت وجه", favorite = true, direction = Direction.CREDIT),
            Tag("credit-repayment", "بازپرداخت شخصی", direction = Direction.CREDIT),
            Tag("credit-gift", "هدیه و کمک", direction = Direction.CREDIT),
            Tag("credit-interest", "سود بانکی", direction = Direction.CREDIT),
            Tag("credit-subsidy", "یارانه", direction = Direction.CREDIT),
            Tag("credit-other", "سایر واریزی‌ها", direction = Direction.CREDIT),
        )
    }
}
