package io.github.anderescaray.cents.shared

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.math.BigDecimal

/** A file with everything in the space, for a spreadsheet. Works with no connection. */
@Composable
internal fun rememberSpaceExport(
    space: Space,
    vm: SharedViewModel,
): () -> Unit {
    val resolver = LocalContext.current.contentResolver
    val launcher =
        rememberLauncherForActivityResult(CreateDocument("text/csv")) { uri ->
            if (uri != null) {
                vm.perform {
                    withContext(Dispatchers.IO) {
                        checkNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(space.csv().toByteArray()) }
                    }
                    space.id
                }
            }
        }
    return { launcher.launch("${space.name.ifBlank { "cents" }}.csv") }
}

/** One row a record, and a column a person with what they had to put in. */
internal fun Space.csv(): String {
    val people = members.entries.toList()
    val header =
        listOf("date", "type", "title", "category", "account", "paid_by", "amount", "currency") +
            people.map { it.value }
    val shared =
        expenses.values.map { expense ->
            val type =
                if (expense.settlement) {
                    "payment"
                } else if (expense.refund) {
                    "refund"
                } else {
                    "expense"
                }
            listOf(
                expense.date,
                type,
                expense.title,
                categoryName(expense.category),
                "",
                members[expense.payer].orEmpty(),
                expense.cents.decimal(),
                currency,
            ) + people.map { (id, _) -> expense.shares[id]?.decimal().orEmpty() }
        }
    val names = household.accounts.associate { it.id to it.name }
    val joint =
        household.ledger.map { entry ->
            listOf(
                entry.date,
                entry.kind.name.lowercase(),
                entry.name,
                categoryName(entry.category),
                names[entry.accountId].orEmpty(),
                members[entry.memberId].orEmpty(),
                entry.cents.decimal(),
                entry.currency,
            ) + people.map { "" }
        }
    return (listOf(header) + (shared + joint).sortedBy { it.first() })
        .joinToString("\r\n", postfix = "\r\n") { row -> row.joinToString(",", transform = ::cell) }
}

private fun Long.decimal() = BigDecimal.valueOf(this, 2).toPlainString()

/** Quoted when it has to be, and never something a spreadsheet would run as a formula. */
private fun cell(text: String): String {
    val safe =
        if (text.firstOrNull() in setOf('=', '+', '@', '\t') ||
            (text.startsWith("-") && text.toBigDecimalOrNull() == null)
        ) {
            "'$text"
        } else {
            text
        }
    return if (safe.any { it in ",\"\r\n" }) "\"${safe.replace("\"", "\"\"")}\"" else safe
}
