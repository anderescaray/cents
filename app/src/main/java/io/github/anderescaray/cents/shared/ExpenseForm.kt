package io.github.anderescaray.cents.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.Transaction
import io.github.anderescaray.cents.household.JointAccount
import io.github.anderescaray.cents.ui.components.CentsAlert
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.AmountEntry
import io.github.anderescaray.cents.ui.util.relativeLabel
import java.time.LocalDate

internal const val EXPENSE_TITLE_TAG = "sharedExpenseTitle"

/**
 * A purchase and how it is shared out. [previous] is one to change. With [paid] or a [movement] of
 * the owner's bank, the bank says what was paid, when and by whom, and none of it can be typed over.
 *
 * A movement says where it goes, and [elsewhere] opens the choice when there is one.
 *
 * [save] is asked to write it and to call [close] once it is written: the form never closes itself
 * on saving, so that nothing typed is lost when it fails.
 */
@Composable
internal fun ExpenseForm(
    space: Space,
    self: String,
    vm: SharedViewModel,
    close: () -> Unit,
    previous: SharedExpense? = null,
    paid: Boolean = false,
    movement: Transaction? = null,
    elsewhere: (() -> Unit)? = null,
    /** What somebody else wrote meanwhile is what the form starts from now. */
    onLatest: () -> Unit = {},
    fund: String? =
        space.household.accounts
            .firstOrNull()
            ?.id,
    save: (ExpenseDraft) -> Unit,
) {
    val book by vm.book.collectAsStateWithLifecycle()
    val saving by vm.saving.collectAsStateWithLifecycle()
    val remembered = book?.settings?.participants?.get(space.id)
    val opening = remember { opening(space, self, previous, movement, remembered, fund) }
    var first by rememberSaveable(stateSaver = EditorState.Saver) { mutableStateOf(opening) }
    var typed by rememberSaveable(stateSaver = EditorState.Saver) { mutableStateOf(opening) }
    // Whoever left the space while this was open is not in the split any more either.
    // What the bank paid is the record's to say, and not the form's, even once somebody changes it.
    val cost = if (paid && previous != null) AmountEntry.fromMinorUnits(previous.cents) else typed.amount
    val now = typed.copy(amount = cost, split = typed.split.among(space.offered(previous).keys))
    // Until it is touched, what the owner pays comes out of the account they use.
    val usual by vm.usualAccount.collectAsStateWithLifecycle()
    var settled by rememberSaveable { mutableStateOf(previous != null || movement != null) }
    LaunchedEffect(usual) {
        if (!settled && usual != null) {
            first = first.copy(accountId = usual)
            typed = typed.copy(accountId = usual)
            settled = true
        }
    }
    val problem = remember(now, space.direct) { now.problem(self, space.direct) }
    val editor =
        Editor(space, self, vm, previous, paid || movement != null, movement, now, remembered, usual) {
            typed =
                typed.it()
        }
    val someone = stringResource(R.string.people_shared_expense_default)
    EditorSheet(
        title = stringResource(if (previous == null) R.string.sh_editor_title else R.string.sh_edit_expense),
        changed = typed != first,
        close = close,
        tall = true,
        footer = {
            EditorFooter(
                now.expense(previous, self),
                problem,
                space.members,
                self,
                now.repeats != null,
                editor.fund?.name,
            ) {
                CentsButton(
                    stringResource(if (movement == null) R.string.sh_editor_save else R.string.sh_editor_save_movement),
                    { save(editor.draft(someone)) },
                    enabled = problem == null && !saving,
                )
            }
        },
    ) {
        if (previous != null) {
            Moved(space.editing(previous), first, typed != first, saving) {
                first = it
                typed = it
                onLatest()
            }
        }
        if (movement != null) Destination(space, now.split.people - self, typed != first, elsewhere)
        editor.Content()
    }
}

private fun opening(
    space: Space,
    self: String,
    previous: SharedExpense?,
    movement: Transaction?,
    remembered: Set<String>?,
    fund: String?,
): EditorState {
    if (previous != null) return space.editing(previous)
    val fresh = space.newEditor(self, LocalDate.now(), remembered)
    return if (movement == null) {
        fresh.copy(joint = fund)
    } else {
        fresh.from(movement, private = space.direct)
    }
}

private fun EditorState.from(
    movement: Transaction,
    private: Boolean,
) = copy(
    amount = AmountEntry.fromMinorUnits(movement.amount.minorUnits),
    date = movement.date.toString(),
    // What the bank calls it is the owner's. It is only copied where nobody else reads it.
    title = if (private) movement.note.orEmpty() else "",
)

