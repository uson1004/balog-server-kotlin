package org.example.balogserver.domain.statement.parser

/** 화면에 그대로 보여 줄 수 있는 안내. 거래 내용은 넣지 않는다. */
class StatementFileException(val code: Code, message: String) : RuntimeException(message) {
    enum class Code { PASSWORD_REQUIRED, WRONG_PASSWORD, UNSUPPORTED, EMPTY, INVALID_COLUMNS }
}
