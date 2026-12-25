package io.github.anderescaray.cents.ui.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.CategorySpending
import io.github.anderescaray.cents.domain.model.TransactionKind
import io.github.anderescaray.cents.shared.JointWaitingCard
import io.github.anderescaray.cents.shared.SharedGlance
import io.github.anderescaray.cents.shared.SpaceCard
import io.github.anderescaray.cents.ui.components.AMOUNT_PRIVACY_BUTTON_TAG
import io.github.anderescaray.cents.ui.components.CentsCard
import io.github.anderescaray.cents.ui.components.LocalHideAmounts
import io.github.anderescaray.cents.ui.components.LocalToggleHideAmounts
import io.github.anderescaray.cents.ui.components.MoneyFiguresBlock
import io.github.anderescaray.cents.ui.components.RoundIconButton
import io.github.anderescaray.cents.ui.components.ScreenHeader
import io.github.anderescaray.cents.ui.components.SettingsButton
import io.github.anderescaray.cents.ui.components.arrive
import io.github.anderescaray.cents.ui.components.canvas
import io.github.anderescaray.cents.ui.components.tappable
import io.github.anderescaray.cents.ui.feature.inbox.InboxUiState
import io.github.anderescaray.cents.ui.feature.inbox.InboxViewModel
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme

private const val STATUS_SCRIM_ALPHA = 0.94f

/** How many waiting movements Home shows before handing over to the full inbox. */
private const val INBOX_PREVIEW = 3

/**
 * Home: the screen the app opens on, built for the two things done most — **recording a movement
 * in a few taps** and **filing the ones capture wrote on its own** — with the month underneath,
 * as a ring of where the money went.
 */
@Composable
fun HomeScreen(
    onAdd: (TransactionKind) -> Unit,
    onTransfer: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenInbox: () -> Unit,
    onOpenTransaction: (Long) -> Unit,
    onOpenPending: () -> Unit,
    onOpenMovements: () -> Unit,
    onCreateAccount: () -> Unit,
    onOpenReports: (() -> Unit)? = null,
    shared: SharedGlance = SharedGlance(),
    viewModel: HomeViewModel = hiltViewModel(),
    inbox: InboxViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val waiting by inbox.uiState.collectAsStateWithLifecycle()
    val onToggleHideAmounts = LocalToggleHideAmounts.current
    HomeContent(
        state = state,
        inbox = waiting,
        shared = shared,
        actions =
            HomeActions(
                onAdd = onAdd,
                onTransfer = onTransfer,
                onOpenSettings = onOpenSettings,
                onOpenInbox = onOpenInbox,
                onOpenTransaction = onOpenTransaction,
                onCategorize = inbox::categorize,
                onOpenPending = onOpenPending,
                onOpenCategory = { slice ->
                    viewModel.openCategory(slice)
                    onOpenMovements()
                },
                onCreateAccount = onCreateAccount,
                onOpenReports = onOpenReports,
                onToggleHideAmounts = onToggleHideAmounts,
            ),
    )
}

/** Everything Home can do, gathered so the content can be drawn from a state in a test. */
internal data class HomeActions(
    val onAdd: (TransactionKind) -> Unit = {},
    val onTransfer: () -> Unit = {},
    val onOpenSettings: () -> Unit = {},
    val onOpenInbox: () -> Unit = {},
    val onOpenTransaction: (Long) -> Unit = {},
    val onCategorize: (transactionId: Long, categoryId: Long) -> Unit = { _, _ -> },
    val onOpenPending: () -> Unit = {},
    val onOpenCategory: (CategorySpending) -> Unit = {},
    val onCreateAccount: () -> Unit = {},
    val onOpenReports: (() -> Unit)? = null,
    val onToggleHideAmounts: (() -> Unit)? = null,
)

@Composable
internal fun HomeContent(
    state: HomeUiState,
    inbox: InboxUiState,
    actions: HomeActions,
    shared: SharedGlance = SharedGlance(),
) {
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(modifier = Modifier.fillMaxSize().canvas()) {
        HomeList(state = state, inbox = inbox, actions = actions, topInset = topInset, shared = shared)
        // The status bar is drawn over the app: without a backdrop the title scrolls up under
        // the clock and the two are read as one.
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(topInset)
                    .background(CentsTheme.colors.groupedBackground.copy(alpha = STATUS_SCRIM_ALPHA)),
        )
    }
}

