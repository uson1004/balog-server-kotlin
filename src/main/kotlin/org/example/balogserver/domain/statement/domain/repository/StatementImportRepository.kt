package org.example.balogserver.domain.statement.domain.repository

import org.example.balogserver.domain.statement.domain.StatementImport
import org.springframework.data.jpa.repository.JpaRepository
import java.util.UUID

interface StatementImportRepository : JpaRepository<StatementImport, Long> {
    fun findTop50ByUserIdOrderByIdDesc(userId: UUID): List<StatementImport>
    fun findByIdAndUserId(id: Long, userId: UUID): StatementImport?
}
