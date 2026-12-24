package org.example.balogserver.domain.statement.parser

import org.example.balogserver.domain.ledger.domain.TransactionCondition.Companion.normalize
import org.example.balogserver.domain.transaction.domain.Transaction.TransactionType
import java.math.BigDecimal
import java.security.MessageDigest
import java.time.DateTimeException
import java.time.LocalDate
import java.util.HexFormat

/** 파일 한 줄. line은 사람이 보는 줄 번호(1부터), amount는 늘 0보다 크다. */
data class StatementRow(
    val line: Int,
    val date: LocalDate,
    val time: String?,
    val title: String,
    val amount: Long,
    val type: TransactionType,
    val hint: String?,
    val approval: String?,
    val key: String,
    /** 상태 칸에 취소라고 적힌 줄 */
    val canceled: Boolean,
    /** 카드 파일의 마이너스 줄(앞 결제를 되돌린 기록) */
    val refund: Boolean,
)

data class SkippedLine(val line: Int, val reason: String)

data class ParsedStatement(val bank: Boolean, val rows: List<StatementRow>, val skipped: List<SkippedLine>)

object StatementParser {
    private const val MAX_TITLE = 255
    private val TOTAL_WORDS = listOf("합계", "소계", "총계", "총액", "총건수")
    private val DECLINED_WORDS = listOf("거절", "실패")
    private val NOT_CANCELED = setOf("n", "no", "-", "해당없음", "미취소", "취소아님")
    private val FULL_DATE = Regex("^(\\d{4})\\s*[-./년]\\s*(\\d{1,2})\\s*[-./월]\\s*(\\d{1,2})(?!\\d)")
    private val COMPACT_DATE = Regex("^(\\d{4})(\\d{2})(\\d{2})(?=\\D|\\d{4}(?:\\d{2})?$|$)")
    private val SHORT_YEAR_DATE = Regex("^(\\d{2})\\s*[-./]\\s*(\\d{1,2})\\s*[-./]\\s*(\\d{1,2})(?!\\d)")
    private val MONTH_DAY = Regex("^(\\d{1,2})\\s*[-./월]\\s*(\\d{1,2})\\s*일?(?!\\d)")
    private val TIME = Regex("(\\d{1,2}):(\\d{2})(?::(\\d{2}))?")
    private val NUMBER = Regex("[+-]?\\d+(?:\\.\\d+)?")

    fun parse(table: StatementTable, columns: StatementColumns, today: LocalDate): ParsedStatement {
        val bank = columns.withdrawal != null || columns.deposit != null || columns.direction != null || columns.balance != null
        val signature = StatementColumns.signature(table.rows[columns.headerRow])
        val seen = HashMap<String, Int>()
        val rows = ArrayList<StatementRow>()
        val skipped = ArrayList<SkippedLine>()

        for (index in columns.headerRow + 1 until table.rows.size) {
            val cells = table.rows[index]
            val line = index + 1
            fun cell(column: Int?) = column?.let(cells::getOrNull)?.takeIf(String::isNotEmpty)
            if (cells.all(String::isEmpty) || cells == table.rows[columns.headerRow]) continue

            val date = cell(columns.date)?.let { parseDate(it, today) }
            if (date == null) {
                // 합계 줄, 제목 아랫줄, 안내문은 거래가 아니다. 금액까지 있는 줄만 못 읽었다고 알린다.
                val total = cells.any { text -> TOTAL_WORDS.any { normalize(text).startsWith(it) } }
                val hasAmount = listOf(columns.amount, columns.withdrawal, columns.deposit).any { column -> cell(column)?.let(::parseAmount)?.signum()?.let { it != 0 } == true }
                if (!total && hasAmount) skipped.add(SkippedLine(line, "날짜를 못 읽음"))
                continue
            }
            if (date > today.plusDays(1)) { skipped.add(SkippedLine(line, "날짜가 오늘보다 뒤임")); continue }

            val signed = signedAmount(columns, ::cell)
            if (signed == null) { skipped.add(SkippedLine(line, "금액을 못 읽음")); continue }
            if (signed.signum() == 0) { skipped.add(SkippedLine(line, "금액이 0원")); continue }
            val won = runCatching { signed.abs().longValueExact() }.getOrNull()
            if (won == null) { skipped.add(SkippedLine(line, "원 단위 금액이 아님(해외 결제일 수 있음)")); continue }

            val status = cell(columns.status)?.let(::normalize)
            if (status != null && DECLINED_WORDS.any(status::contains)) { skipped.add(SkippedLine(line, "승인되지 않은 결제")); continue }
            val refund = !bank && signed.signum() < 0
            val canceledPart = cell(columns.canceledAmount)?.let(::parseAmount)?.abs()?.let { runCatching { it.longValueExact() }.getOrNull() } ?: 0L
            val canceled = !refund && (canceledPart >= won || status != null && status !in NOT_CANCELED && "취소" in status && canceledPart == 0L)
            val title = (cell(columns.title) ?: cell(columns.titleFallback) ?: "이름 없음").take(MAX_TITLE)
            val time = (columns.time?.let(::cell) ?: cell(columns.date))?.let(::parseTime)
            val approval = cell(columns.approval)
            val type = if (bank && signed.signum() > 0) TransactionType.INCOME else TransactionType.EXPENSE

            // 같은 파일을 다시 올리거나 기간이 겹쳐도 같은 값이 나온다. 똑같은 줄이 둘이면 몇 번째인지로 가른다.
            val identity = listOf(signature, date, time, normalize(title), signed.toPlainString(), approval, cell(columns.card)).joinToString("|")
            val occurrence = seen.getOrDefault(identity, 0) + 1
            seen[identity] = occurrence
            // 승인번호까지 같은 줄은 한 결제가 할부 회차마다 다시 나온 것이다.
            if (occurrence > 1 && approval != null) { skipped.add(SkippedLine(line, "위와 같은 결제(승인번호가 같음)")); continue }
            rows.add(
                StatementRow(
                    line = line,
                    date = date,
                    time = time,
                    title = title,
                    amount = if (canceled || refund) won else won - canceledPart,
                    type = type,
                    hint = cell(columns.hint),
                    approval = approval,
                    key = "stmt:" + sha256("$identity|$occurrence"),
                    canceled = canceled,
                    refund = refund,
                ),
            )
        }
        return ParsedStatement(bank, rows, skipped)
    }