@Composable
private fun HomeList(
    state: HomeUiState,
    inbox: InboxUiState,
    actions: HomeActions,
    topInset: androidx.compose.ui.unit.Dp,
    shared: SharedGlance,
) {
    val onToggleHideAmounts = actions.onToggleHideAmounts ?: LocalToggleHideAmounts.current
    val showsFigures = state.netWorth != null && state.figures.any
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = topInset + CentsDimens.spacingS, bottom = CentsDimens.spacingXl),
        verticalArrangement = Arrangement.spacedBy(CentsDimens.sectionSpacing),
    ) {
        // Named like every other tab. The month and the day belong to the month's card, which is
        // what they date, rather than heading a screen that is mostly about recording.
        item(key = "header") {
            HomeHeader(
                showsFigures = showsFigures,
                onToggleHideAmounts = onToggleHideAmounts,
                onOpenReports = actions.onOpenReports,
                onOpenSettings = actions.onOpenSettings,
            )
        }

        moneyFigures(state, onToggleHideAmounts)

        item(key = "add") {
            QuickAdd(
                hasAccounts = state.hasAccounts,
                onAdd = actions.onAdd,
                onTransfer = actions.onTransfer,
                onCreateAccount = actions.onCreateAccount,
                modifier = Modifier.arrive(0),
            )
        }

        toCategorize(inbox = inbox, actions = actions, shared = shared)

        items(shared.pinned, key = { "space-${it.id}" }) { space ->
            SpaceCard(space, shared.self, unreachable = false) { shared.openSpace(space.id) }
        }

        if (state.pendingCount > 0) {
            item(key = "pending") {
                PendingCard(count = state.pendingCount, onClick = actions.onOpenPending, modifier = Modifier.arrive(2))
            }
        }

        if (!state.isLoading) {
            item(key = "month") {
                MonthCard(
                    state = state,
                    onOpenCategory = actions.onOpenCategory,
                    onOpenReports = actions.onOpenReports,
                    modifier = Modifier.arrive(3),
                )
            }
        }
    }
}

@Composable
private fun HomeHeader(
    showsFigures: Boolean,
    onToggleHideAmounts: (() -> Unit)?,
    onOpenReports: (() -> Unit)?,
    onOpenSettings: () -> Unit,
) {
    ScreenHeader(title = stringResource(R.string.tab_home)) {
        if (!showsFigures && onToggleHideAmounts != null) {
            val hidden = LocalHideAmounts.current
            RoundIconButton(
                iconRes = if (hidden) R.drawable.ic_eye_off else R.drawable.ic_eye,
                contentDescription =
                    stringResource(
                        if (hidden) R.string.privacy_show_amounts else R.string.privacy_hide_amounts,
                    ),
                onClick = onToggleHideAmounts,
                modifier = Modifier.testTag(AMOUNT_PRIVACY_BUTTON_TAG),
            )
        }
        onOpenReports?.let { openReports ->
            RoundIconButton(
                iconRes = R.drawable.ic_tab_reports,
                contentDescription = stringResource(R.string.tab_reports),
                onClick = openReports,
                modifier = Modifier.testTag(HOME_REPORTS_BUTTON_TAG),
            )
        }
        SettingsButton(onClick = onOpenSettings)
    }
}

/**
 * Cash and bank apart from what is invested, at the top as the owner chose (`DECISIONS.md` D34).
 * The same figures as Wallet, from the same formula, and smaller than the month's: that one is
 * Home's. Only figures here; the way to the portfolio stays on Wallet.
 */
private fun LazyListScope.moneyFigures(
    state: HomeUiState,
    onToggleHideAmounts: (() -> Unit)?,
) {
    val netWorth = state.netWorth ?: return
    if (!state.figures.any) return
    item(key = "figures") {
        MoneyFiguresBlock(
            netWorth = netWorth,
            figures = state.figures,
            totalStyle = CentsTheme.typography.title2,
            splitParts = true,
            onToggleHideAmounts = onToggleHideAmounts,
            modifier = Modifier.padding(horizontal = CentsDimens.screenMargin).arrive(0),
        )
    }
}

