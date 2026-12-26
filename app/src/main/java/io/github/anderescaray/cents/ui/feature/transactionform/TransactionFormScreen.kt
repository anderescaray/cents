package io.github.anderescaray.cents.ui.feature.transactionform

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.CategoryKind
import io.github.anderescaray.cents.domain.model.Transaction
import io.github.anderescaray.cents.domain.model.TransactionKind
import io.github.anderescaray.cents.domain.repository.JointOption
import io.github.anderescaray.cents.ui.components.AmountKeypadState
import io.github.anderescaray.cents.ui.components.CentsAlert
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsDatePicker
import io.github.anderescaray.cents.ui.components.CentsKeypad
import io.github.anderescaray.cents.ui.components.EntryKind
import io.github.anderescaray.cents.ui.components.EntryKindControl
import io.github.anderescaray.cents.ui.components.rememberAmountKeypadState
import io.github.anderescaray.cents.ui.components.tappable
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.AmountEntry

/** Which picker the form has open over itself, if any. */
private enum class FormSheet { CATEGORY, ACCOUNT, GROUP }

/**
 * The movement form, shaped like the film's sheet: what kind, how much in large type, then the
 * category and the account as one row each, the keypad and one button that says what it will do —
 * *Add expense*. The account starts on the one the last movement went in, and the date and the
 * group sit as chips already answered, so the common case is amount, category, done.
 *
 * **The keypad is up only while the amount is being typed** (`docs/next-improvements.md` §4). A
 * new movement opens on it; anything else answered on the form — a row, a chip, the note, a tap on
 * empty space — puts it away in the same tap that does the other thing, and tapping the amount
 * brings it back with the figure as it was.
 */
@Composable
fun TransactionFormScreen(
    onDone: () -> Unit,
    onCreateCategory: (CategoryKind) -> Unit,
    onCreateAccount: () -> Unit,
    onCreateGroup: () -> Unit,
    onSwitchToTransfer: (String) -> Unit,
    viewModel: TransactionFormViewModel = hiltViewModel(),
    shareExpense: @Composable (Transaction) -> Unit = {},
    sharing: FormSharing? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val keypad = rememberAmountKeypadState(shownInitially = viewModel.isNewRecord)
    val focusManager = LocalFocusManager.current
    var sheet by rememberSaveable { mutableStateOf<FormSheet?>(null) }
    // What a new expense can be to a space. One already written is shared from its own row.
    val offered = sharing?.takeIf { state.canShare && viewModel.isNewRecord }

    Finishing(state, sharing, onDone)

    Column(modifier = Modifier.formSurface()) {
        FormTopBar(
            title = stringResource(state.titleRes()),
            onCancel = onDone,
            onDelete = viewModel::requestDeletion.takeIf { state.isEditing },
        )

        FormBody(
            state = state,
            viewModel = viewModel,
            onSwitchToTransfer = onSwitchToTransfer,
            onAmountTapped = {
                // Clearing focus is what lowers the system keyboard; without it the two
                // would be stacked on each other.
                focusManager.clearFocus()
                keypad.showForAmount()
            },
            choices =
                formChoices(
                    state.hasAccounts || !offered?.accounts.isNullOrEmpty(),
                    viewModel,
                    keypad,
                    focusManager,
                    { sheet = it },
                    onCreateAccount,
                ),
            onNoteFocus = keypad::onTextFieldFocus,
            shareExpense = shareExpense,
            offersSharing = offered != null,
            modifier = Modifier.weight(1f),
        )

        FormFooter(
            keypadShown = keypad.isShown,
            confirmLabel = stringResource(state.confirmRes()),
            canSave = state.canSave,
            viewModel = viewModel,
        )
    }

    FormDialogs(
        state = state,
        viewModel = viewModel,
        sheet = sheet,
        onCloseSheet = { sheet = null },
        onCreateCategory = onCreateCategory,
        onCreateAccount = onCreateAccount,
        onCreateGroup = onCreateGroup,
        sharing = offered,
        onDone = onDone,
    )
}

@Composable
private fun Modifier.formSurface(): Modifier =
    fillMaxSize()
        .background(CentsTheme.colors.groupedCard)
        .padding(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding())
        // The note field is a text input inside a form that has a keypad pinned to the
        // bottom: without this the soft keyboard covers the field the owner just tapped.
        .imePadding()

/** Once saved, the form closes, or gives way to what the movement is to a space. */
@Composable
private fun Finishing(
    state: TransactionFormUiState,
    sharing: FormSharing?,
    onDone: () -> Unit,
) = LaunchedEffect(state.finished) {
    val shared = state.toShare
    when {
        !state.finished -> Unit
        shared != null && sharing != null -> sharing.onShare(shared)
        else -> onDone()
    }
}

