package org.example.balogserver.domain.ledger.domain

import org.example.balogserver.domain.category.domain.Category
import org.example.balogserver.domain.transaction.domain.Transaction
import org.example.balogserver.domain.transaction.domain.repository.TransactionHistoryRow
import java.text.Normalizer
import java.util.Locale

/** 거래 검색과 규칙이 함께 쓰는 조건. 비어 있는 항목은 따지지 않는다. */
data class TransactionCondition(
    val titleKeyword: String? = null,
    val type: Transaction.TransactionType? = null,
    val category: Category? = null,
    val minAmount: Long? = null,
    val maxAmount: Long? = null,
) {
    private val normalizedKeyword = titleKeyword?.let(::normalize)

    fun matches(transaction: TransactionHistoryRow): Boolean {
        val amount = transaction.amount ?: 0L
        return (normalizedKeyword == null || transaction.title?.let { normalizedKeyword in normalize(it) } == true) &&
            (type == null || transaction.type == type) &&
            (category == null || transaction.category == category) &&
            (minAmount == null || amount >= minAmount) &&
            (maxAmount == null || amount <= maxAmount)
    }

    companion object {
        private val WHITESPACE = Regex("\\s+")

        /** '배달의 민족'과 '배달의민족', 대소문자를 같은 이름으로 본다. */
        fun normalize(text: String): String =
            Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase(Locale.ROOT).replace(WHITESPACE, "")
    }
}
