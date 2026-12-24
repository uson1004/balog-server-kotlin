package org.example.balogserver.domain.statement.domain

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

/** 파일 하나를 가져온 기록. 이 기록을 지우면 그 파일에서 온 거래도 같이 지워진다. */
@Entity
@Table(name = "statement_imports")
class StatementImport protected constructor() {
    @field:Id
    @field:GeneratedValue(strategy = GenerationType.IDENTITY)
    final var id: Long? = null
        private set
    @field:Column(name = "user_id", nullable = false, columnDefinition = "BINARY(16)")
    final lateinit var userId: UUID
        private set
    @field:Column(name = "file_name", nullable = false)
    final lateinit var fileName: String
        private set
    @field:Column(name = "saved_count", nullable = false)
    final var savedCount: Int = 0
        private set
    @field:Column(name = "deleted_count", nullable = false)
    final var deletedCount: Int = 0
        private set
    @field:Column(name = "first_date")
    final var firstDate: LocalDate? = null
        private set
    @field:Column(name = "last_date")
    final var lastDate: LocalDate? = null
        private set
    @field:Column(name = "created_at", nullable = false)
    final lateinit var createdAt: LocalDateTime
        private set

    constructor(userId: UUID, fileName: String, savedCount: Int, deletedCount: Int, firstDate: LocalDate?, lastDate: LocalDate?, createdAt: LocalDateTime) : this() {
        this.userId = userId
        this.fileName = fileName
        this.savedCount = savedCount
        this.deletedCount = deletedCount
        this.firstDate = firstDate
        this.lastDate = lastDate
        this.createdAt = createdAt
    }
}
