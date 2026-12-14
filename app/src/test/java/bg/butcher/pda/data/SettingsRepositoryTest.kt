package bg.butcher.pda.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val dataStore by lazy {
        PreferenceDataStoreFactory.create(scope = scope) { folder.newFile("settings.preferences_pb").also { it.delete() } }
    }
    private val repository by lazy { SettingsRepository(dataStore) }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun paperWidth_defaultsToTheWidestLabel() = runTest {
        assertEquals(78, repository.settings.first().paperWidthMm)
    }

    @Test
    fun paperWidth_isSavedWithTheOtherSettings() = runTest {
        val settings = PdaSettings(
            "https://erp.example.bg/", "key:secret", paperWidthMm = 58, labelHeightMm = 35, PaperType.CONTINUOUS,
        )

        repository.update(settings)

        assertEquals(settings, repository.settings.first())
    }

    @Test
    fun paperWidth_tooWideForALabelFallsBackToTheWidest() = runTest {
        dataStore.edit { it[intPreferencesKey("paper_width_mm")] = 80 }

        assertEquals(78, repository.settings.first().paperWidthMm)

        dataStore.edit { it[stringPreferencesKey("paper_type")] = PaperType.CONTINUOUS.name }

        assertEquals(80, repository.settings.first().paperWidthMm)
    }

    @Test
    fun paperType_defaultsToLabelsAndIgnoresUnknownValues() = runTest {
        assertEquals(PaperType.LABELS, repository.settings.first().paperType)

        dataStore.edit { it[stringPreferencesKey("paper_type")] = "FANFOLD" }

        assertEquals(PaperType.LABELS, repository.settings.first().paperType)
    }

    @Test
    fun labelHeight_tooShortForARollFallsBackToTheDefault() = runTest {
        dataStore.edit {
            it[stringPreferencesKey("paper_type")] = PaperType.CONTINUOUS.name
            it[intPreferencesKey("label_height_mm")] = 30
        }

        assertEquals(DEFAULT_LABEL_HEIGHT_MM, repository.settings.first().labelHeightMm)
    }

    @Test
    fun labelHeight_defaultsTo40mmAndIgnoresOutOfRangeValues() = runTest {
        assertEquals(DEFAULT_LABEL_HEIGHT_MM, repository.settings.first().labelHeightMm)

        dataStore.edit { it[intPreferencesKey("label_height_mm")] = 5 }

        assertEquals(DEFAULT_LABEL_HEIGHT_MM, repository.settings.first().labelHeightMm)
    }
}
