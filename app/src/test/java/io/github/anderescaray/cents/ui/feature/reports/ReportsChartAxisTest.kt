package io.github.anderescaray.cents.ui.feature.reports

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import io.github.anderescaray.cents.domain.model.CategoryTrend
import io.github.anderescaray.cents.domain.model.FlowBucket
import io.github.anderescaray.cents.domain.model.FlowBucketSize
import io.github.anderescaray.cents.domain.model.FlowShape
import io.github.anderescaray.cents.domain.model.IncomeAndExpenses
import io.github.anderescaray.cents.domain.model.Money
import io.github.anderescaray.cents.domain.model.PeriodSummary
import io.github.anderescaray.cents.domain.model.ReportPeriod
import io.github.anderescaray.cents.domain.model.ReportScope
import io.github.anderescaray.cents.domain.model.TrendBucket
import io.github.anderescaray.cents.domain.model.TrendChoice
import io.github.anderescaray.cents.domain.model.WeekdaySpending
import io.github.anderescaray.cents.domain.model.bucketsFor
import io.github.anderescaray.cents.domain.model.lastBuckets
import io.github.anderescaray.cents.ui.feature.reports.section.MonthlyFlowSection
import io.github.anderescaray.cents.ui.feature.reports.section.TrendLine
import io.github.anderescaray.cents.ui.feature.reports.section.WeekdayColumns
import io.github.anderescaray.cents.ui.feature.reports.section.axisAmount
import io.github.anderescaray.cents.ui.feature.reports.section.safeAxisLabel
import io.github.anderescaray.cents.ui.theme.CentsTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.DayOfWeek
import java.time.YearMonth
import java.util.Locale

