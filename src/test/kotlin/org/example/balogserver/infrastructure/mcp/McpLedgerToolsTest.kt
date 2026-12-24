package org.example.balogserver.infrastructure.mcp

import org.assertj.core.api.Assertions.assertThat
import org.example.balogserver.domain.category.domain.Category
import org.example.balogserver.domain.ledger.domain.LedgerEntry
import org.example.balogserver.domain.ledger.domain.LedgerRule
import org.example.balogserver.domain.ledger.domain.LedgerRuleAction
import org.example.balogserver.domain.ledger.domain.LedgerRuleDraft
import org.example.balogserver.domain.ledger.domain.TransactionCondition
import org.example.balogserver.domain.ledger.service.GetMyLedgerReportService
import org.example.balogserver.domain.ledger.service.LedgerRuleService
import org.example.balogserver.domain.ledger.service.SavedLedgerRule
import org.example.balogserver.domain.ledger.service.SearchLedgerService
import org.example.balogserver.domain.transaction.domain.Transaction.TransactionType
import org.example.balogserver.domain.transaction.domain.repository.TransactionHistoryRow
import org.example.balogserver.infrastructure.mcp.auth.AgentScope
import org.example.balogserver.infrastructure.mcp.auth.McpAgentPrincipal
import org.example.balogserver.infrastructure.mcp.auth.McpAgentPrincipalResolver
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import java.time.LocalDate
import java.util.UUID

class McpLedgerToolsTest {
    private val search = mock(SearchLedgerService::class.java)
    private val rules = mock(LedgerRuleService::class.java)
    private val report = mock(GetMyLedgerReportService::class.java)
    private val tools = McpLedgerTools(McpAgentPrincipalResolver(), search, rules, report)

    @AfterEach
    fun clear() = SecurityContextHolder.clearContext()

    @Test
    fun readOnlyConnectionCannotChangeRules() {
        login(AgentScope.TRANSACTIONS_READ, AgentScope.REPORTS_READ)

        val results = listOf(
            tools.saveRule(mapOf("titleKeyword" to "배달", "action" to "LABEL", "label" to "배달")),
            tools.deleteRule(mapOf("ruleId" to 1)),
            tools.setMonthStartDay(mapOf("day" to 25)),
        )

        assertThat(results).allMatch { it["error"] == "missing required MCP scope" }
        verifyNoInteractions(rules)
    }

    @Test
    fun totalsCoverEveryMatchEvenWhenRowsAreTruncated() {
        login(AgentScope.TRANSACTIONS_READ)
        val entries = listOf(entry(1_000), entry(2_000), entry(4_000, excluded = true))
        `when`(search.execute(USER, LocalDate.of(2026, 12, 1), null, TransactionCondition(titleKeyword = "버스"), null)).thenReturn(entries)

        val result = tools.searchTransactions(mapOf("titleKeyword" to "버스", "from" to "2026-12-01", "limit" to 1))

        assertThat(result).containsEntry("matchedCount", 3).containsEntry("expenseTotal", 3_000L)
            .containsEntry("excludedCount", 1).containsEntry("truncated", true)
        assertThat(result["transactions"] as List<*>).hasSize(1)
    }

    @Test
    fun savesAValidRule() {
        login(AgentScope.RULES_WRITE)
        val draft = LedgerRuleDraft(TransactionCondition("배달", TransactionType.EXPENSE, Category.FOOD, 1_000, null), LedgerRuleAction.LABEL, "배달")
        `when`(rules.save(USER, draft)).thenReturn(SavedLedgerRule(LedgerRule(USER, draft), false))

        val result = tools.saveRule(mapOf("titleKeyword" to " 배달 ", "type" to "EXPENSE", "category" to "FOOD", "minAmount" to 1000, "action" to "LABEL", "label" to "배달"))

        @Suppress("UNCHECKED_CAST")
        val rule = result["rule"] as Map<String, Any?>
        assertThat(rule).containsEntry("label", "배달").containsEntry("minAmount", 1_000L)
    }

    @ParameterizedTest
    @MethodSource("invalidCalls")
    fun rejectsInvalidArgumentsBeforeTouchingData(call: Pair<String, Map<String, Any?>>, message: String) {
        login(*AgentScope.entries.toTypedArray())
        val (name, arguments) = call
        val result = when (name) {
            "search" -> tools.searchTransactions(arguments)
            "report" -> tools.getMyReport(arguments)
            "preview" -> tools.previewRule(arguments)
            "day" -> tools.setMonthStartDay(arguments)
            else -> tools.deleteRule(arguments)
        }
        assertThat(result["error"] as String).contains(message)
        verifyNoInteractions(search, rules, report)
    }

    private fun login(vararg scopes: AgentScope) {
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken(McpAgentPrincipal("c", "a", USER, scopes.toSet()), null, emptyList())
    }

    private fun entry(amount: Long, excluded: Boolean = false) = LedgerEntry(
        TransactionHistoryRow(UUID.randomUUID(), "버스", LocalDate.of(2026, 12, 2), null, amount, TransactionType.EXPENSE, Category.TRANSPORT_CAR), "교통", excluded,
    )

    companion object {
        private val USER: UUID = UUID.fromString("11111111-1111-1111-1111-111111111111")

        @JvmStatic
        fun invalidCalls() = listOf(
            arrayOf("search" to mapOf("from" to "2026-13-01"), "from must be a date"),
            arrayOf("search" to mapOf("from" to "2026-12-02", "to" to "2026-12-01"), "from must not be after to"),
            arrayOf("search" to mapOf("limit" to 101), "limit must be between 1 and 100"),
            arrayOf("search" to mapOf("category" to "PIZZA"), "category must be one of FOOD"),
            arrayOf("search" to mapOf("minAmount" to 2, "maxAmount" to 1), "minAmount must not be greater"),
            arrayOf("search" to mapOf("minAmount" to 1.5), "minAmount must be between"),
            arrayOf("report" to mapOf("year" to 2026), "given together"),
            arrayOf("preview" to mapOf("type" to "INCOME", "action" to "EXCLUDE"), "a rule needs"),
            arrayOf("preview" to mapOf("titleKeyword" to " ", "action" to "EXCLUDE"), "titleKeyword must be 1 to 100"),
            arrayOf("preview" to mapOf("titleKeyword" to "a", "action" to "LABEL"), "label is required"),
            arrayOf("preview" to mapOf("titleKeyword" to "a", "action" to "EXCLUDE", "label" to "b"), "label is only for"),
            arrayOf("day" to mapOf("day" to 29), "day must be between 1 and 28"),
            arrayOf("day" to emptyMap<String, Any?>(), "day is required"),
            arrayOf("delete" to emptyMap<String, Any?>(), "ruleId is required"),
        )
    }
}
