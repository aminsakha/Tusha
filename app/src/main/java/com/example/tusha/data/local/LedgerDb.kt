package com.example.tusha.data.local

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.tusha.data.planning.MonthlyPlan
import com.example.tusha.data.planning.PlanConverters
import com.example.tusha.data.planning.PlanDao
import com.example.tusha.data.sms.*
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonIgnoreUnknownKeys

@Serializable
@Entity(indices = [Index(value = ["identifier"], unique = true)])
data class BankAccount(@PrimaryKey val id: String, val name: String, val bank: Bank, val identifier: String? = null) {
    fun rule() = AccountRule(id, bank, identifier)
}

@Serializable
@Entity(indices = [Index("receivedAt")])
data class RawSms(
    @PrimaryKey val id: String,
    val sender: String,
    val body: String,
    val receivedAt: Long,
    val sentAt: Long?,
) {
    fun message() = Sms(id, sender, body, receivedAt, sentAt)
}

@Serializable
@Entity(foreignKeys = [ForeignKey(entity = RawSms::class, parentColumns = ["id"], childColumns = ["rawId"])])
data class SmsInterpretation(
    @PrimaryKey val rawId: String,
    val bank: Bank,
    val evidence: Evidence,
    val pattern: String?,
    val version: Int,
    val unit: UnitOfMoney?,
    val occurredAt: Long?,
    val amount: Long?,
    val merchant: String?,
    val uncertainty: String,
)

private val legacyTagDirections = mapOf(
    "food" to Direction.DEBIT, "shopping" to Direction.DEBIT, "transit" to Direction.DEBIT,
    "fee" to Direction.DEBIT, "other" to Direction.DEBIT, "income" to Direction.CREDIT,
)

@OptIn(ExperimentalSerializationApi::class)
@JsonIgnoreUnknownKeys
@Serializable
@Entity
data class Tag(
    @PrimaryKey val id: String,
    val name: String,
    val favorite: Boolean = false,
    val archived: Boolean = false,
    val direction: Direction? = legacyTagDirections[id],
    @ColumnInfo(defaultValue = "2147483647") val displayOrder: Int = Int.MAX_VALUE,
) {
    fun supports(direction: Direction?) = this.direction == null || this.direction == direction

    fun canAssign(direction: Direction?, existing: LedgerEntry?): Boolean {
        val retained = existing != null && existing.tagId == id && existing.direction == direction
        return (supports(direction) && (!archived || retained)) ||
            (retained && existing.status == Review.CONFIRMED)
    }

    fun isFavoriteFor(direction: Direction?) = favorite && !archived && supports(direction)
}

@Serializable
@Entity(
    tableName = "postings",
    foreignKeys = [
        ForeignKey(entity = BankAccount::class, parentColumns = ["id"], childColumns = ["accountId"]),
        ForeignKey(entity = Tag::class, parentColumns = ["id"], childColumns = ["tagId"]),
        ForeignKey(entity = RawSms::class, parentColumns = ["id"], childColumns = ["rawId"]),
        ForeignKey(entity = RawSms::class, parentColumns = ["id"], childColumns = ["authorizationId"]),
    ],
    indices = [
        Index("accountId"), Index("tagId"), Index(value = ["rawId"], unique = true),
        Index(value = ["authorizationId"], unique = true), Index(value = ["status", "occurredAt"]),
    ],
)
data class LedgerEntry(
    @PrimaryKey val id: String,
    val rawId: String? = null,
    val accountId: String?,
    val direction: Direction?,
    val amount: Long?,
    val occurredAt: Long?,
    val receivedAt: Long,
    val balance: Long? = null,
    val event: Event,
    val tagId: String? = null,
    val status: Review = Review.PENDING,
    val authorizationId: String? = null,
    val merchant: String? = null,
    val edited: Boolean = false,
    val needsVerification: Boolean = false,
    val inferredYear: Boolean = false,
    val notificationSent: Boolean = false,
    val note: String? = null,
) {
    val effectiveAt: Long get() = occurredAt ?: receivedAt
    fun posting(bank: Bank) = Posting(id, bank, accountId, direction, amount, occurredAt, balance, event)
}

@Serializable
@Entity(
    foreignKeys = [
        ForeignKey(entity = LedgerEntry::class, parentColumns = ["id"], childColumns = ["debitId"]),
        ForeignKey(entity = LedgerEntry::class, parentColumns = ["id"], childColumns = ["creditId"]),
    ],
    indices = [Index(value = ["creditId"], unique = true)],
)
data class TransferLink(@PrimaryKey val debitId: String, val creditId: String)

