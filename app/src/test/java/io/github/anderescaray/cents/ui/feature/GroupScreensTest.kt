package io.github.anderescaray.cents.ui.feature

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.anderescaray.cents.domain.model.Group
import io.github.anderescaray.cents.domain.model.GroupSummary
import io.github.anderescaray.cents.domain.model.Money
import io.github.anderescaray.cents.ui.feature.groups.ARCHIVED_GROUP_ROW_TAG
import io.github.anderescaray.cents.ui.feature.groups.ArchiveView
import io.github.anderescaray.cents.ui.feature.groups.GROUP_ARCHIVED_NOTE_TAG
import io.github.anderescaray.cents.ui.feature.groups.GROUP_MOVEMENTS_TAG
import io.github.anderescaray.cents.ui.feature.groups.GROUP_ROW_TAG
import io.github.anderescaray.cents.ui.feature.groups.GroupDetailContent
import io.github.anderescaray.cents.ui.feature.groups.GroupDetailUiState
import io.github.anderescaray.cents.ui.feature.groups.GroupOrder
import io.github.anderescaray.cents.ui.feature.groups.GroupsContent
import io.github.anderescaray.cents.ui.feature.groups.GroupsUiState
import io.github.anderescaray.cents.ui.feature.groups.seenAs
import io.github.anderescaray.cents.ui.feature.groups.years
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.MoneyFormatter
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/** What the two group screens say, drawn from a state rather than from a database. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2000dp")
class GroupScreensTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `the list says a name, a date and what it came to, and nothing else`() {
        composeRule.setContent {
            CentsTheme {
                GroupsContent(
                    state =
                        GroupsUiState(
                            groups =
                                listOf(
                                    summary("Lisbon trip", income = 9_000, expenses = 24_000),
                                    summary("Photos", 120_000, 5_000),
                                ),
                            isLoading = false,
                        ),
                    onBack = {},
                    onNewGroup = {},
                    onOpenGroup = {},
                )
            }
        }

        composeRule.onNodeWithText(MoneyFormatter.format(Money(15_000, "EUR"))).assertExists()
        composeRule.onNodeWithText(MoneyFormatter.format(Money(115_000, "EUR"), withSign = true)).assertExists()
        composeRule.onAllNodesWithText("2026", substring = true).assertCountEquals(2)
    }

    @Test
    fun `archived groups have a tab, by year, and are narrowed by year and by month`() {
        val groups =
            listOf(
                summary("June trip", 0, 4_500, archived = true, on = LocalDate.of(2026, 6, 3)),
                summary("May trip", 0, 9_500, archived = true, on = LocalDate.of(2026, 5, 3)),
                summary("Old trip", 0, 7_000, archived = true, on = LocalDate.of(2025, 5, 3)),
            )
        val state = GroupsUiState(listOf(summary("Now", 0, 100)), groups, isLoading = false)
        composeRule.setContent {
            CentsTheme { GroupsContent(state = state, onBack = {}, onNewGroup = {}, onOpenGroup = {}) }
        }

        composeRule.onNodeWithTag(GROUP_ROW_TAG).assertExists()
        composeRule.onNodeWithTag(ARCHIVED_GROUP_ROW_TAG).assertDoesNotExist()
        composeRule.onNodeWithText("Archived").performClick()
        composeRule.onNodeWithTag(GROUP_ROW_TAG).assertDoesNotExist()
        composeRule.onAllNodesWithTag(ARCHIVED_GROUP_ROW_TAG).assertCountEquals(3)

        composeRule.onAllNodesWithText("2026").onFirst().performClick()
        composeRule.onAllNodesWithTag(ARCHIVED_GROUP_ROW_TAG).assertCountEquals(2)
        composeRule.onNodeWithText("May").performClick()
        composeRule.onNodeWithTag(ARCHIVED_GROUP_ROW_TAG).assertExists()
        composeRule.onNodeWithText("May trip").assertExists()

        composeRule.onAllNodesWithText("2026").onFirst().performClick()
        composeRule.onAllNodesWithTag(ARCHIVED_GROUP_ROW_TAG).assertCountEquals(3)
    }

    @Test
    fun `archived groups are put in the order asked for, the undated last by date`() {
        val june = summary("june", 0, 4_500, on = LocalDate.of(2026, 6, 3))
        val may = summary("May", 0, 9_500, on = LocalDate.of(2025, 5, 3))
        val undated = summary("Aim", 0, 0).copy(firstDate = null, lastDate = null, movementCount = 0)
        val all = listOf(undated, may, june)

        fun order(order: GroupOrder) = all.seenAs(ArchiveView(order = order)).map { it.group.name }
        assertEquals(listOf("june", "May", "Aim"), order(GroupOrder.NEWEST))
        assertEquals(listOf("May", "june", "Aim"), order(GroupOrder.OLDEST))
        assertEquals(listOf("May", "june", "Aim"), order(GroupOrder.COSTLIEST))
        assertEquals(listOf("Aim", "june", "May"), order(GroupOrder.NAME))
        assertEquals(listOf(2026, 2025), all.years())
    }

    @Test
    fun `an archived group's screen says so`() {
        composeRule.setContent {
            CentsTheme {
                GroupDetailContent(
                    state =
                        GroupDetailUiState(
                            summary = summary("June trip", income = 0, expenses = 4_500, archived = true),
                            isLoading = false,
                        ),
                    onBack = {},
                    onEdit = {},
                    onShowAll = {},
                    onShowSlice = { _, _ -> },
                )
            }
        }

        composeRule.onNodeWithTag(GROUP_ARCHIVED_NOTE_TAG).assertExists()
    }

    @Test
    fun `an empty list says so`() {
        composeRule.setContent {
            CentsTheme {
                GroupsContent(state = GroupsUiState(isLoading = false), onBack = {}, onNewGroup = {}, onOpenGroup = {})
            }
        }

        composeRule.onNodeWithText("No groups yet").assertExists()
    }

    @Test
    fun `a group's screen leads with the answer and opens its movements`() {
        var opened = 0
        composeRule.setContent {
            CentsTheme {
                GroupDetailContent(
                    state =
                        GroupDetailUiState(
                            summary = summary("Lisbon trip", income = 0, expenses = 24_000),
                            isLoading = false,
                        ),
                    onBack = {},
                    onEdit = {},
                    onShowAll = { opened++ },
                    onShowSlice = { _, _ -> },
                )
            }
        }

        composeRule.onNodeWithText("Cost you ${MoneyFormatter.format(Money(24_000, "EUR"))}").assertExists()
        composeRule.onNodeWithTag(GROUP_MOVEMENTS_TAG).performClick()
        assertEquals(1, opened)
    }

    private fun summary(
        name: String,
        income: Long,
        expenses: Long,
        archived: Boolean = false,
        on: LocalDate = LocalDate.of(2026, 10, 2),
    ) = GroupSummary(
        group = Group(id = name.hashCode().toLong(), name = name, archived = archived),
        income = Money(income, "EUR"),
        expenses = Money(expenses, "EUR"),
        movementCount = 3,
        firstDate = on,
        lastDate = on.plusDays(4),
    )
}
