package com.example.tusha.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.tusha.data.local.*
import com.example.tusha.data.planning.*
import com.example.tusha.data.preferences.SettingsStore
import com.example.tusha.data.preferences.tushaPreferences
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlanningPersistenceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext

    @Test fun upgradeFromEveryPreviousVersionKeepsExistingRows() = runBlocking {
        for (oldVersion in 1..6) {
            val name = "migration-${UUID.randomUUID()}.db"
            val path = context.getDatabasePath(name)
            path.parentFile?.mkdirs()
            try {
                SQLiteDatabase.openOrCreateDatabase(path, null).use { old ->
                    val schema = instrumentation.context.assets
                        .open("com.example.tusha.data.local.LedgerDb/$oldVersion.json")
                        .bufferedReader().use { Json.parseToJsonElement(it.readText()).jsonObject }
                        .getValue("database").jsonObject
                    for (entity in schema.getValue("entities").jsonArray.map { it.jsonObject }) {
                        val table = entity.getValue("tableName").jsonPrimitive.content
                        fun create(sql: JsonElement) = old.execSQL(sql.jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                        create(entity.getValue("createSql"))
                        entity["indices"]?.jsonArray?.forEach { create(it.jsonObject.getValue("createSql")) }
                    }
                    schema.getValue("setupQueries").jsonArray.forEach { old.execSQL(it.jsonPrimitive.content) }
                    old.execSQL("INSERT INTO BankAccount (id, name, bank) VALUES ('account', 'Existing', 'BLU')")
                    val tagFields = mutableListOf("id", "name", "favorite", "archived")
                    val tagValues = mutableListOf<Any>("food", "Category", 1, 0)
                    if (oldVersion < 3) {
                        tagFields += "essentiality"
                        tagValues += "UNSPECIFIED"
                    }
                    if (oldVersion >= 2) {
                        tagFields += "direction"
                        tagValues += "DEBIT"
                    }
                    if (oldVersion >= 4) {
                        tagFields += "displayOrder"
                        tagValues += 4
                    }
                    old.execSQL("INSERT INTO Tag (${tagFields.joinToString()}) VALUES (${tagValues.joinToString { "?" }})",
                        tagValues.toTypedArray())
                    old.execSQL("INSERT INTO RawSms (id, sender, body, receivedAt) VALUES ('sms', 'Example', 'Existing body', 1)")
                    old.execSQL("""INSERT INTO postings (id, rawId, accountId, direction, amount, receivedAt, event, tagId,
                        status, merchant, edited, needsVerification, inferredYear, notificationSent)
                        VALUES ('posting', 'sms', 'account', 'DEBIT', 12345, 1, 'POSTING', 'food', 'CONFIRMED', 'Merchant', 1, 0, 0, 1)""")
                    if (oldVersion >= 5) old.execSQL("UPDATE postings SET note = 'Existing note'")
                    if (oldVersion == 6) {
                        for ((date, step) in listOf(LocalDate.of(2026, 11, 12) to 0, LocalDate.of(2026, 12, 12) to 2)) {
                            val period = planningCycle(date)
                            val values = """{"initial":1000,"savings":200}"""
                            old.execSQL("INSERT INTO MonthlyPlan (cycle, startsOn, endsOn, draft, step, completed) VALUES (?, ?, ?, ?, ?, ?)",
                                arrayOf<Any?>(period.id, period.start.toEpochDay(), period.end.toEpochDay(), values, step,
                                    values.takeIf { step == 0 }))
                        }
                    }
                    old.version = oldVersion
                }
                val upgraded = Room.databaseBuilder(context, LedgerDb::class.java, name)
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                    .build()
                try {
                    val entry = upgraded.ledger().entries().single()
                    assertEquals(12345L, entry.amount)
                    assertEquals("Merchant", entry.merchant)
                    assertEquals("food", entry.tagId)
                    assertEquals("account", entry.accountId)
                    assertEquals(if (oldVersion >= 5) "Existing note" else null, entry.note)
                    assertEquals("Existing body", upgraded.ledger().rawMessages().single().body)
                    assertEquals(if (oldVersion >= 4) 4 else Int.MAX_VALUE, upgraded.ledger().tags().single().displayOrder)
                    assertEquals("DEBIT", upgraded.ledger().tags().single().direction?.name)
                    val plans = upgraded.plans().all()
                    if (oldVersion == 6) {
                        assertEquals(listOf(2, 0), plans.map { it.step })
                        assertEquals(listOf(2, 3), plans.map { it.furthestStep })
                        assertEquals(listOf(200L, 200L), plans.map { it.draft.savings })
                        assertNull(plans.first().completed)
                        assertEquals(1_000L, plans.last().completed?.initial)
                    } else assertTrue(plans.isEmpty())
                } finally {
                    upgraded.close()
                }
            } finally {
                context.deleteDatabase(name)
            }
        }
    }

    @Test fun freshInstallRetainsDraftConfirmedSnapshotAndHistoryWithoutDuplicateCycles() = runBlocking {
        val fresh = Room.inMemoryDatabaseBuilder(context, LedgerDb::class.java).build()
        try {
            val dao = fresh.plans()
            val old = planningCycle(LocalDate.of(2026, 9, 15))
            val current = planningCycle(LocalDate.of(2026, 12, 1))
            val original = PlanValues(1000L, mapOf(Provider.WEPOD to Commitment(200, true)), savings = 200)
            val revised = original.copy(savings = 400)
            dao.save(MonthlyPlan(old.id, old.start.toEpochDay(), old.end.toEpochDay(), original, completed = original))
            val row = MonthlyPlan(current.id, current.start.toEpochDay(), current.end.toEpochDay(), original, step = 2)
            dao.save(row)
            assertEquals(row, dao.find(current.id))
            dao.save(row.copy(completed = original))
            dao.save(row.copy(draft = revised, completed = original))
            assertEquals(original, dao.find(current.id)?.completed)
            assertEquals(revised, dao.find(current.id)?.draft)
            dao.save(row.copy(draft = revised, completed = revised, step = 0, furthestStep = 3))
            assertEquals(listOf(current.id, old.id), dao.all().map { it.cycle })
            assertEquals(revised, dao.find(current.id)?.completed)
            assertEquals(3, dao.find(current.id)?.furthestStep)
            assertTrue(dao.find(current.id)?.draft?.commitments?.get(Provider.WEPOD)?.paid == true)
        } finally {
            fresh.close()
        }
    }

    @Test fun reminderClaimIsAtomicAndSettingsPreserveExistingFields() = runBlocking {
        val store = SettingsStore(context)
        val before = store.settings.first()
        val lastAlert = intPreferencesKey("last_planning_alert")
        val beforeClaim = context.tushaPreferences.data.first()[lastAlert]
        try {
            store.configurePlanning(!before.planningReminder, 22, 17)
            val after = store.settings.first()
            assertEquals(before.copy(planningReminder = !before.planningReminder, planningDay = 22, planningHour = 17), after)
            val claims = coroutineScope {
                context.tushaPreferences.edit { it.remove(lastAlert) }
                val cycle = planningCycle(LocalDate.now()).id
                val first = async { store.claimPlanningAlert(cycle) }
                val second = async { store.claimPlanningAlert(cycle) }
                listOf(first.await(), second.await())
            }
            assertEquals(1, claims.count { it })
        } finally {
            store.configurePlanning(before.planningReminder, before.planningDay, before.planningHour)
            context.tushaPreferences.edit {
                if (beforeClaim == null) it.remove(lastAlert) else it[lastAlert] = beforeClaim
            }
        }
    }
}
