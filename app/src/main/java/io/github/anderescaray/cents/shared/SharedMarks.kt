package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CategoryBadge
import io.github.anderescaray.cents.ui.theme.CentsTheme

internal val SpaceCategory.shade: Int get() = if (color != 0) color else colorOf(id)

@Composable
internal fun Space.CategoryMark(id: String) {
    val category = categories[id]
    CategoryBadge(
        name = category?.name ?: id.ifBlank { null },
        colorArgb = category?.shade,
        emoji = category?.emoji?.ifBlank { null },
    )
}

@Composable
internal fun Space.Mark() {
    CategoryBadge(name = name, colorArgb = colorOf(id), emoji = icon.ifBlank { null })
}

private const val FACES = 5
private const val FACE = 26

/** Who is in it, as overlapping initials. TalkBack hears the names. */
@Composable
internal fun Avatars(
    members: Map<String, String>,
    modifier: Modifier = Modifier,
) {
    val names = members.values.joinToString()
    Row(modifier.clearAndSetSemantics { contentDescription = names }, verticalAlignment = Alignment.CenterVertically) {
        members.entries.take(FACES).forEachIndexed { index, (id, name) ->
            CategoryBadge(name, colorOf(id), Modifier.offset(x = (-6 * index).dp), size = FACE.dp, solid = true)
        }
        if (members.size > FACES) Note("+${members.size - FACES}")
    }
}

/** Shown only when something is not up to date: changes waiting, or a service out of reach. */
@Composable
internal fun SyncMark(
    space: Space,
    unreachable: Boolean,
) {
    val state = space.syncState(unreachable) ?: return
    Icon(
        painterResource(R.drawable.ic_sync),
        contentDescription = stringResource(state),
        tint = if (space.local.lost) CentsTheme.colors.destructive else CentsTheme.colors.inactiveIcon,
        modifier = Modifier.size(18.dp),
    )
}

internal fun Space.syncState(unreachable: Boolean): Int? =
    when {
        local.lost -> R.string.sh_sync_lost
        linked && unreachable -> R.string.sh_sync_offline
        pending -> R.string.sh_sync_pending
        else -> null
    }

@Composable
internal fun balanceLabel(cents: Long) =
    when {
        cents == 0L -> stringResource(R.string.sh_square)
        cents > 0L -> stringResource(R.string.sh_owed, displayEuros(cents))
        else -> stringResource(R.string.sh_owe, displayEuros(-cents))
    }

@Composable
internal fun balanceColor(cents: Long) =
    when {
        cents == 0L -> CentsTheme.colors.secondaryLabel
        cents > 0L -> CentsTheme.colors.positiveText
        else -> CentsTheme.colors.destructiveText
    }