/** Three big ways in: money out, money in, money between your own accounts. */
@Composable
private fun QuickAdd(
    hasAccounts: Boolean,
    onAdd: (TransactionKind) -> Unit,
    onTransfer: () -> Unit,
    onCreateAccount: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.padding(horizontal = CentsDimens.screenMargin)) {
        if (!hasAccounts) {
            CentsCard(onClick = onCreateAccount) {
                Text(
                    text = stringResource(R.string.home_no_accounts_title),
                    style = CentsTheme.typography.headline,
                    color = CentsTheme.colors.label,
                )
                Text(
                    text = stringResource(R.string.home_no_accounts_message),
                    style = CentsTheme.typography.footnote,
                    color = CentsTheme.colors.secondaryLabel,
                )
            }
            return@Column
        }
        Row(horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingM)) {
            QuickAddTile(
                label = stringResource(R.string.kind_expense),
                iconRes = R.drawable.ic_arrow_up,
                color = CentsTheme.colors.destructive,
                onClick = { onAdd(TransactionKind.EXPENSE) },
                modifier = Modifier.weight(1f),
            )
            QuickAddTile(
                label = stringResource(R.string.kind_income),
                iconRes = R.drawable.ic_arrow_down,
                color = CentsTheme.colors.positive,
                onClick = { onAdd(TransactionKind.INCOME) },
                modifier = Modifier.weight(1f),
            )
            QuickAddTile(
                label = stringResource(R.string.kind_transfer),
                iconRes = R.drawable.ic_transfer,
                color = CentsTheme.colors.accent,
                onClick = onTransfer,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun QuickAddTile(
    label: String,
    iconRes: Int,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    CentsCard(
        modifier = modifier,
        onClick = onClick,
        onClickLabel = stringResource(R.string.home_add_label, label),
        contentPadding = PaddingValues(vertical = CentsDimens.spacingL, horizontal = CentsDimens.spacingS),
    ) {
        SolidBadge(
            iconRes = iconRes,
            color = color,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        Spacer(Modifier.height(CentsDimens.spacingS))
        Text(
            text = label,
            style = CentsTheme.typography.subhead,
            color = CentsTheme.colors.label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
    }
}

/**
 * The quick-add tiles' mark: the kind's colour as a solid disc with a soft glow of itself under
 * it, the white glyph on top — the three ways in read before their names do.
 */
@Composable
private fun SolidBadge(
    iconRes: Int,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .size(QUICK_BADGE.dp)
                .dropShadow(
                    CircleShape,
                    Shadow(radius = 12.dp, color = color.copy(alpha = QUICK_GLOW), offset = DpOffset(0.dp, 5.dp)),
                ).clip(CircleShape)
                .background(Brush.verticalGradient(listOf(color.copy(alpha = QUICK_TOP), color))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size((QUICK_BADGE * QUICK_ICON_SHARE).dp),
        )
    }
}

private const val QUICK_BADGE = 46
private const val QUICK_ICON_SHARE = 0.5f
private const val QUICK_GLOW = 0.4f
private const val QUICK_TOP = 0.82f

/** The movements waiting for a category, each one tap from filed — the inbox, brought forward. */
private fun LazyListScope.toCategorize(
    inbox: InboxUiState,
    actions: HomeActions,
    shared: SharedGlance,
) {
    val waiting = inbox.items.size + shared.waiting.size
    if (inbox.isLoading || waiting == 0) return
    item(key = "inbox-title") {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CentsDimens.screenMargin)
                    .arrive(1),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.inbox_title),
                style = CentsTheme.typography.title3,
                color = CentsTheme.colors.label,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            if (waiting > INBOX_PREVIEW) {
                Text(
                    text = stringResource(R.string.home_see_all, waiting),
                    style = CentsTheme.typography.subhead,
                    color = CentsTheme.colors.accentText,
                    modifier = Modifier.tappable(onClick = actions.onOpenInbox),
                )
            }
        }
    }
    if (inbox.writeFailed) {
        item(key = "inbox-failed") {
            Text(
                text = stringResource(R.string.inbox_write_failed),
                style = CentsTheme.typography.footnote,
                color = CentsTheme.colors.destructiveText,
                modifier = Modifier.padding(horizontal = CentsDimens.screenMargin),
            )
        }
    }
    items(inbox.items.take(INBOX_PREVIEW), key = { "inbox-${it.details.transaction.id}" }) { item ->
        InboxCard(
            waiting = item,
            today = inbox.today,
            onOpen = actions.onOpenTransaction,
            onCategorize = actions.onCategorize,
            modifier = Modifier.animateItem().arrive(1),
        )
    }
    items(
        shared.waiting.take((INBOX_PREVIEW - inbox.items.size).coerceAtLeast(0)),
        key = { "joint-${it.entry.id}" },
    ) { row -> JointWaitingCard(row, shared, inbox.today, Modifier.animateItem()) }
}

internal const val HOME_REPORTS_BUTTON_TAG = "homeReports"
