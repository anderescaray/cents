package io.github.anderescaray.cents.ui.feature.groups

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.GroupSummary
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.CentsPickerSheet
import io.github.anderescaray.cents.ui.components.CentsSegmentedControl
import io.github.anderescaray.cents.ui.components.PickerChoice
import io.github.anderescaray.cents.ui.components.screenMargin
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.util.formatLocale
import java.time.Month
import java.time.format.TextStyle

internal val ArchiveViewSaver: Saver<ArchiveView, Any> =
    listSaver(
        save = { listOf(it.year, it.month, it.order.ordinal) },
        restore = { ArchiveView(it[0], it[1], GroupOrder.entries[it[2] ?: 0]) },
    )

@Composable
internal fun ShelfControl(
    archived: Boolean,
    onChange: (Boolean) -> Unit,
) {
    val active = stringResource(R.string.groups_active)
    val put = stringResource(R.string.groups_archived_header)
    CentsSegmentedControl(listOf(false, true), archived, onChange, { if (it) put else active }, Modifier.screenMargin())
}

/** The archived ones: chips to narrow them, and a card per year while every year is in sight. */
internal fun LazyListScope.archivedRows(
    all: List<GroupSummary>,
    asked: ArchiveView,
    onView: (ArchiveView) -> Unit,
    onOpenGroup: (Long) -> Unit,
) {
    // What was chosen can be gone by now, and nobody should be left looking at an empty list.
    val year = asked.year?.takeIf { it in all.years() }
    val month = asked.month?.takeIf { year != null && it in all.monthsOf(year) }
    val view = asked.copy(year = year, month = month)
    item(key = "archiveFilters") { ArchiveFilters(all, view, onView) }
    val seen = all.seenAs(view)
    val byYear = year == null && (view.order == GroupOrder.NEWEST || view.order == GroupOrder.OLDEST)
    val cards = if (byYear) seen.groupBy { it.day?.year } else mapOf(year to seen)
    cards.forEach { (filed, groups) ->
        item(key = "archived-$filed") {
            CentsListSection(
                header = if (byYear) filed?.toString() ?: stringResource(R.string.groups_undated) else null,
            ) {
                GroupRows(groups, onOpenGroup, Modifier.testTag(ARCHIVED_GROUP_ROW_TAG))
            }
        }
    }
}

@Composable
private fun ArchiveFilters(
    all: List<GroupSummary>,
    view: ArchiveView,
    onView: (ArchiveView) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingS)) {
        ChipRow {
            OrderChip(view.order) { onView(view.copy(order = it)) }
            all.years().forEach { year ->
                val chosen = year == view.year
                val next = view.copy(year = year.takeUnless { chosen }, month = null)
                CentsChip(year.toString(), { onView(next) }, selected = chosen)
            }
        }
        val year = view.year ?: return@Column
        ChipRow {
            all.monthsOf(year).forEach { month ->
                val chosen = month == view.month
                CentsChip(
                    Month.of(month).getDisplayName(TextStyle.FULL_STANDALONE, formatLocale()),
                    { onView(view.copy(month = month.takeUnless { chosen })) },
                    selected = chosen,
                )
            }
        }
    }
}

@Composable
private fun ChipRow(content: @Composable RowScope.() -> Unit) =
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = CentsDimens.screenMargin),
        horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingS),
        content = content,
    )

private val GroupOrder.label: Int
    get() =
        when (this) {
            GroupOrder.NEWEST -> R.string.groups_newest
            GroupOrder.OLDEST -> R.string.groups_oldest
            GroupOrder.COSTLIEST -> R.string.groups_costliest
            GroupOrder.NAME -> R.string.groups_by_name
        }

@Composable
private fun OrderChip(
    order: GroupOrder,
    onChange: (GroupOrder) -> Unit,
) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    CentsChip(stringResource(order.label), { choosing = true }, iconRes = R.drawable.ic_filter)
    if (choosing) {
        CentsPickerSheet(
            title = stringResource(R.string.groups_order),
            choices = GroupOrder.entries.map { PickerChoice(it.ordinal.toLong(), stringResource(it.label)) },
            selectedId = order.ordinal.toLong(),
            onChoose = {
                onChange(GroupOrder.entries[it.toInt()])
                choosing = false
            },
            onDismiss = { choosing = false },
        )
    }
}
