package org.example.balogserver.domain.statement.domain

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.LocalDateTime

/** 사용자가 직접 고른 열. 제목 줄이 같은 파일에 다시 쓴다. */
@Entity
@Table(name = "statement_column_choices")
class StatementColumnChoice protected constructor() {
    @field:Id
    @field:Column(name = "header_signature", length = 64)
    final lateinit var headerSignature: String
        private set
    @field:Column(name = "columns_json", nullable = false, length = 1000)
    final lateinit var columnsJson: String
        private set
    @field:Column(name = "updated_at", nullable = false)
    final lateinit var updatedAt: LocalDateTime
        private set

    constructor(headerSignature: String, columnsJson: String, updatedAt: LocalDateTime) : this() {
        this.headerSignature = headerSignature
        this.columnsJson = columnsJson
        this.updatedAt = updatedAt
    }
}