/** Where it is written, always in sight, because everybody in a space reads what goes there. */
@Composable
private fun Destination(
    space: Space,
    others: Set<String>,
    changed: Boolean,
    elsewhere: (() -> Unit)?,
) {
    var leaving by rememberSaveable { mutableStateOf(false) }
    val names = others.mapNotNull(space.members::get)
    val name =
        when {
            !space.direct -> space.name
            names.isEmpty() -> stringResource(R.string.sh_editor_individual)
            else -> stringResource(R.string.sh_editor_individual_with, joined(names))
        }
    DetailRow(
        stringResource(R.string.sh_editor_destination),
        name,
        onClick = elsewhere?.let { go -> { if (changed) leaving = true else go() } },
    )
    if (leaving && elsewhere != null) {
        CentsAlert(
            title = stringResource(R.string.sh_editor_discard),
            message = stringResource(R.string.sh_editor_elsewhere_note),
            confirmLabel = stringResource(R.string.sh_editor_discard_yes),
            onConfirm = {
                leaving = false
                elsewhere()
            },
            onDismiss = { leaving = false },
            dismissLabel = stringResource(R.string.sh_editor_discard_no),
            destructive = true,
        )
    }
}

/** Somebody else changed it while it was open: what they wrote is shown before it is written over. */
@Composable
private fun Moved(
    latest: EditorState,
    first: EditorState,
    changed: Boolean,
    saving: Boolean,
    load: (EditorState) -> Unit,
) {
    if (latest == first || saving) return
    if (!changed) {
        LaunchedEffect(latest) { load(latest) }
        return
    }
    Column(Inset) {
        Note(stringResource(R.string.sh_editor_moved))
        Choices { CentsChip(stringResource(R.string.sh_editor_reload), { load(latest) }) }
    }
}

