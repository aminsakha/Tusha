package com.example.tusha.data.sms

import com.example.tusha.data.finance.Tehran
import com.example.tusha.data.finance.gregorian
import com.example.tusha.data.finance.jalali
import com.example.tusha.data.finance.latinDigits
import com.example.tusha.data.finance.localDate
import com.example.tusha.data.finance.parseToman
import java.time.Instant
import java.time.LocalTime
import java.util.Locale
import kotlin.math.abs

enum class Bank { PASARGAD, WEPOD, BLU, CASH, OTHER }
enum class Direction { DEBIT, CREDIT }
enum class Event { POSTING, PURCHASE, POL, LOAN, SUBSIDY, FEE, AUTHORIZATION, INFORMATION, UNKNOWN }
enum class Review { PENDING, CONFIRMED, REJECTED }
enum class Evidence { POSTED, VERIFY, AUTHORIZATION, INFORMATION, UNSUPPORTED, DUPLICATE }
enum class UnitOfMoney { IRR, TOMAN }
enum class Uncertainty { ACCOUNT, AMOUNT, DATE, INFERRED_YEAR, BALANCE }

data class Sms(val key: String, val sender: String, val body: String, val receivedAt: Long, val sentAt: Long?)
data class AccountRule(val id: String, val bank: Bank, val identifier: String?)
data class ParsedSms(
    val evidence: Evidence,
    val event: Event,
    val bank: Bank,
    val accountId: String? = null,
    val direction: Direction? = null,
    val amount: Long? = null,
    val unit: UnitOfMoney? = null,
    val occurredAt: Long? = null,
    val balance: Long? = null,
    val merchant: String? = null,
    val pattern: String? = null,
    val uncertainty: Set<Uncertainty> = emptySet(),
)

private const val PASARGAD_ALIAS = "b.pasargad"
private const val PASARGAD_NUMBER = "+98500019000"
private const val PASARGAD_OTP = "+9820009000"
private const val BLU_NUMBER = "+989999987641"
private val bankSenders = setOf(PASARGAD_ALIAS, PASARGAD_NUMBER, PASARGAD_OTP, BLU_NUMBER)
private val senderSeparators = Regex("[\\s\\-]")
private val directionMarkers = Regex("[\u200E\u200F\u202A-\u202E\u2066-\u2069\uFEFF]")
private val bankTextSpaces = Regex("[\\p{Zs}\\t\u200C]+")

fun normalizeSender(sender: String): String {
    val clean = latinDigits(sender).replace(senderSeparators, "").lowercase(Locale.ROOT)
    return when {
        clean.startsWith("0098") -> "+" + clean.drop(2)
        clean.startsWith("98") -> "+" + clean
        clean.startsWith("0") && clean.drop(1).all { it.isDigit() } -> "+98" + clean.drop(1)
        else -> clean
    }
}

fun isBankSender(sender: String): Boolean =
    normalizeSender(sender) in bankSenders

fun normalizeBankText(text: String): String = latinDigits(text)
    .replace("\r\n", "\n").replace('\r', '\n')
    .replace('ي', 'ی').replace('ى', 'ی').replace('ك', 'ک')
    .replace('−', '-').replace('–', '-').replace('٬', ',')
    .replace(directionMarkers, "")
    .replace(bankTextSpaces, " ")

internal val dottedAccountNumber = Regex("""[0-9]{3}\.[0-9]{3,4}\.[0-9]{8}\.[0-9]""")
private val grouping = Regex("""(?:[0-9]+|[0-9]{1,3}(?:,[0-9]{3})+)""")
private val money = Regex("""([0-9][0-9,٫.]*)(?:\s*(ریال|تومان))?""")
private val signed = Regex("""([+-])\s*(.*)""")
private val dateParts = Regex("""(?:(\d{4}|\d{2})[/\.])?(\d{1,2})[/\.](\d{1,2})""")
private val timeParts = Regex("""(\d{1,2}):(\d{1,2})(?::(\d{2}))?""")
private val bluAmount = Regex("""(?:^|(?<=[\s،]))[0-9][0-9,٫.]*\s*(?:ریال|تومان)(?=\s|[،.]|$)""")
private val wepodInstallment = Regex(
    """اقساط قرارداد \d+\s*-\s*.+? به مبلغ (.+) از حساب دیجیتال با موفقیت پرداخت گردید\.?""",
)
private val postingLabel = Regex("""^(برداشت|خرید|واریز)(?=\s|[:：]|$)""")
private val verificationLabel = Regex("""(?:رمز (?:دوم|پویا|یکبار)|کد (?:ورود|تأیید|تایید|اعتبارسنجی|شناسایی))""")

