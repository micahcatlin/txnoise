package io.github.micahcatlin.txnoise.data

import android.app.Application
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.test.core.app.ApplicationProvider
import io.github.micahcatlin.txnoise.audio.ModulationSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AudioSettingsRepositoryTest {

    private lateinit var context: Application
    private lateinit var repository: AudioSettingsRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, "datastore").deleteRecursively()
        repository = AudioSettingsRepository(context)
    }

    @Test
    fun savesAndRestoresAllSevenFaders() = runTest {
        val gains = floatArrayOf(1f, 2f, 3f, 4f, 5f, 6f, -9f)
        repository.saveFaderGains(gains)
        assertEquals(gains.toList(), repository.audioSettingsFlow.first().faderGains.toList())
    }

    @Test
    fun readsBand7FromLegacyKeyAndRemovesItOnSave() = runTest {
        val legacyKey = floatPreferencesKey("fader_46")
        context.dataStore.edit { it[legacyKey] = -7f }

        assertEquals(-7f, repository.audioSettingsFlow.first().faderGains[6])

        repository.saveFaderGains(floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 5f))
        assertEquals(5f, repository.audioSettingsFlow.first().faderGains[6])
        assertNull(context.dataStore.data.first()[legacyKey])
    }

    @Test
    fun modulationDefaultsThenSavesAndRestores() = runTest {
        assertEquals(ModulationSettings(), repository.audioSettingsFlow.first().modulation)

        val settings = ModulationSettings(enabled = true, depthDb = 5.5f, periodSeconds = 33f).withBand(2, false)
        repository.saveModulation(settings)
        assertEquals(settings, repository.audioSettingsFlow.first().modulation)
    }
}
