package io.github.anderescaray.cents.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.screenMargin

/** What has been typed so far, which a turned phone or a step back must not lose. */
internal class SharedOnboardingDraft(
    val id: String,
    name: MutableState<String>,
    self: MutableState<String>,
    icon: MutableState<String>,
    like: MutableState<String>,
) {
    var name by name
    var self by self
    var icon by icon

    /** The space whose people are used again. */
    var like by like
}

@Composable
internal fun rememberSpaceDraft(
    book: SharedBook,
    like: Space?,
): SharedOnboardingDraft {
    // Made once, so that creating the same draft twice is creating it once.
    val id = rememberSaveable { newId() }
    val name = rememberSaveable { mutableStateOf("") }
    val self = rememberSaveable { mutableStateOf(book.knownName()) }
    val icon = rememberSaveable { mutableStateOf("") }
    val people = rememberSaveable { mutableStateOf(like?.id.orEmpty()) }
    return remember { SharedOnboardingDraft(id, name, self, icon, people) }
}

/** The name the owner goes by in spaces. Two people's debts have a placeholder for it, not a name. */
private fun SharedBook.knownName(): String =
    settings.name.ifBlank {
        spaces.values
            .filterNot { it.direct }
            .firstNotNullOfOrNull { it.members[selfId] }
            .orEmpty()
    }

@Composable
internal fun SelfField(draft: SharedOnboardingDraft) =
    LabelledField(
        stringResource(R.string.sh_createflow_self),
        draft.self,
        { draft.self = it },
        Modifier.screenMargin(),
    )
