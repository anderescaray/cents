package io.github.anderescaray.cents.ui.feature.transactions

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.PeriodSummary
import io.github.anderescaray.cents.domain.model.TransactionDetails
import io.github.anderescaray.cents.shared.JointFilter
import io.github.anderescaray.cents.shared.JointMovementRow
import io.github.anderescaray.cents.shared.SharedGlance
import io.github.anderescaray.cents.ui.components.CentsActionRow
import io.github.anderescaray.cents.ui.components.CentsLargeTitleScaffold
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.CentsSearchField
import io.github.anderescaray.cents.ui.components.MovementBadge
import io.github.anderescaray.cents.ui.components.NOTE_MAX_LINES
import io.github.anderescaray.cents.ui.components.RoundIconButton
import io.github.anderescaray.cents.ui.components.SettingsButton
import io.github.anderescaray.cents.ui.components.UndoBanner
import io.github.anderescaray.cents.ui.components.displayMoney
import io.github.anderescaray.cents.ui.components.displaySignedMoney
import io.github.anderescaray.cents.ui.components.movementTitle
import io.github.anderescaray.cents.ui.components.movementValueColor
import io.github.anderescaray.cents.ui.components.open
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.undo.DeletedTransaction
import io.github.anderescaray.cents.ui.util.relativeLabel
import java.time.LocalDate

@Composable
fun TransactionsScreen(
    onOpenTransaction: (Long) -> Unit,
    onOpenTransfer: (Long) -> Unit,
    onOpenTrade: (Long, Long) -> Unit,
    onOpenFilters: () -> Unit,
    onOpenInbox: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    shared: SharedGlance = SharedGlance(),
    viewModel: TransactionsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Box(modifier = Modifier.fillMaxSize()) {
        TransactionsList(
            state = state,
            onOpenTransaction = onOpenTransaction,
            onOpenTransfer = onOpenTransfer,
            onOpenTrade = onOpenTrade,
            onOpenFilters = onOpenFilters,
            onOpenInbox = onOpenInbox,
            onOpenSettings = onOpenSettings,
            onQueryChange = viewModel::setQuery,
            onClearFilter = viewModel::clearFilter,
            shared = shared,
        )

        state.undoableDeletion?.let { deletion ->
            UndoBanner(
                isTransfer = deletion is DeletedTransaction.Transfer,
                onUndo = viewModel::undoDeletion,
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(CentsDimens.screenMargin),
            )
        }
    }
}

/**
 * The list itself, given everything it shows. Stateless so a test can put a filtered and an
 * unfiltered list on screen without a view model behind it.
 */
@Composable
internal fun TransactionsList(
    state: TransactionsUiState,
    onOpenTransaction: (Long) -> Unit,
    onOpenTransfer: (Long) -> Unit,
    onOpenTrade: (Long, Long) -> Unit,
    onOpenFilters: () -> Unit,
    onQueryChange: (String) -> Unit,
    onClearFilter: () -> Unit,
    onOpenInbox: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    shared: SharedGlance = SharedGlance(),
) {
    var account by rememberSaveable { mutableStateOf<String?>(null) }
    // A filter asks about the owner's own accounts and categories, which a joint movement has none
    // of. The search box is only words, and looks through both.
    val withJoint = state.filter.activeCount == 0 && shared.movements.isNotEmpty()
    val days =
        remember(
            state.days,
            shared.movements,
            account,
            withJoint,
            state.query,
        ) { state.days(shared, withJoint, account) }
    CentsLargeTitleScaffold(
        title = stringResource(R.string.tab_transactions),
        bottomPadding = CentsDimens.sectionSpacing,
        // Every action on the right, as round buttons beside each other: the title keeps the left
        // to itself, expanded or collapsed, in either language and at any text size. Settings is
        // last, where every tab has it, with the filters beside it. No add button: the capsule's,
        // in the middle of every tab, already is one.
        trailing = {
            FiltersButton(count = state.filter.activeCount, onClick = onOpenFilters)
            SettingsButton(onClick = onOpenSettings)
        },
    ) {
        searchField(query = state.query, onQueryChange = onQueryChange)

        // Two different headline numbers, because there are two different questions. With
        // nothing asked, the month is what the list is about; once something is asked, the
        // answer is what the filter matched, and the month is beside the point.
        if (state.isNarrowed) {
            matchSummary(state, onClearFilter)
        } else {
            state.monthSummary?.let { summary -> monthSummary(summary) }
            // Only on the plain list: a filtered one is already answering a narrower question.
            val waiting = state.uncategorizedCount + shared.waiting.size
            if (waiting > 0) inboxRow(waiting, onOpenInbox)
        }

        if (withJoint) item(key = "joint-filter") { JointFilter(shared, account) { account = it } }

        if (state.isEmpty && days.isEmpty()) {
            if (state.isNarrowed) noMatchesState(onClearFilter) else emptyState()
        }
        days.forEach { day ->
            day(day, state.today, onOpenTransaction, onOpenTransfer, onOpenTrade, shared)
        }
    }
}

