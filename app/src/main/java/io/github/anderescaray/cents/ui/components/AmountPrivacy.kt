package io.github.anderescaray.cents.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.Money
import io.github.anderescaray.cents.domain.repository.AmountPrivacyRepository
import io.github.anderescaray.cents.ui.util.MoneyFormatter
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Fixed-length mask for hidden money figures so digit count is never leaked. */
const val HIDDEN_AMOUNT = "\u2022\u2022\u2022\u2022"

/** Non-blank mask for chart vertical axis labels, since Vico rejects blank axis text. */
const val HIDDEN_AXIS_LABEL = "\u2022\u2022"

/** Test tag for the eye button that toggles hiding money figures. */
const val AMOUNT_PRIVACY_BUTTON_TAG = "amountPrivacyButton"

/** Whether displayed money figures across the app are currently masked. */
val LocalHideAmounts = compositionLocalOf { false }

/** Toggles [LocalHideAmounts] across the app; null when no host provides it. */
val LocalToggleHideAmounts = compositionLocalOf<(() -> Unit)?> { null }

/** Holds the app-wide privacy flag backed by [AmountPrivacyRepository]. */
@HiltViewModel
class AmountPrivacyViewModel
    @Inject
    constructor(
        private val repository: AmountPrivacyRepository,
    ) : ViewModel() {
        val hidden: StateFlow<Boolean> =
            repository
                .observeHidden()
                .stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                    initialValue = false,
                )

        fun toggle() {
            viewModelScope.launch { repository.toggle() }
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }

/** Formats [money] for read-only display, or returns [HIDDEN_AMOUNT] while privacy mode is on. */
@Composable
fun displayMoney(
    money: Money,
    withSign: Boolean = false,
): String = if (LocalHideAmounts.current) HIDDEN_AMOUNT else MoneyFormatter.format(money, withSign = withSign)

/** Formats [money] with an explicit sign for read-only display, or [HIDDEN_AMOUNT] while hidden. */
@Composable
fun displaySignedMoney(money: Money): String = displayMoney(money, withSign = true)

/**
 * Eye toggle that hides or reveals displayed money figures across the app.
 *
 * Uses a 48 dp minimum interactive touch target with an in-house 24 dp stroke glyph.
 */
@Composable
fun AmountPrivacyButton(
    hidden: Boolean,
    onToggle: () -> Unit,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale = rememberPressScale(pressed)
    val label = stringResource(if (hidden) R.string.privacy_show_amounts else R.string.privacy_hide_amounts)
    Box(
        modifier =
            modifier
                .testTag(AMOUNT_PRIVACY_BUTTON_TAG)
                .minimumInteractiveComponentSize()
                .semantics { contentDescription = label }
                .scale(scale)
                .clip(CircleShape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Button,
                    onClick = onToggle,
                ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(if (hidden) R.drawable.ic_eye_off else R.drawable.ic_eye),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(PRIVACY_ICON_SIZE.dp),
        )
    }
}

private const val PRIVACY_ICON_SIZE = 20
