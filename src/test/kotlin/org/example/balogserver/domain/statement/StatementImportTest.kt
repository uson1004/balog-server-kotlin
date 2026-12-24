package org.example.balogserver.domain.statement

import org.apache.poi.ss.util.CellRangeAddress
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.example.balogserver.domain.category.domain.Category
import org.example.balogserver.domain.statement.parser.StatementCategorizer
import org.example.balogserver.domain.statement.parser.StatementColumns
import org.example.balogserver.domain.statement.parser.StatementFileException
import org.example.balogserver.domain.statement.parser.StatementFileException.Code
import org.example.balogserver.domain.statement.parser.StatementFileReader
import org.example.balogserver.domain.statement.parser.StatementParser
import org.example.balogserver.domain.statement.service.PlanState
import org.example.balogserver.domain.statement.service.PlannedRow
import org.example.balogserver.domain.statement.service.SavedTransaction
import org.example.balogserver.domain.statement.service.StatementPlanner
import org.example.balogserver.domain.transaction.domain.Transaction.TransactionType.EXPENSE
import org.example.balogserver.domain.transaction.domain.Transaction.TransactionType.INCOME
import org.junit.jupiter.api.Test
import java.nio.charset.Charset
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

class StatementImportTest {
    private val today = LocalDate.of(2026, 12, 24)

    private fun parse(bytes: ByteArray, password: String? = null) = StatementFileReader.read(bytes, password).single().let { table ->
        StatementParser.parse(table, requireNotNull(StatementColumns.detect(table)) { "열을 못 찾음: ${table.rows}" }, today)
    }

    private fun plan(bytes: ByteArray, saved: List<SavedTransaction> = emptyList()) = StatementPlanner.plan(parse(bytes), saved)

    private fun List<PlannedRow>.savedNow() = filter { it.selected }.map { SavedTransaction(UUID.randomUUID(), it.date, it.title, it.amount, it.type, it.key, false) }

    private fun csv(vararg lines: String) = lines.joinToString("\r\n").toByteArray()

    // ── 파일 읽기 ──

    @Test
    fun readsXlsxWithTitleRowsMergedHeaderDateCellsAndTotal() {
        val bytes = StatementFiles.xlsx(
            listOf("신용카드 이용내역"), listOf("조회기간", "2026.12.01 ~ 2026.12.24"), emptyList(),
            listOf("이용일시", "카드번호", "가맹점명", "이용금액", null, "승인번호"),
            listOf(null, null, null, "국내(원)", "해외($)", null),
            listOf(LocalDateTime.of(2026, 12, 20, 13, 5), "1234-****", "스타벅스 역삼점", 5500, null, "30001"),
            listOf("2026.12.19 09:10:11", "1234-****", "(주)우아한형제들", "21,000", null, "30002"),
            listOf("합계", null, null, 26500, null, null),
        ) { workbook ->
            val sheet = workbook.getSheetAt(0)
            listOf(0, 1, 2, 5).forEach { sheet.addMergedRegion(CellRangeAddress(3, 4, it, it)) }
            sheet.addMergedRegion(CellRangeAddress(3, 3, 3, 4))
        }
        val statement = parse(bytes)
        assertThat(statement.bank).isFalse()
        assertThat(statement.skipped).isEmpty()
        assertThat(statement.rows.map { listOf(it.line, it.date.toString(), it.time, it.title, it.amount) }).containsExactly(
            listOf(6, "2026-12-20", "13:05:00", "스타벅스 역삼점", 5500L), listOf(7, "2026-12-19", "09:10:11", "(주)우아한형제들", 21000L),
        )
    }

    @Test
    fun readsOldXlsHtmlTableAndKoreanCsv() {
        val rows = listOf("20261220|김밥천국|8,000원", "20261221|CU 역삼|1,500원").map { it.split('|') }
        val html = "<html><head><meta charset='euc-kr'></head><body><table><tr><td><table><tr><th>승인일자</th><th>가맹점명</th><th>승인금액</th></tr>" +
            rows.joinToString("") { "<tr>${it.joinToString("") { cell -> "<td>&nbsp;$cell</td>" }}</tr>" } + "</table></td></tr></table></body></html>"
        val csv = "승인일자,가맹점명,승인금액\n" + rows.joinToString("\n") { it.joinToString(",") { cell -> "\"$cell\"" } }
        val files = listOf(
            StatementFiles.xls(listOf("승인일자", "가맹점명", "승인금액"), rows[0], rows[1]),
            html.toByteArray(Charset.forName("MS949")), html.toByteArray(),
            csv.toByteArray(Charset.forName("MS949")), "\uFEFF$csv".toByteArray(), csv.replace("\",\"", "\"\t\"").replace("자,가", "자\t가").replace("명,승", "명\t승").toByteArray(Charsets.UTF_16),
        )
        files.forEach { bytes ->
            assertThat(parse(bytes).rows.map { "${it.date} ${it.title} ${it.amount}" }).containsExactly("2026-12-20 김밥천국 8000", "2026-12-21 CU 역삼 1500")
        }
        assertThat(files.flatMap { parse(it).rows }.map { it.key }.distinct()).hasSize(2)
    }