private data class Detection(val bank: Bank, val accountId: String?)
private enum class Layout { SIGNED, SUBSIDY, BLU, BLU_SETTLEMENT, OTP, INFO, UNKNOWN }
private data class Match(val layout: Layout, val event: Event, val direction: Direction? = null)
private data class Money(val irr: Long, val unit: UnitOfMoney)
private data class Timestamp(val millis: Long?, val inferredYear: Boolean = false)

object SmsEngine {
    const val VERSION = 3

    fun isCandidate(sender: String, body: String): Boolean =
        isBankSender(sender) || bodyLines(body).let {
            installmentAmount(it) != null || unverifiedPosting(it, emptyList(), 0L) != null
        }

    fun parse(sms: Sms, accounts: List<AccountRule>): ParsedSms {
        val sender = normalizeSender(sms.sender)
        val lines = bodyLines(sms.body)
        if (sender != PASARGAD_OTP && sender != BLU_NUMBER) {
            installmentAmount(lines)?.let { amount ->
                val account = accounts.singleOrNull { it.bank == Bank.WEPOD }
                return ParsedSms(
                    Evidence.VERIFY, Event.LOAN, Bank.WEPOD, account?.id, Direction.DEBIT,
                    amount = amount.irr, unit = amount.unit, occurredAt = sms.receivedAt,
                    pattern = "wepod_installment",
                    uncertainty = buildSet {
                        add(Uncertainty.DATE)
                        if (account == null) add(Uncertainty.ACCOUNT)
                    },
                )
            }
        }
        val detection = detect(sender, lines, accounts)
            ?: return unverifiedPosting(lines, accounts, sms.receivedAt) ?: ParsedSms(Evidence.UNSUPPORTED, Event.UNKNOWN, Bank.OTHER)
        val match = match(sender, lines)
        if (match.layout == Layout.UNKNOWN) unverifiedPosting(lines, accounts, sms.receivedAt)?.let { return it }
        val fields = extract(sms.receivedAt, detection, match, lines)
        return decide(match, fields)
    }

    private fun bodyLines(body: String) =
        normalizeBankText(body).lineSequence().map(String::trim).filter(String::isNotEmpty).toList()

    private fun installmentAmount(lines: List<String>): Money? {
        if (lines.firstOrNull()?.trim('*', ' ') != "بانکداری دیجیتالی پاسارگاد") return null
        val amount = lines.getOrNull(1)?.let(wepodInstallment::matchEntire)?.groupValues?.get(1)
        return readMoney(amount)
    }

    private fun unverifiedPosting(lines: List<String>, accounts: List<AccountRule>, receivedAt: Long): ParsedSms? {
        if (lines.any { verificationLabel.containsMatchIn(it) || it.startsWith("رمز:") }) return null
        val bankSender = if (lines.firstOrNull() == "بلو") BLU_NUMBER else PASARGAD_ALIAS
        val template = match(bankSender, lines)
        val detection = detect(bankSender, lines, accounts)
        if (template.direction != null && detection != null) {
            val posting = extract(receivedAt, detection, template, lines)
            if (posting.amount != null && posting.balance != null) {
                return posting.copy(evidence = Evidence.VERIFY)
            }
        }

        val postingLine = lines.singleOrNull { postingLabel.containsMatchIn(it) } ?: return null
        if (field(lines, "مانده") == null && field(lines, "موجودی") == null &&
            "از حساب" !in postingLine && "به حساب" !in postingLine
        ) return null
        val label = postingLabel.find(postingLine)?.value ?: return null
        val amount = readMoney(field(lines, "مبلغ")) ?: bluAmount.findAll(postingLine).singleOrNull()
            ?.value?.let { readMoney(it) } ?: return null
        val direction = if (label == "واریز") Direction.CREDIT else Direction.DEBIT
        return ParsedSms(Evidence.VERIFY, Event.POSTING, Bank.OTHER, direction = direction,
            amount = amount.irr, unit = amount.unit, pattern = "unverified")
    }

    private fun detect(sender: String, lines: List<String>, accounts: List<AccountRule>): Detection? = when (sender) {
        BLU_NUMBER -> Detection(Bank.BLU, accounts.singleOrNull { it.bank == Bank.BLU }?.id)
        PASARGAD_ALIAS, PASARGAD_NUMBER, PASARGAD_OTP -> {
            val identifier = lines.firstOrNull()?.takeIf(dottedAccountNumber::matches)
                ?: lines.firstOrNull { it.startsWith("واریز به:") }
                    ?.substringAfter(':')?.trim()?.takeIf(dottedAccountNumber::matches)
            val account = accounts.singleOrNull {
                identifier != null && it.identifier == identifier && (it.bank == Bank.PASARGAD || it.bank == Bank.WEPOD)
            }
            Detection(account?.bank ?: Bank.PASARGAD, account?.id)
        }
        else -> null
    }

