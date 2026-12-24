package org.example.balogserver.domain.ledger.service

import org.example.balogserver.domain.ledger.domain.LedgerEntry
import org.example.balogserver.domain.ledger.domain.LedgerRule
import org.example.balogserver.domain.ledger.domain.LedgerRuleBook
import org.example.balogserver.domain.ledger.domain.LedgerRuleDraft
import org.example.balogserver.domain.ledger.domain.LedgerSetting
import org.example.balogserver.domain.ledger.domain.repository.LedgerRuleRepository
import org.example.balogserver.domain.ledger.domain.repository.LedgerSettingRepository
import org.example.balogserver.domain.transaction.domain.repository.TransactionRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

data class LedgerRuleChange(val before: LedgerEntry, val after: LedgerEntry)
data class LedgerRulePreview(val matchedCount: Int, val changes: List<LedgerRuleChange>)
data class SavedLedgerRule(val rule: LedgerRule, val alreadyExisted: Boolean)

@Service
class LedgerRuleService(
    private val rules: LedgerRuleRepository,
    private val settings: LedgerSettingRepository,
    private val transactions: TransactionRepository,
) {
    @Transactional(readOnly = true)
    fun list(userId: UUID): List<LedgerRule> = rules.findAllByUserIdOrderByIdDesc(userId)

    @Transactional(readOnly = true)
    fun ruleBook(userId: UUID) = LedgerRuleBook(list(userId).map(LedgerRule::toDraft))

    /** 저장하지 않고, 이 규칙을 더하면 달라질 거래만 최근 것부터 돌려준다. */
    @Transactional(readOnly = true)
    fun preview(userId: UUID, draft: LedgerRuleDraft): LedgerRulePreview {
        val current = ruleBook(userId)
        val next = current.withNewest(draft)
        val matched = transactions.findTransactionHistoriesInRange(userId, null, null).filter(draft.condition::matches)
        val changes = matched.map { LedgerRuleChange(current.apply(it), next.apply(it)) }.filter { it.before != it.after }
        return LedgerRulePreview(matched.size, changes)
    }

    /** 같은 규칙을 다시 보내도 하나만 남는다. */
    @Transactional
    fun save(userId: UUID, draft: LedgerRuleDraft): SavedLedgerRule {
        val existing = list(userId).firstOrNull { it.toDraft() == draft }
        return if (existing != null) SavedLedgerRule(existing, true) else SavedLedgerRule(rules.save(LedgerRule(userId, draft)), false)
    }

    @Transactional
    fun delete(userId: UUID, ruleId: Long): Boolean {
        val rule = rules.findByIdAndUserId(ruleId, userId) ?: return false
        rules.delete(rule)
        return true
    }

    @Transactional(readOnly = true)
    fun monthStartDay(userId: UUID): Int = settings.findById(userId).map(LedgerSetting::monthStartDay).orElse(1)

    @Transactional
    fun setMonthStartDay(userId: UUID, day: Int) {
        settings.save(LedgerSetting(userId, day))
    }
}
