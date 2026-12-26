package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.AnnotatedString
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.ButtonStyle
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsCard
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.screenMargin
import io.github.anderescaray.cents.ui.components.tappable
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme

/** Whether somebody can be sent a link to this space from this phone. */
internal fun Space.invites(vm: SharedViewModel): Boolean = vm.configured && !local.lost && !direct

/** Who is in the space, a way to bring in one more, and whether it is up to date. */
@Composable
internal fun SpacePeople(
    space: Space,
    book: SharedBook,
    vm: SharedViewModel,
    unreachable: Boolean,
) {
    var members by rememberSaveable { mutableStateOf(false) }
    var inviting by rememberSaveable { mutableStateOf(false) }
    val invites = space.invites(vm)
    FlowRow(
        Modifier.screenMargin().fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingM),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        AvatarStack(
            space.members,
            Modifier.tappable({ members = true }, label = stringResource(R.string.sh_members)),
        )
        if (!space.direct) {
            CentsChip(
                stringResource(if (invites) R.string.sh_invite else R.string.sh_detail_add_people),
                { if (invites) inviting = true else members = true },
                iconRes = R.drawable.ic_shared_invite,
            )
        }
        SyncLine(space, unreachable) { vm.retry(space) }
    }
    if (members) MembersSheet(space, book, vm) { members = false }
    if (inviting) InviteSheet(space, vm) { inviting = false }
}

/**
 * What the owner has put into this space and what of it was theirs. Under what is pending and
 * apart from it: payments between people are in neither, so the two do not add up to it.
 */
@Composable
internal fun SpaceSoFar(
    space: Space,
    self: String,
) {
    val figures = remember(space, self) { space.figures(self) }
    Halves(
        first = { SoFar(stringResource(R.string.sh_detail_have_paid), displayEuros(figures.paid)) },
        second = { SoFar(stringResource(R.string.sh_detail_your_share), displayEuros(figures.share)) },
        modifier = Modifier.padding(horizontal = CentsDimens.screenMargin + CentsDimens.spacingL).fillMaxWidth(),
    )
}

@Composable
private fun SoFar(
    label: String,
    amount: String,
) {
    Column(Modifier.clearAndSetSemantics { contentDescription = "$label $amount" }) {
        Note(label)
        WholeAmount(AnnotatedString(amount), CentsTheme.typography.headline, CentsTheme.colors.label)
    }
}

/** The pages. As chips that scroll where their names would not fit side by side. */
@Composable
internal fun PageSelector(
    space: Space,
    page: SpacePage,
    turn: (SpacePage) -> Unit,
) {
    // Beside a joint account, which has its own purchases, the others are the ones between people.
    val pages = space.pages
    val split = space.household.accounts.isNotEmpty()
    val labels = pages.map { if (split && it == SpacePage.EXPENSES) R.string.sh_detail_page_split else it.label }
    if (crowded(pages.size)) {
        Choices {
            // The margin scrolls with them, so that the last one can be seen to go on.
            Column(Modifier.padding(start = CentsDimens.spacingS)) {}
            pages.forEachIndexed { index, each ->
                CentsChip(stringResource(labels[index]), { turn(each) }, selected = each == page)
            }
            Column(Modifier.padding(end = CentsDimens.spacingS)) {}
        }
    } else {
        Column(Modifier.screenMargin()) {
            Options(labels, pages.indexOf(page)) { turn(pages[it]) }
        }
    }
}

/** A space with no expenses yet: first somebody to share them with, and then the first one. */
@Composable
internal fun EmptySpace(
    space: Space,
    book: SharedBook,
    vm: SharedViewModel,
    addModifier: Modifier,
    add: () -> Unit,
) {
    var members by rememberSaveable { mutableStateOf(false) }
    var inviting by rememberSaveable { mutableStateOf(false) }
    val alone = space.members.size < 2
    CentsCard(Modifier.screenMargin()) {
        Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingM)) {
            Heading(stringResource(if (alone) R.string.sh_detail_alone_title else R.string.sh_detail_empty_title))
            if (alone) {
                Text(
                    stringResource(R.string.sh_detail_alone),
                    style = CentsTheme.typography.subhead,
                    color = CentsTheme.colors.secondaryLabel,
                )
            }
            if (alone) {
                CentsButton(stringResource(R.string.sh_detail_add_people), { members = true })
                if (space.invites(vm)) {
                    CentsButton(
                        stringResource(R.string.sh_invite),
                        { inviting = true },
                        style = ButtonStyle.TINTED,
                    )
                }
            } else {
                CentsButton(stringResource(R.string.sh_expense), add, addModifier)
            }
        }
    }
    if (members) MembersSheet(space, book, vm) { members = false }
    if (inviting) InviteSheet(space, vm) { inviting = false }
}
