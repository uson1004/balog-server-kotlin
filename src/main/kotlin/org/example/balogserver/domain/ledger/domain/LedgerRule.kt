package org.example.balogserver.domain.ledger.domain

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.example.balogserver.domain.category.domain.Category
import org.example.balogserver.domain.transaction.domain.Transaction
import org.example.balogserver.global.common.BaseEntity
import java.util.UUID

enum class LedgerRuleAction {
    /** 조건에 맞는 거래를 내가 정한 이름으로 묶는다. */
    LABEL,

    /** 조건에 맞는 거래를 합계에서 뺀다. */
    EXCLUDE,
}

/** 아직 저장하지 않은 규칙. [label]은 LABEL일 때만 있다. */
data class LedgerRuleDraft(
    val condition: TransactionCondition,
    val action: LedgerRuleAction,
    val label: String?,
)

/** 원래 거래는 그대로 두고 조회할 때만 덧씌우는 사용자 규칙. */
@Entity
@Table(name = "ledger_rules")
class LedgerRule protected constructor() : BaseEntity() {
    @field:Id
    @field:GeneratedValue(strategy = GenerationType.IDENTITY)
    final var id: Long? = null
        private set
    @field:Column(name = "user_id", nullable = false, columnDefinition = "BINARY(16)")
    final lateinit var userId: UUID
        private set
    @field:Column(name = "title_keyword", length = 100)
    final var titleKeyword: String? = null
        private set
    @field:Enumerated(EnumType.STRING)
    @field:Column(name = "type", length = 32)
    final var type: Transaction.TransactionType? = null
        private set
    @field:Enumerated(EnumType.STRING)
    @field:Column(name = "category", length = 64)
    final var category: Category? = null
        private set
    @field:Column(name = "min_amount")
    final var minAmount: Long? = null
        private set
    @field:Column(name = "max_amount")
    final var maxAmount: Long? = null
        private set
    @field:Enumerated(EnumType.STRING)
    @field:Column(name = "action", nullable = false, length = 32)
    final lateinit var action: LedgerRuleAction
        private set
    @field:Column(name = "label", length = 50)
    final var label: String? = null
        private set

    constructor(userId: UUID, draft: LedgerRuleDraft) : this() {
        this.userId = userId
        titleKeyword = draft.condition.titleKeyword
        type = draft.condition.type
        category = draft.condition.category
        minAmount = draft.condition.minAmount
        maxAmount = draft.condition.maxAmount
        action = draft.action
        label = draft.label
    }

    fun toDraft() = LedgerRuleDraft(TransactionCondition(titleKeyword, type, category, minAmount, maxAmount), action, label)
}
