package org.example.balogserver.domain.statement.service

import com.fasterxml.jackson.databind.ObjectMapper
import org.example.balogserver.domain.statement.domain.StatementColumnChoice
import org.example.balogserver.domain.statement.domain.StatementImport
import org.example.balogserver.domain.statement.domain.repository.StatementColumnChoiceRepository
import org.example.balogserver.domain.statement.domain.repository.StatementImportRepository
import org.example.balogserver.domain.statement.parser.SkippedLine
import org.example.balogserver.domain.statement.parser.StatementColumns
import org.example.balogserver.domain.statement.parser.StatementFileException
import org.example.balogserver.domain.statement.parser.StatementFileReader
import org.example.balogserver.domain.statement.parser.StatementParser
import org.example.balogserver.domain.statement.parser.StatementTable
import org.example.balogserver.domain.transaction.domain.Transaction
import org.example.balogserver.domain.transaction.domain.repository.TransactionRepository
import org.example.balogserver.domain.user.domain.repository.UserRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

/** 올린 파일. chosen은 사용자가 화면에서 직접 고른 열이고, 표가 여러 개면 table이 그 순서다. */
class StatementUpload(val fileName: String, val bytes: ByteArray, val password: String?, val table: Int?, val chosen: StatementColumns?)

data class StatementPreview(
    val tables: List<String>,
    val table: Int,
    /** 못 찾았으면 null. 그때는 rows가 비고 화면에서 열을 고른다. */
    val columns: StatementColumns?,
    val guessedHeaderRow: Int,
    val sample: List<List<String>>,
    val rows: List<PlannedRow>,
    val skipped: List<SkippedLine>,
)

data class StatementSaveResult(val importId: Long?, val saved: Int, val deleted: Int)

