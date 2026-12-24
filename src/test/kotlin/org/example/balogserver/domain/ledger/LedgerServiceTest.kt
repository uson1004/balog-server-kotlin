package org.example.balogserver.domain.ledger

import org.assertj.core.api.Assertions.assertThat
import org.example.balogserver.domain.category.domain.Category
import org.example.balogserver.domain.ledger.domain.LedgerPeriod
import org.example.balogserver.domain.ledger.domain.LedgerRule
import org.example.balogserver.domain.ledger.domain.LedgerRuleAction.EXCLUDE
import org.example.balogserver.domain.ledger.domain.LedgerRuleAction.LABEL
import org.example.balogserver.domain.ledger.domain.LedgerRuleDraft
import org.example.balogserver.domain.ledger.domain.LedgerSetting
import org.example.balogserver.domain.ledger.domain.TransactionCondition
import org.example.balogserver.domain.ledger.domain.repository.LedgerRuleRepository
import org.example.balogserver.domain.ledger.domain.repository.LedgerSettingRepository
import org.example.balogserver.domain.ledger.service.GetMyLedgerReportService
import org.example.balogserver.domain.ledger.service.LedgerGroupAmount
import org.example.balogserver.domain.ledger.service.LedgerRuleService
import org.example.balogserver.domain.ledger.service.SearchLedgerService
import org.example.balogserver.domain.transaction.domain.Transaction.TransactionType
import org.example.balogserver.domain.transaction.domain.repository.TransactionHistoryRow
import org.example.balogserver.domain.transaction.domain.repository.TransactionRepository
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.Optional
import java.util.UUID

class LedgerServiceTest {
    private val user = UUID.fromString("11111111-1111-1111-1111-111111111111")
    private val rules = mock(LedgerRuleRepository::class.java)
    private val settings = mock(LedgerSettingRepository::class.java)
    private val transactions = mock(TransactionRepository::class.java)
    private val ruleService = LedgerRuleService(rules, settings, transactions)

    // UTC로는 12월 24일, 서울로는 12월 25일 0시 30분
    private val clock = Clock.fixed(Instant.parse("2026-12-24T15:30:00Z"), ZoneOffset.UTC)
    private val reportService = GetMyLedgerReportService(transactions, ruleService, clock)

    private val delivery = LedgerRuleDraft(TransactionCondition(titleKeyword = "배달의 민족"), LABEL, "배달")
    private val settlement = LedgerRuleDraft(TransactionCondition(titleKeyword = "정산", type = TransactionType.INCOME), EXCLUDE, null)

    @BeforeEach
    fun setUp() {
        `when`(settings.findById(user)).thenReturn(Optional.empty())
    }

    @Test
    fun keywordIgnoresSpacesCaseAndWidth() {
        assertThat(TransactionCondition(titleKeyword = "배달의 민족").matches(row("(주)배달의민족", 1))).isTrue()
        assertThat(TransactionCondition(titleKeyword = "gs25").matches(row("ＧＳ25 역삼점", 1))).isTrue()
        assertThat(TransactionCondition(titleKeyword = "gs25").matches(row(null, 1))).isFalse()
    }

    @Test
    fun amountBoundsAreInclusive() {
        val condition = TransactionCondition(minAmount = 1000, maxAmount = 2000)
        assertThat(listOf(999L, 1000L, 2000L, 2001L).map { condition.matches(row("a", it)) }).containsExactly(false, true, true, false)
    }

    @Test
    fun periodContainsItsBoundaryDays() {
        val period = LedgerPeriod.containing(LocalDate.of(2027, 1, 24), 25)
        assertThat(period.month).isEqualTo(YearMonth.of(2026, 12))
        assertThat(period.start).isEqualTo(LocalDate.of(2026, 12, 25))
        assertThat(period.end).isEqualTo(LocalDate.of(2027, 1, 24))
        assertThat(LedgerPeriod.containing(LocalDate.of(2027, 1, 25), 25).month).isEqualTo(YearMonth.of(2027, 1))
        assertThat(LedgerPeriod(YearMonth.of(2027, 2), 1).end).isEqualTo(LocalDate.of(2027, 2, 28))
        assertThat(LedgerPeriod(YearMonth.of(2027, 1), 28).end).isEqualTo(LocalDate.of(2027, 2, 27))
    }