/**
 * The way into the filter form, saying how many things are currently narrowing the list.
 *
 * The count is the point: a filtered list that looks like an unfiltered one is how someone
 * concludes their movements have disappeared. So the glyph turns blue and a badge carries the
 * number, and TalkBack hears *Filters (2)* from the same words the button used to draw.
 */
@Composable
private fun FiltersButton(
    count: Int,
    onClick: () -> Unit,
) {
    Box {
        RoundIconButton(
            iconRes = R.drawable.ic_filter,
            contentDescription =
                if (count == 0) {
                    stringResource(R.string.filters_open)
                } else {
                    stringResource(R.string.filters_open_active, count)
                },
            onClick = onClick,
            tint = if (count == 0) CentsTheme.colors.label else CentsTheme.colors.accent,
            modifier = Modifier.testTag(FILTERS_BUTTON_TAG),
        )
        if (count > 0) {
            // Sized in dp, not sp: the count is in the button's description for anyone who needs it
            // larger, and a badge that grows with the font ends up covering the glyph it marks.
            val badgeText = with(LocalDensity.current) { BADGE_TEXT.toSp() }
            Box(
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .defaultMinSize(minWidth = FILTER_BADGE, minHeight = FILTER_BADGE)
                        .clip(CircleShape)
                        .background(CentsTheme.colors.accent)
                        .padding(horizontal = CentsDimens.spacingXs)
                        .testTag(FILTERS_COUNT_TAG)
                        // Already in the button's own description.
                        .clearAndSetSemantics {},
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = count.toString(),
                    style = CentsTheme.typography.caption1.copy(fontSize = badgeText, lineHeight = badgeText),
                    color = CentsTheme.colors.onAccent,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
    }
}

private fun LazyListScope.searchField(
    query: String,
    onQueryChange: (String) -> Unit,
) {
    item(key = "search") {
        CentsSearchField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = stringResource(R.string.search_placeholder),
            modifier = Modifier.padding(horizontal = CentsDimens.screenMargin),
        )
    }
}

/**
 * What the filter matched: how many, what they come to, and the way back out of it.
 *
 * The way out belongs here rather than anywhere else on the list because this section is the
 * one thing on screen that exists *because* something is filtered — an unfiltered list has no
 * Matches card at all, so nothing sits here idle. Undoing a filter is the action reached for
 * most often, and it used to mean opening the form and scrolling to its foot.
 *
 * When nothing matched the row stands down: [noMatchesState] is already offering the same
 * escape directly underneath, and the same row twice reads as two different actions.
 */
private fun LazyListScope.matchSummary(
    state: TransactionsUiState,
    onClearFilter: () -> Unit,
) {
    item(key = "matches") {
        val summary = state.matchSummary
        val offersWayOut = !state.isEmpty
        CentsListSection(
            header = stringResource(R.string.filters_results_header),
            // "Everything" includes the search box, which is on this screen and about to be
            // emptied in front of the owner. Said out loud only when there is text to lose:
            // the filters going is the expected part, the typed text going is the surprise.
            footer =
                stringResource(R.string.filters_clear_footer)
                    .takeIf { offersWayOut && state.query.isNotBlank() },
        ) {
            CentsListRow(
                title =
                    pluralStringResource(
                        R.plurals.filters_match_count,
                        state.matchCount,
                        state.matchCount,
                    ),
                // Mixed currencies have no total, the same refusal the accounts list makes.
                value = summary?.let { displaySignedMoney(it.net) },
                valueColor =
                    if (summary != null && summary.net.isNegative) {
                        CentsTheme.colors.destructiveText
                    } else {
                        CentsTheme.colors.label
                    },
                showSeparator = summary != null || offersWayOut,
            )
            if (summary != null) {
                CentsListRow(
                    title = stringResource(R.string.summary_income),
                    value = displayMoney(summary.income),
                    valueColor = CentsTheme.colors.positiveText,
                )
                CentsListRow(
                    title = stringResource(R.string.summary_expenses),
                    value = displayMoney(summary.expenses),
                    valueColor = CentsTheme.colors.destructiveText,
                    showSeparator = offersWayOut,
                )
            }
            if (offersWayOut) {
                CentsActionRow(
                    label = stringResource(R.string.filters_show_everything),
                    onClick = onClearFilter,
                    modifier = Modifier.testTag(CLEAR_FILTER_TAG),
                )
            }
        }
    }
}

/**
 * Nothing matched — which is not the same as having no movements, and must not look like
 * it. The way out is on the screen rather than back through the filter form.
 */
private fun LazyListScope.noMatchesState(onClearFilter: () -> Unit) {
    item(key = "no-matches") {
        CentsListSection(footer = stringResource(R.string.filters_no_matches_footer)) {
            CentsListRow(title = stringResource(R.string.filters_no_matches_title))
            CentsActionRow(
                label = stringResource(R.string.filters_show_everything),
                onClick = onClearFilter,
                modifier = Modifier.testTag(SHOW_EVERYTHING_TAG),
            )
        }
    }
}

private fun LazyListScope.monthSummary(summary: PeriodSummary) {
    item(key = "summary") {
        CentsListSection(header = stringResource(R.string.transactions_this_month)) {
            CentsListRow(
                title = stringResource(R.string.summary_income),
                value = displayMoney(summary.income),
                valueColor = CentsTheme.colors.positiveText,
            )
            CentsListRow(
                title = stringResource(R.string.summary_expenses),
                value = displayMoney(summary.expenses),
                valueColor = CentsTheme.colors.destructiveText,
            )
            CentsListRow(
                title = stringResource(R.string.summary_net),
                value = displaySignedMoney(summary.net),
                valueColor =
                    if (summary.net.isNegative) {
                        CentsTheme.colors.destructiveText
                    } else {
                        CentsTheme.colors.label
                    },
                showSeparator = false,
            )
        }
    }
}

/** The way into the uncategorized inbox, saying how many are waiting (PRD §4.6). */
private fun LazyListScope.inboxRow(
    count: Int,
    onOpenInbox: () -> Unit,
) {
    item(key = "inbox") {
        CentsListSection(footer = stringResource(R.string.inbox_row_footer)) {
            CentsListRow(
                title = stringResource(R.string.inbox_title),
                value = count.toString(),
                valueColor = CentsTheme.colors.accent,
                showChevron = true,
                showSeparator = false,
                onClick = onOpenInbox,
                modifier = Modifier.testTag(INBOX_ROW_TAG),
            )
        }
    }
}

private fun LazyListScope.emptyState() {
    item(key = "empty") {
        CentsListSection(footer = stringResource(R.string.transactions_empty_footer)) {
            CentsListRow(
                title = stringResource(R.string.transactions_empty_title),
                showSeparator = false,
            )
        }
    }
}

private fun LazyListScope.day(
    day: MixedDay,
    today: LocalDate,
    onOpenTransaction: (Long) -> Unit,
    onOpenTransfer: (Long) -> Unit,
    onOpenTrade: (Long, Long) -> Unit,
    shared: SharedGlance,
) {
    item(key = "day-${day.date}") {
        CentsListSection(header = day.date.relativeLabel(today)) {
            day.items.forEachIndexed { index, details ->
                val transaction = details.transaction
                CentsListRow(
                    title = details.movementTitle(),
                    subtitle = details.subtitle(),
                    subtitleMaxLines = NOTE_MAX_LINES,
                    value = displaySignedMoney(transaction.signedAmount),
                    valueColor = details.movementValueColor(),
                    leading = { details.MovementBadge() },
                    showSeparator = index != day.items.lastIndex || day.joint.isNotEmpty(),
                    onClick = {
                        details.open(onOpenTransaction, onOpenTransfer, onOpenTrade)
                    },
                )
            }
            day.joint.forEachIndexed { index, row ->
                JointMovementRow(row, shared, showSeparator = index != day.joint.lastIndex)
            }
        }
    }
}

/**
 * The note if there is one and the account otherwise — led by the group's name when the movement
 * belongs to one, so a trip's dinners say so on the list itself (PRD §4.9).
 */
@Composable
private fun TransactionDetails.subtitle(): String {
    val base = transaction.note?.takeIf { it.isNotBlank() } ?: accountName
    val described = groupName?.let { stringResource(R.string.transaction_row_in_group, it, base) } ?: base
    // What others gave back came off this expense in the reports; the amount is still the bank's.
    val back = refunded?.let { stringResource(R.string.sh_given_back, displayMoney(it)) }
    val mark = back ?: linkRole?.let { stringResource(R.string.sharing_tab) }
    return listOfNotNull(mark, described).joinToString(" · ")
}

private val FILTER_BADGE = 18.dp
private val BADGE_TEXT = 11.dp

internal const val FILTERS_BUTTON_TAG = "openFilters"
internal const val FILTERS_COUNT_TAG = "filtersCount"
internal const val INBOX_ROW_TAG = "openInbox"
internal const val SHOW_EVERYTHING_TAG = "showEverything"

/** The way out of a filter that lives on the list itself, beside what the filter matched. */
internal const val CLEAR_FILTER_TAG = "clearFilter"
