package org.example.balogserver.domain.statement.service

import org.example.balogserver.domain.category.domain.Category
import org.example.balogserver.domain.ledger.domain.TransactionCondition.Companion.normalize
import org.example.balogserver.domain.statement.parser.ParsedStatement
import org.example.balogserver.domain.statement.parser.StatementCategorizer
import org.example.balogserver.domain.statement.parser.StatementRow
import org.example.balogserver.domain.transaction.domain.Transaction.TransactionType
import java.time.LocalDate
import java.util.UUID

/** 이미 저장된 거래 가운데 견주는 데 필요한 것만 */
data class SavedTransaction(val id: UUID, val date: LocalDate, val title: String?, val amount: Long, val type: TransactionType, val key: String?, val fromNotification: Boolean)

enum class PlanState {
    /** 새 거래 */
    NEW,
    /** 사람이 보고 정할 것 */
    CHECK,
    /** 전에 저장한 거래가 취소됨. 고르면 그 거래를 지운다. */
    DELETE_SAVED,
    /** 이미 저장됨 */
    SAVED,
    /** 취소돼서 저장하지 않음 */
    CANCELED,
}

data class PlannedRow(
    val line: Int,
    val date: LocalDate,
    val title: String,
    val amount: Long,
    val type: TransactionType,
    val category: Category,
    val state: PlanState,
    /** 처음에 체크해 둘지 */
    val selected: Boolean,
    val reason: String?,
    val key: String,
    val deleteId: UUID? = null,
) {
    val categoryName: String get() = category.displayName
    val selectable: Boolean get() = state == PlanState.NEW || state == PlanState.CHECK || state == PlanState.DELETE_SAVED
}

/** 파일의 줄마다 저장할지, 지울지, 그냥 둘지 정한다. DB를 건드리지 않는다. */
object StatementPlanner {
    /** 저장된 거래를 어디까지 거슬러 견줄지. 취소는 결제보다 한참 뒤에 올 수 있다. */
    const val LOOK_BACK_DAYS = 180L

    fun plan(statement: ParsedStatement, saved: List<SavedTransaction>): List<PlannedRow> {
        val savedByKey = saved.filter { it.key != null }.associateBy { it.key }
        val fileKeys = statement.rows.mapTo(HashSet()) { it.key }
        val otherSaved = saved.filter { it.key !in fileKeys }.toMutableList()
        val results = HashMap<StatementRow, PlannedRow>()
        val purchases = statement.rows.filter { !it.canceled && !it.refund }
        val free = purchases.toMutableList()
        val maybeCanceled = HashSet<StatementRow>()

        fun put(row: StatementRow, state: PlanState, selected: Boolean, reason: String?, type: TransactionType = row.type, deleteId: UUID? = null) {
            results[row] = PlannedRow(row.line, row.date, row.title, row.amount, type, StatementCategorizer.categorize(row.title, row.hint, type), state, selected, reason, row.key, deleteId)
        }
        fun cancelPurchase(row: StatementRow) {
            free.remove(row)
            val before = savedByKey[row.key]
            if (before == null) put(row, PlanState.CANCELED, false, "취소된 결제")
            else put(row, PlanState.DELETE_SAVED, true, "전에 저장한 뒤 취소된 결제예요. 저장된 거래를 지워요.", deleteId = before.id)
        }
        fun samePurchase(row: StatementRow, other: StatementRow) = other.amount == row.amount && other.date <= row.date && normalize(other.title) == normalize(row.title)
        fun checkSaved(row: StatementRow): Boolean {
            val before = otherSaved.filter { it.type == TransactionType.EXPENSE && it.amount == row.amount && it.date <= row.date && it.title?.let(::normalize) == normalize(row.title) }.maxByOrNull { it.date } ?: return false
            otherSaved.remove(before)
            put(row, PlanState.DELETE_SAVED, false, "${before.date}에 저장한 결제의 취소일 수 있어요. 고르면 그 거래를 지워요.", deleteId = before.id)
            return true
        }

        // 마이너스 줄: 같은 파일의 원래 결제와 짝을 지어 둘 다 뺀다.
        statement.rows.filter { it.refund }.sortedBy { it.date }.forEach { refund ->
            val original = free.filter { samePurchase(refund, it) }.maxWithOrNull(compareBy({ it.approval != null && it.approval == refund.approval }, { it.date }))
            when {
                original != null -> { cancelPurchase(original); put(refund, PlanState.CANCELED, false, "${original.line}번째 줄 결제의 취소") }
                savedByKey[refund.key] != null -> put(refund, PlanState.SAVED, false, null, TransactionType.INCOME)
                checkSaved(refund) -> Unit
                else -> put(refund, PlanState.CHECK, false, "원래 결제를 못 찾은 취소예요(일부 취소일 수 있음). 고르면 돌려받은 돈으로 넣어요.", TransactionType.INCOME)
            }
        }
        // 상태가 '취소'인 줄: 이 줄이 결제 자체일 수도, 앞 결제를 취소한 별도 줄일 수도 있다.
        statement.rows.filter { it.canceled }.forEach { row ->
            val sameApproval = row.approval?.let { approval -> free.firstOrNull { it.approval == approval && samePurchase(row, it) } }
            when {
                sameApproval != null -> { cancelPurchase(sameApproval); put(row, PlanState.CANCELED, false, "${sameApproval.line}번째 줄 결제의 취소") }
                savedByKey[row.key] != null -> cancelPurchase(row)
                else -> {
                    val candidate = free.filter { it !in maybeCanceled && samePurchase(row, it) }.maxByOrNull { it.date }
                    if (candidate != null) maybeCanceled.add(candidate)
                    if (candidate != null || !checkSaved(row)) put(row, PlanState.CANCELED, false, "취소된 결제")
                }
            }
        }
        free.forEach { row ->
            // 다른 형식의 파일이나 결제 알림으로 이미 들어온 거래일 수 있다. 하나의 저장된 거래는 한 줄하고만 견준다.
            val similar = if (savedByKey[row.key] != null) null else otherSaved.firstOrNull {
                it.date == row.date && it.amount == row.amount && it.type == row.type && (it.fromNotification || it.title?.let(::normalize) == normalize(row.title))
            }
            when {
                savedByKey[row.key] != null -> put(row, PlanState.SAVED, false, null)
                similar != null -> { otherSaved.remove(similar); put(row, PlanState.CHECK, false, "같은 날 같은 금액의 거래(${similar.title ?: "이름 없음"})가 이미 있어요.") }
                row in maybeCanceled -> put(row, PlanState.CHECK, false, "이름과 금액이 같은 취소가 있어요. 취소된 결제면 고르지 마세요.")
                statement.bank && row.type == TransactionType.EXPENSE && StatementCategorizer.isCardBill(row.title, row.hint) ->
                    put(row, PlanState.CHECK, false, "카드값이에요. 카드 내역도 올리면 두 번 세게 돼요.")
                else -> put(row, PlanState.NEW, true, null)
            }
        }
        return statement.rows.map(results::getValue)
    }
}
