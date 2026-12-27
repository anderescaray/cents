package io.github.anderescaray.cents.shared

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.util.rememberReduceMotion

internal enum class SpacePage(
    val label: Int,
) {
    ACCOUNT(R.string.sh_account),
    EXPENSES(R.string.sh_expenses),
    BALANCES(R.string.sh_detail_page_balances),
    REPORTS(R.string.sh_reports),
}

/** Only households and spaces with a fund need an account page. */
internal val Space.pages: List<SpacePage>
    get() = if (joint && !direct) SpacePage.entries else SpacePage.entries - SpacePage.ACCOUNT

/** Whether the joint account is what the space is about, rather than something it could have. */
internal val Space.joint: Boolean get() = isHouse || household.accounts.isNotEmpty()

/** A house opens on its joint account, anything else on what was spent. */
private val Space.firstPage: SpacePage get() = if (joint && !direct) SpacePage.ACCOUNT else SpacePage.EXPENSES

/**
 * Where the owner is inside a space: the page, how far down it, and what its expenses are narrowed
 * to. Held outside [SpaceScreen], because the capsule's add button offers what fits the page.
 */
@Stable
internal class SpacePlace(
    val list: LazyListState,
    page: SpacePage? = null,
    filter: ExpenseFilter = ExpenseFilter(),
) {
    var account by mutableStateOf("")
    var jointReport by mutableStateOf(true)

    fun fund(space: Space): String? {
        if (page(space) == SpacePage.EXPENSES || (page(space) == SpacePage.REPORTS && !jointReport)) return null
        return selected(space)?.id
    }

    fun selected(space: Space) = space.household.accounts.run { find { it.id == account } ?: firstOrNull() }

    private var chosen by mutableStateOf(page)
    var filter by mutableStateOf(filter)

    /** Where the pages left from their middle were, to go back to. */
    private val left = mutableMapOf<SpacePage, Pair<Int, Int>>()

    fun page(space: Space): SpacePage = chosen?.takeIf { it in space.pages } ?: space.firstPage

    /**
     * Turns to [next]. The selector only shows at the top, so a page chosen there stays there and
     * nothing jumps; one left from further down, through a link, is found again where it was.
     */
    fun turn(
        space: Space,
        next: SpacePage,
    ) {
        val now = page(space)
        if (next == now) return
        val deep = list.firstVisibleItemIndex > SELECTOR
        if (deep) left[now] = list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset
        val back = left.remove(next)
        when {
            back != null -> list.requestScrollToItem(back.first, back.second)
            deep -> list.requestScrollToItem(SELECTOR)
        }
        chosen = next
    }

    companion object {
        /** Where the pages' selector is in the list, after the title and the header. */
        private const val SELECTOR = 2

        fun saver(list: LazyListState) =
            listSaver<SpacePlace, Any?>(
                save = { place ->
                    listOf(
                        place.chosen?.name,
                        with(ExpenseFilterSaver) { save(place.filter) },
                        place.account,
                        place.jointReport,
                    )
                },
                restore = { saved ->
                    val (page, filter, account) = saved
                    SpacePlace(
                        list,
                        (page as String?)?.let(SpacePage::valueOf),
                        filter?.let(ExpenseFilterSaver::restore) ?: ExpenseFilter(),
                    ).also {
                        it.account = account as String
                        it.jointReport = saved.last() as Boolean
                    }
                },
            )
    }
}

/** Starts again with each space: what was looked for in one says nothing about another. */
@Composable
internal fun rememberSpacePlace(spaceId: String): SpacePlace {
    val list = rememberSaveable(spaceId, saver = LazyListState.Saver) { LazyListState() }
    return rememberSaveable(spaceId, saver = remember(list) { SpacePlace.saver(list) }) { SpacePlace(list) }
}

/** Whether [count] words side by side would be cut on this phone, with the letters its owner reads. */
@Composable
internal fun crowded(count: Int): Boolean {
    val scale = LocalDensity.current.fontScale
    return LocalConfiguration.current.screenWidthDp / scale < count * WORD
}

private const val WORD = 84

/**
 * How visible what is under a selector is: a page that has just been turned to fades in where it
 * stands, and the title and the selector over it never move. The first page is simply there.
 */
@Composable
internal fun <T> rememberPageAlpha(page: T): State<Float> {
    val still = rememberReduceMotion()
    val first = remember { page }
    val turned = remember { booleanArrayOf(false) }
    val alpha =
        remember(page) {
            if (page != first) turned[0] = true
            Animatable(if (still || !turned[0]) 1f else 0f)
        }
    LaunchedEffect(alpha) { alpha.animateTo(1f, tween(SHARED_PAGE_MS)) }
    return alpha.asState()
}
