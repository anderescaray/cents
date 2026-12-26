package io.github.anderescaray.cents.ui.feature.transactionform

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.CategoryKind
import io.github.anderescaray.cents.domain.model.TransactionKind
import io.github.anderescaray.cents.domain.repository.JointOption
import io.github.anderescaray.cents.ui.components.CategoryBadge
import io.github.anderescaray.cents.ui.components.CentsActionSheet
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsPickerSheet
import io.github.anderescaray.cents.ui.components.CentsSheetAction
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.components.IconBadge
import io.github.anderescaray.cents.ui.components.PickerAction
import io.github.anderescaray.cents.ui.components.PickerChoice
import io.github.anderescaray.cents.ui.components.archivedName
import io.github.anderescaray.cents.ui.components.tappable
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.MoneyFormatter
import io.github.anderescaray.cents.ui.util.relativeLabel

// The pieces of the movement form below its amount: the two choices, the chips, the note and
// the sheets they open.

/**
 * Category and account: one row each, saying what is chosen, that opens the whole list to choose
 * again (`docs/next-improvements.md` §3 and §5). Every category is in the sheet rather than on
 * the form, so a long list costs a scroll in the sheet and nothing on the form.
 */
@Composable
internal fun ChoiceRows(
    state: TransactionFormUiState,
    onCategory: () -> Unit,
    onAccount: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .padding(horizontal = CentsDimens.screenMargin)
                .clip(RoundedCornerShape(CHOICE_RADIUS))
                .background(CentsTheme.colors.fill),
    ) {
        val category = state.categories.firstOrNull { it.id == state.selectedCategoryId }
        ChoiceRow(
            label = stringResource(R.string.field_category),
            value = category?.name ?: stringResource(R.string.form_category_none),
            valueIsNone = category == null,
            leading = {
                CategoryBadge(
                    name = category?.name,
                    colorArgb = category?.colorArgb,
                    size = CHOICE_BADGE,
                    emoji = category?.emoji,
                )
            },
            onClick = onCategory,
            modifier = Modifier.testTag(CATEGORY_ROW_TAG),
        )
        Box(
            Modifier
                .padding(start = CentsDimens.spacingM + CHOICE_BADGE + CentsDimens.spacingM)
                .fillMaxWidth()
                .height(CentsDimens.separatorThickness)
                .background(CentsTheme.colors.separator),
        )
        val account = state.selectedAccount
        ChoiceRow(
            label = stringResource(R.string.field_account),
            value =
                account?.name ?: stringResource(
                    if (state.hasAccounts) R.string.form_account_none_offered else R.string.field_account_empty,
                ),
            valueIsPrompt = account == null,
            leading = {
                IconBadge(
                    iconRes = R.drawable.ic_wallet,
                    color = account?.colorArgb?.let(::Color) ?: CentsTheme.colors.accent,
                    size = CHOICE_BADGE,
                )
            },
            onClick = onAccount,
            modifier = Modifier.testTag(ACCOUNT_ROW_TAG),
        )
    }
}

/** *Category* on the left, what is chosen on the right, and a chevron saying it opens a list. */
@Composable
private fun ChoiceRow(
    label: String,
    value: String,
    leading: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    valueIsPrompt: Boolean = false,
    valueIsNone: Boolean = false,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                // Read as one thing — "Category, Groceries, button" — rather than three.
                .semantics(mergeDescendants = true) {}
                .tappable(onClick = onClick)
                .defaultMinSize(minHeight = CentsDimens.minRowHeight)
                .padding(horizontal = CentsDimens.spacingM, vertical = CentsDimens.spacingS),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingM),
    ) {
        leading()
        Text(
            text = label,
            style = CentsTheme.typography.callout,
            color = CentsTheme.colors.secondaryLabel,
            maxLines = 1,
        )
        Text(
            text = value,
            style = CentsTheme.typography.headline,
            color =
                when {
                    valueIsPrompt -> CentsTheme.colors.accentText
                    valueIsNone -> CentsTheme.colors.secondaryLabel
                    else -> CentsTheme.colors.label
                },
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(
            painter = painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = CentsTheme.colors.tertiaryLabel,
            modifier = Modifier.size(16.dp),
        )
    }
}