/** The form's choices, wired to the keypad, the note's focus and the sheet that is open. */
private fun formChoices(
    hasAccounts: Boolean,
    viewModel: TransactionFormViewModel,
    keypad: AmountKeypadState,
    focusManager: FocusManager,
    openSheet: (FormSheet) -> Unit,
    onCreateAccount: () -> Unit,
) = FormChoices(
    // Done with the digits, and with the note's keyboard too: the two never stand together.
    putKeypadAway = {
        focusManager.clearFocus()
        keypad.hide()
    },
    openSheet = openSheet,
    onAccount = {
        if (hasAccounts) {
            openSheet(FormSheet.ACCOUNT)
        } else {
            // With no account at all there is nothing to list: straight to making the first, which
            // is then the one chosen on the way back.
            viewModel.makingAccount()
            onCreateAccount()
        }
    },
    onDate = viewModel::openDatePicker,
)

/**
 * What each answer on the form opens. Every one of them puts the keypad away **in the same tap**
 * (§4): a picker never needs a first tap to clear the keypad and a second to open it.
 */
private class FormChoices(
    private val putKeypadAway: () -> Unit,
    private val openSheet: (FormSheet) -> Unit,
    private val onAccount: () -> Unit,
    private val onDate: () -> Unit,
) {
    fun category() = then { openSheet(FormSheet.CATEGORY) }

    fun account() = then(onAccount)

    fun date() = then(onDate)

    fun group() = then { openSheet(FormSheet.GROUP) }

    /** A tap on the form's empty space, which answers nothing and only puts the keypad away. */
    fun blank() = putKeypadAway()

    private fun then(action: () -> Unit) {
        putKeypadAway()
        action()
    }
}

/** Everything between the bar and the keypad: kind, amount, category, details and a note. */
@Composable
private fun FormBody(
    state: TransactionFormUiState,
    viewModel: TransactionFormViewModel,
    onSwitchToTransfer: (String) -> Unit,
    onAmountTapped: () -> Unit,
    choices: FormChoices,
    onNoteFocus: (Boolean) -> Unit,
    shareExpense: @Composable (Transaction) -> Unit,
    offersSharing: Boolean,
    modifier: Modifier = Modifier,
) {
    val current by rememberUpdatedState(choices)
    Column(
        modifier =
            modifier
                // Only what nothing else answers: a row, a chip, the amount and the note each take
                // their own taps first, so this hears the empty space between them and nothing
                // more. A gesture rather than a click, so TalkBack is not offered "the form".
                .pointerInput(Unit) { detectTapGestures { current.blank() } }
                .testTag(TRANSACTION_FORM_BODY_TAG)
                .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingL),
    ) {
        EntryKindControl(
            selected = if (state.kind == TransactionKind.INCOME) EntryKind.INCOME else EntryKind.EXPENSE,
            includeTransfer = state.canBecomeTransfer,
            onSelect = { entry ->
                when (entry) {
                    EntryKind.EXPENSE -> viewModel.setKind(TransactionKind.EXPENSE)

                    EntryKind.INCOME -> viewModel.setKind(TransactionKind.INCOME)

                    // The third answer is a different screen, because a transfer has two
                    // accounts and no category. It replaces this one rather than stacking
                    // on it — see `switchForm` in CentsApp. The amount travels with it.
                    EntryKind.TRANSFER -> onSwitchToTransfer(state.amountInput)
                }
            },
            modifier = Modifier.padding(horizontal = CentsDimens.screenMargin),
        )

        AmountHeader(state = state, onClick = onAmountTapped)

        if (state.writeFailed) {
            Text(
                text = stringResource(R.string.transaction_write_failed),
                style = CentsTheme.typography.footnote,
                color = CentsTheme.colors.destructiveText,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = CentsDimens.screenMargin),
            )
        }

        ChoiceRows(state = state, onCategory = choices::category, onAccount = choices::account)

        CategorySplit(
            state = state,
            onChange = {
                if (state.splitInputs.isEmpty()) choices.blank()
                viewModel.setSplit(it)
            },
            onFocus = onNoteFocus,
        )

        DetailChips(
            state = state,
            onDate = choices::date,
            onGroup = choices::group,
            onShare = if (offersSharing) viewModel::toggleSharing else null,
        )

        PotChips(state = state, onPot = viewModel::selectPot)

        state.savedMovement?.let { shareExpense(it) }

        NoteField(
            note = state.note,
            onNoteChange = viewModel::setNote,
            onFocus = onNoteFocus,
        )
    }
}

/** The keypad while the amount is being typed, and the one button that says what saving does. */
@Composable
private fun FormFooter(
    keypadShown: Boolean,
    confirmLabel: String,
    canSave: Boolean,
    viewModel: TransactionFormViewModel,
) {
    if (keypadShown) {
        CentsKeypad(
            onDigit = viewModel::appendDigit,
            onDecimalSeparator = viewModel::appendDecimalSeparator,
            onDelete = viewModel::deleteDigit,
            applyBottomInset = false,
        )
    }
    CentsButton(
        text = confirmLabel,
        onClick = viewModel::save,
        enabled = canSave,
        modifier =
            Modifier
                .padding(horizontal = CentsDimens.screenMargin)
                .padding(
                    top = if (keypadShown) CentsDimens.spacingXs else CentsDimens.spacingS,
                    bottom =
                        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + CentsDimens.spacingM,
                ),
    )
}