    @Test
    fun asksForPasswordOnlyWhenNeeded() {
        val plain = StatementFiles.xlsx(listOf("이용일", "가맹점", "금액"), listOf("2026-12-20", "약국", 3000))
        val locked = StatementFiles.encrypted(plain, "990101")
        assertThat(parse(locked, "990101").rows.single().title).isEqualTo("약국")
        assertThat(parse(plain, "990101").rows).hasSize(1)
        fun codeOf(bytes: ByteArray, password: String?) = runCatching { StatementFileReader.read(bytes, password) }.exceptionOrNull().let { (it as StatementFileException).code }
        assertThat(codeOf(locked, null)).isEqualTo(Code.PASSWORD_REQUIRED)
        assertThat(codeOf(locked, "")).isEqualTo(Code.PASSWORD_REQUIRED)
        assertThat(codeOf(locked, "1234")).isEqualTo(Code.WRONG_PASSWORD)
        assertThat(codeOf(ByteArray(0), null)).isEqualTo(Code.EMPTY)
        assertThat(codeOf("%PDF-1.7".toByteArray(), null)).isEqualTo(Code.UNSUPPORTED)
        assertThat(codeOf(byteArrayOf(0x50, 0x4B, 3, 4, 9, 9), null)).isEqualTo(Code.UNSUPPORTED)
        assertThat(codeOf(ByteArray(64) { 0 }, null)).isEqualTo(Code.UNSUPPORTED)
    }

    @Test
    fun parsesDatesAndAmountsPeopleActuallyWrite() {
        val christmasEve = LocalDate.of(2026, 12, 24)
        listOf("2026-12-24", "2026.12.24 13:00", "2026/12/24(목)", "20261224", "20261224130000", "26.12.24", "2026년 12월 24일", "12/24", "12월 24일", "2026-12-24T13:00")
            .forEach { assertThat(StatementParser.parseDate(it, today)).describedAs(it).isEqualTo(christmasEve) }
        assertThat(StatementParser.parseDate("12/30", today)).isEqualTo(LocalDate.of(2025, 12, 30))
        listOf("합계", "2026-13-40", "", "1234567", "123456789012").forEach { assertThat(StatementParser.parseDate(it, today)).describedAs(it).isNull() }

        mapOf("1,234원" to "1234", "₩ 1,234" to "1234", "-1,234" to "-1234", "(1,234)" to "-1234", "△1,234" to "-1234", "1234.0" to "1234.0", "-" to "0", "" to "0")
            .forEach { (text, expected) -> assertThat(StatementParser.parseAmount(text)).describedAs(text).isEqualByComparingTo(expected) }
        assertThat(StatementParser.parseAmount("USD 12.5")).isNull()
    }

    @Test
    fun reportsLinesItCannotReadInsteadOfDroppingThem() {
        val statement = parse(csv("이용일,가맹점명,이용금액,상태", "2026-12-20,AMAZON,12.50,정상", "언젠가,가게,1000,정상", "2027-03-01,미래,1000,정상", "2026-12-20,무료,0,정상", "2026-12-20,거절된곳,5000,승인거절", "2026-12-20,편의점,900,정상", ",합계,900,"))
        assertThat(statement.rows.map { it.title }).containsExactly("편의점")
        assertThat(statement.skipped.map { it.line }).containsExactly(2, 3, 4, 5, 6)
    }

    @Test
    fun unknownHeadersAreLeftToThePerson() {
        val table = StatementFileReader.read(csv("내 카드", "When,Where,How much", "2026-12-20,가게,1000"), null).single()
        assertThat(StatementColumns.detect(table)).isNull()
        assertThat(StatementColumns.guessHeaderRow(table)).isEqualTo(1)
        val chosen = StatementColumns(headerRow = 1, date = 0, title = 1, amount = 2)
        assertThat(chosen.isValidFor(table)).isTrue()
        assertThat(chosen.copy(amount = 9).isValidFor(table)).isFalse()
        assertThat(chosen.copy(amount = null).isValidFor(table)).isFalse()
        assertThat(StatementParser.parse(table, chosen, today).rows.single().amount).isEqualTo(1000)
    }

    // ── 은행 ──