/**
 * Axis-label safety and frame-by-frame drawing for the Vico charts in Reports.
 *
 * Switching `MonthlyFlowSection` from Months (12 columns) to Quarters (8) or Years (5) used to
 * crash Vico with `IllegalStateException` because bottom-axis labels were remembered outside
 * `CartesianChartModelProducer.runTransaction` and returned `""` for the old indices.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // Vico only measures its axes while drawing.
class ReportsChartAxisTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `safeAxisLabel clamps out-of-bounds indices and never returns blank`() {
        val years = listOf("2022", "2023", "2024", "2025", "2026")
        assertEquals("2022", safeAxisLabel(years, 0.0))
        assertEquals("2024", safeAxisLabel(years, 2.0))
        assertEquals("2024", safeAxisLabel(years, 2.4))
        assertEquals("2025", safeAxisLabel(years, 2.6))
        // Old month positions (8..11) asked against a 5-element years list clamp to the last label.
        assertEquals("2026", safeAxisLabel(years, 11.0))
        assertEquals("2022", safeAxisLabel(years, -1.0))

        assertTrue(safeAxisLabel(emptyList(), 0.0).isNotBlank())
        assertTrue(safeAxisLabel(null, 3.0).isNotBlank())
        assertTrue(safeAxisLabel(listOf("", "   "), 0.0).isNotBlank())
        assertTrue(safeAxisLabel(listOf("", "   "), 1.0).isNotBlank())
        assertTrue(safeAxisLabel(years, Double.NaN).isNotBlank())
        assertTrue(safeAxisLabel(years, Double.POSITIVE_INFINITY).isNotBlank())
        assertTrue(safeAxisLabel(years, Double.NEGATIVE_INFINITY).isNotBlank())
    }

    @Test
    fun `axisAmount never returns a blank label`() {
        val values = listOf(0.0, 500.0, -500.0, 125_000.0, 250_000_000.0, Double.NaN)
        values.forEach { minor ->
            assertTrue(axisAmount(minor, Locale.US).isNotBlank())
            assertTrue(axisAmount(minor, Locale.forLanguageTag("es")).isNotBlank())
        }
    }

    @Test
    fun `MonthlyFlowSection switches Months, Quarters, Years and modes frame by frame without crashing`() {
        var shape by mutableStateOf(FlowShape(FlowBucketSize.MONTH))
        var view: View? = null

        composeRule.setContent {
            view = LocalView.current
            CentsTheme {
                MonthlyFlowSection(
                    flow = flowFor(shape),
                    onReshape = { shape = it },
                ).Content(ReportActions(onDrillDown = {}))
            }
        }
        composeRule.waitForIdle()
        composeRule.runOnUiThread { draw(view!!) }

        // Frame by frame, as on the phone: the crash happened right after tapping Quarters or Years,
        // before the new series finished its model transaction.
        composeRule.mainClock.autoAdvance = false

        val steps =
            listOf(
                MonthlyFlowSection.SIZE_TAG to "Quarters",
                MonthlyFlowSection.SIZE_TAG to "Years",
                MonthlyFlowSection.SIZE_TAG to "Months",
                MonthlyFlowSection.MODE_TAG to "Saved",
                MonthlyFlowSection.SIZE_TAG to "Quarters",
                MonthlyFlowSection.SIZE_TAG to "Years",
                MonthlyFlowSection.MODE_TAG to "In and out",
                MonthlyFlowSection.SIZE_TAG to "Months",
            )

        for ((tag, label) in steps) {
            selectSegment(tag, label)
            repeat(FRAMES_AFTER_TAP) {
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.runOnUiThread { draw(view!!) }
            }
            composeRule.mainClock.advanceTimeBy(ANIMATION_MS)
            composeRule.waitForIdle()
            composeRule.runOnUiThread { draw(view!!) }
        }

        composeRule.onNodeWithTag(MonthlyFlowSection.SIZE_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(MonthlyFlowSection.MODE_TAG).assertIsDisplayed()
    }

    @Test
    fun `TrendLine shrinks bucket count frame by frame without crashing`() {
        var bucketCount by mutableStateOf(TWELVE_BUCKETS)
        var view: View? = null

        composeRule.setContent {
            view = LocalView.current
            CentsTheme {
                TrendLine(
                    trend = trendFor(bucketCount),
                    color = Color.Blue,
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.runOnUiThread { draw(view!!) }

        composeRule.mainClock.autoAdvance = false
        for (nextCount in listOf(FIVE_BUCKETS, TWO_BUCKETS, TWELVE_BUCKETS, FIVE_BUCKETS)) {
            bucketCount = nextCount
            repeat(FRAMES_AFTER_TAP) {
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.runOnUiThread { draw(view!!) }
            }
            composeRule.mainClock.advanceTimeBy(ANIMATION_MS)
            composeRule.waitForIdle()
            composeRule.runOnUiThread { draw(view!!) }
        }
    }

    @Test
    fun `WeekdayColumns draws frame by frame across locale changes without crashing`() {
        var locale by mutableStateOf(Locale.US)
        var view: View? = null
        val ordered =
            DayOfWeek.entries.mapIndexed { index, day ->
                WeekdaySpending(day, Money((index + 1) * DAY_STEP_MINOR, "EUR"), transactionCount = 1)
            }

        composeRule.setContent {
            view = LocalView.current
            CentsTheme {
                WeekdayColumns(
                    ordered = ordered,
                    locale = locale,
                    highlight = DayOfWeek.SATURDAY,
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.runOnUiThread { draw(view!!) }

        composeRule.mainClock.autoAdvance = false
        for (nextLocale in listOf(Locale.forLanguageTag("es"), Locale.US)) {
            locale = nextLocale
            repeat(FRAMES_AFTER_TAP) {
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.runOnUiThread { draw(view!!) }
            }
            composeRule.mainClock.advanceTimeBy(ANIMATION_MS)
            composeRule.waitForIdle()
            composeRule.runOnUiThread { draw(view!!) }
        }
    }

    private fun selectSegment(
        tag: String,
        label: String,
    ) {
        composeRule
            .onNode(hasTestTag(tag))
            .onChildren()
            .filterToOne(hasText(label))
            .performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun flowFor(shape: FlowShape): IncomeAndExpenses {
        val buckets =
            bucketsFor(ANCHOR_PERIOD, shape).mapIndexed { index, (whole, counted) ->
                val income = BASE_INCOME_MINOR + index * STEP_MINOR
                val expenses = BASE_EXPENSE_MINOR + (index % EXPENSE_CYCLE) * STEP_MINOR
                FlowBucket(
                    whole = whole,
                    counted = counted,
                    summary = PeriodSummary(Money(income, "EUR"), Money(expenses, "EUR")),
                )
            }
        return IncomeAndExpenses(scope = SCOPE, shape = shape, buckets = buckets)
    }

    private fun trendFor(count: Int): CategoryTrend {
        val choice = TrendChoice(id = 1L, name = "Groceries", colorArgb = 0xFF34C759.toInt())
        val buckets =
            ANCHOR_PERIOD.lastBuckets(count).mapIndexed { index, period ->
                TrendBucket(
                    whole = period,
                    counted = period,
                    total = Money((index + 1) * STEP_MINOR, "EUR"),
                )
            }
        return CategoryTrend(
            scope = SCOPE,
            selected = choice,
            choices = listOf(choice),
            buckets = buckets,
        )
    }

    private fun draw(view: View) {
        val bitmap =
            Bitmap.createBitmap(
                view.width.coerceAtLeast(1),
                view.height.coerceAtLeast(1),
                Bitmap.Config.ARGB_8888,
            )
        view.draw(Canvas(bitmap))
    }

    private companion object {
        val ANCHOR_PERIOD = ReportPeriod.Month(YearMonth.of(2026, 8))
        val SCOPE = ReportScope(ANCHOR_PERIOD, "EUR")
        const val ANIMATION_MS = 2_000L
        const val FRAMES_AFTER_TAP = 3
        const val TWELVE_BUCKETS = 12
        const val FIVE_BUCKETS = 5
        const val TWO_BUCKETS = 2
        const val BASE_INCOME_MINOR = 200_000L
        const val BASE_EXPENSE_MINOR = 90_000L
        const val STEP_MINOR = 15_000L
        const val DAY_STEP_MINOR = 2_500L
        const val EXPENSE_CYCLE = 4
    }
}
