package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.Transaction
import io.github.anderescaray.cents.domain.model.TransactionKind
import io.github.anderescaray.cents.household.HouseEntry
import io.github.anderescaray.cents.household.HouseKind
import io.github.anderescaray.cents.household.contribution
import io.github.anderescaray.cents.ui.components.CentsActionSheet
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.CentsSheetAction
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.theme.CentsDimens
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** One thing a movement could be to a space, and how to say so. */
private data class Meaning(
    val title: String,
    val detail: String? = null,
    val choose: () -> Unit,
)

/**
 * What a movement of the owner's is to people or to one of their spaces. The movement stays the
 * bank's: only what is chosen here reaches a space, never its account, its category or its note.
 */
@Composable
internal fun ShareMovement(
    movement: Transaction,
    open: Boolean = false,
) {
    val vm: SharedViewModel = hiltViewModel()
    ShareMovementContent(movement = movement, vm = vm, open = open)
}

@Composable
internal fun ShareMovementContent(
    movement: Transaction,
    vm: SharedViewModel,
    open: Boolean = false,
) {
    val data by vm.book.collectAsStateWithLifecycle()
    val links by vm.links.collectAsStateWithLifecycle()
    val book = data ?: return
    SharedProblem(vm)
    val supportedKind = movement.kind == TransactionKind.EXPENSE || movement.kind == TransactionKind.INCOME
    if (movement.amount.currency != "EUR" || book.spaces.isEmpty() || !supportedKind) return
    val record = links.entries.find { it.value == movement.id }?.key
    val linked = record?.let { id -> book.spaces.values.find { id in it.recordNames } }
    var choosing by rememberSaveable { mutableStateOf(open) }
    var into by remember { mutableStateOf<Pair<Space, HouseKind?>?>(null) }
    val chipLabel =
        if (linked != null) {
            linkedMovementLabel(linked, checkNotNull(record), book, movement)
        } else {
            stringResource(
                if (movement.kind == TransactionKind.EXPENSE) R.string.sh_split else R.string.people_received_chip,
            )
        }
    Choices {
        // Lines up with the chips above, which stand on the screen's margin.
        CentsChip(
            chipLabel,
            { choosing = true },
            Modifier.padding(start = CentsDimens.screenMargin),
            selected = linked != null,
            iconRes = R.drawable.ic_shared_people,
        )
    }
    val close = { choosing = false }
    when {
        !choosing -> Unit
        linked != null -> Linked(linked, checkNotNull(record), chipLabel, movement, vm, close)
        record == null -> ShareChooserSheet(book, movement, links, chipLabel, vm, close) { into = it }
    }
    into?.let { (space, kind) ->
        if (kind == null) {
            SplitForm(space, book.selfId, movement, vm) { into = null }
        } else {
            JointForm(space, kind, book.selfId, movement, vm) { into = null }
        }
    }
}

@Composable
private fun ShareChooserSheet(
    book: SharedBook,
    movement: Transaction,
    links: Map<String, Long>,
    title: String,
    vm: SharedViewModel,
    close: () -> Unit,
    onInto: (Pair<Space, HouseKind?>) -> Unit,
) {
    val regularSpaces = remember(book) { book.ordered.filter { !it.direct && !it.archived && !it.local.lost } }
    val hasPeople = remember(book) { book.contacts().isNotEmpty() }
    var tab by rememberSaveable { mutableStateOf(if (hasPeople || regularSpaces.isEmpty()) 0 else 1) }

    Form(title, close) {
        Options(listOf(R.string.sh_people, R.string.sh_spaces), tab) { tab = it }
        if (tab == 0) {
            PeopleMovementPanel(book, movement, vm, close)
        } else {
            SpacesMovementPanel(regularSpaces, Sharing(book.selfId, movement, links, vm, close), onInto)
        }
    }
}

@Composable
private fun SpacesMovementPanel(
    spaces: List<Space>,
    sharing: Sharing,
    onInto: (Pair<Space, HouseKind?>) -> Unit,
) {
    if (spaces.isEmpty()) {
        Note(stringResource(R.string.people_no_spaces_yet))
        return
    }
    val splitLabel = stringResource(R.string.sh_as_expense)
    val sections =
        spaces.mapNotNull { space ->
            val split = Meaning(splitLabel, choose = sharing.then { onInto(space to null) })
            val items =
                written(space, sharing) +
                    listOf(split).filter { sharing.paying } +
                    joint(space, sharing) { onInto(space to it) } +
                    payments(space, sharing)
            if (items.isEmpty()) null else space to items
        }
    if (sections.isEmpty()) {
        Note(stringResource(R.string.people_no_space_matches))
        return
    }
    sections.forEach { (space, items) ->
        CentsListSection(header = space.name) {
            items.forEachIndexed { index, meaning ->
                CentsListRow(
                    meaning.title,
                    subtitle = meaning.detail,
                    showChevron = true,
                    showSeparator = index != items.lastIndex,
                    onClick = meaning.choose,
                )
            }
        }
    }
}

private val Space.recordNames: Set<String> get() = expenses.keys + household.entries.map { it.id }

@Composable
private fun Linked(
    space: Space,
    record: String,
    label: String,
    movement: Transaction,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    val cents =
        space.expenses[record]?.cents ?: space.household.entries
            .find { it.id == record }
            ?.cents ?: 0L
    val differs = cents != movement.amount.minorUnits
    val removeLabel = if (space.direct) R.string.people_remove_direct else R.string.sh_unshare
    CentsActionSheet(
        title = label,
        message =
            if (differs) {
                stringResource(R.string.sh_differs, displayEuros(cents))
            } else {
                stringResource(R.string.sh_unshare_note)
            },
        actions =
            listOf(
                CentsSheetAction(stringResource(R.string.sh_unlink_movement), {
                    vm.record { unlink(movement.id, erase = false) }
                    close()
                }),
                CentsSheetAction(stringResource(removeLabel), {
                    vm.erase(space, record)
                    close()
                }, destructive = true),
            ),
        cancelLabel = stringResource(R.string.sh_close),
        onDismiss = close,
    )
}

