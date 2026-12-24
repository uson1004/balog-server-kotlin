package org.example.balogserver.domain.ledger.domain.repository

import org.example.balogserver.domain.ledger.domain.LedgerSetting
import org.springframework.data.jpa.repository.JpaRepository
import java.util.UUID

interface LedgerSettingRepository : JpaRepository<LedgerSetting, UUID>