    private fun match(sender: String, lines: List<String>): Match {
        val head = lines.firstOrNull().orEmpty()
        val title = lines.getOrNull(1).orEmpty()
        if (sender == BLU_NUMBER) {
            if (head != "بلو") return Match(Layout.UNKNOWN, Event.UNKNOWN)
            return when {
                title == "بفرمایید رمز پویا" || title == "کد ورود به بلو" -> Match(Layout.OTP, Event.AUTHORIZATION)
                title == "برداشت پول" -> Match(Layout.BLU, Event.POSTING, Direction.DEBIT)
                title == "واریز پول" -> Match(Layout.BLU, Event.POSTING, Direction.CREDIT)
                title == "انتقال پل" -> Match(Layout.BLU, Event.POL, Direction.DEBIT)
                title == "بازپرداخت وام" -> Match(Layout.BLU, Event.LOAN, Direction.DEBIT)
                title.contains("بابت تسویه وام نقدی بلو") -> Match(Layout.BLU_SETTLEMENT, Event.LOAN, Direction.DEBIT)
                lines.any { it.startsWith("موجودی:") } -> Match(Layout.UNKNOWN, Event.UNKNOWN)
                else -> Match(Layout.INFO, Event.INFORMATION)
            }
        }
        if (sender == PASARGAD_OTP || lines.any {
                it.startsWith("رمز دوم") || it.startsWith("کد شناسایی:") ||
                    it.startsWith("کد اعتبارسنجی:") || it.startsWith("رمز:")
            }) return Match(Layout.OTP, Event.AUTHORIZATION)
        if (dottedAccountNumber.matches(head)) {
            val sign = signed.matchEntire(title)?.groupValues?.get(1)
            val direction = when (sign) {
                "+" -> Direction.CREDIT
                "-" -> Direction.DEBIT
                else -> null
            }
            return Match(Layout.SIGNED, Event.POSTING, direction)
        }
        if (head == "*بانک پاسارگاد*" && title.startsWith("یارانه نقدی مرحله ")) {
            return Match(Layout.SUBSIDY, Event.SUBSIDY, Direction.CREDIT)
        }
        if (head.startsWith("ورود ") || head.startsWith("وضعیت شناسایی")) return Match(Layout.INFO, Event.INFORMATION)
        return Match(Layout.UNKNOWN, Event.UNKNOWN)
    }

    private fun extract(receivedAt: Long, detection: Detection, match: Match, lines: List<String>): ParsedSms {
        val base = ParsedSms(Evidence.UNSUPPORTED, match.event, detection.bank, detection.accountId, match.direction)
        if (match.layout == Layout.OTP) {
            val purchase = lines.indexOf("خرید")
            val merchant = lines.getOrNull(purchase + 1)?.takeIf {
                purchase >= 0 && !it.startsWith("مبلغ:") && !it.startsWith("رمز:") && it.length <= 80
            }
            val amount = readMoney(field(lines, "مبلغ"), if (detection.bank == Bank.BLU) null else UnitOfMoney.IRR)
            return base.copy(
                direction = if (amount == null) null else Direction.DEBIT,
                amount = amount?.irr, unit = amount?.unit, merchant = merchant,
                occurredAt = receivedAt, pattern = "authorization"
            )
        }
        val amount: Money?
        val balance: Money?
        val timestamp: Timestamp
        val shapeValid: Boolean
        when (match.layout) {
            Layout.SIGNED -> {
                amount = readMoney(lines.getOrNull(1)?.let(signed::matchEntire)?.groupValues?.get(2), UnitOfMoney.IRR)
                balance = readMoney(field(lines, "مانده"), UnitOfMoney.IRR, allowZero = true)
                timestamp = splitTimestamp(lines.getOrNull(2), receivedAt)
                shapeValid = lines.size == 4 && lines.last().startsWith("مانده:")
            }
            Layout.SUBSIDY -> {
                amount = readMoney(field(lines, "مبلغ"))
                balance = readMoney(field(lines, "موجودی"), allowZero = true)
                timestamp = splitTimestamp(lines.getOrNull(4), receivedAt)
                shapeValid = lines.size == 6 && lines[2].startsWith("واریز به:")
            }
            Layout.BLU, Layout.BLU_SETTLEMENT -> {
                val index = if (match.layout == Layout.BLU) 2 else 1
                val statement = lines.getOrNull(index).orEmpty()
                val correctDirection = when (match.direction) {
                    Direction.DEBIT -> statement.contains("از حساب شما") && statement.endsWith("پرید.")
                    Direction.CREDIT -> statement.endsWith("به حساب شما نشست.")
                    null -> false
                }
                amount = if (correctDirection) bluAmount.findAll(statement).singleOrNull()?.value
                    ?.let { readMoney(it) } else null
                balance = readMoney(field(lines, "موجودی"), allowZero = true)
                timestamp = readTimestamp(lines.getOrNull(index + 3), lines.getOrNull(index + 2), receivedAt)
                shapeValid = lines.size == index + 4 && lines.getOrNull(index + 1)?.startsWith("موجودی:") == true
            }
            else -> return base
        }
        return base.copy(
            amount = amount?.irr,
            unit = amount?.unit,
            occurredAt = timestamp.millis,
            balance = balance?.irr,
            pattern = match.layout.name.lowercase(Locale.ROOT),
            uncertainty = buildSet {
                if (detection.accountId == null) add(Uncertainty.ACCOUNT)
                if (amount == null || !shapeValid) add(Uncertainty.AMOUNT)
                if (timestamp.millis == null) add(Uncertainty.DATE)
                if (timestamp.inferredYear) add(Uncertainty.INFERRED_YEAR)
                if (balance == null) add(Uncertainty.BALANCE)
            },
        )
    }

