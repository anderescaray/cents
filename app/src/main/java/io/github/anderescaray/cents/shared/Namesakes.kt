package io.github.anderescaray.cents.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.searchKey
import io.github.anderescaray.cents.ui.components.CentsActionSheet
import io.github.anderescaray.cents.ui.components.CentsSheetAction

/** Who is or was in the space under [name] already, case and accents aside. */
internal fun Space.namesake(
    name: String,
    except: String? = null,
): String? = nameable.namesake(name, except)

internal fun Map<String, String>.namesake(
    name: String,
    except: String? = null,
): String? = entries.find { (id, other) -> id != except && other.searchKey() == name.searchKey() }?.key

/**
 * Somebody who was here under the owner's name before the owner was, and whom they have not said
 * they are. Of two phones only the last to arrive is asked: the other was nobody's double. Somebody
 * taken out counts too, unless the owner said they are one of [strangers].
 */
internal fun Space.doubleOf(
    self: String,
    strangers: Set<String> = emptySet(),
): String? {
    val name = present[self].takeIf { linked && !local.lost } ?: return null
    val arrived = local.peers.map { it.person }
    val here = present + members.filterKeys { it in gone && it !in strangers }
    return here.keys.find { id ->
        id != self && claims[self] != id && here.getValue(id).searchKey() == name.searchKey() &&
            (id !in connected || arrived.indexOf(id) < arrived.indexOf(self))
    }
}

/** Somebody who says they are an entry already here, and waits for the administrator [self]: who, and which. */
internal fun Space.claimFor(self: String): Pair<String, String>? =
    claims.entries
        .takeIf { linked && admin && !local.lost }
        ?.find { (who, entry) -> who in present && entry in members && entry != self }
        ?.toPair()

/** What two people under one name need settled, asked to whoever can answer it. */
@Composable
internal fun NamesakeQuestions(
    space: Space,
    book: SharedBook,
    vm: SharedViewModel,
    /** False while something else is open. What was put off stays put off. */
    shown: Boolean = true,
) {
    val self = book.selfId
    // Put off until the space is opened again, and never forgotten.
    var later by rememberSaveable { mutableStateOf(setOf<String>()) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    val double = space.doubleOf(self, book.settings.strangers)
    val claim = space.claimFor(self)
    if (!shown) return
    when {
        renaming -> {
            RenameForm(space, self, vm, stringResource(R.string.sh_same_tell_apart)) { renaming = false }
        }

        double != null && double !in later -> {
            AskSelf(space, self, double, vm, { renaming = true }) { later = later + double }
        }

        claim != null && claim.first !in later -> {
            AskAdministrator(space, claim, vm) { later = later + claim.first }
        }
    }
}

@Composable
private fun AskSelf(
    space: Space,
    self: String,
    double: String,
    vm: SharedViewModel,
    rename: () -> Unit,
    later: () -> Unit,
) {
    // An administrator's place is not handed over because somebody shares their name.
    val mayBe = space.local.peers.none { it.person == double && it.admin }
    val same =
        CentsSheetAction(stringResource(R.string.sh_same_me), {
            vm.perform {
                if (space.admin) same(space.id, double, self) else update(space.id) { it.claim(self, double) }
                space.id
            }
        })
    // Nobody has to change their name for somebody who is not here any more.
    val other =
        if (double in space.present) {
            CentsSheetAction(stringResource(R.string.sh_same_not_me), rename)
        } else {
            CentsSheetAction(stringResource(R.string.sh_same_no), {
                vm.perform {
                    configure { it.copy(strangers = it.strangers + double) }
                    space.id
                }
            })
        }
    CentsActionSheet(
        title = stringResource(R.string.sh_same_title, space.members.getValue(double)),
        message = stringResource(if (mayBe) R.string.sh_same_me_ask else R.string.sh_same_tell_apart),
        actions = if (mayBe) listOf(same, other) else listOf(other),
        cancelLabel = stringResource(R.string.sh_same_later),
        onDismiss = later,
    )
}

@Composable
private fun AskAdministrator(
    space: Space,
    claim: Pair<String, String>,
    vm: SharedViewModel,
    later: () -> Unit,
) {
    val (who, entry) = claim
    CentsActionSheet(
        title = stringResource(R.string.sh_same_claim_title, space.present.getValue(who)),
        message = stringResource(R.string.sh_same_claim_note, space.members.getValue(entry)),
        actions =
            listOf(
                CentsSheetAction(stringResource(R.string.sh_same_yes), {
                    vm.perform {
                        same(space.id, entry, who)
                        space.id
                    }
                }),
                CentsSheetAction(stringResource(R.string.sh_same_no), {
                    vm.change(space) { it.copy(claims = it.claims - who) }
                }),
            ),
        cancelLabel = stringResource(R.string.sh_same_later),
        onDismiss = later,
    )
}

/** A name being added that somebody here has already. [other] leaves it to be told apart. */
@Composable
internal fun AlreadyHere(
    name: String,
    same: () -> Unit,
    other: () -> Unit,
    cancel: (() -> Unit)? = null,
    close: () -> Unit,
) = CentsActionSheet(
    title = stringResource(R.string.sh_same_title, name),
    message = stringResource(R.string.sh_same_add_ask),
    actions =
        listOf(
            CentsSheetAction(stringResource(R.string.sh_same_yes), {
                close()
                same()
            }),
            CentsSheetAction(stringResource(R.string.sh_same_no), {
                close()
                other()
            }),
        ),
    cancelLabel = stringResource(R.string.action_cancel),
    onDismiss = {
        close()
        cancel?.invoke()
    },
)
