package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.usecase.CaptureParser
import io.github.anderescaray.cents.household.EntrySheet
import io.github.anderescaray.cents.household.HouseEntry
import io.github.anderescaray.cents.household.HouseKind
import io.github.anderescaray.cents.household.label
import io.github.anderescaray.cents.ui.LocalSharingNavigation
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.UndoBanner
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.relativeLabel
import java.time.LocalDate

/** A movement of a joint account, shown among the owner's own and never added up with them. */
@Immutable
data class JointRow(
    val space: Space,
    val entry: HouseEntry,
) {
    val date: LocalDate get() = LocalDate.parse(entry.date)
    val account: String get() =
        space.household.accounts
            .find { it.id == entry.accountId }
            ?.name
            .orEmpty()

    /** What it was called, or on the phone that heard it, what the bank said. */
    val words: String get() = entry.name.ifBlank { space.local.heard[entry.id].orEmpty() }

    fun matches(query: String): Boolean {
        val needle = CaptureParser.fold(query.trim())
        val texts = listOf(words, space.categoryName(entry.category), account, space.name)
        return needle.isEmpty() || texts.any { needle in CaptureParser.fold(it) }
    }
}

/** What the shared spaces put on the personal screens. Empty for whoever shares nothing. */
@Immutable
data class SharedGlance(
    /** The spaces the owner pinned to Home. */
    val pinned: List<Space> = emptyList(),
    /** Every movement of every joint account, newest first. */
    val movements: List<JointRow> = emptyList(),
    /** The ones nobody has given a category yet. Filing one files it for everyone. */
    val waiting: List<JointRow> = emptyList(),
    val self: String = "",
    val open: (JointRow) -> Unit = {},
    val file: (JointRow, String) -> Unit = { _, _ -> },
    val openSpace: (String) -> Unit = {},
)

/** The movements of a joint account that move money, or say what was bought. */
private val listed =
    setOf(
        HouseKind.EXPENSE,
        HouseKind.INCOME,
        HouseKind.TRANSFER,
        HouseKind.ADVANCE,
        HouseKind.DEPOSIT,
        HouseKind.PERSONAL,
        HouseKind.REFUND,
        HouseKind.REPAY,
    )

internal fun SharedBook.jointRows(): List<JointRow> =
    spaces.values
        .filter { !it.archived }
        .flatMap { space ->
            space.household.ledger
                .filter { it.kind in listed }
                .map { JointRow(space, it) }
        }.sortedWith(compareByDescending<JointRow> { it.entry.date }.thenByDescending { it.entry.recordedAt })

/** A personal screen with what the spaces add to it, and the way back from deleting some of that. */
@Composable
internal fun WithShared(screen: @Composable (SharedGlance) -> Unit) {
    val vm: SharedViewModel = hiltViewModel()
    val erased by vm.erased.collectAsStateWithLifecycle()
    SharedProblem(vm)
    Box {
        screen(rememberSharedGlance(vm))
        if (erased != null) {
            UndoBanner(
                stringResource(R.string.sh_removed),
                vm::undo,
                Modifier.align(Alignment.BottomCenter).padding(CentsDimens.screenMargin),
            )
        }
    }
}

@Composable
private fun rememberSharedGlance(vm: SharedViewModel): SharedGlance {
    val nav = LocalSharingNavigation.current
    val data by vm.book.collectAsStateWithLifecycle()
    var opened by remember { mutableStateOf<JointRow?>(null) }
    val book = data ?: return SharedGlance()
    val rows = remember(book) { book.jointRows() }
    val waiting =
        remember(book) {
            book.spaces.values
                .filter { !it.archived }
                .flatMap { space -> space.unfiled.map { JointRow(space, it) } }
        }
    opened?.let { row -> EntrySheet(row.space, row.entry, vm) { opened = null } }
    return SharedGlance(
        pinned = book.ordered.filter { it.local.pinned && !it.archived },
        movements = rows,
        waiting = waiting.sortedByDescending { it.entry.date },
        self = book.selfId,
        open = { opened = it },
        file = { row, category -> vm.change(row.space) { it.saveNamed(row.entry.copy(category = category)) } },
        openSpace = nav::openSpace,
    )
}

/** One row of the movements list, marked as the space's. */
@Composable
internal fun JointMovementRow(
    row: JointRow,
    glance: SharedGlance,
    showSeparator: Boolean,
) {
    val entry = row.entry
    val label = stringResource(entry.kind.label)
    val change = entry.cashChange(entry.accountId)
    val title = row.space.categoryName(entry.category).ifBlank { label }
    CentsListRow(
        title = title,
        subtitle =
            listOf(
                "${row.space.name} · ${row.account}",
                row.words,
            ).filter { it.isNotBlank() }.joinToString("\n"),
        subtitleMaxLines = 3,
        value = if (change != 0L) displayEuros(change, signed = true) else displayEuros(entry.cents),
        valueColor = if (change > 0) CentsTheme.colors.positiveText else null,
        leading = { if (entry.category.isBlank()) row.space.Mark() else row.space.CategoryMark(entry.category) },
        showSeparator = showSeparator,
        onClick = { glance.open(row) },
    )
}

/** A joint purchase waiting for a category, and the space's own categories one tap away. */
@Composable
internal fun JointWaitingCard(
    row: JointRow,
    glance: SharedGlance,
    today: LocalDate,
    modifier: Modifier = Modifier,
) {
    val categories =
        row.space.categories.values
            .filterNot { it.archived }
    Column(modifier) {
        CentsListSection(header = "${row.date.relativeLabel(today)} · ${row.space.name}") {
            CentsListRow(
                title = row.words.ifBlank { stringResource(row.entry.kind.label) },
                subtitle = row.account,
                value = displayEuros(-row.entry.cents, signed = true),
                showChevron = true,
                showSeparator = categories.isNotEmpty(),
                onClick = { glance.open(row) },
            )
            if (categories.isNotEmpty()) {
                Column(
                    Modifier.padding(horizontal = CentsDimens.rowHorizontalPadding, vertical = CentsDimens.spacingM),
                ) {
                    Choices {
                        categories.forEach { category ->
                            CentsChip(
                                category.name,
                                { glance.file(row, category.id) },
                                colorArgb = category.shade,
                                emoji = category.emoji.ifBlank { null },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Everything, only what is the owner's, or one joint account. */
@Composable
internal fun JointFilter(
    glance: SharedGlance,
    chosen: String?,
    onChoose: (String?) -> Unit,
) {
    val accounts = glance.movements.associate { it.entry.accountId to "${it.account} · ${it.space.name}" }
    Column(Modifier.padding(horizontal = CentsDimens.screenMargin)) {
        Choices {
            CentsChip(stringResource(R.string.sh_filter_all), { onChoose(null) }, selected = chosen == null)
            CentsChip(stringResource(R.string.sh_filter_mine), { onChoose(ONLY_MINE) }, selected = chosen == ONLY_MINE)
            accounts.forEach { (id, name) -> CentsChip(name, { onChoose(id) }, selected = chosen == id) }
        }
    }
}

internal const val ONLY_MINE = ""
