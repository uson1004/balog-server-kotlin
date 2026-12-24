package org.example.balogserver.infrastructure.mcp

import org.example.balogserver.infrastructure.mcp.auth.McpScopeDeniedException
import java.time.LocalDate
import java.time.format.DateTimeParseException

class McpInvalidArgumentException(message: String) : RuntimeException(message)

/** 잘못된 인자와 권한 부족을 MCP 도구의 오류 결과로 바꾼다. */
internal fun executeTool(query: () -> Map<String, Any?>): Map<String, Any?> = try {
    query()
} catch (exception: McpInvalidArgumentException) {
    mapOf("error" to checkNotNull(exception.message))
} catch (_: McpScopeDeniedException) {
    mapOf("error" to "missing required MCP scope")
}

/** 없거나 null이면 null, 있으면 형식과 범위를 검사해 돌려준다. */
internal class McpArguments(private val values: Map<String, Any?>) {
    fun long(name: String, range: LongRange): Long? {
        val value = values[name] ?: return null
        val number = value as? Number ?: throw outOfRange(name, range)
        if (number.toDouble() != Math.rint(number.toDouble()) || number.toLong() !in range) throw outOfRange(name, range)
        return number.toLong()
    }

    fun int(name: String, range: IntRange): Int? = long(name, range.first.toLong()..range.last.toLong())?.toInt()

    fun text(name: String, maxLength: Int): String? {
        val value = values[name] ?: return null
        val text = (value as? String)?.trim() ?: throw McpInvalidArgumentException("$name must be a string")
        if (text.isEmpty() || text.length > maxLength) throw McpInvalidArgumentException("$name must be 1 to $maxLength characters")
        return text
    }

    fun date(name: String): LocalDate? {
        val text = text(name, 10) ?: return null
        return try {
            LocalDate.parse(text)
        } catch (_: DateTimeParseException) {
            throw McpInvalidArgumentException("$name must be a date like 2026-12-25")
        }
    }

    fun <E : Enum<E>> enum(name: String, entries: List<E>): E? {
        val value = values[name] ?: return null
        return entries.firstOrNull { it.name == value }
            ?: throw McpInvalidArgumentException("$name must be one of ${entries.joinToString { it.name }}")
    }

    private fun outOfRange(name: String, range: LongRange) =
        McpInvalidArgumentException("$name must be between ${range.first} and ${range.last}")
}

internal fun <T : Any> T?.orMissing(name: String): T = this ?: throw McpInvalidArgumentException("$name is required")
