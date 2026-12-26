package io.github.anderescaray.cents.shared

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.ui.LocalSharingNavigation
import io.github.anderescaray.cents.ui.SharingNavigation
import io.github.anderescaray.cents.ui.theme.CentsTheme
import org.robolectric.RuntimeEnvironment

/** Shared on screen, and what is looked for in it by what it says, seen or spoken. */
internal class SharedOverviewRig(
    private val rule: ComposeContentTestRule,
    private val language: String,
) {
    val data = SharedOnboardingRig()
    var movements = 0
        private set
    var activations = 0
        private set

    fun show(request: SharedRequest? = null) = show { request }

    fun show(request: () -> SharedRequest?) {
        rule.setContent {
            val nav = SharingNavigation(available = true, newMovement = { movements++ })
            CompositionLocalProvider(LocalSharingNavigation provides nav) {
                CentsTheme {
                    val book by data.vm.book.collectAsStateWithLifecycle()
                    SharedContent(book, data.vm, { activations++ }, {}, request())
                }
            }
        }
        rule.waitUntil(WAIT) { data.vm.book.value != null }
        rule.waitForIdle()
    }

    fun text(
        id: Int,
        vararg args: Any,
    ): String = RuntimeEnvironment.getApplication().getString(id, *args)

    fun plural(
        id: Int,
        count: Int,
    ): String = RuntimeEnvironment.getApplication().resources.getQuantityString(id, count, count)

    /** Whole euros, as this language writes them. */
    fun euros(whole: Int): String = if (language == "es") "$whole,00 €" else "€$whole.00"

    fun shown(words: String): Int = rule.onAllNodes(says(words)).fetchSemanticsNodes().size

    fun await(words: String) = rule.waitUntil(WAIT) { shown(words) > 0 }

    fun tap(words: String) {
        await(words)
        rule.onAllNodes(says(words)).onFirst().performClick()
        rule.waitForIdle()
    }

    fun reach(words: String) {
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(says(words))
        rule.waitForIdle()
    }

    private fun says(words: String) =
        SemanticsMatcher("says “$words”") { node ->
            val config = node.config
            val texts =
                config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
                    config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
            texts.any { words in it.replace('\u00a0', ' ').replace('\u202f', ' ') }
        }

    private companion object {
        const val WAIT = 5_000L
    }
}