@Dao
interface LedgerDao {
    @Query("SELECT * FROM BankAccount ORDER BY id") suspend fun accounts(): List<BankAccount>
    @Query("""
        SELECT * FROM Tag ORDER BY direction IS NULL, displayOrder,
        id IN ('other', 'credit-other'), favorite DESC, name, id
    """)
    suspend fun tags(): List<Tag>
    @Query("UPDATE Tag SET displayOrder = :position WHERE id = :id")
    suspend fun setTagOrder(id: String, position: Int)
    @Query("SELECT * FROM postings ORDER BY COALESCE(occurredAt, receivedAt) DESC, id") suspend fun entries(): List<LedgerEntry>
    @Query("SELECT * FROM postings WHERE id = :id") suspend fun entry(id: String): LedgerEntry?
    @Query("SELECT * FROM postings WHERE rawId = :id") suspend fun entryForRaw(id: String): LedgerEntry?
    @Query("SELECT * FROM TransferLink") suspend fun transfers(): List<TransferLink>
    @Query("SELECT * FROM RawSms ORDER BY receivedAt, id") suspend fun rawMessages(): List<RawSms>
    @Query("SELECT * FROM RawSms WHERE id = :id") suspend fun raw(id: String): RawSms?
    @Query("SELECT * FROM SmsInterpretation") suspend fun interpretations(): List<SmsInterpretation>
    @Query("SELECT * FROM SmsInterpretation WHERE evidence = 'AUTHORIZATION' AND amount IS NOT NULL") suspend fun authorizations(): List<SmsInterpretation>
    @Query("SELECT * FROM SmsInterpretation WHERE rawId = :id") suspend fun interpretation(id: String): SmsInterpretation?

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertRaw(row: RawSms): Long
    @Insert suspend fun insertRaw(rows: List<RawSms>)
    @Insert suspend fun insertEntry(row: LedgerEntry)
    @Insert suspend fun insertEntries(rows: List<LedgerEntry>)
    @Insert suspend fun insertTransfers(rows: List<TransferLink>)
    @Insert suspend fun insertTransfer(row: TransferLink)
    @Update suspend fun updateEntry(row: LedgerEntry)
    @Upsert suspend fun upsertAccount(row: BankAccount)
    @Upsert suspend fun upsertAccounts(rows: List<BankAccount>)
    @Upsert suspend fun upsertTag(row: Tag)
    @Upsert suspend fun upsertTags(rows: List<Tag>)
    @Upsert suspend fun upsertInterpretation(row: SmsInterpretation)
    @Upsert suspend fun upsertInterpretations(rows: List<SmsInterpretation>)

    @Query("UPDATE postings SET authorizationId = NULL WHERE authorizationId IS NOT NULL")
    suspend fun clearAuthorizationLinks()

    @Query("UPDATE postings SET authorizationId = :rawId WHERE id = :entryId")
    suspend fun linkAuthorization(entryId: String, rawId: String)

    @Query("UPDATE postings SET notificationSent = 1 WHERE id = :id AND status = 'PENDING'")
    suspend fun markNotified(id: String)

    @Query("DELETE FROM TransferLink WHERE debitId = :id OR creditId = :id") suspend fun unlink(id: String)
    @Query("DELETE FROM BankAccount") suspend fun clearAccounts()
    @Query("DELETE FROM Tag") suspend fun clearTags()
}

@Database(
    entities = [BankAccount::class, Tag::class, RawSms::class, SmsInterpretation::class, LedgerEntry::class,
        TransferLink::class, MonthlyPlan::class],
    version = 7,
    exportSchema = true,
)
@TypeConverters(PlanConverters::class)
abstract class LedgerDb : RoomDatabase() {
    abstract fun ledger(): LedgerDao
    abstract fun plans(): PlanDao
}

val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE MonthlyPlan ADD COLUMN furthestStep INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE MonthlyPlan SET furthestStep = CASE WHEN completed IS NOT NULL THEN 3 ELSE step END")
    }
}

val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS MonthlyPlan (
                cycle INTEGER NOT NULL PRIMARY KEY, startsOn INTEGER NOT NULL, endsOn INTEGER NOT NULL,
                draft TEXT NOT NULL, step INTEGER NOT NULL, completed TEXT
            )
        """.trimIndent())
    }
}

val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE postings ADD COLUMN note TEXT")
    }
}

val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE Tag ADD COLUMN displayOrder INTEGER NOT NULL DEFAULT 2147483647")
    }
}

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE Tag ADD COLUMN direction TEXT")
        for ((id, direction) in legacyTagDirections) {
            db.execSQL("UPDATE Tag SET direction = ? WHERE id = ?", arrayOf(direction.name, id))
        }
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE Tag_new (
                id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, favorite INTEGER NOT NULL,
                archived INTEGER NOT NULL, direction TEXT
            )
        """.trimIndent())
        db.execSQL("INSERT INTO Tag_new SELECT id, name, favorite, archived, direction FROM Tag")

        // Preserve posting references while replacing the parent table on older SQLite versions.
        db.execSQL("CREATE TEMP TABLE posting_tags (id TEXT PRIMARY KEY, tagId TEXT NOT NULL)")
        db.execSQL("INSERT INTO posting_tags SELECT id, tagId FROM postings WHERE tagId IS NOT NULL")
        db.execSQL("UPDATE postings SET tagId = NULL WHERE tagId IS NOT NULL")
        db.execSQL("DROP TABLE Tag")
        db.execSQL("ALTER TABLE Tag_new RENAME TO Tag")
        db.execSQL("""
            UPDATE postings SET tagId = (SELECT tagId FROM posting_tags WHERE posting_tags.id = postings.id)
            WHERE id IN (SELECT id FROM posting_tags)
        """.trimIndent())
        db.execSQL("DROP TABLE posting_tags")
    }
}
