package org.example.balogserver.domain.ledger.domain

import org.example.balogserver.domain.transaction.domain.repository.TransactionHistoryRow

/** 규칙을 덧씌운 거래. [group]은 내 이름이 있으면 그 이름, 없으면 기본 분류 이름이다. */
data class LedgerEntry(val transaction: TransactionHistoryRow, val group: String, val excluded: Boolean)

/** 여러 규칙에 맞는 거래는 가장 나중에 만든 규칙 하나만 따른다. */
class LedgerRuleBook(private val newestFirst: List<LedgerRuleDraft>) {
    fun apply(transaction: TransactionHistoryRow): LedgerEntry {
        val rule = newestFirst.firstOrNull { it.condition.matches(transaction) }
        return LedgerEntry(
            transaction,
            rule?.label ?: transaction.category.displayName,
            rule?.action == LedgerRuleAction.EXCLUDE,
        )
    }

    fun withNewest(rule: LedgerRuleDraft) = LedgerRuleBook(listOf(rule) + newestFirst)
}
