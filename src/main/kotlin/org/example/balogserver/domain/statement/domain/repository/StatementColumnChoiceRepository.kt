package org.example.balogserver.domain.statement.domain.repository

import org.example.balogserver.domain.statement.domain.StatementColumnChoice
import org.springframework.data.jpa.repository.JpaRepository

interface StatementColumnChoiceRepository : JpaRepository<StatementColumnChoice, String>