@Service
class StatementImportService(
    private val transactions: TransactionRepository,
    private val imports: StatementImportRepository,
    private val choices: StatementColumnChoiceRepository,
    private val users: UserRepository,
    private val objectMapper: ObjectMapper,
    private val clock: Clock,
) {
    @Transactional(readOnly = true)
    fun preview(userId: UUID, upload: StatementUpload): StatementPreview {
        val tables = StatementFileReader.read(upload.bytes, upload.password)
        val (tableIndex, columns) = findColumns(tables, upload)
        val table = tables[tableIndex]
        val sample = table.rows.take(SAMPLE_ROWS).map { row -> row.take(SAMPLE_COLUMNS).map { it.take(60) } }
        val guess = StatementColumns.guessHeaderRow(table)
        val names = tables.map { it.name }
        if (columns == null) return StatementPreview(names, tableIndex, null, guess, sample, emptyList(), emptyList())
        val statement = StatementParser.parse(table, columns, today())
        val rows = if (statement.rows.isEmpty()) emptyList() else StatementPlanner.plan(statement, savedAround(userId, statement.rows.minOf { it.date }, statement.rows.maxOf { it.date }))
        return StatementPreview(names, tableIndex, columns, guess, sample, rows, statement.skipped)
    }

    /** 파일을 처음부터 다시 읽고 계산해, 고른 줄 가운데 지금도 저장할 수 있는 것만 반영한다. */
    @Transactional
    fun save(userId: UUID, upload: StatementUpload, lines: Set<Int>): StatementSaveResult {
        val preview = preview(userId, upload)
        val columns = preview.columns ?: throw StatementFileException(StatementFileException.Code.INVALID_COLUMNS, "날짜, 이름, 금액 열을 먼저 골라 주세요.")
        val selected = preview.rows.filter { it.selectable && it.line in lines }
        if (selected.isEmpty()) return StatementSaveResult(null, 0, 0)
        val (deleting, saving) = selected.partition { it.state == PlanState.DELETE_SAVED }
        val record = imports.save(
            StatementImport(userId, upload.fileName.take(255), saving.size, deleting.size, selected.minOf { it.date }, selected.maxOf { it.date }, LocalDateTime.now(clock)),
        )
        val user = users.getReferenceById(userId)
        transactions.saveAll(
            saving.map { row ->
                Transaction.builder().user(user).category(row.category).type(row.type).amount(row.amount).description(row.title)
                    .source(Transaction.TransactionSource.IMPORT).categorySource(Transaction.CategorySource.IMPORT)
                    .idempotencyKey(row.key).transactionDate(row.date).statementImportId(record.id).build()
            },
        )
        deleteAll(transactions.findAllById(deleting.mapNotNull { it.deleteId }).filter { it.user.id == userId })
        if (upload.chosen != null) rememberChoice(StatementFileReader.read(upload.bytes, upload.password)[preview.table], columns)
        return StatementSaveResult(record.id, saving.size, deleting.size)
    }

    @Transactional(readOnly = true)
    fun list(userId: UUID): List<StatementImport> = imports.findTop50ByUserIdOrderByIdDesc(userId)

    /** 그 파일에서 온 거래를 모두 지운다. 없는 번호면 null. */
    @Transactional
    fun undo(userId: UUID, importId: Long): Int? {
        val record = imports.findByIdAndUserId(importId, userId) ?: return null
        val rows = transactions.findAllByUser_IdAndStatementImportId(userId, importId)
        deleteAll(rows)
        imports.delete(record)
        return rows.size
    }

    private fun deleteAll(rows: List<Transaction>) {
        if (rows.isEmpty()) return
        transactions.unlinkRecurringPayments(rows.map { requireNotNull(it.id) })
        transactions.deleteAllInBatch(rows)
    }

    private fun findColumns(tables: List<StatementTable>, upload: StatementUpload): Pair<Int, StatementColumns?> {
        if (upload.table != null && upload.table !in tables.indices) throw StatementFileException(StatementFileException.Code.INVALID_COLUMNS, "없는 표예요.")
        if (upload.chosen != null) {
            val index = upload.table ?: 0
            if (!upload.chosen.isValidFor(tables[index])) throw StatementFileException(StatementFileException.Code.INVALID_COLUMNS, "날짜, 이름, 금액 열을 골라 주세요.")
            return index to upload.chosen
        }
        val candidates = if (upload.table != null) listOf(upload.table) else tables.indices.toList()
        // 표가 여럿이면 거래로 읽히는 줄이 가장 많은 표를 쓴다.
        return candidates.mapNotNull { index -> (remembered(tables[index]) ?: StatementColumns.detect(tables[index]))?.let { index to it } }
            .maxByOrNull { (index, columns) -> StatementParser.parse(tables[index], columns, today()).rows.size }
            ?: (candidates.maxBy { tables[it].rows.size } to null)
    }

    private fun remembered(table: StatementTable): StatementColumns? {
        val rowBySignature = table.rows.take(SAMPLE_ROWS).withIndex().filter { (_, row) -> row.count(String::isNotEmpty) >= 3 }
            .associate { (index, row) -> StatementColumns.signature(row) to index }
        val choice = choices.findAllById(rowBySignature.keys).firstOrNull() ?: return null
        return objectMapper.readValue(choice.columnsJson, StatementColumns::class.java)
            .copy(headerRow = rowBySignature.getValue(choice.headerSignature)).takeIf { it.isValidFor(table) }
    }

    private fun rememberChoice(table: StatementTable, columns: StatementColumns) {
        choices.save(StatementColumnChoice(StatementColumns.signature(table.rows[columns.headerRow]), objectMapper.writeValueAsString(columns), LocalDateTime.now(clock)))
    }

    private fun savedAround(userId: UUID, first: LocalDate, last: LocalDate) =
        transactions.findAllByUser_IdAndTransactionDateBetween(userId, first.minusDays(StatementPlanner.LOOK_BACK_DAYS), last).map {
            SavedTransaction(requireNotNull(it.id), it.transactionDate, it.description, it.amount ?: 0, it.type, it.idempotencyKey, it.source == Transaction.TransactionSource.NOTIFICATION)
        }

    private fun today() = LocalDate.now(clock.withZone(SEOUL))

    private companion object {
        const val SAMPLE_ROWS = 40
        const val SAMPLE_COLUMNS = 40
        val SEOUL: ZoneId = ZoneId.of("Asia/Seoul")
    }
}
