package com.nuvio.tv.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.domain.model.UserProfile
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The yes to "smoother films?": what it writes, and to whom. */
class FilmRateYesTest {
    private class MemoryStore(start: Preferences) : DataStore<Preferences> {
        override val data = MutableStateFlow(start)
        private val mutex = Mutex()
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            mutex.withLock { transform(data.value).also { data.value = it } }
    }

    private val mode = stringPreferencesKey("frame_rate_matching_mode")
    private val filmsOnly = booleanPreferencesKey("asafnuvio_afr_films_only")

    @Test
    fun `a yes reaches every opened profile that has not chosen`() = runBlocking {
        val opened = MemoryStore(preferencesOf(PlayerSettingsUpkeep.newHereKey to true))
        val chose = MemoryStore(preferencesOf(mode to "OFF"))
        val neverOpened = MemoryStore(preferencesOf())
        val manager = mockk<ProfileManager>()
        every { manager.activeProfileId } returns MutableStateFlow(1)
        every { manager.profiles } returns MutableStateFlow((1..3).map { UserProfile(it, "$it", "#000000") })
        val factory = mockk<ProfileDataStoreFactory>()
        listOf(opened, chose, neverOpened).forEachIndexed { i, store -> every { factory.get(i + 1, "player_settings") } returns store }
        val settings = PlayerSettingsDataStore(factory, manager, mockk(relaxed = true))
        try {
            assertFalse(settings.hasOwnFrameRateChoice())
            settings.matchFilmRateWhereUnset()

            assertEquals("START_STOP", opened.data.value[mode])
            assertTrue(settings.playerSettings.first().afrFilmsOnly)
            assertEquals(FrameRateMatchingMode.START_STOP, settings.playerSettings.first().frameRateMatchingMode)
            assertTrue("still a new viewer", PlayerSettingsUpkeep.isNew(opened.data.value))
            assertEquals("OFF", chose.data.value[mode])
            assertEquals(null, neverOpened.data.value[mode])

            // The viewer's own choice in Settings covers live channels too, and is a choice.
            settings.setFrameRateMatchingMode(FrameRateMatchingMode.START)
            assertEquals(null, opened.data.value[filmsOnly])
            assertFalse(PlayerSettingsUpkeep.isNew(opened.data.value))
        } finally {
            val scopeField = PlayerSettingsDataStore::class.java.getDeclaredField("ioScope").apply { isAccessible = true }
            (scopeField.get(settings) as CoroutineScope).cancel()
        }
    }
}
