package io.github.anderescaray.cents.shared

import android.icu.text.ListFormatter
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.tappable
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.AmountEntry

internal const val EDITOR_SUMMARY_TAG = "sharedEditorSummary"

/** The explanation scrolls rather than push the form out of a small screen. */
private val EXPLANATION = 132.dp

/**
 * What saving does to the owner, or what is missing before it can be saved, over the button.
 * [expense] is null while something is missing, and [problem] says what.
 */
@Composable
internal fun EditorFooter(
    expense: SharedExpense?,
    problem: SplitProblem?,
    people: Map<String, String>,
    self: String,
    books: BooksNote,
    save: @Composable () -> Unit,
) {
    var explained by rememberSaveable { mutableStateOf(false) }
    if (problem != null || expense == null) {
        Text(
            reason(problem ?: SplitProblem.NoTotal, people, self),
            Modifier.testTag(EDITOR_SUMMARY_TAG).semantics { liveRegion = LiveRegionMode.Polite },
            style = CentsTheme.typography.subhead,
            color = CentsTheme.colors.secondaryLabel,
        )
    } else {
        Column {
            Summary(expense, self, books == BooksNote.REPEATS)
            Text(
                stringResource(if (explained) R.string.sh_editor_books_hide else R.string.sh_editor_books),
                Modifier.tappable({ explained = !explained }),
                style = CentsTheme.typography.footnote,
                color = CentsTheme.colors.accentText,
            )
            Expanding(explained) {
                Column(Modifier.heightIn(max = EXPLANATION).verticalScroll(rememberScrollState())) {
                    Note(accountsNote(expense, self, books))
                }
            }
        }
    }
    save()
}

/** What the owner's own books make of it. */
internal enum class BooksNote { BOOKED, NOT_BOOKED, REPEATS }

@Composable
private fun Summary(
    expense: SharedExpense,
    self: String,
    repeats: Boolean,
) {
    val effect = expense.effectOn(self)
    val change = changeWords(effect.change)
    val share =
        when {
            effect.share == 0L && effect.change == 0L -> null
            expense.refund -> stringResource(R.string.sh_editor_share_down, displayEuros(-effect.share))
            else -> stringResource(R.string.sh_editor_share, displayEuros(effect.share))
        }
    val each = if (repeats) stringResource(R.string.sh_editor_each_time) else null
    val own = listOfNotNull(each, share).joinToString(DOT)
    val color = pendingColor(effect.change)
    val style = CentsTheme.typography.subhead.copy(fontWeight = FontWeight.SemiBold)
    val measurer = rememberTextMeasurer()
    BoxWithConstraints {
        // Together on a line or one under the other, and never an amount apart from its words.
        val fits = measurer.measure(own + DOT + change, style, maxLines = 1).size.width <= constraints.maxWidth
        Text(
            buildAnnotatedString {
                append(own)
                if (own.isNotEmpty()) append(if (fits) DOT else "\n")
                withStyle(SpanStyle(color = color)) { append(change) }
            },
            Modifier.fillMaxWidth().testTag(EDITOR_SUMMARY_TAG).semantics { liveRegion = LiveRegionMode.Polite },
            style = style,
            color = CentsTheme.colors.label,
        )
    }
}

private const val DOT = " · "

@Composable
private fun changeWords(change: Long): String =
    when {
        change > 0L -> stringResource(R.string.sh_editor_back, displayEuros(change))
        change < 0L -> stringResource(R.string.sh_editor_owe, displayEuros(-change))
        else -> stringResource(R.string.sh_editor_no_effect)
    }

/** What the summary means for the owner's own books, which is not what stands between people. */
@Composable
private fun accountsNote(
    expense: SharedExpense,
    self: String,
    books: BooksNote,
): String {
    val change = expense.effectOn(self).change
    return when {
        change == 0L -> {
            stringResource(R.string.sh_editor_books_none)
        }

        expense.refund -> {
            stringResource(R.string.sh_editor_books_refund)
        }

        change < 0L -> {
            stringResource(R.string.sh_editor_books_owe, displayEuros(-change))
        }

        books == BooksNote.BOOKED -> {
            stringResource(
                R.string.sh_editor_books_paid,
                displayEuros(expense.cents),
                displayEuros(expense.shares[self] ?: 0L),
            )
        }

        else -> {
            stringResource(R.string.sh_editor_books_not)
        }
    }
}

/** Why it cannot be saved, said as what to do about it. */
@Composable
internal fun reason(
    problem: SplitProblem,
    people: Map<String, String>,
    self: String,
): String =
    when (problem) {
        SplitProblem.NoTotal -> {
            stringResource(R.string.sh_editor_no_total)
        }

        SplitProblem.NoTitle -> {
            stringResource(R.string.sh_editor_no_title)
        }

        SplitProblem.Nobody -> {
            stringResource(R.string.sh_editor_nobody)
        }

        SplitProblem.NoOthers -> {
            stringResource(R.string.sh_editor_no_others)
        }

        is SplitProblem.Rest -> {
            restWords(problem)
        }

        is SplitProblem.Blank -> {
            about(problem.who, people, self, R.string.sh_editor_blank, R.string.sh_editor_blank_me)
        }

        is SplitProblem.Percent -> {
            about(problem.who, people, self, R.string.sh_editor_high, R.string.sh_editor_high_me)
        }

        is SplitProblem.Weight -> {
            about(
                problem.who,
                people,
                self,
                R.string.sh_editor_weigh,
                R.string.sh_editor_weigh_me,
            )
        }
    }

@Composable
private fun about(
    who: String,
    people: Map<String, String>,
    self: String,
    other: Int,
    me: Int,
): String = if (who == self) stringResource(me) else stringResource(other, people[who].orEmpty())

@Composable
private fun restWords(rest: SplitProblem.Rest): String {
    val amount =
        if (rest.mode == SplitMode.PERCENT) {
            stringResource(R.string.sh_editor_points, formatPercent(rest.amount.toInt(), AmountEntry.separatorFor()))
        } else {
            displayEuros(rest.amount)
        }
    return stringResource(if (rest.over) R.string.sh_editor_over else R.string.sh_editor_missing, amount)
}

/** *Ana, Luis and Marta*, joined the way the language the app is in does it. */
@Composable
internal fun joined(names: List<String>): String =
    ListFormatter.getInstance(LocalConfiguration.current.locales[0]).format(names)
