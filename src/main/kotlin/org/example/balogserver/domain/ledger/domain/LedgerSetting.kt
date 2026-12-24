package org.example.balogserver.domain.ledger.domain

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.util.UUID

@Entity
@Table(name = "ledger_settings")
class LedgerSetting protected constructor() {
    @field:Id
    @field:Column(name = "user_id", columnDefinition = "BINARY(16)")
    final lateinit var userId: UUID
        private set
    @field:Column(name = "month_start_day", nullable = false)
    final var monthStartDay: Int = 1
        private set

    constructor(userId: UUID, monthStartDay: Int) : this() {
        this.userId = userId
        this.monthStartDay = monthStartDay
    }
}
