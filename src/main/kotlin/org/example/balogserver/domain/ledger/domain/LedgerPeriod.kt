package org.example.balogserver.domain.ledger.domain

import java.time.LocalDate
import java.time.YearMonth

/** 내 기준의 한 달. 시작일이 25일이면 2026-12는 2026-12-25부터 2027-01-24까지다. */
data class LedgerPeriod(val month: YearMonth, val startDay: Int) {
    val start: LocalDate = month.atDay(startDay)
    val end: LocalDate = month.plusMonths(1).atDay(startDay).minusDays(1)

    fun previous() = LedgerPeriod(month.minusMonths(1), startDay)
    operator fun contains(date: LocalDate) = date in start..end

    companion object {
        fun containing(date: LocalDate, startDay: Int): LedgerPeriod {
            val month = YearMonth.from(date)
            return LedgerPeriod(if (date.dayOfMonth >= startDay) month else month.minusMonths(1), startDay)
        }
    }
}
