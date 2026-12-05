package io.github.anderescaray.cents.ui.feature

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import io.github.anderescaray.cents.domain.model.MoneyFigure
import io.github.anderescaray.cents.domain.model.MoneyFigures
import io.github.anderescaray.cents.ui.feature.settings.SETTINGS_HELP_SHEET_TAG
import io.github.anderescaray.cents.ui.feature.settings.SettingsContent
import io.github.anderescaray.cents.ui.feature.settings.switchTag
import io.github.anderescaray.cents.ui.theme.CentsTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Settings after the redesign: one card of what organises the money, budgets no longer in it
 * (they moved to Reports), the bubble reset gone with the bubbles, and a way back to Home.
 */
@RunWith(RobolectricTestRunner::class)
class SettingsScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `each row of the first card opens its own screen`() {
        val opened = mutableListOf<String>()
        composeRule.setContent {
            CentsTheme {
                SettingsContent(
                    onOpenCategories = { opened += "categories" },
                    onOpenSubscriptions = { opened += "subscriptions" },
                    onOpenGroups = { opened += "groups" },
                    onOpenCapture = { opened += "capture" },
                )
            }
        }

        listOf("Categories", "Subscriptions", "Groups").forEach { row ->
            composeRule.onNode(hasScrollAction()).performScrollToNode(hasText(row))
            composeRule.onNodeWithText(row).performClick()
        }

        assertEquals(listOf("categories", "subscriptions", "groups"), opened)
    }

    @Test
    fun `the screen holds names only, and the help behind the question mark explains them`() {
        composeRule.setContent { CentsTheme { SettingsContent(onOpenCategories = {}) } }
        val explanation = "The categories are yours: Cents ships with none and never adds any."
        composeRule.onNodeWithText(explanation).assertDoesNotExist()

        composeRule.onNodeWithContentDescription("How Settings works").performClick()
        composeRule.onNodeWithText(explanation).assertExists()
        composeRule
            .onNodeWithTag(SETTINGS_HELP_SHEET_TAG)
            .performScrollToNode(hasText("Language", substring = false))
        composeRule.onNodeWithText("Close").performClick()

        composeRule.onNodeWithText(explanation).assertDoesNotExist()
    }

    @Test
    fun `budgets and the bubble reset are no longer settings`() {
        composeRule.setContent { CentsTheme { SettingsContent(onOpenCategories = {}) } }

        composeRule.onNodeWithText("Budgets").assertDoesNotExist()
        composeRule.onNodeWithText("Reset the bubble layout").assertDoesNotExist()
    }

    @Test
    fun `a money figure is switched on from Settings, the others left as they were`() {
        var switched: Pair<MoneyFigure, Boolean>? = null
        composeRule.setContent {
            CentsTheme {
                SettingsContent(
                    onOpenCategories = {},
                    figures = MoneyFigures(normal = true, invested = true, total = false),
                    onFiguresChanged = { figure, on -> switched = figure to on },
                )
            }
        }

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag(MoneyFigure.TOTAL.switchTag))
        composeRule.onNodeWithTag(MoneyFigure.TOTAL.switchTag).performClick()

        assertEquals(MoneyFigure.TOTAL to true, switched)
    }

    @Test
    fun `back returns home`() {
        var back = 0
        composeRule.setContent { CentsTheme { SettingsContent(onOpenCategories = {}, onBack = { back++ }) } }

        composeRule.onNodeWithContentDescription("Back to Home").performClick()

        assertEquals(1, back)
    }
}
