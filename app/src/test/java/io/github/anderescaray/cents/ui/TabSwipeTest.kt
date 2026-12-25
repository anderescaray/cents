package io.github.anderescaray.cents.ui

import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import io.github.anderescaray.cents.ui.navigation.TopLevelTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which tab a sideways swipe leads to, and that it slides the way the finger went. */
class TabSwipeTest {
    @Test
    fun `right to left goes to the next tab, left to right to the one before`() {
        assertEquals(TopLevelTab.TRANSACTIONS, swipeTarget(TopLevelTab.HOME, towardsNext = true))
        assertEquals(TopLevelTab.REPORTS, swipeTarget(TopLevelTab.ACCOUNTS, towardsNext = false))
    }

    @Test
    fun `swiping skips Shared when Reports is in the bar`() {
        assertEquals(
            TopLevelTab.REPORTS,
            swipeTarget(TopLevelTab.TRANSACTIONS, towardsNext = true, sharedInBar = false),
        )
        assertEquals(
            TopLevelTab.TRANSACTIONS,
            swipeTarget(TopLevelTab.REPORTS, towardsNext = false, sharedInBar = false),
        )
        assertEquals(
            TopLevelTab.ACCOUNTS,
            swipeTarget(TopLevelTab.REPORTS, towardsNext = true, sharedInBar = false),
        )
        assertNull(swipeTarget(TopLevelTab.SHARED, towardsNext = true, sharedInBar = false))
    }

    @Test
    fun `swiping skips Reports when Shared is in the bar`() {
        assertEquals(
            TopLevelTab.TRANSACTIONS,
            swipeTarget(TopLevelTab.HOME, towardsNext = true, sharedInBar = true),
        )
        assertEquals(
            TopLevelTab.SHARED,
            swipeTarget(TopLevelTab.TRANSACTIONS, towardsNext = true, sharedInBar = true),
        )
        assertEquals(
            TopLevelTab.ACCOUNTS,
            swipeTarget(TopLevelTab.SHARED, towardsNext = true, sharedInBar = true),
        )
        assertEquals(
            TopLevelTab.SHARED,
            swipeTarget(TopLevelTab.ACCOUNTS, towardsNext = false, sharedInBar = true),
        )
        assertEquals(
            TopLevelTab.TRANSACTIONS,
            swipeTarget(TopLevelTab.SHARED, towardsNext = false, sharedInBar = true),
        )
        assertNull(swipeTarget(TopLevelTab.HOME, towardsNext = false, sharedInBar = true))
        assertNull(swipeTarget(TopLevelTab.ACCOUNTS, towardsNext = true, sharedInBar = true))
        assertNull(swipeTarget(TopLevelTab.REPORTS, towardsNext = true, sharedInBar = true))
    }

    @Test
    fun `nothing lies past either end`() {
        assertNull(swipeTarget(TopLevelTab.HOME, towardsNext = false))
        assertNull(swipeTarget(TopLevelTab.ACCOUNTS, towardsNext = true))
    }

    @Test
    fun `the new tab slides in from the side the finger came from`() {
        val next = swipeTarget(TopLevelTab.HOME, towardsNext = true)
        assertEquals(SlideDirection.Start, slideDirectionFor(from = TopLevelTab.HOME, to = next))
        val previous = swipeTarget(TopLevelTab.REPORTS, towardsNext = false)
        assertEquals(SlideDirection.End, slideDirectionFor(from = TopLevelTab.REPORTS, to = previous))
        val toShared = swipeTarget(TopLevelTab.TRANSACTIONS, towardsNext = true, sharedInBar = true)
        assertEquals(SlideDirection.Start, slideDirectionFor(from = TopLevelTab.TRANSACTIONS, to = toShared))
        val backFromWallet = swipeTarget(TopLevelTab.ACCOUNTS, towardsNext = false, sharedInBar = true)
        assertEquals(SlideDirection.End, slideDirectionFor(from = TopLevelTab.ACCOUNTS, to = backFromWallet))
    }
}
