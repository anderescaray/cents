package io.github.anderescaray.cents.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme
import java.util.Locale

private const val TINT = 0.15f

/** How far a glyph leans towards the ink: a pale yellow on its own tint could not be read. */
private const val INK = 0.35f
private const val LETTERS = 0.38f
private const val EMOJI = 0.5f
private const val GLYPH = 0.56f

/** Under this, two letters are too small to read, and one says it better. */
private const val TWO_LETTERS_FROM = 30

/** A person, by their initials, in the colour they have on every phone. The row says the name. */
@Composable
internal fun PersonBadge(
    name: String?,
    id: String,
    modifier: Modifier = Modifier,
    size: Dp = CentsDimens.badgeSize,
) {
    val letters = initials(name).let { if (size.value < TWO_LETTERS_FROM) it.firstLetter() else it }
    Disc(id, modifier, size) { glyph ->
        Text(
            letters,
            style =
                CentsTheme.typography.subhead.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = size.fixed(LETTERS),
                    lineHeight = TextUnit.Unspecified,
                ),
            color = glyph,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** A space, by the emoji it was given or else by what kind of space it is. */
@Composable
internal fun SpaceBadge(
    space: Space,
    modifier: Modifier = Modifier,
    size: Dp = CentsDimens.badgeSize,
) {
    Disc(space.id, modifier, size) { glyph ->
        if (space.icon.isNotBlank()) {
            Text(
                space.icon,
                style =
                    CentsTheme.typography.body.copy(fontSize = size.fixed(EMOJI), lineHeight = TextUnit.Unspecified),
                maxLines = 1,
                softWrap = false,
            )
        } else {
            Icon(
                painterResource(if (space.isHouse) R.drawable.ic_shared_home else R.drawable.ic_shared_trip),
                contentDescription = null,
                tint = glyph,
                modifier = Modifier.size(size * GLYPH),
            )
        }
    }
}

/** Who is in it, by id and name, overlapping. TalkBack hears every name, the hidden ones too. */
@Composable
internal fun AvatarStack(
    members: Map<String, String>,
    modifier: Modifier = Modifier,
    max: Int = 3,
) {
    val names = members.values.joinToString()
    Row(
        modifier.clearAndSetSemantics { contentDescription = names },
        horizontalArrangement = Arrangement.spacedBy(-OVERLAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        members.entries.take(max).forEach { (id, name) ->
            // A rim of the card's colour, or two faces of one colour run into each other.
            PersonBadge(name, id, Modifier.border(RIM, CentsTheme.colors.groupedCard, CircleShape), FACE)
        }
        if (members.size >
            max
        ) {
            Note("+${members.size - max}", Modifier.padding(start = OVERLAP + CentsDimens.spacingXs))
        }
    }
}

private val FACE = 24.dp
private val OVERLAP = 6.dp
private val RIM = 1.5.dp

/** Opaque, so that one laid over another hides it. Silent: whatever holds it says who or what it is. */
@Composable
private fun Disc(
    id: String,
    modifier: Modifier,
    size: Dp,
    glyph: @Composable (Color) -> Unit,
) {
    val color = Color(colorOf(id))
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(color.copy(alpha = TINT).compositeOver(CentsTheme.colors.groupedCard))
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) { glyph(lerp(color, CentsTheme.colors.label, INK)) }
}

/** A size that follows the badge and not the system font, whose circle does not grow either. */
@Composable
private fun Dp.fixed(part: Float): TextUnit = with(LocalDensity.current) { (this@fixed * part).toSp() }

/** Up to two: the first word's and the last one's. What is not a letter or a digit is no initial. */
internal fun initials(name: String?): String {
    val words =
        name
            .orEmpty()
            .split(Regex("\\s+"))
            .map { word -> word.dropWhile { !it.isLetterOrDigit() } }
            .filter { it.isNotEmpty() }
    if (words.isEmpty()) return "?"
    return listOf(words.first(), words.last()).take(words.size).joinToString("") { it.firstLetter() }
}

private fun String.firstLetter() = String(Character.toChars(codePointAt(0))).uppercase(Locale.ROOT)
