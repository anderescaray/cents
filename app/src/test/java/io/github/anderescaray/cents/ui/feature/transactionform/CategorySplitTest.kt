package io.github.anderescaray.cents.ui.feature.transactionform

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import io.github.anderescaray.cents.domain.model.Category
import io.github.anderescaray.cents.domain.model.CategoryAllocation
import io.github.anderescaray.cents.domain.model.CategoryKind
import io.github.anderescaray.cents.domain.model.covers
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.theme.DarkColors
import io.github.anderescaray.cents.ui.theme.LightColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-w411dp-h891dp")
class CategorySplitTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `the last category gets the remaining cents`() {
        val form = TransactionFormUiState(amountInput = "100", splitInputs = mapOf(1L to "80.01", 2L to ""))
        assertEquals(listOf(CategoryAllocation(1, 8001), CategoryAllocation(2, 1999)), form.allocations())
        assertTrue(form.allocations().covers(1, 10_000))
        assertFalse(form.copy(amountInput = "80.01").allocations().covers(1, 8001))
    }

    @Test
    fun `repeated categories and totals that overflow are rejected`() {
        val part = CategoryAllocation(1, 1)
        assertFalse(listOf(part, part).covers(1, 2))
        val large = CategoryAllocation(2, Long.MAX_VALUE)
        val invalid = listOf(part, large, large.copy(categoryId = 3), part.copy(categoryId = 4, amountMinor = 2))
        assertFalse(invalid.covers(1, 1))
    }

    @Test
    fun `split helper text uses dark-mode secondaryLabel instead of default black`() {
        val state =
            TransactionFormUiState(
                amountInput = "100",
                categories = sampleCategories(),
                selectedCategoryId = 1L,
                splitInputs = mapOf(1L to ""),
            )
        composeRule.setContent {
            CentsTheme(darkTheme = true) {
                CategorySplit(state = state, onChange = {}, onFocus = {})
            }
        }

        val helper = composeRule.onNodeWithText("Choose another category to divide this movement.")
        helper.assertIsDisplayed()
        val color = textColorOf("Choose another category to divide this movement.")
        assertEquals(DarkColors.secondaryLabel, color)
        assertNotEquals(Color.Black, color)
    }

    @Test
    fun `split category label and remainder text use visible dark-mode theme colors`() {
        val state =
            TransactionFormUiState(
                amountInput = "100",
                categories = sampleCategories(),
                selectedCategoryId = 1L,
                splitInputs = linkedMapOf(1L to "60", 2L to ""),
            )
        composeRule.setContent {
            CentsTheme(darkTheme = true) {
                CategorySplit(state = state, onChange = {}, onFocus = {})
            }
        }

        composeRule.onNodeWithText("Groceries").assertIsDisplayed()
        val categoryColor = textColorOf("Groceries")
        assertEquals(DarkColors.secondaryLabel, categoryColor)
        assertNotEquals(Color.Black, categoryColor)

        composeRule.onNodeWithText("remaining", substring = true).assertIsDisplayed()
        val remainderColor = textColorOf("remaining", substring = true)
        assertEquals(DarkColors.label, remainderColor)
        assertNotEquals(Color.Black, remainderColor)
    }

    @Test
    fun `split text uses light-mode theme colors cleanly`() {
        val state =
            TransactionFormUiState(
                amountInput = "100",
                categories = sampleCategories(),
                selectedCategoryId = 1L,
                splitInputs = linkedMapOf(1L to "60", 2L to ""),
            )
        composeRule.setContent {
            CentsTheme(darkTheme = false) {
                CategorySplit(state = state, onChange = {}, onFocus = {})
            }
        }

        assertEquals(LightColors.secondaryLabel, textColorOf("Groceries"))
        assertEquals(LightColors.label, textColorOf("remaining", substring = true))
    }

    private fun textColorOf(
        text: String,
        substring: Boolean = false,
    ): Color {
        val results = mutableListOf<TextLayoutResult>()
        composeRule
            .onNodeWithText(text, substring = substring)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action ->
                action(results)
            }
        return results
            .single()
            .layoutInput.style.color
    }

    private fun sampleCategories(): List<Category> =
        listOf(
            Category(
                id = 1L,
                name = "Groceries",
                kind = CategoryKind.EXPENSE,
                colorArgb = 0xFF34C759.toInt(),
                parentId = null,
                archived = false,
                sortOrder = 0,
            ),
            Category(
                id = 2L,
                name = "Dining",
                kind = CategoryKind.EXPENSE,
                colorArgb = 0xFFFF9500.toInt(),
                parentId = null,
                archived = false,
                sortOrder = 1,
            ),
        )
}
