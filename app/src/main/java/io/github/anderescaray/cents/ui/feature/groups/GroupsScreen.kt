package io.github.anderescaray.cents.ui.feature.groups

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.GroupSummary
import io.github.anderescaray.cents.ui.components.CentsBackButton
import io.github.anderescaray.cents.ui.components.CentsLargeTitleScaffold
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.RoundIconButton
import io.github.anderescaray.cents.ui.components.tappable
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme

@Composable
fun GroupsScreen(
    onBack: () -> Unit,
    onNewGroup: () -> Unit,
    onOpenGroup: (Long) -> Unit,
    viewModel: GroupsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    GroupsContent(state = state, onBack = onBack, onNewGroup = onNewGroup, onOpenGroup = onOpenGroup)
}

/** The screen without its view model, so a test can draw it from a state. */
@Composable
internal fun GroupsContent(
    state: GroupsUiState,
    onBack: () -> Unit,
    onNewGroup: () -> Unit,
    onOpenGroup: (Long) -> Unit,
) {
    var archivedChosen by rememberSaveable { mutableStateOf(false) }
    var view by rememberSaveable(stateSaver = ArchiveViewSaver) { mutableStateOf(ArchiveView()) }
    // The last archived group can be reactivated from its own screen, and the tab goes with it.
    val showArchived = archivedChosen && state.archived.isNotEmpty()
    CentsLargeTitleScaffold(
        title = stringResource(R.string.groups_title),
        bottomPadding = CentsDimens.sectionSpacing,
        leading = { CentsBackButton(label = stringResource(R.string.tab_settings), onClick = onBack) },
        trailing = { AddGroupButton(onClick = onNewGroup) },
    ) {
        if (state.isLoading) return@CentsLargeTitleScaffold

        if (state.isEmpty) {
            emptyState()
        } else {
            if (state.archived.isNotEmpty()) {
                item(key = "shelf") { ShelfControl(showArchived) { archivedChosen = it } }
            }
            if (showArchived) {
                archivedRows(state.archived, view, { view = it }, onOpenGroup)
            } else {
                activeRows(state.groups, onOpenGroup)
            }
        }
    }
}

private fun LazyListScope.emptyState() {
    item(key = "empty") {
        CentsListSection {
            CentsListRow(title = stringResource(R.string.groups_empty_title), showSeparator = false)
        }
    }
}

private fun LazyListScope.activeRows(
    groups: List<GroupSummary>,
    onOpenGroup: (Long) -> Unit,
) = item(key = "groups") {
    CentsListSection {
        if (groups.isEmpty()) {
            CentsListRow(title = stringResource(R.string.groups_empty_title), showSeparator = false)
        }
        GroupRows(groups, onOpenGroup, Modifier.testTag(GROUP_ROW_TAG))
    }
}

/** Its name, when it was and what it came to. The rest is on its own screen. */
@Composable
internal fun GroupRows(
    groups: List<GroupSummary>,
    onOpenGroup: (Long) -> Unit,
    modifier: Modifier,
) {
    groups.forEachIndexed { index, summary ->
        CentsListRow(
            title = summary.group.name,
            subtitle = summary.subtitle(),
            value = if (summary.isEmpty) null else summary.netAmount(),
            valueColor = summary.netColor(),
            showChevron = true,
            showSeparator = index != groups.lastIndex,
            onClick = { onOpenGroup(summary.group.id) },
            modifier = modifier,
        )
    }
}

@Composable
private fun AddGroupButton(onClick: () -> Unit) {
    val label = stringResource(R.string.groups_add)
    RoundIconButton(
        iconRes = R.drawable.ic_plus,
        contentDescription = label,
        onClick = onClick,
        modifier = Modifier.testTag(ADD_GROUP_TAG),
    )
}

internal const val ADD_GROUP_TAG = "addGroup"
internal const val GROUP_ROW_TAG = "groupRow"
internal const val ARCHIVED_GROUP_ROW_TAG = "archivedGroupRow"
