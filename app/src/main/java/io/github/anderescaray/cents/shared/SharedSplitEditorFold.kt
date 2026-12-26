package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.relativeLabel
import java.time.LocalDate

internal const val EDITOR_PEOPLE_TAG = "sharedEditorPeople"
internal const val EDITOR_MORE_TAG = "sharedEditorMore"

/**
 * A part of the form that already has a good answer: one line that says it, and the part itself only
 * for whoever wants another. An amount and a name are then all there is to type.
 */
@Composable
internal fun Folded(
    title: String,
    says: String,
    open: Boolean,
    tag: String,
    toggle: () -> Unit,
    content: @Composable () -> Unit,
) = Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingS)) {
    SharedRow(
        title = title,
        modifier = Modifier.testTag(tag),
        subtitle = says,
        amount = stringResource(if (open) R.string.sh_editor_fold else R.string.sh_editor_change),
        amountColor = CentsTheme.colors.accentText,
        showSeparator = false,
        onClick = toggle,
    )
    Expanding(open, content)
}

/** Who it is for, as it stands. */
@Composable
internal fun forWhom(
    people: Map<String, String>,
    self: String,
    split: SplitDraft,
): String {
    val you = stringResource(R.string.sh_editor_you)
    val names = people.filterKeys { it in split.people }.map { (id, name) -> if (id == self) you else name }
    val equal = split.mode == SplitMode.EQUAL
    return when {
        names.isEmpty() -> stringResource(R.string.sh_editor_nobody)
        names.size == 1 -> stringResource(R.string.sh_editor_for_one, names.single())
        !equal -> stringResource(R.string.sh_editor_for_custom, joined(names))
        names.size == people.size -> stringResource(R.string.sh_editor_for_all)
        else -> stringResource(R.string.sh_editor_for_some, joined(names))
    }
}

/** What nobody has to touch, as it stands. */
@Composable
internal fun otherwise(
    now: EditorState,
    categories: Boolean,
    books: Boolean,
): String =
    listOfNotNull(
        now.day.relativeLabel(LocalDate.now()),
        now.category.ifBlank { stringResource(R.string.sh_editor_category_none) }.takeIf { categories },
        stringResource(if (now.booking == Booking.None) R.string.sh_editor_not_booked else R.string.sh_editor_booked)
            .takeIf { books },
    ).joinToString(" · ")
