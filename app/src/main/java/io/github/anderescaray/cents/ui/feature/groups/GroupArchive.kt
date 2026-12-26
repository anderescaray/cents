package io.github.anderescaray.cents.ui.feature.groups

import io.github.anderescaray.cents.domain.model.GroupSummary
import java.time.LocalDate

/** How the archived groups are lined up. */
internal enum class GroupOrder { NEWEST, OLDEST, COSTLIEST, NAME }

/** What the archived groups are narrowed to. A [month] is only ever one of its [year]. */
internal data class ArchiveView(
    val year: Int? = null,
    val month: Int? = null,
    val order: GroupOrder = GroupOrder.NEWEST,
)

/** The years something is filed under, latest first. */
internal fun List<GroupSummary>.years(): List<Int> = mapNotNull { it.day?.year }.distinct().sortedDescending()

internal fun List<GroupSummary>.monthsOf(year: Int): List<Int> =
    mapNotNull { it.day }
        .filter { it.year == year }
        .map { it.monthValue }
        .distinct()
        .sorted()

/** What [view] asks for, in its order. Groups without a day come last when the order is by date. */
internal fun List<GroupSummary>.seenAs(view: ArchiveView): List<GroupSummary> {
    val left =
        filter { (view.year == null || it.day?.year == view.year) }
            .filter { view.year == null || view.month == null || it.day?.monthValue == view.month }
    return when (view.order) {
        GroupOrder.NEWEST -> left.sortedWith(compareBy(nullsFirst<LocalDate>()) { it.day }).reversed()
        GroupOrder.OLDEST -> left.sortedWith(compareBy(nullsLast<LocalDate>()) { it.day })
        GroupOrder.COSTLIEST -> left.sortedBy { it.net.minorUnits }
        GroupOrder.NAME -> left.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.group.name })
    }
}
