package org.example.balogserver.domain.statement.presentation

import com.fasterxml.jackson.databind.ObjectMapper
import io.swagger.v3.oas.annotations.Hidden
import org.example.balogserver.domain.statement.parser.StatementColumns
import org.example.balogserver.domain.statement.parser.StatementFileException
import org.example.balogserver.domain.statement.service.StatementImportService
import org.example.balogserver.domain.statement.service.StatementPreview
import org.example.balogserver.domain.statement.service.StatementSaveResult
import org.example.balogserver.domain.statement.service.StatementUpload
import org.example.balogserver.domain.user.config.SingleUserProperties
import org.springframework.core.io.ClassPathResource
import org.springframework.core.io.Resource
import org.springframework.http.CacheControl
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import java.time.LocalDate
import java.time.LocalDateTime

data class StatementImportResponse(val id: Long, val fileName: String, val saved: Int, val deleted: Int, val firstDate: LocalDate?, val lastDate: LocalDate?, val createdAt: LocalDateTime)

@Hidden
@RestController
@RequestMapping("/import")
class StatementImportController(
    private val service: StatementImportService,
    private val singleUser: SingleUserProperties,
    private val objectMapper: ObjectMapper,
) {
    @GetMapping
    fun page() = asset("index.html", MediaType.TEXT_HTML)

    @GetMapping("/app.js")
    fun script() = asset("app.js", MediaType("text", "javascript"))

    @GetMapping("/style.css")
    fun style() = asset("style.css", MediaType("text", "css"))

    @PostMapping("/preview")
    fun preview(@RequestParam file: MultipartFile, @RequestParam(required = false) password: String?, @RequestParam(required = false) table: Int?, @RequestParam(required = false) columns: String?): StatementPreview =
        service.preview(singleUser.id, upload(file, password, table, columns))

    @PostMapping("/save")
    fun save(@RequestParam file: MultipartFile, @RequestParam(required = false) password: String?, @RequestParam(required = false) table: Int?, @RequestParam(required = false) columns: String?, @RequestParam lines: Set<Int>): StatementSaveResult =
        service.save(singleUser.id, upload(file, password, table, columns), lines)

    @GetMapping("/history")
    fun history() = service.list(singleUser.id).map {
        StatementImportResponse(requireNotNull(it.id), it.fileName, it.savedCount, it.deletedCount, it.firstDate, it.lastDate, it.createdAt)
    }

    @DeleteMapping("/history/{id}")
    fun undo(@PathVariable id: Long): ResponseEntity<Map<String, Int>> =
        service.undo(singleUser.id, id)?.let { ResponseEntity.ok(mapOf("deleted" to it)) } ?: ResponseEntity.notFound().build()

    @ExceptionHandler(StatementFileException::class)
    fun unreadable(exception: StatementFileException) = ResponseEntity.unprocessableEntity().body(mapOf("code" to exception.code.name, "message" to exception.message))

    private fun upload(file: MultipartFile, password: String?, table: Int?, columns: String?): StatementUpload {
        val chosen = columns?.takeIf(String::isNotBlank)?.let {
            runCatching { objectMapper.readValue(it, StatementColumns::class.java) }.getOrElse { throw StatementFileException(StatementFileException.Code.INVALID_COLUMNS, "열을 다시 골라 주세요.") }
        }
        return StatementUpload(file.originalFilename?.ifBlank { null } ?: "이름 없는 파일", file.bytes, password, table, chosen)
    }

    private fun asset(name: String, type: MediaType): ResponseEntity<Resource> =
        ResponseEntity.ok().contentType(MediaType(type, Charsets.UTF_8)).cacheControl(CacheControl.noCache()).body(ClassPathResource("statement-import/$name"))
}
