package io.github.anderescaray.cents.shared

import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.anderescaray.cents.ui.components.LocalHideAmounts
import io.github.anderescaray.cents.ui.theme.CentsTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "es-rES-w411dp-h891dp")
class SharedVisualTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val space = Space("roma", "Roma", mapOf("me" to "Yo", "l" to "Laura"), local = LocalState(linked = true))

    private fun show(
        fontScale: Float = 1f,
        hidden: Boolean = false,
        content: @Composable () -> Unit,
    ) = composeRule.setContent {
        CompositionLocalProvider(
            LocalDensity provides Density(LocalDensity.current.density, fontScale),
            LocalHideAmounts provides hidden,
        ) { CentsTheme { Column { content() } } }
    }

    private fun said(node: SemanticsNode = composeRule.onRoot().fetchSemanticsNode()): String =
        (
            node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text } +
                node.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() } +
                node.children.map(::said)
        ).filter { it.isNotEmpty() }.joinToString("|").replace('\u00a0', ' ')

    @Test
    fun `each way has its own words and never a sign`() {
        show {
            listOf(5_000L, -2_000L, 0L).forEach {
                Text(pendingLabel(it))
                Text(duePhrase(it))
            }
        }

        assertEquals("Te deben|Te debe 50,00 €|Debes|Le debes 20,00 €|Al día|Al día", said())
    }

    @Test
    fun `a net of nothing with both sides pending is not settled`() {
        show {
            Text(netPhrase(Pending(5_000, 2_000)))
            Text(netPhrase(Pending(1_000, 2_200)))
            Text(netPhrase(Pending(2_000, 2_000)))
            PendingSummary(Pending(2_000, 2_000))
        }

        assertEquals(
            "Neto a tu favor 30,00 €|Neto en contra 12,00 €|Neto 0,00 €|" +
                "Te deben 20,00 €. Debes 20,00 €. Neto 0,00 €.",
            said(),
        )
    }

    @Test
    fun `the summary leaves out a side with nothing on it`() {
        show {
            PendingSummary(Pending(incoming = 5_000))
            PendingSummary(Pending(outgoing = 2_000))
            PendingSummary(Pending())
        }

        assertEquals("Te deben 50,00 €.|Debes 20,00 €.|Todo al día", said())
    }

    @Test
    fun `a summary that opens something is one button`() {
        var opened = 0
        show { PendingSummary(Pending(incoming = 5_000), onClick = { opened++ }) }

        composeRule
            .onNodeWithContentDescription("Te deben 50,00", substring = true)
            .assertHasClickAction()
            .performClick()

        assertEquals(1, opened)
    }

    @Test
    fun `hidden amounts leave no digit anywhere`() {
        show(hidden = true) {
            PendingSummary(Pending(5_000, 2_000))
            PendingSummary(Pending(incoming = 5_000))
            StepLine(5_000, -2_000)
            Text(duePhrase(5_000))
            Text(netPhrase(Pending(5_000, 2_000)))
        }

        assertFalse(said(), said().any(Char::isDigit))
    }

    @Test
    fun `a payment preview is read as one phrase`() {
        show { StepLine(5_000, 0) }

        assertEquals("Antes: Te debe 50,00 €. Después: Al día.", said())
    }

    @Test
    @Config(qualifiers = "es-rES-w320dp-h891dp")
    fun `a long amount takes a line of its own, whole and inside the row`() {
        show(fontScale = 2f) {
            SharedRow("Cena en el puerto", Modifier.testTag("row"), amount = LONG, amountLabel = "Debes")
        }

        val title = composeRule.onNodeWithText("Cena en el puerto", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val amount = composeRule.onNodeWithText(LONG, useUnmergedTree = true)
        val bounds = amount.getUnclippedBoundsInRoot()
        assertTrue("the amount starts at ${bounds.top}, the title ends at ${title.bottom}", bounds.top >= title.bottom)
        assertTrue("$bounds", bounds.left >= 0.dp && bounds.right <= 320.dp)
        val layouts = mutableListOf<TextLayoutResult>()
        amount
            .fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult]
            .action
            ?.invoke(layouts)
        assertEquals(1, layouts.single().lineCount)
        assertFalse(layouts.single().hasVisualOverflow)
    }

    @Test
    fun `an amount that fits stays beside its title`() {
        show { SharedRow("Laura", amount = "20,00 €") }

        val title = composeRule.onNodeWithText("Laura", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val amount = composeRule.onNodeWithText("20,00 €", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(amount.top < title.bottom && amount.left > title.right)
    }

    @Test
    fun `a row says what it is and whether it is chosen`() {
        var many by mutableStateOf(false)
        show {
            SharedRow("Laura", spoken = "Laura, te debe 20 euros, Roma", amount = "20,00 €", onClick = {})
            SharedRow("Ana", selected = many, role = Role.Checkbox, onClick = { many = !many })
            SharedRow("Roma", selected = true, onClick = {})
        }

        composeRule.onNodeWithContentDescription("Laura, te debe 20 euros, Roma").assertHasClickAction()
        composeRule.onNodeWithText("Laura").assertDoesNotExist()
        composeRule
            .onNodeWithText("Ana")
            .assertIsOff()
            .performClick()
            .assertIsOn()
        composeRule.onNodeWithText("Roma").assertIsSelected()
    }

    @Test
    fun `picking a row moves nothing in it`() {
        var picked by mutableStateOf(false)
        show { SharedRow("Ana", amount = "20,00 €", selected = picked, onClick = { picked = !picked }) }
        val before = composeRule.onNodeWithText("20,00 €", useUnmergedTree = true).getUnclippedBoundsInRoot()

        composeRule.onNodeWithText("Ana").performClick()

        val after = composeRule.onNodeWithText("20,00 €", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals(before, after)
    }

    @Test
    fun `initials are the first and the last word`() {
        assertEquals("AL", initials("Ana María López"))
        assertEquals("L", initials(" laura "))
        assertEquals("ÑP", initials("ñaki (piso)"))
        assertEquals("?", initials(null))
        assertEquals("?", initials("🏖️"))
    }

    @Test
    fun `everyone in a stack is named, the ones not drawn too`() {
        show { AvatarStack(mapOf("a" to "Ana", "b" to "Bea", "c" to "Carla", "d" to "Dani", "e" to "Eva")) }

        assertEquals("Ana, Bea, Carla, Dani, Eva", said())
    }

    @Test
    fun `each sync state is told apart`() {
        val waiting = space.local { copy(dirty = setOf("x")) }
        assertEquals(SyncStage.DONE, space.syncStage(unreachable = false))
        assertEquals(SyncStage.PENDING, waiting.syncStage(unreachable = false))
        assertEquals(SyncStage.FAILED, waiting.syncStage(unreachable = true))
        assertEquals(SyncStage.LOCAL, space.local { copy(linked = false) }.syncStage(unreachable = true))
        assertEquals(SyncStage.LOST, space.local { copy(lost = true) }.syncStage(unreachable = true))
    }

    @Test
    fun `a failed sync explains itself and offers to try again`() {
        var retries = 0
        show { SyncLine(space, unreachable = true) { retries++ } }

        composeRule.onNodeWithText("Sin sincronizar").performClick()
        composeRule.onNodeWithText("se guarda en este móvil", substring = true).assertExists()
        composeRule.onNodeWithText("Reintentar").performClick()

        assertEquals(1, retries)
        composeRule.onNodeWithText("Reintentar").assertDoesNotExist()
    }

    @Test
    fun `there is nothing to try again in a space of this phone alone`() {
        show { SyncLine(space.local { copy(linked = false) }, unreachable = false) {} }

        composeRule.onNodeWithText("Solo en este dispositivo").performClick()

        composeRule.onNodeWithText("Cerrar").assertExists()
        composeRule.onNodeWithText("Reintentar").assertDoesNotExist()
    }

    @Test
    fun `with animations off a panel and a page change at once`() {
        Settings.Global.putFloat(
            RuntimeEnvironment.getApplication().contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            0f,
        )
        switchPages()

        composeRule.onNodeWithText("Uno").assertDoesNotExist()
        composeRule.onNodeWithText("Dos").assertExists()
        composeRule.onNodeWithText("Panel").assertDoesNotExist()
    }

    @Test
    fun `with animations on a page gives way in its time`() {
        switchPages()

        composeRule.mainClock.advanceTimeBy(SHARED_PAGE_MS / 2L)
        composeRule.onNodeWithText("Uno").assertExists()
        composeRule.onNodeWithText("Panel").assertExists()

        composeRule.mainClock.advanceTimeBy(SHARED_EXPAND_MS * 2L)
        composeRule.onNodeWithText("Uno").assertDoesNotExist()
        composeRule.onNodeWithText("Panel").assertDoesNotExist()
    }

    /** From page one with its panel open to page two with it closed, the clock stopped there. */
    private fun switchPages() {
        var page by mutableStateOf("Uno")
        show {
            PageFade(page) { Text(it) }
            Expanding(page == "Uno") { Text("Panel", Modifier.size(40.dp)) }
        }
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread { page = "Dos" }
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeByFrame()
    }

    private companion object {
        const val LONG = "1.234.567,89\u00a0€"
    }
}
