package org.example.balogserver.domain.statement.parser

import org.apache.poi.EncryptedDocumentException
import org.apache.poi.ss.usermodel.Cell
import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.ss.usermodel.DateUtil
import org.apache.poi.ss.usermodel.Sheet
import org.apache.poi.ss.usermodel.WorkbookFactory
import org.example.balogserver.domain.statement.parser.StatementFileException.Code
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.io.ByteArrayInputStream
import java.math.BigDecimal
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset

data class StatementTable(val name: String, val rows: List<List<String>>)

/**
 * 카드사·은행이 주는 파일을 글자 표로 바꾼다.
 * 확장자는 믿지 않는다. 이름만 .xls이고 속은 웹 표(HTML)나 CSV인 파일이 흔하다.
 */
object StatementFileReader {
    private const val MAX_ROWS = 20_000
    private const val MAX_COLUMNS = 100
    private const val HEADER_AREA = 40
    private val MS949: Charset = Charset.forName("MS949")

    fun read(bytes: ByteArray, password: String?): List<StatementTable> {
        val tables = when {
            bytes.isEmpty() -> throw StatementFileException(Code.EMPTY, "빈 파일이에요.")
            bytes.startsWith(0x50, 0x4B) || bytes.startsWith(0xD0, 0xCF, 0x11, 0xE0) -> readWorkbook(bytes, password)
            bytes.startsWith(0x25, 0x50, 0x44, 0x46) -> throw StatementFileException(Code.UNSUPPORTED, "PDF는 읽지 못해요. 엑셀이나 CSV로 받아 주세요.")
            else -> readText(decode(bytes))
        }.map { table -> table.copy(rows = table.rows.map { row -> row.map(::clean) }) }
            .filter { table -> table.rows.any { row -> row.any(String::isNotEmpty) } }
        if (tables.isEmpty()) throw StatementFileException(Code.EMPTY, "표를 찾지 못했어요.")
        if (tables.any { it.rows.size > MAX_ROWS }) throw StatementFileException(Code.UNSUPPORTED, "줄이 너무 많아요. 기간을 나눠서 받아 주세요.")
        return tables
    }

    private fun readWorkbook(bytes: ByteArray, password: String?): List<StatementTable> = try {
        WorkbookFactory.create(ByteArrayInputStream(bytes), password?.ifEmpty { null }).use { workbook ->
            (0 until workbook.numberOfSheets).filterNot(workbook::isSheetHidden).map { readSheet(workbook.getSheetAt(it)) }
        }
    } catch (_: EncryptedDocumentException) {
        if (password.isNullOrEmpty()) throw StatementFileException(Code.PASSWORD_REQUIRED, "비밀번호가 걸린 파일이에요.")
        throw StatementFileException(Code.WRONG_PASSWORD, "비밀번호가 맞지 않아요.")
    } catch (exception: StatementFileException) {
        throw exception
    } catch (_: Exception) {
        throw StatementFileException(Code.UNSUPPORTED, "엑셀 파일을 열지 못했어요. 파일이 깨졌거나 모르는 형식이에요.")
    }

    private fun readSheet(sheet: Sheet): StatementTable {
        if (sheet.lastRowNum >= MAX_ROWS) throw StatementFileException(Code.UNSUPPORTED, "줄이 너무 많아요. 기간을 나눠서 받아 주세요.")
        val rows = (0..sheet.lastRowNum).map { rowIndex ->
            val row = sheet.getRow(rowIndex)
            MutableList(row?.lastCellNum?.toInt()?.coerceIn(0, MAX_COLUMNS) ?: 0) { row?.getCell(it)?.let(::cellText).orEmpty() }
        }
        // 합쳐진 제목 칸은 첫 칸에만 글자가 있어, 제목이 있을 만한 윗부분만 나머지 칸도 채운다.
        sheet.mergedRegions.filter { it.lastRow < HEADER_AREA && it.lastColumn < MAX_COLUMNS }.forEach { region ->
            val text = rows.getOrNull(region.firstRow)?.getOrNull(region.firstColumn).orEmpty()
            for (rowIndex in region.firstRow..region.lastRow) {
                val row = rows.getOrNull(rowIndex) ?: continue
                while (row.size <= region.lastColumn) row.add("")
                for (column in region.firstColumn..region.lastColumn) if (row[column].isBlank()) row[column] = text
            }
        }
        return StatementTable(sheet.sheetName, rows)
    }