    /** 은행은 들어온 돈이 +, 카드는 쓴 돈이 +(파일에 적힌 부호 그대로). */
    private fun signedAmount(columns: StatementColumns, cell: (Int?) -> String?): BigDecimal? {
        if (columns.amount == null) {
            val out = cell(columns.withdrawal)?.let { parseAmount(it) ?: return null } ?: BigDecimal.ZERO
            val into = cell(columns.deposit)?.let { parseAmount(it) ?: return null } ?: BigDecimal.ZERO
            return into.abs() - out.abs()
        }
        val amount = cell(columns.amount)?.let(::parseAmount) ?: return null
        val direction = cell(columns.direction) ?: return amount
        return when {
            "출금" in direction -> amount.abs().negate()
            "입금" in direction -> amount.abs()
            else -> amount
        }
    }

    fun parseAmount(text: String): BigDecimal? {
        val compact = normalize(text).replace(",", "").replace("원", "").replace("₩", "").replace("krw", "")
        val negative = compact.startsWith("(") && compact.endsWith(")") || compact.startsWith("△") || compact.startsWith("▲") || compact.startsWith("−")
        val digits = compact.trim('(', ')', '△', '▲', '−')
        if (digits.isEmpty() || digits == "-") return BigDecimal.ZERO
        if (!NUMBER.matches(digits)) return null
        return BigDecimal(digits).let { if (negative) it.abs().negate() else it }
    }

    fun parseDate(text: String, today: LocalDate): LocalDate? = try {
        fun of(match: MatchResult, century: Int = 0) = match.groupValues.let { LocalDate.of(century + it[1].toInt(), it[2].toInt(), it[3].toInt()) }
        FULL_DATE.find(text)?.let { of(it) }
            ?: COMPACT_DATE.find(text)?.let { of(it) }
            ?: SHORT_YEAR_DATE.find(text)?.let { of(it, 2000) }
            ?: MONTH_DAY.find(text)?.groupValues?.let { (_, month, day) ->
                // 연도가 없으면 오늘까지 가운데 가장 가까운 해로 본다.
                LocalDate.of(today.year, month.toInt(), day.toInt()).let { if (it > today.plusDays(1)) it.minusYears(1) else it }
            }
    } catch (_: DateTimeException) {
        null
    }

    private fun parseTime(text: String): String? {
        val match = TIME.find(text)?.groupValues ?: return null
        val value = "${match[1].padStart(2, '0')}:${match[2]}:${match[3].ifEmpty { "00" }}"
        return value.takeIf { it != "00:00:00" }
    }

    private fun sha256(text: String) = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.toByteArray()))
}