    @Test
    fun bankFilesSplitIncomeAndExpense() {
        val twoColumns = csv("거래일시,적요,출금액,입금액,내용,잔액", "2026-12-20 10:00:00,체크카드,8000,0,김밥천국,92000", "2026-12-21 09:00:00,급여,0,2500000,(주)회사,2592000")
        val signed = csv("거래일시,구분,거래금액,거래 후 잔액,거래구분,내용,메모", "2026.12.20 10:00:00,출금,\"-8,000\",\"92,000\",체크카드결제,김밥천국,", "2026.12.21 09:00:00,입금,\"2,500,000\",\"2,592,000\",급여,(주)회사,")
        val noDirection = csv("거래일,내용,거래금액,잔액", "2026-12-20,김밥천국,-8000,92000", "2026-12-21,(주)회사 급여,2500000,2592000")
        listOf(twoColumns, signed, noDirection).forEach { bytes ->
            val rows = plan(bytes)
            assertThat(rows.map { it.type to it.amount }).containsExactly(EXPENSE to 8000L, INCOME to 2_500_000L)
            assertThat(rows.map { it.category }).containsExactly(Category.FOOD, Category.SALARY)
            assertThat(rows).allMatch { it.selected }
        }
    }

    @Test
    fun cardBillFromBankIsNotCountedTwice() {
        val rows = plan(csv("거래일,내용,출금액,입금액", "2026-12-14,신한카드,350000,0", "2026-12-14,삼성카드대금,120000,0", "2026-12-15,현대카드 스튜디오,5000,0", "2026-12-15,신한카드,0,3000"))
        assertThat(rows.map { it.state }).containsExactly(PlanState.CHECK, PlanState.CHECK, PlanState.NEW, PlanState.NEW)
        assertThat(rows.map { it.selected }).containsExactly(false, false, true, true)
    }

    // ── 취소·할부 ──

    @Test
    fun negativeLineCancelsItsPurchaseOnly() {
        val rows = plan(csv("이용일,가맹점명,이용금액", "2026-12-18,쿠팡,30000", "2026-12-20,쿠팡,30000", "2026-12-21,쿠팡,-30000", "2026-12-21,무신사,-5000", "2026-12-22,무신사,5000"))
        assertThat(rows.map { it.state }).containsExactly(PlanState.NEW, PlanState.CANCELED, PlanState.CANCELED, PlanState.CHECK, PlanState.NEW)
        // 짝을 못 찾은 취소를 고르면 지출이 아니라 돌려받은 돈이다.
        assertThat(rows[3].type).isEqualTo(INCOME)
        assertThat(rows[3].selected).isFalse()
    }

    @Test
    fun statusCancelIsMatchedByApprovalNumberOrLeftToThePerson() {
        val byApproval = plan(csv("승인일,가맹점명,승인금액,승인번호,상태", "2026-12-20,쿠팡,30000,111,승인", "2026-12-20,쿠팡,30000,222,승인", "2026-12-21,쿠팡,30000,111,승인취소"))
        assertThat(byApproval.map { it.state }).containsExactly(PlanState.CANCELED, PlanState.NEW, PlanState.CANCELED)

        val withoutApproval = plan(csv("승인일,가맹점명,승인금액,취소여부", "2026-12-20,쿠팡,30000,N", "2026-12-20,무신사,9000,N", "2026-12-21,쿠팡,30000,취소"))
        assertThat(withoutApproval.map { it.state }).containsExactly(PlanState.CHECK, PlanState.NEW, PlanState.CANCELED)

        // 상태 칸에 적힌 취소와 마이너스 금액이 같이 있는 파일
        val both = plan(csv("승인일,가맹점명,승인금액,상태", "2026-12-20,쿠팡,30000,정상", "2026-12-21,쿠팡,-30000,취소"))
        assertThat(both.map { it.state }).containsExactly(PlanState.CANCELED, PlanState.CANCELED)
    }

    @Test
    fun canceledAmountColumnReducesOrRemovesPurchase() {
        val rows = plan(csv("이용일,가맹점명,이용금액,취소금액,상태", "2026-12-20,쿠팡,30000,10000,부분취소", "2026-12-20,무신사,9000,9000,취소", "2026-12-20,약국,3000,0,정상"))
        assertThat(rows.map { it.state to it.amount }).containsExactly(PlanState.NEW to 20000L, PlanState.CANCELED to 9000L, PlanState.NEW to 3000L)
    }

    @Test
    fun installmentRepeatedInNextStatementIsAlreadySaved() {
        fun statement(turn: Int, payment: Int) = csv("이용일자,이용가맹점,이용금액,할부개월,회차,이번달 결제금액", "2026-10-05,하이마트,900000,3,$turn,$payment")
        val first = plan(statement(1, 300000))
        assertThat(first.single().amount).isEqualTo(900000)
        assertThat(plan(statement(2, 300000), first.savedNow()).single().state).isEqualTo(PlanState.SAVED)
    }

