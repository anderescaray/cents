package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.ButtonStyle
import io.github.anderescaray.cents.ui.components.CentsActionSheet
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.CentsSheetAction
import io.github.anderescaray.cents.ui.components.ReorderState
import io.github.anderescaray.cents.ui.components.RoundIconButton
import io.github.anderescaray.cents.ui.components.reorderHandle
import io.github.anderescaray.cents.ui.components.reorderableRow
import io.github.anderescaray.cents.ui.components.screenMargin
import io.github.anderescaray.cents.ui.theme.CentsDimens

/** In the owner's order or by what moved last, the pinned ones first either way. */
internal fun SharedBook.spaceList(): SpaceList {
    val place = settings.order.withIndex().associate { it.value to it.index }
    val name = compareBy<Space, String>(String.CASE_INSENSITIVE_ORDER) { it.name }.thenBy { it.id }
    val spaces = spaces.values.filterNot { it.direct }
    val sorted =
        if (settings.byActivity) {
            // Worked out once each: sorting asks for it many times over.
            val last = spaces.associate { it.id to it.lastActivity()?.date }
            spaces.sortedWith(compareByDescending<Space, _>(nullsFirst()) { last[it.id] }.then(name))
        } else {
            spaces.sortedWith(compareBy<Space> { place[it.id] ?: Int.MAX_VALUE }.then(name))
        }
    val (archived, active) = sorted.partition { it.archived }
    val (pinned, others) = active.partition { it.local.favorite }
    return SpaceList(pinned, others, archived)
}

/** The spaces of Shared as its list shows them. */
internal data class SpaceList(
    val pinned: List<Space>,
    val others: List<Space>,
    val archived: List<Space>,
) {
    val active: List<Space> get() = pinned + others
    val all: List<Space> get() = active + archived
}

/** How the list is ordered, and the sheet that moves its spaces about when that is by hand. */
@Composable
internal fun OrderChips(
    spaces: List<Space>,
    byActivity: Boolean,
    vm: SharedViewModel,
) {
    var ordering by remember { mutableStateOf(false) }
    Column(Modifier.screenMargin()) {
        Note(stringResource(R.string.sh_overview_order))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingS)) {
            CentsChip(
                stringResource(R.string.sh_overview_order_activity),
                { vm.configure { it.copy(byActivity = true) } },
                selected = byActivity,
            )
            CentsChip(
                stringResource(R.string.sh_overview_order_manual),
                { vm.configure { it.copy(byActivity = false) } },
                selected = !byActivity,
            )
            if (!byActivity) {
                CentsChip(
                    stringResource(R.string.sh_overview_reorder),
                    { ordering = true },
                    iconRes = R.drawable.ic_reorder_handle,
                )
            }
        }
    }
    if (ordering) {
        OrderSheet(spaces.map { Movable(it.id, it.name) { it.Mark() } }, { ids ->
            // The archived ones keep their place, for when they come back.
            vm.configure { it.copy(order = ids + (it.order - ids.toSet())) }
        }) { ordering = false }
    }
}

/** The chip that opens the people to be moved about. */
@Composable
internal fun PeopleOrderChip(
    lines: List<PersonLine>,
    vm: SharedViewModel,
) {
    var ordering by remember { mutableStateOf(false) }
    CentsChip(
        stringResource(R.string.sh_contacts_order),
        { ordering = true },
        iconRes = R.drawable.ic_reorder_handle,
    )
    if (ordering) {
        val people = lines.map { (who) -> Movable(who.id, who.name) { PersonBadge(who.name, who.id) } }
        OrderSheet(people, { ids -> vm.configure { it.copy(people = ids) } }) { ordering = false }
    }
}

/** Something that can be put in another place of its list. */
private class Movable(
    val id: String,
    val name: String,
    val mark: @Composable () -> Unit,
)

@Composable
private fun OrderSheet(
    items: List<Movable>,
    save: (List<String>) -> Unit,
    close: () -> Unit,
) {
    val state = remember { ReorderState() }
    val move = { from: Int, to: Int -> save(items.map { it.id }.toMutableList().apply { add(to, removeAt(from)) }) }
    val up = stringResource(R.string.sh_overview_move_up)
    val down = stringResource(R.string.sh_overview_move_down)
    Form(stringResource(R.string.sh_overview_reorder), close) {
        items.forEachIndexed { index, item ->
            // Dragging is not for everybody, so a screen reader is offered the two steps instead.
            val steps =
                listOfNotNull(
                    CustomAccessibilityAction(up) { move(index, index - 1).let { true } }.takeIf { index > 0 },
                    CustomAccessibilityAction(down) { move(index, index + 1).let { true } }
                        .takeIf { index < items.lastIndex },
                )
            key(item.id) {
                CentsListRow(
                    title = item.name,
                    modifier = Modifier.reorderableRow(state, index, items.size),
                    leading = item.mark,
                    trailing = {
                        RoundIconButton(
                            R.drawable.ic_reorder_handle,
                            "${stringResource(R.string.sh_overview_reorder)}, ${item.name}",
                            {},
                            Modifier
                                .reorderHandle(state, index, items.size, move)
                                .semantics { customActions = steps },
                        )
                    },
                )
            }
        }
        CentsButton(stringResource(R.string.sh_close), close, style = ButtonStyle.TINTED)
    }
}

/** What can be done with a space from its card. Putting it away needs its warnings, so it stays inside. */
@Composable
internal fun SpaceMenu(
    space: Space,
    vm: SharedViewModel,
    open: () -> Unit,
    close: () -> Unit,
) {
    val pin = if (space.local.favorite) R.string.sh_overview_unpin else R.string.sh_overview_pin
    CentsActionSheet(
        title = space.name,
        message = "",
        actions =
            listOf(
                CentsSheetAction(stringResource(R.string.sh_overview_open), {
                    close()
                    open()
                }),
                CentsSheetAction(stringResource(pin), {
                    close()
                    vm.change(space) { it.local { copy(favorite = !space.local.favorite) } }
                }),
            ),
        cancelLabel = stringResource(R.string.sh_close),
        onDismiss = close,
    )
}
