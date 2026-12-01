package com.example.tusha.data.planning

import androidx.room.Dao
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.TypeConverter
import androidx.room.Upsert
import com.example.tusha.R
import com.example.tusha.data.finance.Tehran
import com.example.tusha.data.finance.jalali
import com.example.tusha.data.finance.toGregorianDate
import ir.amirroid.jalalidate.date.JalaliDateTime
import java.math.BigInteger
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
enum class Provider(val title: String, val logo: Int) {
    @SerialName("snapp_pay") SNAPP_PAY("اسنپ‌پی", R.drawable.commitment_snapp_pay),
    @SerialName("digi_pay") DIGI_PAY("دیجی‌پی", R.drawable.commitment_digi_pay),
    @SerialName("mellat_loan") MELLAT_LOAN("وام بانک ملت", R.drawable.commitment_mellat),
    @SerialName("tapsi_pay") TAPSI_PAY("تپسی‌پی", R.drawable.commitment_tapsi_pay),
    @SerialName("BLU") BLU("وام بلوبانک", R.drawable.commitment_blu),
    @SerialName("WEPOD") WEPOD("وام ویپاد", R.drawable.commitment_wepod),
    @SerialName("charity") CHARITY("خیریه", R.drawable.ic_charity),

    // Keep the stored ID for plans that already contain a Pasargad commitment.
    @SerialName("PASARGAD") PASARGAD("بانک پاسارگاد", R.drawable.bank_pasargad),
}

@Serializable
data class Commitment(val amount: Long, val paid: Boolean = false, val skipped: Boolean = false)

@Serializable
data class PlanValues(
    val initial: Long? = null,
    val commitments: Map<Provider, Commitment> = emptyMap(),
    val savings: Long = 0,
) {
    val total: BigInteger get() = commitments.values.fold(BigInteger.ZERO) { sum, it ->
        sum + it.amount.toBigInteger()
    }
    private val balanceAfterCommitments: BigInteger get() = (initial ?: 0L).toBigInteger() - total
    val available: Long get() = balanceAfterCommitments.max(BigInteger.ZERO).toLong()
    val shortfall: BigInteger get() = balanceAfterCommitments.negate().max(BigInteger.ZERO)
    val spending: Long get() = available - savings.coerceIn(0, available)

    fun isValid(): Boolean = (initial == null || initial >= 0) &&
        commitments.values.all { if (it.skipped) it.amount == 0L && !it.paid else it.amount > 0 } &&
        savings in 0..available
}

data class PlanningCycle(val id: Int, val start: LocalDate, val end: LocalDate)

fun planningCycle(today: LocalDate, day: Int = 10): PlanningCycle {
    require(day in 1..31)
    fun start(month: JalaliDateTime) = month.toGregorianDate().plusDays(day - 1L)
        .coerceAtMost(month.plusMonths(1).toGregorianDate().minusDays(1))
    val first = jalali(today).copyJalali(day = 1)
    val period = if (today < start(first)) first.minusMonths(1) else first
    return PlanningCycle(
        period.jalaliYear * 100 + period.jalaliMonth,
        start(period),
        start(period.plusMonths(1)),
    )
}

fun reminderTime(now: Instant, day: Int, hour: Int): Instant {
    val cycle = planningCycle(now.atZone(Tehran).toLocalDate(), day)
    val at = cycle.start.atTime(hour, 0).atZone(Tehran).toInstant()
    return if (now < at) at else cycle.end.atTime(hour, 0).atZone(Tehran).toInstant()
}

@Serializable
@Entity
data class MonthlyPlan(
    @PrimaryKey val cycle: Int,
    val startsOn: Long,
    val endsOn: Long,
    val draft: PlanValues,
    val step: Int = 0,
    val completed: PlanValues? = null,
    @ColumnInfo(defaultValue = "0") val furthestStep: Int = if (completed != null) 3 else step,
) {
    fun daily(today: LocalDate, values: PlanValues): Long {
        val days = ChronoUnit.DAYS.between(
            today.coerceAtLeast(LocalDate.ofEpochDay(startsOn)), LocalDate.ofEpochDay(endsOn),
        )
        return if (days > 0) values.spending / days else 0L
    }

    fun isValid(): Boolean {
        if (startsOn !in -200_000L..200_000L) return false
        val period = planningCycle(LocalDate.ofEpochDay(startsOn))
        return period.id == cycle && period.start.toEpochDay() == startsOn && period.end.toEpochDay() == endsOn &&
            step in 0..3 && furthestStep in step..3 && draft.isValid() && (step < 2 || draft.initial != null) &&
            (completed == null || completed.isValid() && completed.initial != null)
    }
}

class PlanConverters {
    @TypeConverter fun encode(values: PlanValues?): String? = values?.let { Json.encodeToString(it) }
    @TypeConverter fun decode(value: String?): PlanValues? = value?.let { Json.decodeFromString(it) }
}

@Dao
interface PlanDao {
    @Query("SELECT * FROM MonthlyPlan ORDER BY cycle DESC") fun observe(): Flow<List<MonthlyPlan>>
    @Query("SELECT * FROM MonthlyPlan ORDER BY cycle DESC") suspend fun all(): List<MonthlyPlan>
    @Query("SELECT * FROM MonthlyPlan WHERE cycle = :cycle") suspend fun find(cycle: Int): MonthlyPlan?
    @Upsert suspend fun save(plan: MonthlyPlan)
}
