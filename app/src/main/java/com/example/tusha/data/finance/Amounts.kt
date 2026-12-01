package com.example.tusha.data.finance

import java.math.BigInteger

fun normalizeAmount(input: String): String =
    latinDigits(input).replace(",", "").replace("٬", "").replace('٫', '.').trim()

fun parseWholeToman(value: String): Long? =
    normalizeAmount(value).takeIf { it.isNotEmpty() && it.all { char -> char in '0'..'9' } }?.toLongOrNull()

fun groupedToman(amount: Long): String = groupedToman(amount.toBigInteger())

fun groupedToman(amount: BigInteger): String =
    (if (amount.signum() < 0) "−" else "") +
        amount.abs().toString().reversed().chunked(3).joinToString(",").reversed().persianDigits()

private val units = listOf("صفر", "یک", "دو", "سه", "چهار", "پنج", "شش", "هفت", "هشت", "نه", "ده",
    "یازده", "دوازده", "سیزده", "چهارده", "پانزده", "شانزده", "هفده", "هجده", "نوزده")
private val tens = listOf("", "", "بیست", "سی", "چهل", "پنجاه", "شصت", "هفتاد", "هشتاد", "نود")
private val hundreds = listOf("", "صد", "دویست", "سیصد", "چهارصد", "پانصد", "ششصد", "هفتصد", "هشتصد", "نهصد")
private val scales = listOf("", "هزار", "میلیون", "میلیارد", "تریلیون", "کوادریلیون", "کوینتیلیون")

internal fun amountWords(whole: Long, tenth: Int = 0): String {
    val spoken = whole.toString().reversed().chunked(3).mapIndexedNotNull { scale, reversed ->
        val part = reversed.reversed().toInt()
        if (part == 0) null else listOf(
            hundreds[part / 100],
            tens[part / 10 % 10].takeIf { part % 100 >= 20 }.orEmpty(),
            units[if (part % 100 >= 20) part % 10 else part % 100].takeUnless {
                part % 100 == 0 || part % 100 >= 20 && part % 10 == 0
            }.orEmpty(),
        ).filter(String::isNotEmpty).joinToString(" و ") + scales[scale].let { if (it.isEmpty()) "" else " $it" }
    }.asReversed().joinToString(" و ").ifEmpty { units[0] }
    return spoken + (if (tenth == 0) "" else " و ${units[tenth]} دهم") + " تومان"
}

internal fun amountDisplay(value: String): String {
    if (!value.matches(Regex("[0-9]+(?:\\.[0-9]*)?"))) return value
    val whole = value.substringBefore('.')
    return whole.reversed().chunked(3).joinToString(",").reversed() + value.drop(whole.length)
}

internal fun amountOffsets(value: String, displayed: String): Pair<IntArray, IntArray> {
    val forward = IntArray(value.length + 1)
    val reverse = IntArray(displayed.length + 1)
    var raw = 0
    displayed.forEachIndexed { index, char ->
        if (char != ',') {
            raw++
            forward[raw] = index + 1
        }
        reverse[index + 1] = raw
    }
    return forward to reverse
}