/** Date and group: already answered, and one tap away from a different answer. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DetailChips(
    state: TransactionFormUiState,
    onDate: () -> Unit,
    onGroup: () -> Unit,
    onShare: (() -> Unit)?,
) {
    FlowRow(
        modifier = Modifier.padding(horizontal = CentsDimens.screenMargin),
        horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingS),
    ) {
        CentsChip(
            label = state.date.relativeLabel(state.today),
            iconRes = R.drawable.ic_calendar,
            onClick = onDate,
            modifier = Modifier.testTag(DATE_CHIP_TAG),
        )
        // Always there, even before the first group exists: the sheet is where one is made.
        CentsChip(
            label =
                state.groups.firstOrNull { it.id == state.selectedGroupId }?.let {
                    archivedName(
                        it.name,
                        it.archived,
                    )
                }
                    ?: stringResource(R.string.field_group),
            iconRes = R.drawable.ic_tab_home,
            selected = state.selectedGroupId != null,
            onClick = onGroup,
        )
        if (onShare != null) {
            CentsChip(
                label = stringResource(R.string.form_share),
                iconRes = R.drawable.ic_shared_people,
                selected = state.sharing,
                onClick = onShare,
            )
        }
    }
}

/** The pots an expense can come out of, each saying what it holds. Nothing without any. */
@Composable
internal fun PotChips(
    state: TransactionFormUiState,
    onPot: (String) -> Unit,
) {
    if (state.kind != TransactionKind.EXPENSE || state.pots.isEmpty()) return
    FlowRow(
        modifier = Modifier.padding(horizontal = CentsDimens.screenMargin),
        horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingS),
    ) {
        state.pots.forEach { pot ->
            CentsChip(
                label = stringResource(R.string.pots_pay_from, pot.name, MoneyFormatter.format(state.availableIn(pot))),
                onClick = { onPot(pot.id) },
                iconRes = R.drawable.ic_wallet,
                selected = pot.id == state.selectedPotId,
            )
        }
    }
}

@Composable
internal fun NoteField(
    note: String,
    onNoteChange: (String) -> Unit,
    onFocus: (Boolean) -> Unit,
) {
    Box(
        modifier =
            Modifier
                .padding(horizontal = CentsDimens.screenMargin)
                .clip(RoundedCornerShape(NOTE_RADIUS))
                .background(CentsTheme.colors.fill),
    ) {
        CentsTextField(
            value = note,
            onValueChange = onNoteChange,
            placeholder = stringResource(R.string.field_note_placeholder),
            modifier =
                Modifier
                    .testTag(NOTE_FIELD_TAG)
                    .onFocusChanged { onFocus(it.isFocused) },
        )
    }
}

/**
 * Every category of this kind, three to a row. Choosing one files the movement there and
 * closes the sheet; choosing the one already chosen keeps it. Leaving the movement uncategorized
 * is its own row, so it is never done by accident, and a new category is one more.
 */
@Composable
internal fun CategorySheet(
    state: TransactionFormUiState,
    viewModel: TransactionFormViewModel,
    onCreateCategory: (CategoryKind) -> Unit,
    onCloseSheet: () -> Unit,
) {
    val selected = state.selectedCategoryId
    val choices =
        remember(state.categories) {
            state.categories.map { PickerChoice(it.id, it.name, colorArgb = it.colorArgb, emoji = it.emoji) }
        }
    val clearLabel = stringResource(R.string.form_category_clear)
    val newLabel = stringResource(R.string.form_category_new)
    CentsPickerSheet(
        title = stringResource(R.string.field_category),
        choices = choices,
        selectedId = selected,
        onChoose = { id ->
            viewModel.selectCategory(id)
            onCloseSheet()
        },
        onDismiss = onCloseSheet,
        grid = true,
        footer =
            if (state.categories.isEmpty()) {
                stringResource(R.string.field_category_empty_footer)
            } else {
                stringResource(R.string.field_category_footer)
            },
        actions =
            buildList {
                if (selected != null) {
                    add(
                        PickerAction(label = clearLabel, iconRes = null) {
                            viewModel.clearCategory()
                            onCloseSheet()
                        },
                    )
                }
                add(
                    PickerAction(label = newLabel, iconRes = R.drawable.ic_plus) {
                        onCloseSheet()
                        viewModel.makingCategory()
                        onCreateCategory(state.kind.toCategoryKind())
                    },
                )
            },
    )
}

