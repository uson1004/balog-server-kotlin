package org.example.balogserver.domain.ledger.domain.repository

import org.example.balogserver.domain.ledger.domain.LedgerRule
import org.springframework.data.jpa.repository.JpaRepository
import java.util.UUID

interface LedgerRuleRepository : JpaRepository<LedgerRule, Long> {
    fun findAllByUserIdOrderByIdDesc(userId: UUID): List<LedgerRule>
    fun findByIdAndUserId(id: Long, userId: UUID): LedgerRule?
}
