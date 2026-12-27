package io.github.anderescaray.cents.shared

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsAlert
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme

/** The margin of whatever in a sheet is not a full-width row, which brings its own. */
internal val Inset = Modifier.padding(horizontal = CentsDimens.screenMargin)

/**
 * A sheet that scrolls over a [footer] always in view, above the keyboard and the system bars. A
 * [tall] one takes all the height there is, so that it does not jump as its parts open and close.
 * With something [changed] in it, closing it any way at all asks first.
 */
@Composable
internal fun EditorSheet(
    title: String,
    changed: Boolean,
    close: () -> Unit,
    tall: Boolean = false,
    footer: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    var leaving by rememberSaveable { mutableStateOf(false) }
    var opened by remember { mutableIntStateOf(0) }
    val scroll = rememberScrollState()
    // A sheet dragged down to close stays down. Opened again it is back up, with what it held.
    key(opened) {
        SharedSheet(title, { if (changed) leaving = true else close() }) {
            PinnedFooter(scroll, tall, footer, content)
        }
    }
    if (leaving) {
        CentsAlert(
            title = stringResource(R.string.sh_editor_discard),
            message = stringResource(R.string.sh_editor_discard_note),
            confirmLabel = stringResource(R.string.sh_editor_discard_yes),
            onConfirm = {
                leaving = false
                close()
            },
            onDismiss = {
                leaving = false
                opened++
            },
            dismissLabel = stringResource(R.string.sh_editor_discard_no),
            destructive = true,
        )
    }
}

@Composable
internal fun PinnedFooter(
    scroll: ScrollState,
    tall: Boolean,
    footer: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column {
        Column(
            modifier =
                Modifier
                    .weight(1f, fill = tall)
                    .verticalScroll(scroll)
                    .keyboardRoom()
                    .padding(vertical = CentsDimens.spacingM),
            verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingL),
            content = content,
        )
        RowLine()
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CentsDimens.screenMargin)
                    .padding(top = CentsDimens.spacingM, bottom = CentsDimens.screenMargin),
            verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingM),
            content = footer,
        )
    }
}

/**
 * While the keyboard rises, the room it has still to take, under everything: what scrolls can then go
 * at once to where it will end, rather than as far as each frame lets it. Nothing once it is up.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Modifier.keyboardRoom(): Modifier {
    val now = WindowInsets.navigationBars.union(WindowInsets.ime)
    val then = WindowInsets.navigationBars.union(WindowInsets.imeAnimationTarget)
    return layout { measurable, constraints ->
        val content = measurable.measure(constraints)
        val room = (then.getBottom(this) - now.getBottom(this)).coerceAtLeast(0)
        layout(content.width, content.height + room) { content.place(0, 0) }
    }
}

/** What a part of the form is about. */
@Composable
internal fun PartTitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text,
        modifier.semantics { heading() },
        style = CentsTheme.typography.headline,
        color = CentsTheme.colors.label,
    )
}

/** One-tap choices that run off the edge of the sheet rather than being cut at its margin. */
@Composable
internal fun WideChoices(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()).then(Inset),
        horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingS),
        content = content,
    )
}