    @Test
    fun reportGroupsByMyLabelsAndLeavesOutExcludedTransactions() {
        haveRules(settlement, delivery)
        `when`(transactions.findTransactionHistoriesInRange(user, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 31))).thenReturn(listOf(
            row("배달의민족", 20_000, date = LocalDate.of(2026, 12, 20)),
            row("김밥천국", 8_000, date = LocalDate.of(2026, 12, 1)),
            row("철수 정산", 15_000, TransactionType.INCOME, Category.UNCATEGORIZED, LocalDate.of(2026, 12, 3)),
            row("월급", 3_000_000, TransactionType.INCOME, Category.SALARY, LocalDate.of(2026, 12, 10)),
            row("배달의민족", 12_000, date = LocalDate.of(2026, 11, 30)),
        ))

        val report = reportService.execute(user, null)

        assertThat(report.period.month).isEqualTo(YearMonth.of(2026, 12))
        assertThat(report.inProgress).isTrue()
        assertThat(report.expense.total).isEqualTo(28_000)
        assertThat(report.expense.previousTotal).isEqualTo(12_000)
        assertThat(report.expense.groups).containsExactly(LedgerGroupAmount("배달", 1, 20_000, 12_000), LedgerGroupAmount("식비", 1, 8_000, 0))
        assertThat(report.income.groups).containsExactly(LedgerGroupAmount("급여", 1, 3_000_000, 0))
        assertThat(listOf(report.excludedCount.toLong(), report.excludedExpense, report.excludedIncome)).containsExactly(1L, 0L, 15_000L)
    }

    @Test
    fun currentPeriodUsesTheKoreanDateAndMyStartDay() {
        haveRules()
        `when`(settings.findById(user)).thenReturn(Optional.of(LedgerSetting(user, 25)))

        val report = reportService.execute(user, null)

        assertThat(report.period.start).isEqualTo(LocalDate.of(2026, 12, 25))
        assertThat(reportService.execute(user, YearMonth.of(2026, 11)).inProgress).isFalse()
    }

    @Test
    fun onlyTheNewestMatchingRuleApplies() {
        haveRules(LedgerRuleDraft(TransactionCondition(titleKeyword = "배달", minAmount = 30_000), EXCLUDE, null), delivery)
        val book = ruleService.ruleBook(user)

        assertThat(book.apply(row("배달의민족", 30_000)).excluded).isTrue()
        assertThat(book.apply(row("배달의민족", 29_999))).matches { !it.excluded && it.group == "배달" }
    }

    @Test
    fun previewReportsOnlyTransactionsThatWouldChange() {
        haveRules(delivery)
        `when`(transactions.findTransactionHistoriesInRange(user, null, null)).thenReturn(listOf(row("배달의민족", 1), row("배달특급", 2), row("버스", 3)))

        val preview = ruleService.preview(user, LedgerRuleDraft(TransactionCondition(titleKeyword = "배달"), LABEL, "배달"))

        assertThat(preview.matchedCount).isEqualTo(2)
        assertThat(preview.changes.map { it.before.group to it.after.group }).containsExactly("식비" to "배달")
    }

    @Test
    fun savingTheSameRuleTwiceKeepsOne() {
        haveRules(delivery)

        val saved = ruleService.save(user, delivery.copy())

        assertThat(saved.alreadyExisted).isTrue()
        assertThat(saved.rule.toDraft()).isEqualTo(delivery)
    }

    @Test
    fun anotherUsersRuleCannotBeDeleted() {
        `when`(rules.findByIdAndUserId(7, user)).thenReturn(null)
        assertThat(ruleService.delete(user, 7)).isFalse()
    }

    @Test
    fun searchFindsMyLabelAndHidesNothing() {
        haveRules(settlement, delivery)
        val rows = listOf(row("배달의민족", 1), row("철수 정산", 2, TransactionType.INCOME), row("버스", 3))
        `when`(transactions.findTransactionHistoriesInRange(user, null, null)).thenReturn(rows)
        val search = SearchLedgerService(transactions, ruleService)

        assertThat(search.execute(user, null, null, TransactionCondition(), " 배 달 ").map { it.transaction.title }).containsExactly("배달의민족")
        assertThat(search.execute(user, null, null, TransactionCondition(), null).map { it.excluded }).containsExactly(false, true, false)
    }

    private fun haveRules(vararg newestFirst: LedgerRuleDraft) {
        `when`(rules.findAllByUserIdOrderByIdDesc(user)).thenReturn(newestFirst.map { LedgerRule(user, it) })
    }

    private fun row(
        title: String?, amount: Long, type: TransactionType = TransactionType.EXPENSE,
        category: Category = Category.FOOD, date: LocalDate = LocalDate.of(2026, 12, 1),
    ) = TransactionHistoryRow(UUID.randomUUID(), title, date, null, amount, type, category)
}