/** The form's parts, and what they come to. */
private class Editor(
    val space: Space,
    val self: String,
    val vm: SharedViewModel,
    val previous: SharedExpense?,
    /** The bank gave the amount and the day. */
    val fixed: Boolean,
    val movement: Transaction?,
    val now: EditorState,
    val remembered: Set<String>?,
    /** The account of the owner's that what they pay starts on. */
    val usual: Long?,
    /** Given what to do to the latest state, because some of it comes back after a write. */
    val edit: (EditorState.() -> EditorState) -> Unit,
) {
    private val fresh = previous == null

    /** A new expense the owner paid is the only one with a movement of theirs still to be found. */
    private val books = fresh && !fixed && now.joint == null && now.payer == self && !now.refund && now.repeats == null

    /** A trip that files nothing is not asked what the space files it under until somebody looks for it. */
    private val hideCategory =
        !space.direct && !space.joint && now.category.isBlank() && space.categories.values.none { !it.archived }

    /** The joint accounts that could pay it. What is already written keeps being whose it was. */
    private val funds = if (fresh && !fixed) space.household.accounts else emptyList()

    val fund: JointAccount? = funds.find { it.id == now.joint }

    /** The owner first, because whether they are in it is the first thing to settle. */
    private val people: Map<String, String> =
        space
            .offered(previous)
            .filterKeys { !space.direct || now.payer == self || it == self || it == now.payer }
            .entries
            .sortedWith(compareBy({ it.key != self }, { vm.book.value?.placeOf(it.key) }))
            .associate { it.toPair() }

    /** With no name typed it is called what it was spent on, and that follows the category when it changes. */
    private val unnamed =
        now.title.isBlank() || (previous != null && now.title == space.categoryName(previous.category))

    fun draft(someone: String) =
        ExpenseDraft(
            checkNotNull(now.expense(previous, self)).let {
                when {
                    // The account's own list says what an unnamed purchase is. What comes round needs a name.
                    now.joint != null && now.repeats == null -> it

                    unnamed -> it.copy(title = now.category.ifBlank { someone })

                    else -> it
                }
            },
            if (books) now.booking else Booking.None,
            now.repeats.takeIf { !now.refund || now.joint != null },
            now.remember.takeIf { fresh && now.joint == null && !space.direct && (it || remembered != null) },
            now.joint,
        )

    @Composable
    fun Content() {
        if (fixed) {
            val day = now.day.relativeLabel(LocalDate.now())
            BankAmount(now.total, stringResource(R.string.sh_editor_from_bank, day))
        } else {
            BigAmountField(now.amount, { edit { costing(it, usual) } }, focus = fresh)
        }
        Concept()
        if (!space.direct && !hideCategory) CategoryRow(space, now.category) { edit { copy(category = it) } }
        if (!fixed) Payer()
        if (books) OwnAccount()
        if (now.joint == null) {
            ForWhom()
            Affected()
        }
        // With the day said by the bank, what is left to choose is only for a new expense of a space.
        if (!fixed || (fresh && !space.direct)) More()
    }

    /** Which of the owner's accounts it leaves. It is for their own books, and no space is told. */
    @Composable
    private fun OwnAccount() {
        Box(Inset) {
            BookingPicker(
                vm,
                now.total,
                paying = true,
                now.day,
                now.booking,
                withCategory = true,
                otherwise = usual?.let { Booking.Record(it) } ?: Booking.None,
                untouched = !now.booked,
            ) { booking, chosen -> edit { booked(booking).copy(booked = chosen) } }
        }
    }

    /** Everybody, equally, unless it is told otherwise. Outside a space somebody has to be chosen. */
    @Composable
    private fun ForWhom() {
        var open by rememberSaveable { mutableStateOf(false) }
        if (space.direct) {
            Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingS)) {
                PartTitle(stringResource(R.string.sh_editor_between), Inset)
                Between()
            }
            return
        }
        // What is wrong with it opens by itself, and only the owner folds it back: putting it right
        // must not take away the field it was put right in.
        val wrong = now.total > 0L && now.split.problem(now.total) != null
        LaunchedEffect(wrong) { if (wrong) open = true }
        Folded(
            stringResource(R.string.sh_editor_for),
            forWhom(people, self, now.split),
            open,
            EDITOR_PEOPLE_TAG,
            { open = !open },
        ) { Between() }
    }

    @Composable
    private fun More() {
        var open by rememberSaveable { mutableStateOf(false) }
        Folded(
            stringResource(R.string.sh_editor_more),
            otherwise(now),
            open,
            EDITOR_MORE_TAG,
            { open = !open },
        ) {
            if (hideCategory) CategoryRow(space, now.category) { edit { copy(category = it) } }
            EditorDetails(space, now, fixed, fresh, edit)
        }
    }

    @Composable
    private fun Concept() {
        Column(Inset, verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingS)) {
            Box(Modifier.clip(FIELD).background(CentsTheme.colors.fill)) {
                CentsTextField(
                    now.title,
                    { edit { copy(title = it) } },
                    stringResource(R.string.sh_editor_concept_optional),
                    Modifier.testTag(EXPENSE_TITLE_TAG),
                )
            }
            val bank = movement?.note?.trim().orEmpty()
            if (bank.isNotEmpty() && !space.direct && now.title.isBlank()) {
                Choices {
                    CentsChip(stringResource(R.string.sh_editor_use_note, bank), { edit { copy(title = bank) } })
                }
                Note(stringResource(R.string.sh_editor_use_note_who, space.name))
            }
        }
    }

    @Composable
    private fun Payer() {
        Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingXs)) {
            PartTitle(
                stringResource(if (funds.isEmpty()) R.string.sh_editor_payer else R.string.sh_editor_paid_from),
                Inset,
            )
            WideChoices {
                funds.forEach {
                    CentsChip(
                        it.name,
                        { edit { paidFrom(it.id) } },
                        selected = it == fund,
                        iconRes = R.drawable.ic_shared_home.takeIf { _ -> it.emoji.isBlank() },
                        emoji = it.emoji.ifBlank { null },
                    )
                }
                space.offered(previous).entries.sortedByDescending { it.key == self }.forEach { (id, name) ->
                    val label = if (id == self) stringResource(R.string.sh_you) else name
                    CentsChip(label, { paidBy(id) }, selected = fund == null && id == now.payer)
                }
            }
        }
    }

    /** Outside a space there are only the owner and each person, so what one paid is between those two. */
    private fun paidBy(id: String) {
        val split = if (space.direct && id != self) now.split.among(setOf(id, self)) else now.split
        edit { copy(payer = id, split = split, joint = null) }
    }

    @Composable
    private fun Between() {
        val repeats = now.repeats != null
        val change = { split: SplitDraft -> edit { copy(split = split) } }
        SplitEditor(people, self, now.split, now.total, repeats, space.direct, change) { close ->
            val you = stringResource(R.string.sh_you)
            val tick = { id: String ->
                onAdded(id)
                close()
            }
            val same: (String) -> Unit = { id ->
                if (id in space.present) {
                    tick(id)
                } else {
                    vm.perform(tick) {
                        update(space.id) { it.readmit(id, it.members.getValue(id)) }
                        id
                    }
                }
            }
            AddPerson(null, space.nameable - self, same) { name ->
                vm.perform(tick) { if (space.direct) addDirectPerson(name, you) else addMember(space.id, name) }
            }
        }
    }

    /** Ticked, and nothing else: being new makes nobody the one who paid. */
    private fun onAdded(id: String) = edit { copy(split = split.copy(people = split.people + id)) }

    @Composable
    private fun Affected() {
        val left = if (fresh && now.remember && remembered != null) people - remembered else emptyMap()
        if (left.isNotEmpty() && now.split.people == remembered.orEmpty() intersect people.keys) {
            Note(stringResource(R.string.sh_editor_left_out, joined(left.values.toList())), Inset)
        }
        if (previous == null) return
        val others =
            people.filterKeys {
                it != self &&
                    (it in previous.shares || it == previous.payer || it in now.split.people)
            }
        if (others.isNotEmpty()) {
            Note(stringResource(R.string.sh_editor_affects, joined(others.values.toList())), Inset)
        }
    }
}

private val FIELD = RoundedCornerShape(14.dp)

/** Who can be in it: everybody in the space, and whoever has left it and already was in [previous]. */
private fun Space.offered(previous: SharedExpense?): Map<String, String> =
    members.filterKeys { it in present || it == previous?.payer || previous?.shares?.containsKey(it) == true }

/** Adds [name] to the space and hands back who they are in it. */
private suspend fun SharedStore.addMember(
    spaceId: String,
    name: String,
): String {
    val id = newId()
    update(spaceId) { it.copy(members = it.members + (id to name)) }
    return id
}
