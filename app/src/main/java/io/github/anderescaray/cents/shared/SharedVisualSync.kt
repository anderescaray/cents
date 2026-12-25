@file:Suppress("MatchingDeclarationName")

package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsActionSheet
import io.github.anderescaray.cents.ui.components.CentsSheetAction
import io.github.anderescaray.cents.ui.components.tappable
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme

/** Where a space's records are, for the owner: what the line says, and what its sheet explains. */
internal enum class SyncStage(
    val icon: Int,
    val label: Int,
    val note: Int,
    /** Only where asking again could change anything. */
    val retries: Boolean = false,
) {
    DONE(R.drawable.ic_shared_settled, R.string.sh_visual_sync_done, R.string.sh_visual_sync_done_note),
    PENDING(
        R.drawable.ic_shared_clock,
        R.string.sh_visual_sync_pending,
        R.string.sh_visual_sync_pending_note,
        retries = true,
    ),
    FAILED(
        R.drawable.ic_shared_warning,
        R.string.sh_visual_sync_failed,
        R.string.sh_visual_sync_failed_note,
        retries = true,
    ),
    LOCAL(R.drawable.ic_shared_person, R.string.sh_visual_sync_local, R.string.sh_visual_sync_local_note),
    LOST(R.drawable.ic_shared_warning, R.string.sh_visual_sync_lost, R.string.sh_visual_sync_lost_note),
}

internal fun Space.syncStage(unreachable: Boolean): SyncStage =
    when (syncState(unreachable)) {
        R.string.sh_sync_lost -> SyncStage.LOST
        R.string.sh_sync_offline -> SyncStage.FAILED
        R.string.sh_sync_pending -> SyncStage.PENDING
        else -> if (linked) SyncStage.DONE else SyncStage.LOCAL
    }

/** Whether what is here has reached the others. A quiet line that explains itself when tapped. */
@Composable
internal fun SyncLine(
    space: Space,
    unreachable: Boolean,
    modifier: Modifier = Modifier,
    onRetry: () -> Unit,
) {
    var explaining by rememberSaveable { mutableStateOf(false) }
    val stage = space.syncStage(unreachable)
    Row(
        modifier.tappable({ explaining = true }, label = stringResource(R.string.sh_visual_sync_explain)),
        horizontalArrangement = Arrangement.spacedBy(CentsDimens.sectionHeaderSpacing),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(stage.icon),
            contentDescription = null,
            tint =
                when (stage) {
                    SyncStage.FAILED -> CentsTheme.colors.warningText
                    SyncStage.LOST -> CentsTheme.colors.destructiveText
                    else -> CentsTheme.colors.secondaryLabel
                },
            modifier = Modifier.size(16.dp),
        )
        Note(stringResource(stage.label))
    }
    if (explaining) {
        SyncSheet(stage, onRetry) { explaining = false }
    }
}

@Composable
private fun SyncSheet(
    stage: SyncStage,
    onRetry: () -> Unit,
    close: () -> Unit,
) {
    val retry =
        CentsSheetAction(
            label = stringResource(R.string.sh_visual_sync_retry),
            onClick = {
                close()
                onRetry()
            },
        )
    CentsActionSheet(
        title = stringResource(stage.label),
        message = stringResource(stage.note),
        actions = if (stage.retries) listOf(retry) else emptyList(),
        cancelLabel = stringResource(R.string.sh_visual_sync_close),
        onDismiss = close,
    )
}