/**
 * The accounts a movement can go in. Brokers are left out of an expense (D32) and the foot of the
 * sheet says so, since an account that has quietly gone missing from a list reads as a bug.
 */
@Composable
internal fun AccountSheet(
    state: TransactionFormUiState,
    viewModel: TransactionFormViewModel,
    onCreateAccount: () -> Unit,
    onCloseSheet: () -> Unit,
    jointAccounts: List<JointOption>,
    onJoint: (JointOption) -> Unit,
) {
    val choices =
        remember(state.accounts, jointAccounts) {
            state.accounts.map {
                PickerChoice(
                    it.id,
                    it.name,
                    colorArgb = it.colorArgb,
                    iconRes = R.drawable.ic_wallet,
                )
            } +
                // Joint accounts are not among the owner's, so they go by their place, below zero.
                jointAccounts.mapIndexed { index, joint ->
                    PickerChoice(-1L - index, joint.name, iconRes = R.drawable.ic_shared_people)
                }
        }
    val newLabel = stringResource(R.string.form_account_new)
    CentsPickerSheet(
        title = stringResource(R.string.field_account),
        choices = choices,
        selectedId = state.selectedAccountId,
        onChoose = { id ->
            if (id < 0) onJoint(jointAccounts[(-1L - id).toInt()]) else viewModel.selectAccount(id)
            onCloseSheet()
        },
        onDismiss = onCloseSheet,
        footer = if (state.brokersLeftOut) stringResource(R.string.form_account_brokers_footer) else null,
        actions =
            listOf(
                PickerAction(label = newLabel, iconRes = R.drawable.ic_plus) {
                    onCloseSheet()
                    // Chosen on the way back, as a category made from its sheet is.
                    viewModel.makingAccount()
                    onCreateAccount()
                },
            ),
    )
}

/**
 * The groups this movement's date fits first, then the rest, the chosen one ticked; tapping it
 * again takes the movement out. Archived ones wait behind a quiet *Archived groups* row, so the
 * June trip does not come up in December but a forgotten dinner can still be put in it. *New
 * group* makes one, chosen on the way back as a new category is. A scrolling sheet, because the
 * list is the owner's and can be long.
 */
@Composable
internal fun GroupSheet(
    state: TransactionFormUiState,
    viewModel: TransactionFormViewModel,
    onCreateGroup: () -> Unit,
    onCloseSheet: () -> Unit,
) {
    var showArchived by rememberSaveable { mutableStateOf(false) }
    val listed = if (showArchived) state.offeredGroups + state.archivedGroups else state.offeredGroups
    val labels = listed.map { archivedName(it.name, it.archived) }
    val choices =
        remember(listed, labels) {
            listed.zip(labels) { group, label -> PickerChoice(group.id, label, iconRes = R.drawable.ic_tab_home) }
        }
    val archivedLabel = stringResource(R.string.form_archived_groups)
    val newLabel = stringResource(R.string.form_group_new)
    val noGroupLabel = stringResource(R.string.form_no_group)
    CentsPickerSheet(
        title = stringResource(R.string.field_group),
        choices = choices,
        selectedId = state.selectedGroupId,
        onChoose = { id ->
            viewModel.selectGroup(id)
            onCloseSheet()
        },
        onDismiss = onCloseSheet,
        footer = stringResource(R.string.field_group_footer),
        actions =
            buildList {
                if (state.archivedGroups.isNotEmpty() && !showArchived) {
                    add(PickerAction(label = archivedLabel, iconRes = null, quiet = true) { showArchived = true })
                }
                if (state.selectedGroupId != null) {
                    add(
                        PickerAction(label = noGroupLabel, iconRes = null) {
                            viewModel.clearGroup()
                            onCloseSheet()
                        },
                    )
                }
                add(
                    PickerAction(label = newLabel, iconRes = R.drawable.ic_plus) {
                        onCloseSheet()
                        viewModel.makingGroup()
                        onCreateGroup()
                    },
                )
            },
    )
}

private val NOTE_RADIUS = CentsDimens.keyRadius
private val CHOICE_RADIUS = CentsDimens.keyRadius
private val CHOICE_BADGE = 30.dp

internal const val CATEGORY_ROW_TAG = "transactionCategory"
internal const val ACCOUNT_ROW_TAG = "transactionAccount"
internal const val DATE_CHIP_TAG = "transactionDate"
