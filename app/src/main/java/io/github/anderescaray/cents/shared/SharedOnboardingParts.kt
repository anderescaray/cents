package io.github.anderescaray.cents.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CategoryBadge
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.CentsSheet
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.components.screenMargin
import io.github.anderescaray.cents.ui.components.tappable
import io.github.anderescaray.cents.ui.feature.categories.EmojiPickerSheet
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme

private const val FIELD_RADIUS = 16

/**
 * A sheet whose rows reach both edges, as a picker's do. The sheet is already a card, so nothing
 * in it is one: whatever is not a row insets itself with [screenMargin].
 */
@Composable
internal fun OnboardingSheet(
    title: String,
    close: () -> Unit,
    closeLabel: String = stringResource(R.string.sh_close),
    content: @Composable ColumnScope.() -> Unit,
) {
    val fits = titleFits(title, closeLabel)
    CentsSheet(if (fits) title else "", onDismiss = close, closeLabel = closeLabel) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(vertical = CentsDimens.spacingL),
            verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingL),
        ) {
            if (!fits) Heading(title, Modifier.screenMargin().semantics { heading() })
            content()
        }
    }
}

/**
 * Whether a centred [title] clears the word beside it. With large text on a narrow phone the two
 * would be drawn over each other, so the title goes at the top of the sheet instead.
 */
@Composable
private fun titleFits(
    title: String,
    beside: String,
): Boolean {
    val measurer = rememberTextMeasurer()
    val style = CentsTheme.typography.headline
    val half =
        with(LocalDensity.current) {
            LocalConfiguration.current.screenWidthDp.dp
                .toPx() / 2
        }
    val margins = with(LocalDensity.current) { (CentsDimens.screenMargin + CentsDimens.spacingS).toPx() }
    val taken = measurer.measure(title, style).size.width / 2 + measurer.measure(beside, style).size.width
    return taken + margins <= half
}

/** The small heading over a run of rows. */
@Composable
internal fun SheetSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            title.uppercase(),
            Modifier.screenMargin().padding(bottom = CentsDimens.spacingXs).semantics { heading() },
            style = CentsTheme.typography.overline,
            color = CentsTheme.colors.secondaryLabel,
        )
        content()
    }
}

/** What a step says in full sentences: read, not skimmed, so it is larger than a [Note]. */
@Composable
internal fun Explanation(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text,
        modifier.screenMargin(),
        style = CentsTheme.typography.subhead,
        color = CentsTheme.colors.secondaryLabel,
    )
}

/** Something that went wrong with what was typed, said beside it and out loud. */
@Composable
internal fun FieldProblem(text: String) {
    Text(
        text,
        Modifier.screenMargin().semantics { liveRegion = LiveRegionMode.Polite },
        style = CentsTheme.typography.footnote,
        color = CentsTheme.colors.destructiveText,
    )
}

/** A field that keeps its name in sight once something is typed in it. */
@Composable
internal fun LabelledField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    fieldModifier: Modifier = Modifier,
    multiline: Boolean = false,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(CentsDimens.sectionHeaderSpacing)) {
        Note(label, Modifier.padding(horizontal = CentsDimens.spacingXs))
        Box(Modifier.clip(RoundedCornerShape(FIELD_RADIUS.dp)).background(CentsTheme.colors.fill)) {
            CentsTextField(value, onChange, "", fieldModifier, multiline = multiline)
        }
    }
}

/** The quiet way to something else, under what a sheet is for. */
@Composable
internal fun TextLink(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    destructive: Boolean = false,
) {
    val colors = CentsTheme.colors
    Box(Modifier.screenMargin().fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(
            text,
            Modifier.tappable(onClick, enabled).padding(horizontal = CentsDimens.spacingM),
            style = CentsTheme.typography.callout,
            color =
                when {
                    !enabled -> colors.tertiaryLabel
                    destructive -> colors.destructiveText
                    else -> colors.accentText
                },
        )
    }
}

/** An emoji on the space's own colour, or its initial. The words beside it say the same. */
@Composable
internal fun SpaceBadge(
    id: String,
    name: String,
    icon: String,
    modifier: Modifier = Modifier,
) {
    CategoryBadge(
        name,
        colorOf(id),
        modifier.clearAndSetSemantics {},
        size = 48.dp,
        emoji = icon.ifBlank { null },
    )
}

/** The icon and the name of a space, chosen together because they are always seen together. */
@Composable
internal fun NameAndIcon(
    id: String,
    name: String,
    onName: (String) -> Unit,
    icon: String,
    onIcon: (String) -> Unit,
) {
    var picking by remember { mutableStateOf(false) }
    val change = stringResource(R.string.sh_createflow_icon)
    Row(
        Modifier.screenMargin().fillMaxWidth(),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingM),
    ) {
        Box(
            Modifier
                .padding(bottom = 3.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button) { picking = true }
                .semantics { contentDescription = change },
        ) { SpaceBadge(id, name, icon) }
        LabelledField(stringResource(R.string.sh_createflow_name), name, onName, Modifier.weight(1f))
    }
    if (picking) {
        EmojiPickerSheet({
            onIcon(it)
            picking = false
        }, { picking = false })
    }
}

/** A row that opens something, which is what its chevron says. */
@Composable
internal fun OpenRow(
    title: String,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    last: Boolean = false,
    onClick: () -> Unit,
) = CentsListRow(
    title,
    subtitle = subtitle,
    leading = leading,
    showChevron = true,
    showSeparator = !last,
    onClick = onClick,
)
