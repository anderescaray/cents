package io.github.anderescaray.cents.shared

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.ButtonStyle
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.RoundIconButton
import io.github.anderescaray.cents.ui.components.screenMargin
import io.github.anderescaray.cents.ui.feature.categories.EmojiPickerSheet
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme
import kotlinx.coroutines.flow.first

private const val INVITE_LINK = "cents://join#"

/** The part after the hash never leaves the phone that opens the link, whatever opens it. */
internal fun inviteLink(code: String) = INVITE_LINK + code

/** A code as it was typed, scanned, or carried by a link. */
internal fun inviteCode(text: String) = text.trim().substringAfter(INVITE_LINK)

private enum class CreateStep { START, TRIP, HOUSE, JOIN, RECOVER }

/** The same, called with [open] as a trailing lambda. */
@Composable
internal fun CreateForm(
    vm: SharedViewModel,
    book: SharedBook,
    code: String,
    close: () -> Unit,
    open: (String) -> Unit,
) = CreateForm(vm, book, code, close, open, like = null)

/**
 * A new space, one somebody else made, or the ones a lost phone had. [code] opens it on joining.
 * [like] is a space whose people the new one starts with, and [joining] asks for a code first.
 */
@Composable
internal fun CreateForm(
    vm: SharedViewModel,
    book: SharedBook,
    code: String,
    close: () -> Unit,
    open: (String) -> Unit,
    like: Space? = null,
    joining: Boolean = false,
) {
    val first = if (code.isBlank() && !joining) CreateStep.START else CreateStep.JOIN
    var step by rememberSaveable(first) { mutableStateOf(first) }
    val draft = rememberSpaceDraft(book, like)
    OnboardingSheet(
        stringResource(if (first == CreateStep.JOIN) R.string.sh_createflow_join else R.string.sh_createflow_new),
        close,
        closeLabel = stringResource(R.string.action_cancel),
    ) {
        if (step != first) {
            // Inside the sheet's own window, so the system's back undoes a step before it closes.
            BackHandler { step = first }
            StepHeader(step) { step = first }
        }
        when (step) {
            CreateStep.START -> Start(vm.configured) { step = it }
            CreateStep.TRIP, CreateStep.HOUSE -> NewSpace(vm, book, draft, step == CreateStep.HOUSE, open)
            CreateStep.JOIN -> Join(vm, code, draft, { step = CreateStep.START }, open)
            CreateStep.RECOVER -> Recover(vm, book, open)
        }
    }
}

@Composable
private fun StepHeader(
    step: CreateStep,
    back: () -> Unit,
) {
    val title =
        when (step) {
            CreateStep.TRIP -> R.string.sh_createflow_trip
            CreateStep.HOUSE -> R.string.sh_createflow_house
            CreateStep.RECOVER -> R.string.sh_createflow_recover
            else -> R.string.sh_createflow_join
        }
    Row(
        Modifier.screenMargin(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingM),
    ) {
        RoundIconButton(
            R.drawable.ic_chevron_left,
            stringResource(R.string.action_back_to, stringResource(R.string.sh_createflow_new)),
            back,
            background = CentsTheme.colors.fill,
        )
        Heading(stringResource(title))
    }
}

@Composable
private fun Start(
    configured: Boolean,
    go: (CreateStep) -> Unit,
) {
    Column {
        TypeRow(false, R.string.sh_createflow_trip, R.string.sh_createflow_trip_info) { go(CreateStep.TRIP) }
        TypeRow(true, R.string.sh_createflow_house, R.string.sh_createflow_house_info, last = true) {
            go(CreateStep.HOUSE)
        }
    }
    if (!configured) {
        Explanation(stringResource(R.string.sh_createflow_local))
        return
    }
    CentsButton(
        stringResource(R.string.sh_createflow_join),
        { go(CreateStep.JOIN) },
        Modifier.screenMargin(),
        style = ButtonStyle.TINTED,
    )
    TextLink(stringResource(R.string.sh_createflow_recover), { go(CreateStep.RECOVER) })
}

@Composable
private fun TypeRow(
    house: Boolean,
    title: Int,
    info: Int,
    last: Boolean = false,
    onClick: () -> Unit,
) {
    val name = stringResource(title)
    OpenRow(
        name,
        stringResource(info),
        leading = { SpaceBadge(Space(TYPE_COLOR, name, emptyMap(), isHouse = house), size = ICON_SIZE) },
        last = last,
        onClick = onClick,
    )
}

/** Neither kind is a space yet, so both rows share one colour. */
private const val TYPE_COLOR = "kind"

@Composable
private fun NewSpace(
    vm: SharedViewModel,
    book: SharedBook,
    draft: SharedOnboardingDraft,
    house: Boolean,
    open: (String) -> Unit,
) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    val like = book.spaces[draft.like]
    val shown = Space(draft.id, draft.name, emptyMap(), isHouse = house, icon = draft.icon)
    NameAndIcon(shown, draft.name, { draft.name = it }, { draft.icon = it })
    SelfField(draft)
    SamePeople(book, like) { draft.like = it }
    Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingXs)) {
        Heading(stringResource(R.string.sh_createflow_seen_title), Modifier.screenMargin())
        Explanation(stringResource(R.string.sh_createflow_seen))
        Explanation(stringResource(R.string.sh_createflow_unseen))
        if (house) Explanation(stringResource(R.string.sh_createflow_house_later))
    }
    CentsButton(stringResource(R.string.sh_createflow_create), {
        val people = like?.members.orEmpty() - book.selfId
        val members = mapOf(book.selfId to draft.self.trim()) + people
        val space = Space(draft.id, draft.name.trim(), members, isHouse = house, icon = draft.icon)
        vm.perform(open) {
            if (space.id !in load().spaces) add(space)
            space.id
        }
    }, Modifier.screenMargin(), enabled = !busy && draft.self.isNotBlank() && draft.name.isNotBlank())
}

/** The names in another space, and nothing else of it. */
@Composable
private fun SamePeople(
    book: SharedBook,
    like: Space?,
    choose: (String) -> Unit,
) {
    // The one asked for comes first, or its chip could be waiting out of sight.
    val asked = rememberSaveable { like?.id.orEmpty() }
    val known =
        remember(book) {
            book.ordered.filter { !it.direct && it.members.size > 1 }.sortedByDescending { it.id == asked }
        }
    if (known.isEmpty()) return
    Column(Modifier.screenMargin(), verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingXs)) {
        Note(stringResource(R.string.sh_createflow_same), Modifier.padding(horizontal = CentsDimens.spacingXs))
        Choices {
            known.forEach { space ->
                val chosen = space.id == like?.id
                CentsChip(
                    space.name,
                    { choose(if (chosen) "" else space.id) },
                    selected = chosen,
                    colorArgb = colorOf(space.id),
                    emoji = space.icon.ifBlank { null },
                )
            }
        }
        if (like != null) {
            val names = (like.members - book.selfId).values.joinToString()
            Note(stringResource(R.string.sh_createflow_same_note, names))
        }
    }
}

@Composable
internal fun IconChip(
    icon: String,
    onChange: (String) -> Unit,
) {
    var picking by remember { mutableStateOf(false) }
    CentsChip(stringResource(R.string.sh_icon), { picking = true }, emoji = icon.ifBlank { null })
    if (picking) {
        EmojiPickerSheet({
            onChange(it)
            picking = false
        }, { picking = false })
    }
}
