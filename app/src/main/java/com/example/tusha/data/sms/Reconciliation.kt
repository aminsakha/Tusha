package com.example.tusha.data.sms

import java.math.BigInteger
import kotlin.math.abs

data class Posting(
    val id: String,
    val bank: Bank,
    val accountId: String?,
    val direction: Direction?,
    val amount: Long?,
    val at: Long?,
    val balance: Long?,
    val event: Event,
)

data class Authorization(val id: String, val bank: Bank, val accountId: String?, val amount: Long, val at: Long, val merchant: String?)

object Reconciliation {
    fun authorizations(postings: List<Posting>, authorizations: List<Authorization>): Map<String, Authorization> {
        val candidates = mutableMapOf<String, MutableList<Authorization>>()
        val uses = mutableMapOf<String, Int>()
        val postingEvents = setOf(Event.POSTING, Event.PURCHASE)
        val byAmount = authorizations.groupBy { it.bank to it.amount }
        for (posting in postings) {
            if (posting.direction != Direction.DEBIT || posting.event !in postingEvents ||
                posting.at == null || posting.accountId == null || posting.amount == null
            ) continue
            val compatible = byAmount[posting.bank to posting.amount].orEmpty().filter {
                (it.accountId == null || it.accountId == posting.accountId) &&
                    posting.at - it.at in -59_999L..180_000L
            }
            if (compatible.isEmpty()) continue
            candidates.getOrPut(posting.id, ::mutableListOf).addAll(compatible)
            compatible.forEach { uses[it.id] = (uses[it.id] ?: 0) + 1 }
        }
        return candidates.mapNotNull { (id, options) ->
            options.singleOrNull()?.takeIf { uses[it.id] == 1 && !it.merchant.isNullOrBlank() }?.let { id to it }
        }.toMap()
    }

    fun balanceGap(previous: Posting, next: Posting): BigInteger? {
        if (previous.accountId == null || previous.accountId != next.accountId || previous.balance == null ||
            next.balance == null || next.amount == null || next.direction == null ||
            previous.at == null || next.at == null || next.at <= previous.at
        ) return null
        val movement = BigInteger.valueOf(next.amount).let { if (next.direction == Direction.DEBIT) -it else it }
        return BigInteger.valueOf(next.balance) - BigInteger.valueOf(previous.balance) - movement
    }

    private val transferEvents = setOf(Event.POL, Event.POSTING)

    fun transferCandidate(a: Posting, b: Posting): Boolean =
        a.id != b.id && a.accountId != null && b.accountId != null && a.accountId != b.accountId &&
            a.direction != null && b.direction != null && a.direction != b.direction &&
            a.amount != null && a.amount > 0 && a.amount == b.amount &&
            a.at != null && b.at != null &&
            a.event in transferEvents && b.event in transferEvents &&
            abs(a.at - b.at) <= if (a.event == Event.POL || b.event == Event.POL) 600_000 else 120_000
}
