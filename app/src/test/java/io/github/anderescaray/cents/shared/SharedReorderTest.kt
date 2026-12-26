package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.theme.CentsTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h600dp")
class SharedReorderTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var state: SharedReorder

    /** Rows of different heights, as names on one line and on two are. */
    private fun show(still: Boolean = false) {
        composeRule.setContent {
            val scope = rememberCoroutineScope()
            state = remember { SharedReorder(listOf("a", "b", "c", "d"), scope, still) }
            ReorderColumn(state) { Box(Modifier.fillMaxWidth().height(if (it == "b") 90.dp else 60.dp)) }
        }
        composeRule.waitForIdle()
    }

    private fun drawn() = "abcd".associate { it.toString() to state.drawnAt(it.toString()) }

    @Test
    fun `no row jumps when it changes place or is let go`() {
        show()
        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread { state.pickUp("a") }
        var last = drawn()

        fun closeTo(before: Map<String, Float>) =
            drawn().forEach { (id, at) -> assertTrue("$id: ${before[id]} to $at", abs(at - before.getValue(id)) < 20f) }
        repeat(40) {
            composeRule.runOnUiThread { state.pull(4f) }
            closeTo(last)
            composeRule.mainClock.advanceTimeByFrame()
            closeTo(last)
            last = drawn()
        }
        assertEquals(listOf("b", "c", "a", "d"), state.order)
        composeRule.runOnUiThread { assertTrue(state.letGo()) }
        assertEquals(last, drawn())
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals(mapOf("b" to 0f, "c" to 90f, "a" to 150f, "d" to 210f).toSortedMap(), drawn().toSortedMap())
    }

    @Test
    fun `without animations every row is at its place at once`() {
        show(still = true)
        composeRule.runOnUiThread {
            state.pickUp("d")
            state.pull(-1_000f)
            state.letGo()
        }
        assertEquals(listOf("d", "a", "b", "c"), state.order)
        assertEquals(mapOf("d" to 0f, "a" to 60f, "b" to 120f, "c" to 210f).toSortedMap(), drawn().toSortedMap())
    }

    @Test
    fun `somebody new comes last and nobody else moves`() {
        show()
        composeRule.runOnUiThread {
            state.step("c", -1)
            state.keepTo(listOf("a", "b", "c", "e"))
        }
        composeRule.waitForIdle()
        assertEquals(listOf("a", "c", "b", "e"), state.order)
    }

    @Test
    fun `a row held against the edge brings in the rest of a long list`() {
        val names = (10..39).map { "P$it" }
        var saved = emptyList<String>()
        composeRule.setContent {
            CentsTheme {
                OrderSheet("Order", listOf(MovableGroup(null, names.map { Movable(it, it) {} })), { saved = it }) {}
            }
        }
        val move = RuntimeEnvironment.getApplication().getString(R.string.sh_overview_reorder)
        val grip = composeRule.onNodeWithContentDescription("$move, P10")
        composeRule.mainClock.autoAdvance = false
        grip.performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(0f, 45f)) }
        }
        composeRule.mainClock.advanceTimeBy(6_000)
        grip.performTouchInput { up() }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals(names.drop(1) + "P10", saved)
    }
}
