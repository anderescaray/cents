package io.github.anderescaray.cents.shared

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.ButtonStyle
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsCard
import io.github.anderescaray.cents.ui.components.CentsLargeTitleScaffold
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.IconBadge
import io.github.anderescaray.cents.ui.components.SettingsButton
import io.github.anderescaray.cents.ui.components.cardSurface
import io.github.anderescaray.cents.ui.components.screenMargin
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme

/** Every space and person, under the one figure that says what is pending with all of them. */
@Composable
internal fun SharedHome(
    book: SharedBook,
    vm: SharedViewModel,
    at: SharedPlace,
    settings: () -> Unit,
) {
    var addingPerson by rememberSaveable { mutableStateOf(false) }
    var breakdown by rememberSaveable { mutableStateOf(false) }
    var archived by rememberSaveable { mutableStateOf(false) }
    var menu by rememberSaveable { mutableStateOf<String?>(null) }
    val unreachable by vm.unreachable.collectAsStateWithLifecycle()
    val spaces = remember(book) { book.spaceList() }
    val people = remember(book) { book.contacts().isNotEmpty() }
    val fade = rememberPageAlpha(at.people)
    val open: (String) -> Unit = { at.space = it }
    CentsLargeTitleScaffold(
        title = stringResource(R.string.sh_shared),
        listState = at.list,
        bottomPadding = CentsDimens.sectionSpacing,
        trailing = {
            if (at.people) {
                NewButton(R.string.sh_overview_person, R.string.sh_add_person) { addingPerson = true }
            } else {
                NewButton(R.string.sh_overview_space, R.string.sh_createflow_create) { at.create() }
            }
            SettingsButton(onClick = settings)
        },
    ) {
        if (people || spaces.all.isNotEmpty()) {
            item("pending") {
                val pending = book.totals.pending
                PendingSummary(pending, Modifier.screenMargin(), { breakdown = true }.takeUnless { pending.settled })
            }
        }
        item("chooser") {
            Column(Modifier.screenMargin()) {
                Options(listOf(R.string.sh_spaces, R.string.sh_people), if (at.people) 1 else 0) {
                    at.people = it == 1
                }
            }
        }
        val faded = Modifier.graphicsLayer { alpha = fade.value }
        if (at.people) {
            item("contacts") {
                Column(faded) { Contacts(book, vm, addingPerson, { addingPerson = it }, at.person, open) }
            }
        } else {
            if (spaces.all.isEmpty()) {
                item("start") { Column(faded) { NoSpaces(people, vm.configured, at) } }
            }
            spaceCards(spaces, faded) { space ->
                SpaceCard(space, book.selfId, space.id in unreachable, { menu = space.id }) { open(space.id) }
            }
            organising(book, spaces, vm, faded) { archived = true }
        }
    }
    if (breakdown) PendingSheet(book, open, { at.show(it) }) { breakdown = false }
    if (archived) ArchivedSheet(book, spaces.archived, open) { archived = false }
    book.spaces[menu]?.let { SpaceMenu(it, vm, { open(it.id) }) { menu = null } }
}

private fun LazyListScope.spaceCards(
    spaces: SpaceList,
    modifier: Modifier,
    card: @Composable (Space) -> Unit,
) {
    fun cards(list: List<Space>) =
        items(list, key = { "space/${it.id}" }, contentType = { "space" }) { space ->
            Column(sharedPlacement().then(modifier)) { card(space) }
        }
    // Said only when there is something to tell apart.
    val grouped = spaces.pinned.isNotEmpty() && spaces.others.isNotEmpty()
    if (grouped) item("pinnedTitle") { GroupTitle(R.string.sh_overview_pinned, modifier) }
    cards(spaces.pinned)
    if (grouped) item("othersTitle") { GroupTitle(R.string.sh_overview_others, modifier) }
    cards(spaces.others)
}

/** What the list itself can be told, after the spaces and out of their way. */
private fun LazyListScope.organising(
    book: SharedBook,
    spaces: SpaceList,
    vm: SharedViewModel,
    modifier: Modifier,
    openArchived: () -> Unit,
) {
    if (spaces.archived.isNotEmpty()) {
        item("archived") {
            CentsListSection(modifier) {
                SharedRow(
                    stringResource(R.string.sh_overview_archived, spaces.archived.size),
                    leading = { IconBadge(R.drawable.ic_shared_archive, CentsTheme.colors.secondaryLabel) },
                    showChevron = true,
                    showSeparator = false,
                    onClick = openArchived,
                )
            }
        }
    }
    if (spaces.active.size > 1) {
        item("order") { Column(modifier) { OrderChips(spaces.active, book.settings.byActivity, vm) } }
    }
    if (spaces.all.any { it.linked }) {
        item("recovery") { Column(modifier.screenMargin()) { RecoveryChip(vm, book) } }
    }
}

@Composable
private fun GroupTitle(
    title: Int,
    modifier: Modifier,
) = Text(
    stringResource(title),
    modifier.padding(horizontal = CentsDimens.screenMargin + CentsDimens.spacingXs).semantics { heading() },
    style = CentsTheme.typography.headline,
    color = CentsTheme.colors.label,
)

/**
 * No spaces: what they are for, for whoever has shared nothing yet. Whoever only keeps accounts
 * with people is missing nothing, so for them it is one line and the way to those people.
 */
@Composable
private fun NoSpaces(
    people: Boolean,
    invites: Boolean,
    at: SharedPlace,
) {
    CentsCard(Modifier.screenMargin()) {
        Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingM)) {
            Heading(stringResource(if (people) R.string.sh_overview_only_people_title else R.string.sh_start_title))
            if (!people) {
                Text(
                    stringResource(R.string.sh_overview_welcome),
                    style = CentsTheme.typography.subhead,
                    color = CentsTheme.colors.secondaryLabel,
                )
            }
            if (people) {
                CentsButton(
                    stringResource(R.string.sh_overview_see_people),
                    { at.people = true },
                    style = ButtonStyle.TINTED,
                )
            } else {
                CentsButton(stringResource(R.string.sh_createflow_create), { at.create() })
                // Without a service there is nobody to be invited by.
                if (invites) TextLink(stringResource(R.string.sh_overview_join), { at.join() })
            }
        }
    }
}

/** Says what it makes: the capsule's own plus, a few centimetres below, makes something else. */
@Composable
private fun NewButton(
    word: Int,
    spoken: Int,
    onClick: () -> Unit,
) {
    val label = stringResource(spoken)
    // With large letters the word would push the title out of the bar, and its icon takes its place.
    val large = LocalDensity.current.fontScale > LARGE_FONT
    Row(
        Modifier
            .minimumInteractiveComponentSize()
            .cardSurface(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .clearAndSetSemantics { contentDescription = label }
            .heightIn(min = 42.dp)
            .padding(start = CentsDimens.spacingM, end = if (large) CentsDimens.spacingM else CentsDimens.spacingL),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingXs),
    ) {
        val tint = CentsTheme.colors.accentText
        Icon(painterResource(R.drawable.ic_plus), null, Modifier.size(16.dp), tint)
        if (large) {
            val icon =
                if (word ==
                    R.string.sh_overview_person
                ) {
                    R.drawable.ic_shared_person
                } else {
                    R.drawable.ic_shared_trip
                }
            Icon(painterResource(icon), null, Modifier.size(20.dp), tint)
        } else {
            Text(stringResource(word), style = CentsTheme.typography.subhead, color = tint, maxLines = 1)
        }
    }
}

private const val LARGE_FONT = 1.3f
