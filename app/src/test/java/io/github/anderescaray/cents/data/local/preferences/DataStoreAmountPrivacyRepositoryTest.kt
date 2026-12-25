package io.github.anderescaray.cents.data.local.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** Whether displayed money figures are hidden, stored in a real DataStore file. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class DataStoreAmountPrivacyRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `defaults to visible before any choice is stored`() =
        runTest {
            val hidden = DataStoreAmountPrivacyRepository(store(file())).observeHidden().first()

            assertFalse(hidden)
        }

    @Test
    fun `setHidden persists both hidden and visible states`() =
        runTest {
            val repository = DataStoreAmountPrivacyRepository(store(file()))

            repository.setHidden(true)
            assertTrue(repository.observeHidden().first())

            repository.setHidden(false)
            assertFalse(repository.observeHidden().first())
        }

    @Test
    fun `toggle flips between hidden and visible`() =
        runTest {
            val repository = DataStoreAmountPrivacyRepository(store(file()))

            repository.toggle()
            assertTrue(repository.observeHidden().first())

            repository.toggle()
            assertFalse(repository.observeHidden().first())
        }

    private fun file(): File = File(folder.newFolder(), "cents.preferences_pb")

    private fun TestScope.store(file: File): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            scope = CoroutineScope(coroutineContext + Job()),
            produceFile = { file },
        )
}