    private fun decide(match: Match, fields: ParsedSms): ParsedSms {
        val evidence = when (match.layout) {
            Layout.OTP -> Evidence.AUTHORIZATION
            Layout.INFO -> Evidence.INFORMATION
            Layout.UNKNOWN -> Evidence.UNSUPPORTED
            else -> if (fields.uncertainty.any { it != Uncertainty.INFERRED_YEAR }) Evidence.VERIFY else Evidence.POSTED
        }
        return fields.copy(evidence = evidence)
    }

    private fun field(lines: List<String>, name: String): String? = lines
        .filter { it.substringBefore(':').trim() == name && ':' in it }
        .singleOrNull()?.substringAfter(':')?.trim()

    private fun readMoney(value: String?, fallback: UnitOfMoney? = null, allowZero: Boolean = false): Money? {
        val parts = value?.let { money.matchEntire(it.trim()) }?.groupValues ?: return null
        val unit = when (parts[2]) {
            "ریال" -> UnitOfMoney.IRR
            "تومان" -> UnitOfMoney.TOMAN
            else -> fallback ?: return null
        }
        val irr = if (unit == UnitOfMoney.TOMAN) {
            parseToman(parts[1]) ?: 0L.takeIf { allowZero && parts[1] in setOf("0", "0٫0", "0.0") }
        } else {
            parts[1].takeIf(grouping::matches)?.replace(",", "")?.toLongOrNull()
        } ?: return null
        return Money(irr, unit).takeIf { irr > 0 || allowZero && irr == 0L }
    }

    private fun splitTimestamp(text: String?, anchor: Long): Timestamp {
        val parts = text?.split('_')?.takeIf { it.size == 2 } ?: return Timestamp(null)
        return readTimestamp(parts[0], parts[1], anchor)
    }

    private fun readTimestamp(date: String?, time: String?, anchor: Long): Timestamp {
        val d = date?.let(dateParts::matchEntire)?.groupValues ?: return Timestamp(null)
        val t = time?.let(timeParts::matchEntire)?.groupValues ?: return Timestamp(null)
        val clock = runCatching { LocalTime.of(t[1].toInt(), t[2].toInt(), t[3].toIntOrNull() ?: 0) }
            .getOrNull() ?: return Timestamp(null)
        val full = d[1].length == 4
        val anchorYear = jalali(localDate(anchor)).jalaliYear
        val years = if (full) listOf(d[1].toInt()) else (anchorYear - 1..anchorYear + 1).filter {
            d[1].isEmpty() || it % 100 == d[1].toInt()
        }
        val options = years.mapNotNull { year ->
            val day = gregorian(year, d[2].toInt(), d[3].toInt()) ?: return@mapNotNull null
            val local = day.atTime(clock)
            val offset = Tehran.rules.getValidOffsets(local).singleOrNull() ?: return@mapNotNull null
            val instant = local.toInstant(offset)
            instant.toEpochMilli().takeIf {
                full || abs(Instant.ofEpochMilli(anchor).epochSecond - instant.epochSecond) <= 86_400
            }
        }
        return Timestamp(options.singleOrNull(), !full && options.size == 1)
    }
}
