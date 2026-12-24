package org.example.balogserver.domain.statement

import org.apache.poi.hssf.usermodel.HSSFWorkbook
import org.apache.poi.poifs.crypt.EncryptionInfo
import org.apache.poi.poifs.crypt.EncryptionMode
import org.apache.poi.poifs.filesystem.POIFSFileSystem
import org.apache.poi.ss.usermodel.Workbook
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import java.io.ByteArrayOutputStream
import java.time.LocalDateTime

/** 시험용 가짜 파일. 숫자는 숫자 칸, 날짜·시각은 날짜 칸으로 넣는다. */
object StatementFiles {
    fun xlsx(vararg rows: List<Any?>, prepare: (Workbook) -> Unit = {}) = workbook(XSSFWorkbook(), rows, prepare)
    fun xls(vararg rows: List<Any?>) = workbook(HSSFWorkbook(), rows) {}

    private fun workbook(workbook: Workbook, rows: Array<out List<Any?>>, prepare: (Workbook) -> Unit): ByteArray = workbook.use {
        val sheet = it.createSheet("이용내역")
        val dateStyle = it.createCellStyle().apply { dataFormat = it.creationHelper.createDataFormat().getFormat("yyyy-mm-dd hh:mm") }
        rows.forEachIndexed { rowIndex, values ->
            val row = sheet.createRow(rowIndex)
            values.forEachIndexed { column, value ->
                when (value) {
                    null -> Unit
                    is Number -> row.createCell(column).setCellValue(value.toDouble())
                    is LocalDateTime -> row.createCell(column).apply { setCellValue(value); cellStyle = dateStyle }
                    else -> row.createCell(column).setCellValue(value.toString())
                }
            }
        }
        prepare(it)
        ByteArrayOutputStream().also(it::write).toByteArray()
    }

    fun encrypted(xlsx: ByteArray, password: String): ByteArray = POIFSFileSystem().use { container ->
        val encryptor = EncryptionInfo(EncryptionMode.agile).encryptor.apply { confirmPassword(password) }
        encryptor.getDataStream(container).use { it.write(xlsx) }
        ByteArrayOutputStream().also(container::writeFilesystem).toByteArray()
    }
}