    @Test
    fun installmentTurnsInOneFileAreOnePurchase() {
        val statement = parse(csv("이용일자,이용가맹점,이용금액,승인번호,회차", "2026-10-05,하이마트,900000,77,1", "2026-10-05,하이마트,900000,77,2", "2026-10-05,하이마트,900000,78,1"))
        assertThat(statement.rows.map { it.line }).containsExactly(2, 4)
        assertThat(statement.skipped.map { it.line }).containsExactly(3)
    }

    // ── 중복 ──

    @Test
    fun sameFileAndOverlappingPeriodAreSavedOnce() {
        val header = "이용일,가맹점명,이용금액"
        val coffee = "2026-12-20,스타벅스,5500"
        val morning = plan(csv(header, coffee))
        val saved = morning.savedNow()
        assertThat(plan(csv(header, coffee), saved).map { it.state }).containsExactly(PlanState.SAVED)
        // 같은 날 같은 가게에서 또 산 것은 새 거래다.
        val wholeDay = plan(csv(header, "2026-12-21,김밥천국,4000", coffee, coffee), saved)
        assertThat(wholeDay.map { it.state }).containsExactly(PlanState.NEW, PlanState.SAVED, PlanState.NEW)
        assertThat(wholeDay.map { it.key }.distinct()).hasSize(3)
    }

    @Test
    fun sameTransactionFromAnotherSourceNeedsCheck() {
        val row = csv("이용일,가맹점명,이용금액", "2026-12-20,스타벅스 역삼,5500", "2026-12-20,스타벅스 역삼,5500")
        fun saved(title: String, notification: Boolean) = SavedTransaction(UUID.randomUUID(), LocalDate.of(2026, 12, 20), title, 5500, EXPENSE, "other", notification)
        assertThat(plan(row, listOf(saved("스타벅스역삼", false))).map { it.state }).containsExactly(PlanState.CHECK, PlanState.NEW)
        assertThat(plan(row, listOf(saved("카카오페이 결제", true))).map { it.state }).containsExactly(PlanState.CHECK, PlanState.NEW)
        assertThat(plan(row, listOf(saved("김밥천국", false))).map { it.state }).containsExactly(PlanState.NEW, PlanState.NEW)
    }

    @Test
    fun laterCancelDeletesSavedPurchase() {
        val header = "승인일,가맹점명,승인금액,승인번호,상태"
        val saved = plan(csv(header, "2026-12-20,쿠팡,30000,111,승인", "2026-11-20,넷플릭스,17000,9,승인")).savedNow()

        val sameLine = plan(csv(header, "2026-12-20,쿠팡,30000,111,취소"), saved).single()
        assertThat(sameLine.state to sameLine.selected).isEqualTo(PlanState.DELETE_SAVED to true)
        assertThat(sameLine.deleteId).isEqualTo(saved[0].id)

        // 다른 달 결제일 수도 있으면 미리 골라 두지 않는다.
        val otherLine = plan(csv(header, "2026-12-22,넷플릭스,17000,10,취소"), saved).single()
        assertThat(otherLine.state to otherLine.selected).isEqualTo(PlanState.DELETE_SAVED to false)
        assertThat(otherLine.deleteId).isEqualTo(saved[1].id)
    }

    // ── 분류 ──

    @Test
    fun categorizesKnownStoresAndHints() {
        fun category(title: String, hint: String? = null) = StatementCategorizer.categorize(title, hint, EXPENSE)
        assertThat(category("쿠팡이츠")).isEqualTo(Category.FOOD)
        assertThat(category("쿠팡(주)")).isEqualTo(Category.SHOPPING)
        assertThat(category("롯데하이마트")).isEqualTo(Category.SHOPPING)
        assertThat(category("CU역삼점")).isEqualTo(Category.CONVENIENCE_MART_MISC)
        assertThat(category("CUBE 스튜디오")).isEqualTo(Category.UNCATEGORIZED)
        assertThat(category("동네가게", "일반음식점")).isEqualTo(Category.FOOD)
        assertThat(category("홍길동", "오픈뱅킹이체")).isEqualTo(Category.TRANSFER)
        assertThat(category("처음보는곳")).isEqualTo(Category.UNCATEGORIZED)
    }

    @Test
    fun errorsDoNotLeakContent() {
        assertThatThrownBy { StatementFileReader.read("<비밀내용>".toByteArray(), null) }.hasMessageNotContaining("비밀내용")
    }
}
