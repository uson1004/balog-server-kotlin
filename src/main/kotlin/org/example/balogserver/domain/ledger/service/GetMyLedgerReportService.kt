package org.example.balogserver.domain.ledger.service

import org.example.balogserver.domain.ledger.domain.LedgerEntry
import org.example.balogserver.domain.ledger.domain.LedgerPeriod
import org.example.balogserver.domain.transaction.domain.Transaction.TransactionType
import org.example.balogserver.domain.transaction.domain.repository.TransactionRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.UUID

data class LedgerGroupAmount(val name: String, val count: Int, val amount: Long, val previousAmount: Long)
data class LedgerSide(val total: Long, val previousTotal: Long, val groups: List<LedgerGroupAmount>)
data class MyLedgerReport(
    val period: LedgerPeriod,
    val inProgress: Boolean,
    val expense: LedgerSide,
    val income: LedgerSide,
    val excludedCount: Int,
    val excludedExpense: Long,
    val excludedIncome: Long,
)

@Service
class GetMyLedgerReportService(
    private val transactions: TransactionRepository,
    private val ruleService: LedgerRuleService,
    private val clock: Clock,
) {
    /** [month]가 없으면 오늘이 들어 있는 달을 계산한다. */
    @Transactional(readOnly = true)
    fun execute(userId: UUID, month: YearMonth?): MyLedgerReport {
        val startDay = ruleService.monthStartDay(userId)
        val today = LocalDate.now(clock.withZone(SEOUL))
        val period = if (month == null) LedgerPeriod.containing(today, startDay) else LedgerPeriod(month, startDay)
        val ruleBook = ruleService.ruleBook(userId)
        val (current, previous) = transactions.findTransactionHistoriesInRange(userId, period.previous().start, period.end)
            .map(ruleBook::apply)
            .partition { requireNotNull(it.transaction.transactionDate) in period }
        val excluded = current.filter { it.excluded }
        return MyLedgerReport(
            period,
            today in period,
            side(current, previous, TransactionType.EXPENSE),
            side(current, previous, TransactionType.INCOME),
            excluded.size,
            excluded.sum(TransactionType.EXPENSE),
            excluded.sum(TransactionType.INCOME),
        )
    }

    private fun side(current: List<LedgerEntry>, previous: List<LedgerEntry>, type: TransactionType): LedgerSide {
        val now = current.counted(type)
        val before = previous.counted(type)
        val groups = (now.keys + before.keys).map { name ->
            val entries = now[name].orEmpty()
            LedgerGroupAmount(name, entries.size, entries.sum(type), before[name].orEmpty().sum(type))
        }.sortedWith(compareByDescending<LedgerGroupAmount> { it.amount }.thenByDescending { it.previousAmount }.thenBy { it.name })
        return LedgerSide(groups.sumOf { it.amount }, groups.sumOf { it.previousAmount }, groups)
    }

    private fun List<LedgerEntry>.counted(type: TransactionType) =
        filter { !it.excluded && it.transaction.type == type }.groupBy { it.group }

    private fun List<LedgerEntry>.sum(type: TransactionType) =
        filter { it.transaction.type == type }.sumOf { it.transaction.amount ?: 0L }

    private companion object {
        val SEOUL: ZoneId = ZoneId.of("Asia/Seoul")
    }
}
