package org.example.balogserver.infrastructure.mcp

import org.example.balogserver.domain.category.domain.Category
import org.example.balogserver.domain.ledger.domain.LedgerEntry
import org.example.balogserver.domain.ledger.domain.LedgerRule
import org.example.balogserver.domain.ledger.domain.LedgerRuleAction
import org.example.balogserver.domain.ledger.domain.LedgerRuleDraft
import org.example.balogserver.domain.ledger.domain.TransactionCondition
import org.example.balogserver.domain.ledger.service.GetMyLedgerReportService
import org.example.balogserver.domain.ledger.service.LedgerRuleService
import org.example.balogserver.domain.ledger.service.LedgerSide
import org.example.balogserver.domain.ledger.service.SearchLedgerService
import org.example.balogserver.domain.transaction.domain.Transaction.TransactionType
import org.example.balogserver.infrastructure.mcp.auth.AgentScope
import org.example.balogserver.infrastructure.mcp.auth.McpAgentPrincipalResolver
import org.springframework.stereotype.Service
import java.time.YearMonth
import java.util.UUID

/** 거래 검색, 내 규칙, 내 규칙으로 계산한 리포트. 합계는 모두 서버가 계산해 AI가 더하지 않게 한다. */
@Service
class McpLedgerTools(
    private val principalResolver: McpAgentPrincipalResolver,
    private val searchLedgerService: SearchLedgerService,
    private val ledgerRuleService: LedgerRuleService,
    private val getMyLedgerReportService: GetMyLedgerReportService,
) {
    fun searchTransactions(arguments: Map<String, Any?>): Map<String, Any?> = executeTool {
        val args = McpArguments(arguments)
        val from = args.date("from")
        val to = args.date("to")
        if (from != null && to != null && from > to) throw McpInvalidArgumentException("from must not be after to")
        val condition = condition(args)
        val group = args.text("group", MAX_LABEL)
        val limit = args.int("limit", 1..MAX_RESULTS) ?: DEFAULT_RESULTS
        val entries = searchLedgerService.execute(userId(AgentScope.TRANSACTIONS_READ), from, to, condition, group)
        mapOf(
            "matchedCount" to entries.size,
            "expenseTotal" to entries.total(TransactionType.EXPENSE),
            "incomeTotal" to entries.total(TransactionType.INCOME),
            "excludedCount" to entries.count { it.excluded },
            "truncated" to (entries.size > limit),
            "transactions" to entries.take(limit).map(::entry),
        )
    }

    fun getMyReport(arguments: Map<String, Any?>): Map<String, Any?> = executeTool {
        val args = McpArguments(arguments)
        val year = args.int("year", 2000..2100)
        val month = args.int("month", 1..12)
        if ((year == null) != (month == null)) throw McpInvalidArgumentException("year and month must be given together")
        val yearMonth = if (year != null && month != null) YearMonth.of(year, month) else null
        val report = getMyLedgerReportService.execute(userId(AgentScope.REPORTS_READ), yearMonth)
        mapOf(
            "yearMonth" to report.period.month.toString(),
            "startDate" to report.period.start.toString(),
            "endDate" to report.period.end.toString(),
            "inProgress" to report.inProgress,
            "expense" to side(report.expense),
            "income" to side(report.income),
            "excluded" to mapOf(
                "count" to report.excludedCount,
                "expense" to report.excludedExpense,
                "income" to report.excludedIncome,
            ),
        )
    }

    fun listRules(@Suppress("UNUSED_PARAMETER") arguments: Map<String, Any?>): Map<String, Any?> = executeTool {
        val userId = userId(AgentScope.REPORTS_READ)
        mapOf(
            "monthStartDay" to ledgerRuleService.monthStartDay(userId),
            "rules" to ledgerRuleService.list(userId).map(::rule),
        )
    }

    fun previewRule(arguments: Map<String, Any?>): Map<String, Any?> = executeTool {
        val draft = draft(McpArguments(arguments))
        val preview = ledgerRuleService.preview(userId(AgentScope.TRANSACTIONS_READ), draft)
        mapOf(
            "matchedCount" to preview.matchedCount,
            "changedCount" to preview.changes.size,
            "samples" to preview.changes.take(PREVIEW_SAMPLES).map {
                entry(it.after) + mapOf("previousGroup" to it.before.group, "previouslyExcluded" to it.before.excluded)
            },
        )
    }

    fun saveRule(arguments: Map<String, Any?>): Map<String, Any?> = executeTool {
        val draft = draft(McpArguments(arguments))
        val saved = ledgerRuleService.save(userId(AgentScope.RULES_WRITE), draft)
        mapOf("rule" to rule(saved.rule), "alreadyExisted" to saved.alreadyExisted)
    }

    fun deleteRule(arguments: Map<String, Any?>): Map<String, Any?> = executeTool {
        val ruleId = McpArguments(arguments).long("ruleId", 1..Long.MAX_VALUE).orMissing("ruleId")
        if (!ledgerRuleService.delete(userId(AgentScope.RULES_WRITE), ruleId)) throw McpInvalidArgumentException("rule $ruleId does not exist")
        mapOf("deletedRuleId" to ruleId)
    }

    fun setMonthStartDay(arguments: Map<String, Any?>): Map<String, Any?> = executeTool {
        val day = McpArguments(arguments).int("day", 1..28).orMissing("day")
        ledgerRuleService.setMonthStartDay(userId(AgentScope.RULES_WRITE), day)
        mapOf("monthStartDay" to day)
    }

    private fun userId(scope: AgentScope): UUID = principalResolver.requireScope(scope).linkedUserId

    private fun condition(args: McpArguments): TransactionCondition {
        val minAmount = args.long("minAmount", 0..MAX_AMOUNT)
        val maxAmount = args.long("maxAmount", 0..MAX_AMOUNT)
        if (minAmount != null && maxAmount != null && minAmount > maxAmount) {
            throw McpInvalidArgumentException("minAmount must not be greater than maxAmount")
        }
        return TransactionCondition(
            args.text("titleKeyword", MAX_KEYWORD),
            args.enum("type", TransactionType.entries),
            args.enum("category", Category.entries),
            minAmount,
            maxAmount,
        )
    }

    private fun draft(args: McpArguments): LedgerRuleDraft {
        val condition = condition(args)
        if (condition.copy(type = null) == TransactionCondition()) {
            throw McpInvalidArgumentException("a rule needs titleKeyword, category, minAmount or maxAmount")
        }
        val action = args.enum("action", LedgerRuleAction.entries).orMissing("action")
        val label = args.text("label", MAX_LABEL)
        when (action) {
            LedgerRuleAction.LABEL -> label.orMissing("label")
            LedgerRuleAction.EXCLUDE -> if (label != null) throw McpInvalidArgumentException("label is only for action LABEL")
        }
        return LedgerRuleDraft(condition, action, label)
    }

    private fun entry(entry: LedgerEntry): Map<String, Any?> = mapOf(
        "transactionId" to entry.transaction.transactionId.toString(),
        "title" to entry.transaction.title,
        "amount" to entry.transaction.amount,
        "type" to entry.transaction.type?.name,
        "transactionDate" to entry.transaction.transactionDate.toString(),
        "category" to entry.transaction.category.name,
        "group" to entry.group,
        "excluded" to entry.excluded,
    )

    private fun rule(rule: LedgerRule): Map<String, Any?> = mapOf(
        "ruleId" to rule.id,
        "titleKeyword" to rule.titleKeyword,
        "type" to rule.type?.name,
        "category" to rule.category?.name,
        "minAmount" to rule.minAmount,
        "maxAmount" to rule.maxAmount,
        "action" to rule.action.name,
        "label" to rule.label,
    )

    private fun side(side: LedgerSide): Map<String, Any?> = mapOf(
        "total" to side.total,
        "previousTotal" to side.previousTotal,
        "groups" to side.groups.map {
            mapOf("name" to it.name, "count" to it.count, "amount" to it.amount, "previousAmount" to it.previousAmount)
        },
    )

    private fun List<LedgerEntry>.total(type: TransactionType) =
        filter { !it.excluded && it.transaction.type == type }.sumOf { it.transaction.amount ?: 0L }

    private companion object {
        const val MAX_KEYWORD = 100
        const val MAX_LABEL = 50
        const val MAX_AMOUNT = 1_000_000_000_000L
        const val DEFAULT_RESULTS = 30
        const val MAX_RESULTS = 100
        const val PREVIEW_SAMPLES = 10
    }
}