/** Cancel on the left, what this is in the middle, and Delete on the right when editing. */
@Composable
internal fun FormTopBar(
    title: String,
    onCancel: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = CentsDimens.screenMargin, vertical = CentsDimens.spacingXs),
    ) {
        Text(
            text = stringResource(R.string.action_cancel),
            style = CentsTheme.typography.callout,
            color = CentsTheme.colors.accentText,
            modifier = Modifier.align(Alignment.CenterStart).tappable(onClick = onCancel),
        )
        Text(
            text = title,
            style = CentsTheme.typography.headline,
            color = CentsTheme.colors.label,
            textAlign = TextAlign.Center,
            modifier = Modifier.align(Alignment.Center).semantics { heading() },
        )
        if (onDelete != null) {
            Text(
                text = stringResource(R.string.action_delete),
                style = CentsTheme.typography.callout,
                color = CentsTheme.colors.destructiveText,
                modifier = Modifier.align(Alignment.CenterEnd).tappable(onClick = onDelete),
            )
        }
    }
}

/** The amount, as the headline of the sheet. Tapping it asks for the keypad back. */
@Composable
private fun AmountHeader(
    state: TransactionFormUiState,
    onClick: () -> Unit,
) {
    Text(
        // The entry, not the amount: 25 reads "25 €" and 25, reads "25, €", so the comma key
        // and the digits behind it are visibly doing something.
        text = AmountEntry.format(state.amountInput, state.currency),
        style = CentsTheme.typography.display.copy(fontSize = AMOUNT_SIZE.sp, lineHeight = (AMOUNT_SIZE + 8).sp),
        color = if (state.kind == TransactionKind.INCOME) CentsTheme.colors.positiveText else CentsTheme.colors.label,
        textAlign = TextAlign.Center,
        maxLines = 1,
        // Shrinks rather than clips: 12.345,67 € on a narrow phone, or a large system font, must
        // still show every digit of what is about to be saved.
        autoSize = TextAutoSize.StepBased(minFontSize = AMOUNT_MIN_SIZE.sp, maxFontSize = AMOUNT_SIZE.sp),
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag(AMOUNT_HEADER_TAG)
                .tappable(onClick = onClick)
                .padding(horizontal = CentsDimens.screenMargin),
    )
}

/** What the form puts on top of itself: the calendar, the three pickers, and the deletion. */
@Composable
private fun FormDialogs(
    state: TransactionFormUiState,
    viewModel: TransactionFormViewModel,
    sheet: FormSheet?,
    onCloseSheet: () -> Unit,
    onCreateCategory: (CategoryKind) -> Unit,
    onCreateAccount: () -> Unit,
    onCreateGroup: () -> Unit,
    sharing: FormSharing?,
    onDone: () -> Unit,
) {
    // The joint account the money comes out of, by its place: it is another form over this one.
    var joint by rememberSaveable { mutableStateOf<String?>(null) }
    val jointAccounts = sharing?.accounts.orEmpty()
    jointAccounts.find { it.key == joint }?.let { sharing?.spend?.invoke(it, state, { joint = null }, onDone) }

    if (state.pickingDate) {
        CentsDatePicker(
            selected = state.date,
            today = state.today,
            onSelect = viewModel::setDate,
            onDismiss = viewModel::dismissDatePicker,
        )
    }

    when (sheet) {
        FormSheet.CATEGORY -> {
            CategorySheet(state, viewModel, onCreateCategory, onCloseSheet)
        }

        FormSheet.ACCOUNT -> {
            AccountSheet(state, viewModel, onCreateAccount, onCloseSheet, jointAccounts) {
                joint =
                    it.key
            }
        }

        FormSheet.GROUP -> {
            GroupSheet(state, viewModel, onCreateGroup, onCloseSheet)
        }

        null -> {
            Unit
        }
    }

    if (state.confirmingDeletion) {
        CentsAlert(
            title = stringResource(R.string.transaction_delete_title),
            message = stringResource(R.string.transaction_delete_message),
            confirmLabel = stringResource(R.string.action_delete),
            onConfirm = viewModel::confirmDeletion,
            dismissLabel = stringResource(R.string.action_cancel),
            onDismiss = viewModel::cancelDeletion,
            destructive = true,
        )
    }
}

private fun TransactionFormUiState.titleRes(): Int =
    when {
        isEditing -> R.string.edit_transaction_title
        kind == TransactionKind.INCOME -> R.string.form_title_new_income
        else -> R.string.form_title_new_expense
    }

private fun TransactionFormUiState.confirmRes(): Int =
    when {
        isEditing -> R.string.action_save
        sharing && canShare -> R.string.form_add_and_share
        kind == TransactionKind.INCOME -> R.string.form_add_income
        else -> R.string.form_add_expense
    }

private val JointOption.key get() = "${target.spaceId}/${target.accountId}"

private const val AMOUNT_SIZE = 52
private const val AMOUNT_MIN_SIZE = 20

internal const val NOTE_FIELD_TAG = "transactionNote"
internal const val AMOUNT_HEADER_TAG = "transactionAmount"
internal const val TRANSACTION_FORM_BODY_TAG = "transactionFormBody"
