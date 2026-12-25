package io.github.anderescaray.cents.shared

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.EaseOutQuint
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.rememberReduceMotion

/** How long each thing in Shared takes, in milliseconds. Short: they answer a tap, they do not perform. */
internal const val SHARED_SELECT_MS = 110
internal const val SHARED_PAGE_MS = 120
internal const val SHARED_EXPAND_MS = 160
internal const val SHARED_COLLAPSE_MS = 120
internal const val SHARED_PLACE_MS = 160
internal const val SHARED_SETTLED_MS = 160

private const val SETTLED_FROM = 0.9f

/** A panel that opens in place and closes a little faster. Drawn as it is found on the first frame. */
@Composable
internal fun Expanding(
    visible: Boolean,
    content: @Composable () -> Unit,
) {
    if (rememberReduceMotion()) {
        if (visible) content()
        return
    }
    AnimatedVisibility(
        visible = visible,
        enter =
            expandVertically(tween(SHARED_EXPAND_MS, easing = EaseOutQuint)) +
                fadeIn(tween(SHARED_EXPAND_MS, easing = EaseOutQuint)),
        exit = shrinkVertically(tween(SHARED_COLLAPSE_MS)) + fadeOut(tween(SHARED_COLLAPSE_MS)),
    ) { content() }
}

/** One page giving way to another on the spot: nothing slides, so what is around it stays still. */
@Composable
internal fun <T> PageFade(
    page: T,
    content: @Composable (T) -> Unit,
) {
    if (rememberReduceMotion()) {
        content(page)
    } else {
        Crossfade(page, animationSpec = tween(SHARED_PAGE_MS), label = "sharedPage") { content(it) }
    }
}

/**
 * The tick that lands when a payment leaves nothing pending. Once, and never again on coming back
 * to it. [animate] is false where the thing was already settled when it was opened.
 */
@Composable
internal fun SettledMark(
    modifier: Modifier = Modifier,
    animate: Boolean = true,
) {
    val still = rememberReduceMotion() || !animate
    var landed by rememberSaveable { mutableStateOf(still) }
    val progress = remember { Animatable(if (landed) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (landed) return@LaunchedEffect
        // Set first: leaving halfway through must not play it again.
        landed = true
        progress.animateTo(1f, tween(SHARED_SETTLED_MS, easing = EaseOutQuint))
    }
    Icon(
        painter = painterResource(R.drawable.ic_shared_settled),
        contentDescription = null,
        tint = CentsTheme.colors.positiveText,
        modifier =
            modifier.size(SETTLED_SIZE.dp).graphicsLayer {
                alpha = progress.value
                val scale = SETTLED_FROM + (1f - SETTLED_FROM) * progress.value
                scaleX = scale
                scaleY = scale
            },
    )
}

private const val SETTLED_SIZE = 40

/**
 * Lets the rows around one that came or went slide into place. It needs a stable key per item.
 * Nothing fades in, so a list that has just loaded is simply there.
 */
@Composable
internal fun LazyItemScope.sharedPlacement(): Modifier =
    if (rememberReduceMotion()) {
        Modifier
    } else {
        Modifier.animateItem(
            fadeInSpec = null,
            placementSpec = tween(SHARED_PLACE_MS, easing = EaseOutQuint),
            fadeOutSpec = tween(SHARED_COLLAPSE_MS),
        )
    }
