package org.example.balogserver.domain.statement.parser

import org.example.balogserver.domain.ledger.domain.TransactionCondition.Companion.normalize
import java.security.MessageDigest
import java.util.HexFormat

/** 어느 열이 무엇인지. 번호는 0부터이고 headerRow 바로 아랫줄부터 거래다. */
data class StatementColumns(
    val headerRow: Int,
    val date: Int,
    val title: Int,
    val amount: Int? = null,
    val withdrawal: Int? = null,
    val deposit: Int? = null,
    val direction: Int? = null,
    val status: Int? = null,
    val time: Int? = null,
    val titleFallback: Int? = null,
    val canceledAmount: Int? = null,
    val approval: Int? = null,
    val card: Int? = null,
    val hint: Int? = null,
    val balance: Int? = null,
) {
    fun isValidFor(table: StatementTable): Boolean {
        val width = table.rows.maxOf { it.size }
        val indexes = listOfNotNull(date, title, amount, withdrawal, deposit, direction, status, time, titleFallback, canceledAmount, approval, card, hint, balance)
        return headerRow in table.rows.indices && indexes.all { it in 0 until width } && (amount != null || withdrawal != null || deposit != null)
    }

    companion object {
        private const val HEADER_AREA = 40
        private val PARENTHESES = Regex("[(\\[（].*?[)\\]）]")
        private val SYMBOLS = Regex("[^0-9a-z가-힣]")

        // 앞에 적은 이름일수록 먼저 고른다.
        private val DATE = names("이용일시 거래일시 승인일시 사용일시 결제일시 이용일자 거래일자 승인일자 사용일자 이용일 거래일 승인일 사용일 매출일자 매출일 거래날짜 이용날짜 날짜 일자 일시 date")
        private val TIME = names("이용시간 거래시간 승인시간 이용시각 거래시각 승인시각 시간 시각 time")
        private val TITLE = names("이용가맹점명 이용가맹점 가맹점명 가맹점 이용하신곳 이용처 사용처 거래처명 거래처 상호명 상호 내용 거래내용 이용내용 이용내역 기재내용 받는분보낸분 보낸분받는분 의뢰인수취인 의뢰인 통장표시내용 거래기록사항 적요 description merchant")
        private val AMOUNT = names("이용금액 승인금액 사용금액 거래금액 매출금액 국내이용금액 원화이용금액 원화금액 이용금액원 거래금액원 결제금액 금액 amount")
        private val WITHDRAWAL = names("출금금액 출금액 찾으신금액 지급금액 지급액 보낸금액 출금 withdrawal")
        private val DEPOSIT = names("입금금액 입금액 맡기신금액 받은금액 입금 deposit")
        private val DIRECTION = names("입출금구분 입출구분 입출금 거래구분 거래유형 구분")
        private val STATUS = names("승인상태 이용상태 거래상태 결제상태 매입상태 상태 취소여부 취소구분 승인취소 승인구분 이용구분 매출구분 거래구분 구분")
        private val CANCELED_AMOUNT = names("취소금액 취소액")
        private val APPROVAL = names("승인번호 승인no")
        private val CARD = names("카드번호 이용카드 카드명 카드구분 카드종류 카드")
        private val HINT = names("가맹점업종 업종명 업종 카테고리 분류 거래유형 거래구분 적요")
        private val BALANCE = names("거래후잔액 잔액 거래후잔고 잔고 balance")

        private fun names(text: String) = text.split(' ')

        fun normalizeHeader(text: String) = normalize(text).replace(PARENTHESES, "").replace(SYMBOLS, "")

        fun signature(header: List<String>): String {
            val text = header.joinToString("|", transform = ::normalizeHeader).trimEnd('|')
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.toByteArray()))
        }

        /** 제목 줄 찾기. 날짜·가맹점·금액 이름이 한 줄에 다 있어야 한다. */
        fun detect(table: StatementTable): StatementColumns? =
            table.rows.take(HEADER_AREA).mapIndexedNotNull { index, row -> detectRow(index, row, table) }.maxByOrNull { it.second }?.first

        private fun detectRow(index: Int, row: List<String>, table: StatementTable): Pair<StatementColumns, Int>? {
            val headers = row.map(::normalizeHeader)
            val used = HashSet<Int>()
            fun find(candidates: List<String>): Int? = candidates.firstNotNullOfOrNull { name -> headers.indices.firstOrNull { it !in used && headers[it] == name } }
            fun take(candidates: List<String>) = find(candidates)?.also(used::add)

            val date = take(DATE) ?: return null
            val withdrawal = take(WITHDRAWAL)
            val deposit = take(DEPOSIT)
            val amount = if (withdrawal == null && deposit == null) take(AMOUNT) else null
            if (withdrawal == null && deposit == null && amount == null) return null
            val title = take(TITLE) ?: return null
            val body = table.rows.drop(index + 1)
            fun Int.hasValue(vararg words: String) = body.any { line -> line.getOrNull(this)?.let { cell -> words.any(cell::contains) } == true }
            val direction = if (amount == null) null else headers.indices.firstOrNull { it !in used && headers[it] in DIRECTION && it.hasValue("입금", "출금") }
            val columns = StatementColumns(
                headerRow = index,
                date = date,
                title = title,
                amount = amount,
                withdrawal = withdrawal,
                deposit = deposit,
                direction = direction?.also(used::add),
                status = headers.indices.filter { it !in used && headers[it] in STATUS && it.hasValue("취소", "거절", "실패") }
                    .minByOrNull { STATUS.indexOf(headers[it]) },
                time = take(TIME),
                titleFallback = find(TITLE),
                canceledAmount = take(CANCELED_AMOUNT),
                approval = take(APPROVAL),
                card = take(CARD),
                hint = find(HINT),
                balance = take(BALANCE),
            )
            return columns to headers.count { header -> header.isNotEmpty() }.coerceAtMost(30) + used.size * 10
        }

        /** 제목 줄을 못 찾았을 때 화면에 먼저 보여 줄 줄: 위에서부터 글자가 가장 많이 든 줄. */
        fun guessHeaderRow(table: StatementTable): Int =
            table.rows.take(HEADER_AREA).withIndex().maxBy { (_, row) -> row.count { cell -> cell.isNotEmpty() && cell.none(Char::isDigit) } }.index
    }
}
