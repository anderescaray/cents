package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.github.anderescaray.cents.R

/** Every payment the total is made of, gathered by where it comes from. They add up to it exactly. */
internal fun SharedBook.origins(): List<PendingOrigin> {
    val names = contacts().associate { it.id to it.name }
    return totals.dues
        .groupBy { due -> if (due.direct) null to contact(due.other) else due.spaceId to "" }
        .map { (origin, dues) ->
            val (spaceId, person) = origin
            PendingOrigin(
                space = spaceId?.let(spaces::get),
                person = person,
                name = names[person].orEmpty(),
                pending = dues.pending(),
                archived = dues.all { it.archived },
            )
        }
}

/** Where some of what is pending comes from: a space, or one person outside every space. */
internal data class PendingOrigin(
    /** Null for what stands with [person] and nobody else. */
    val space: Space?,
    val person: String,
    val name: String,
    val pending: Pending,
    val archived: Boolean,
) {
    val key: String get() = space?.id ?: "person/$person"
}

/** What the figure at the top is made of, each part opening where it can be settled. */
@Composable
internal fun PendingSheet(
    book: SharedBook,
    openSpace: (String) -> Unit,
    openPerson: (String) -> Unit,
    close: () -> Unit,
) {
    val origins = remember(book) { book.origins() }
    val (archived, active) = origins.partition { it.archived }
    // With nothing else to show, hiding it behind a link would look like a mistake.
    var showing by rememberSaveable { mutableStateOf(active.isEmpty()) }
    val go: (PendingOrigin) -> Unit = {
        close()
        if (it.space == null) openPerson(it.person) else openSpace(it.space.id)
    }
    OnboardingSheet(stringResource(R.string.sh_overview_pending), close) {
        if (active.isNotEmpty()) Column { OriginRows(active, go) }
        if (archived.isNotEmpty()) {
            if (showing) {
                SheetSection(stringResource(R.string.sh_overview_pending_archived)) { OriginRows(archived, go) }
            } else {
                TextLink(stringResource(R.string.sh_overview_pending_archived), { showing = true })
            }
        }
        Explanation(stringResource(R.string.sh_people_note))
    }
}

@Composable
private fun OriginRows(
    origins: List<PendingOrigin>,
    open: (PendingOrigin) -> Unit,
) = origins.forEachIndexed { index, origin ->
    val title =
        origin.space?.name?.ifBlank { stringResource(R.string.sh_loading) }
            ?: stringResource(R.string.sh_overview_with, origin.name)
    val words = pendingWords(origin.pending)
    val both = origin.pending.bothWays
    val net = origin.pending.net
    SharedRow(
        title,
        subtitle = words.takeIf { both },
        amountLabel = if (both) null else pendingLabel(net),
        amount = if (both) null else displayEuros(if (net < 0L) -net else net),
        amountColor = pendingColor(net),
        leading = {
            if (origin.space == null) PersonBadge(origin.name, origin.person) else SpaceBadge(origin.space)
        },
        showChevron = true,
        showSeparator = index != origins.lastIndex,
        spoken = "$title, $words",
    ) { open(origin) }
}

/** The spaces that were put away. Their debts are still in the total, so each still says its own. */
@Composable
internal fun ArchivedSheet(
    book: SharedBook,
    spaces: List<Space>,
    open: (String) -> Unit,
    close: () -> Unit,
) = OnboardingSheet(stringResource(R.string.sh_archived), close) {
    Column {
        spaces.forEachIndexed { index, space ->
            SharedRow(
                space.name.ifBlank { stringResource(R.string.sh_loading) },
                subtitle = pendingWords(book.totals.inSpace(space.id)),
                leading = { SpaceBadge(space) },
                showChevron = true,
                showSeparator = index != spaces.lastIndex,
            ) {
                close()
                open(space.id)
            }
        }
    }
}