    private fun cellText(cell: Cell): String {
        val type = if (cell.cellType == CellType.FORMULA) cell.cachedFormulaResultType else cell.cellType
        return when (type) {
            CellType.STRING -> cell.stringCellValue
            CellType.BOOLEAN -> cell.booleanCellValue.toString()
            CellType.NUMERIC ->
                if (DateUtil.isCellDateFormatted(cell)) cell.localDateTimeCellValue.withNano(0).toString()
                else BigDecimal.valueOf(cell.numericCellValue).stripTrailingZeros().toPlainString()
            else -> ""
        }
    }

    private fun decode(bytes: ByteArray): String = when {
        bytes.startsWith(0xEF, 0xBB, 0xBF) -> String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        bytes.startsWith(0xFF, 0xFE) || bytes.startsWith(0xFE, 0xFF) -> String(bytes, Charsets.UTF_16)
        else -> try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            String(bytes, MS949)
        }
    }

    private fun readText(text: String): List<StatementTable> {
        if (text.contains("<table", ignoreCase = true)) {
            // 표 안에 표를 넣은 파일은 가장 안쪽 표만 읽는다.
            return Jsoup.parse(text).select("table").filter { it.select("table").size == 1 }.mapIndexed { index, table -> StatementTable("표 ${index + 1}", readHtmlTable(table)) }
        }
        if (text.any { it == '\u0000' } || text.trimStart().startsWith("<")) throw StatementFileException(Code.UNSUPPORTED, "모르는 형식이에요. 엑셀이나 CSV로 받아 주세요.")
        return listOf(StatementTable("CSV", readCsv(text)))
    }

    private fun readHtmlTable(table: Element): List<List<String>> {
        val grid = ArrayList<MutableList<String?>>()
        table.select("tr").take(MAX_ROWS + 1).forEachIndexed { rowIndex, tr ->
            while (grid.size <= rowIndex) grid.add(ArrayList())
            var column = 0
            tr.children().filter { it.tagName() == "td" || it.tagName() == "th" }.forEach { cell ->
                while (grid[rowIndex].getOrNull(column) != null) column++
                val columnSpan = (cell.attr("colspan").toIntOrNull() ?: 1).coerceIn(1, MAX_COLUMNS)
                val rowSpan = (cell.attr("rowspan").toIntOrNull() ?: 1).coerceIn(1, HEADER_AREA)
                for (r in rowIndex until rowIndex + rowSpan) {
                    while (grid.size <= r) grid.add(ArrayList())
                    for (c in column until minOf(column + columnSpan, MAX_COLUMNS)) {
                        while (grid[r].size <= c) grid[r].add(null)
                        grid[r][c] = cell.text()
                    }
                }
                column += columnSpan
            }
        }
        return grid.map { row -> row.map { it.orEmpty() } }
    }

    private fun readCsv(text: String): List<List<String>> {
        val sample = text.lineSequence().take(HEADER_AREA).joinToString("\n")
        val separator = listOf(',', '\t', ';').maxBy { candidate -> sample.count { it == candidate } }
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val field = StringBuilder()
        var quoted = false
        var index = 0
        fun endField() { row.add(field.toString()); field.setLength(0) }
        fun endRow() { endField(); rows.add(row); row = ArrayList() }
        while (index < text.length) {
            val character = text[index]
            when {
                quoted && character == '"' && text.getOrNull(index + 1) == '"' -> { field.append('"'); index++ }
                character == '"' && (quoted || field.isBlank()) -> { quoted = !quoted }
                quoted -> field.append(character)
                character == separator -> endField()
                character == '\n' -> endRow()
                character != '\r' -> field.append(character)
            }
            index++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) endRow()
        return rows
    }

    private fun clean(text: String) = text.replace('\u00A0', ' ').replace(Regex("\\s+"), " ").trim()

    private fun ByteArray.startsWith(vararg prefix: Int) = size >= prefix.size && prefix.indices.all { this[it] == prefix[it].toByte() }
}
