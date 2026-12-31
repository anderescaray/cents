package io.github.anderescaray.cents.shared

import android.content.Intent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.screenMargin
import io.github.anderescaray.cents.ui.theme.CentsTheme

/** Lets one more phone into [space], or says why this one cannot and what can be done instead. */
@Composable
internal fun InviteSheet(
    space: Space,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    OnboardingSheet(stringResource(R.string.sh_createflow_invite), close) {
        when {
            !vm.configured || space.direct -> {
                Explanation(stringResource(R.string.sh_createflow_local))
                AddByName(space, vm)
            }

            space.local.lost -> {
                Explanation(stringResource(R.string.sh_createflow_invite_lost))
            }

            !space.admin -> {
                AskAdministrator(space)
                AddByName(space, vm)
            }

            else -> {
                Invitation(space, vm)
            }
        }
    }
}

@Composable
private fun AskAdministrator(space: Space) {
    val names =
        space.local.peers
            .filter { it.admin }
            .mapNotNull { space.members[it.person] }
            .distinct()
            .joinToString()
    Explanation(
        if (names.isBlank()) {
            stringResource(R.string.sh_createflow_invite_admin)
        } else {
            stringResource(R.string.sh_createflow_invite_admins, names)
        },
    )
}

private enum class InviteState { IDLE, MAKING, FAILED, REVOKED }

/**
 * Made only when asked: a new invitation cancels the last one, and opening this to have a look must
 * not break a link already sent. The code is a key, so it is forgotten with the sheet.
 */
@Composable
private fun Invitation(
    space: Space,
    vm: SharedViewModel,
) {
    var code by remember { mutableStateOf("") }
    var state by remember { mutableStateOf(InviteState.IDLE) }
    val busy by vm.busy.collectAsStateWithLifecycle()
    val revoke: () -> Unit = {
        vm.perform({
            code = ""
            state = InviteState.REVOKED
        }) {
            revoke(space.id)
            space.id
        }
    }
    if (code.isNotBlank()) {
        Ready(space, code, !busy, revoke)
        return
    }
    InviteNews(state)
    Explanation(stringResource(R.string.sh_createflow_invite_can))
    Explanation(stringResource(R.string.sh_createflow_invite_who))
    if (space.linked) Explanation(stringResource(R.string.sh_createflow_invite_replaces))
    CentsButton(stringResource(state.action), {
        vm.perform({
            code = it
            state = InviteState.IDLE
        }) {
            state = InviteState.MAKING
            var made = false
            try {
                invite(space.id).also { made = true }
            } finally {
                if (!made) state = InviteState.FAILED
            }
        }
    }, Modifier.screenMargin(), enabled = !busy)
    if (space.linked && state != InviteState.REVOKED) {
        TextLink(
            stringResource(R.string.sh_createflow_revoke_pending),
            revoke,
            enabled = !busy,
            destructive = true,
        )
    }
}

private val InviteState.action: Int get() =
    when (this) {
        InviteState.MAKING -> R.string.sh_createflow_invite_making
        InviteState.FAILED -> R.string.sh_createflow_invite_retry
        else -> R.string.sh_createflow_invite_make
    }

@Composable
private fun InviteNews(state: InviteState) {
    if (state == InviteState.FAILED) FieldProblem(stringResource(R.string.sh_createflow_invite_failed))
    if (state == InviteState.REVOKED) {
        Text(
            stringResource(R.string.sh_createflow_revoked),
            Modifier.screenMargin().semantics { liveRegion = LiveRegionMode.Polite },
            style = CentsTheme.typography.headline,
            color = CentsTheme.colors.label,
        )
    }
}

@Composable
private fun Ready(
    space: Space,
    code: String,
    enabled: Boolean,
    revoke: () -> Unit,
) {
    val context = LocalContext.current
    Heading(stringResource(R.string.sh_createflow_invite_ready), Modifier.screenMargin())
    Box(Modifier.screenMargin().fillMaxWidth(), contentAlignment = Alignment.Center) { InviteQr(inviteLink(code)) }
    CentsButton(stringResource(R.string.sh_createflow_invite_send), {
        val text = context.getString(R.string.sh_invite_text, space.name, inviteLink(code), code)
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        context.startActivity(Intent.createChooser(intent, null))
    }, Modifier.screenMargin())
    SheetSection(stringResource(R.string.sh_createflow_invite_code)) {
        SelectionContainer(Modifier.screenMargin()) {
            Text(code, style = CentsTheme.typography.callout, color = CentsTheme.colors.label)
        }
    }
    Explanation(stringResource(R.string.sh_createflow_invite_who))
    TextLink(stringResource(R.string.sh_createflow_revoke), revoke, enabled = enabled, destructive = true)
}
