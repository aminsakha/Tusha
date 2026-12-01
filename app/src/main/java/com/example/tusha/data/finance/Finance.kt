package com.example.tusha.data.finance

import ir.amirroid.jalalidate.algorithm.defaults.KhayyamAlgorithm
import ir.amirroid.jalalidate.date.JalaliDateTime
import ir.amirroid.jalalidate.format
import kotlinx.datetime.LocalDateTime as KotlinDateTime
import java.math.BigInteger
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.Locale

val Tehran: ZoneId = ZoneId.of("Asia/Tehran")

fun latinDigits(value: String): String = value.map { char ->
    val digit = char.digitToIntOrNull()
    if (digit == null) char else '0' + digit
}.joinToString("")

fun String.persianDigits(): String = map { if (it in '0'..'9') '۰' + (it - '0') else it }.joinToString("")

private val tomanInput = Regex("""(?:[0-9]+|[0-9]{1,3}(?:[٬,][0-9]{3})+)(?:\.[0-9])?""")

fun toman(irr: Long): String = toman(BigInteger.valueOf(irr))

fun toman(irr: BigInteger): String {
    val (whole, fraction) = irr.abs().divideAndRemainder(BigInteger.TEN)
    val digits = whole.toString().reversed().chunked(3).joinToString("٬").reversed()
    return (if (irr.signum() < 0) "−" else "") + digits.persianDigits() +
        if (fraction.signum() == 0) "" else "٫${fraction.toString().persianDigits()}"
}

fun parseToman(text: String): Long? {
    val normalized = latinDigits(text.trim()).replace("٫", ".")
    if (!tomanInput.matches(normalized)) return null
    return runCatching {
        normalized.replace("٬", "").replace(",", "").toBigDecimal().movePointRight(1)
            .longValueExact().takeIf { it > 0 }
    }.getOrNull()
}

fun jalali(date: LocalDate): JalaliDateTime = JalaliDateTime.fromGregorian(
    KotlinDateTime(date.year, date.monthValue, date.dayOfMonth, 0, 0), KhayyamAlgorithm
)

internal fun JalaliDateTime.toGregorianDate(): LocalDate =
    LocalDate.of(gregorianYear, gregorianMonth, gregorianDay)

fun gregorian(year: Int, month: Int, day: Int): LocalDate? {
    if (year !in 1200..1600 || month !in 1..12 || day !in 1..31) return null
    return runCatching {
        val date = JalaliDateTime(year, month, day, algorithm = KhayyamAlgorithm)
        val result = date.toGregorianDate()
        val check = jalali(result)
        result.takeIf { check.jalaliYear == year && check.jalaliMonth == month && check.jalaliDay == day }
    }.getOrNull()
}

fun localDate(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(Tehran).toLocalDate()
fun LocalDate.startMillis(): Long = atStartOfDay(Tehran).toInstant().toEpochMilli()

fun dateLabel(date: LocalDate): String = jalali(date).format { byUnicodePattern("yyyy/MM/dd") }.persianDigits()

fun dateTimeLabel(millis: Long): String {
    val local = LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), Tehran)
    return dateLabel(local.toLocalDate()) + " · " +
        String.format(Locale.ROOT, "%02d:%02d", local.hour, local.minute).persianDigits()
}

data class DateWindow(val start: LocalDate, val endExclusive: LocalDate) {
    init { require(start < endExclusive) }
    val startMillis: Long get() = start.startMillis()
    val endMillis: Long get() = endExclusive.startMillis()
    operator fun contains(millis: Long): Boolean = millis >= startMillis && millis < endMillis
}

fun week(date: LocalDate): DateWindow {
    val start = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.SATURDAY))
    return DateWindow(start, start.plusWeeks(1))
}

fun salaryPeriod(today: LocalDate): DateWindow {
    val payday = 10
    val current = jalali(today)
    val startMonth = if (current.jalaliDay < payday) {
        jalali(today.minusDays(current.jalaliDay.toLong()))
    } else current
    val start = startMonth.copyJalali(day = payday)
    return DateWindow(start.toGregorianDate(), today.plusDays(1))
}

fun month(date: LocalDate): DateWindow {
    val start = jalali(date).copyJalali(day = 1)
    return DateWindow(start.toGregorianDate(), start.plusMonths(1).toGregorianDate())
}
