package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.ui.util.AmountEntry

/** What nobody has yet: cents, or basis points of a percentage. Below zero, what is too much. */
internal fun SplitDraft.rest(total: Long): Long =
    when (mode) {
        SplitMode.AMOUNTS -> total - values(total).values.sumOf(AmountEntry::toMinorUnits)
        SplitMode.PERCENT -> WHOLE_POINTS - values(total).values.sumOf { (parsePercent(it) ?: 0).toLong() }
        else -> 0L
    }

/** Who could be given the [rest]: with too much shared out, only whoever has that much to lose. */
internal fun SplitDraft.takers(total: Long): Set<String> {
    val rest = rest(total)
    return if (rest == 0L) emptySet() else people.filterTo(mutableSetOf()) { part(it, total) + rest >= 0L }
}

internal fun SplitDraft.giveRest(
    id: String,
    total: Long,
): SplitDraft {
    val next = part(id, total) + rest(total)
    require(id in people && next >= 0L)
    val text =
        if (mode ==
            SplitMode.PERCENT
        ) {
            formatPercent(next.toInt(), AmountEntry.SEPARATOR)
        } else {
            typedCents(next)
        }
    return type(id, text, total)
}

private fun SplitDraft.part(
    id: String,
    total: Long,
): Long {
    val text = values(total)[id].orEmpty()
    return if (mode == SplitMode.PERCENT) (parsePercent(text) ?: 0).toLong() else AmountEntry.toMinorUnits(text)
}

/** The same split as amounts, which is what a charge that comes round keeps. */
internal fun SplitDraft.inAmounts(total: Long): SplitDraft {
    if (mode == SplitMode.EQUAL || mode == SplitMode.AMOUNTS) return this
    val shares = shares(total)
    val asTyped =
        if (shares.isEmpty()) {
            typed
        } else {
            typed +
                (SplitMode.AMOUNTS to shares.mapValues { typedCents(it.value) })
        }
    return copy(typed = asTyped).by(SplitMode.AMOUNTS)
}