/** A movement on its way to a space. Whatever is chosen closes the sheet first. */
private class Sharing(
    val self: String,
    val movement: Transaction,
    val links: Map<String, Long>,
    val vm: SharedViewModel,
    private val close: () -> Unit,
) {
    val cents = movement.amount.minorUnits
    val paying = movement.kind == TransactionKind.EXPENSE
    val asIs = Booking.Existing(movement.id)

    fun then(action: () -> Unit) =
        {
            close()
            action()
        }

    fun record(action: suspend SharedLedger.() -> Unit) = then { vm.record { action() } }

    fun couldBe(expense: SharedExpense): Boolean {
        val near = ChronoUnit.DAYS.between(expense.day, movement.date) in -NEAR..NEAR
        val mine = if (paying) expense.payer == self else expense.settlement && self in expense.shares
        return near && mine && !expense.refund
    }
}

/** A debt this could be the paying of, whole or in part. */
@Composable
private fun payments(
    space: Space,
    sharing: Sharing,
): List<Meaning> {
    val label = stringResource(if (sharing.paying) R.string.sh_as_paid else R.string.sh_as_received)
    return space
        .payments()
        .filter { (if (sharing.paying) it.from else it.to) == sharing.self && it.cents >= sharing.cents }
        .map { payment ->
            val other = space.members[if (sharing.paying) payment.to else payment.from].orEmpty()
            val settlement = payment.settle(sharing.cents, sharing.self, sharing.movement.date)
            Meaning(
                "$label · $other",
                displayEuros(payment.cents),
                sharing.record { settle(space.id, settlement, sharing.asIs) },
            )
        }
}

/** Something already in the space, written there by hand, that this is the bank's side of. */
@Composable
private fun written(
    space: Space,
    sharing: Sharing,
): List<Meaning> {
    val label = stringResource(R.string.sh_as_existing)
    val payment = stringResource(if (sharing.paying) R.string.sh_as_paid else R.string.sh_as_received)
    return space.expenses.values
        .filter { it.cents == sharing.cents && it.id !in sharing.links && sharing.couldBe(it) }
        .map {
            Meaning(
                "$label · ${it.title.ifBlank { payment }}",
                it.date,
                sharing.record { attach(sharing.movement.id, space.id, it.id) },
            )
        }
}

@Composable
private fun joint(
    space: Space,
    sharing: Sharing,
    into: (HouseKind) -> Unit,
): List<Meaning> {
    if (space.household.accounts.isEmpty()) return emptyList()
    val position = space.household.ledger.contribution(sharing.self, YearMonth.from(sharing.movement.date))
    val back = if (sharing.paying) HouseKind.REPAY else HouseKind.REFUND
    val owed = if (sharing.paying) position.personalDebt else position.credit
    val label = stringResource(if (sharing.paying) R.string.sh_as_repay else R.string.sh_as_refund)
    val given =
        listOf(R.string.sh_as_advance to HouseKind.ADVANCE, R.string.sh_as_deposit to HouseKind.DEPOSIT)
            .filter { sharing.paying }
            .map { (text, kind) -> Meaning(stringResource(text), choose = sharing.then { into(kind) }) }
    return given +
        listOf(Meaning(label, displayEuros(owed), sharing.then { into(back) })).filter { owed >= sharing.cents }
}

private const val NEAR = 7L

@Composable
private fun SplitForm(
    space: Space,
    self: String,
    movement: Transaction,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    val cents = movement.amount.minorUnits
    val draft =
        SharedExpense(
            id = newId(),
            title = "",
            cents = cents,
            payer = self,
            shares = equalShares(cents, space.members.keys),
            date = movement.date.toString(),
            by = self,
        )
    ExpenseForm(space, self, vm, close, draft, paid = true) { result ->
        vm.save(space, result.copy(booking = Booking.Existing(movement.id)), close)
    }
}

/** Which joint account it was for, and for an advance, what was bought. */
@Composable
private fun JointForm(
    space: Space,
    kind: HouseKind,
    self: String,
    movement: Transaction,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    val accounts = space.household.accounts
    var account by remember { mutableStateOf(accounts.first().id) }
    var category by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    val advance = kind == HouseKind.ADVANCE
    Form(space.name, close) {
        Heading(displayEuros(movement.amount.minorUnits))
        Choices {
            accounts.forEach {
                CentsChip(it.name, { account = it.id }, selected = account == it.id, emoji = it.emoji.ifBlank { null })
            }
        }
        if (advance) {
            CentsTextField(name, { name = it }, stringResource(R.string.sh_title))
            CategoryField(space, category) { category = it }
        }
        CentsButton(stringResource(R.string.sh_save), {
            val entry =
                HouseEntry(
                    kind = kind,
                    accountId = account,
                    cents = movement.amount.minorUnits,
                    date = movement.date.toString(),
                    name = name.trim(),
                    memberId = self,
                    category = category.trim(),
                    by = self,
                )
            vm.record {
                when (kind) {
                    HouseKind.ADVANCE -> advance(movement.id, space.id, entry)
                    HouseKind.DEPOSIT -> contribute(space.id, entry, Booking.Existing(movement.id))
                    else -> repayHousehold(space.id, entry, Booking.Existing(movement.id))
                }
            }
            close()
        }, enabled = !advance || category.isNotBlank())
    }
}
