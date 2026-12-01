package com.example.tusha.data.repository

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.example.tusha.data.local.*
import com.example.tusha.data.finance.Tehran
import com.example.tusha.data.finance.dateLabel
import com.example.tusha.data.finance.localDate
import com.example.tusha.data.planning.MonthlyPlan
import java.time.Instant
import com.example.tusha.data.sms.*
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class Backup(
    val accounts: List<BankAccount>,
    val tags: List<Tag>,
    val entries: List<LedgerEntry>,
    val transfers: List<TransferLink>,
    val raw: List<RawSms>,
    val interpretations: List<SmsInterpretation>,
    val plans: List<MonthlyPlan> = emptyList(),
)

class BackupFiles @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: LedgerDb,
) {
    private val dao get() = db.ledger()
    private val magic = byteArrayOf(84, 85, 83, 72, 65, 1)
    private val limit = 32 * 1024 * 1024

    suspend fun export(uri: Uri, password: String) = withContext(Dispatchers.IO) {
        require(password.length >= 12)
        val snapshot = db.withTransaction {
            Backup(dao.accounts(), dao.tags(), dao.entries(), dao.transfers(), dao.rawMessages(), dao.interpretations(),
                db.plans().all())
        }
        val bytes = Json.encodeToString(snapshot).encodeToByteArray()
        require(bytes.size <= limit - 64)
        val random = SecureRandom()
        val salt = ByteArray(16).also(random::nextBytes)
        val nonce = ByteArray(12).also(random::nextBytes)
        val cipher = cipher(Cipher.ENCRYPT_MODE, password, salt, nonce)
        val ciphertext = cipher.doFinal(bytes)
        checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use {
            it.write(magic); it.write(salt); it.write(nonce); it.write(ciphertext)
        }
    }

    suspend fun exportCsv(uri: Uri) = withContext(Dispatchers.IO) {
        val snapshot = db.withTransaction {
            Ledger(dao.accounts(), dao.tags(), dao.entries(), dao.transfers())
        }
        checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).bufferedWriter(Charsets.UTF_8).use { writer ->
            writer.appendLine("jalali_date,tehran_datetime,account,direction,amount_irr,event,category,internal_transfer")
            for (entry in snapshot.entries.filter { it.status == Review.CONFIRMED }) {
                val at = requireNotNull(entry.occurredAt)
                val fields = listOf(
                    dateLabel(localDate(at)), Instant.ofEpochMilli(at).atZone(Tehran).toOffsetDateTime().toString(),
                    snapshot.account(entry), requireNotNull(entry.direction).name, requireNotNull(entry.amount).toString(),
                    entry.event.name, snapshot.tagsById[entry.tagId]?.name.orEmpty(), (entry.id in snapshot.transferred).toString(),
                )
                writer.appendLine(fields.joinToString(",") { cell ->
                    val safe = if (cell.trimStart().firstOrNull() in setOf('=', '+', '-', '@')) "'$cell" else cell
                    "\"${safe.replace("\"", "\"\"")}\""
                })
            }
        }
    }

    suspend fun restore(uri: Uri, password: String) = withContext(Dispatchers.IO) {
        val bytes = checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count == -1) break
                require(output.size() + count <= limit)
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
        val saltStart = magic.size
        val nonceStart = saltStart + 16
        val bodyStart = nonceStart + 12
        require(bytes.size > bodyStart + 16 && bytes.copyOfRange(0, saltStart).contentEquals(magic))
        val cipher = cipher(Cipher.DECRYPT_MODE, password, bytes.copyOfRange(saltStart, nonceStart),
            bytes.copyOfRange(nonceStart, bodyStart))
        val backup = Json.decodeFromString<Backup>(cipher.doFinal(bytes, bodyStart, bytes.size - bodyStart).decodeToString())
        validate(backup)
        db.withTransaction {
            require(dao.entries().isEmpty() && dao.rawMessages().isEmpty())
            dao.clearAccounts()
            dao.clearTags()
            dao.upsertAccounts(backup.accounts)
            dao.upsertTags(backup.tags)
            dao.insertRaw(backup.raw)
            dao.upsertInterpretations(backup.interpretations)
            dao.insertEntries(backup.entries)
            dao.insertTransfers(backup.transfers)
            val existingPlans = db.plans().all().map { it.cycle }.toSet()
            backup.plans.filterNot { it.cycle in existingPlans }.forEach { db.plans().save(it) }
        }
    }

    private fun validate(backup: Backup) {
        require(backup.plans.map { it.cycle }.toSet().size == backup.plans.size && backup.plans.all(MonthlyPlan::isValid))
        val accounts = backup.accounts.associateBy { it.id }
        val tags = backup.tags.associateBy { it.id }
        val raw = backup.raw.associateBy { it.id }
        val entries = backup.entries.associateBy { it.id }
        val interpreted = backup.interpretations.associateBy { it.rawId }
        require(accounts.size == backup.accounts.size && accounts.isNotEmpty())
        require(tags.size == backup.tags.size && tags.isNotEmpty())
        require(accounts.values.count { it.bank == Bank.BLU } <= 1)
        require(entries.size == backup.entries.size && raw.size == backup.raw.size)
        require(interpreted.size == backup.interpretations.size && interpreted.keys == raw.keys)
        for (entry in backup.entries) {
            require(entry.rawId == null || entry.rawId in raw)
            require(entry.authorizationId == null || interpreted[entry.authorizationId]?.evidence == Evidence.AUTHORIZATION)
            require(entry.tagId == null || entry.tagId in tags)
            require(entry.accountId == null || entry.accountId in accounts)
            require(entry.event in LedgerRepository.financialEvents)
            require(entry.amount == null || entry.amount > 0)
            require(entry.receivedAt > 0 && (entry.occurredAt == null || entry.occurredAt > 0))
            if (entry.status == Review.CONFIRMED) require(
                !entry.needsVerification && entry.accountId != null && entry.tagId != null &&
                    entry.direction != null && entry.amount != null && entry.occurredAt != null,
            )
        }
        val linked = mutableSetOf<String>()
        for (pair in backup.transfers) {
            val debit = requireNotNull(entries[pair.debitId])
            val credit = requireNotNull(entries[pair.creditId])
            require(linked.add(debit.id) && linked.add(credit.id))
            require(debit.status == Review.CONFIRMED && credit.status == Review.CONFIRMED)
            require(debit.direction == Direction.DEBIT && credit.direction == Direction.CREDIT)
            require(Reconciliation.transferCandidate(debit.posting(Bank.OTHER), credit.posting(Bank.OTHER)))
        }
    }

    private fun cipher(mode: Int, password: String, salt: ByteArray, nonce: ByteArray): Cipher {
        val spec = PBEKeySpec(password.toCharArray(), salt, 600_000, 256)
        val key = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
                updateAAD(magic)
            }
        } finally {
            key.fill(0)
        }
    }
}
