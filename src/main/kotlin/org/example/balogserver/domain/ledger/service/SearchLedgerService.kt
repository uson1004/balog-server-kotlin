package org.example.balogserver.domain.ledger.service

import org.example.balogserver.domain.ledger.domain.LedgerEntry
import org.example.balogserver.domain.ledger.domain.TransactionCondition
import org.example.balogserver.domain.transaction.domain.repository.TransactionRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDate
import java.util.UUID

@Service
class SearchLedgerService(
    private val transactions: TransactionRepository,
    private val ruleService: LedgerRuleService,
) {
    /** 조건에 맞는 거래 전부를 최근 것부터 돌려준다. [group]은 내 이름이나 기본 분류 이름이다. */
    @Transactional(readOnly = true)
    fun execute(userId: UUID, from: LocalDate?, to: LocalDate?, condition: TransactionCondition, group: String?): List<LedgerEntry> {
        val ruleBook = ruleService.ruleBook(userId)
        val wantedGroup = group?.let(TransactionCondition::normalize)
        return transactions.findTransactionHistoriesInRange(userId, from, to)
            .filter(condition::matches)
            .map(ruleBook::apply)
            .filter { wantedGroup == null || TransactionCondition.normalize(it.group) == wantedGroup }
    }
}
