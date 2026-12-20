package com.flexnote.core.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.flexnote.core.data.preferences.StylusPreferencesRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class StylusPreferencesRobolectricTest {

    @Test
    fun scribbleToEraseDefaultsOnAndPersistsWhenToggled() = runBlocking {
        val repository = StylusPreferencesRepository(ApplicationProvider.getApplicationContext<Context>())
        val initial = repository.config.first()
        assertTrue(initial.scribbleToErase)

        repository.updateConfig(initial.copy(scribbleToErase = false))
        assertFalse(repository.config.first().scribbleToErase)

        repository.updateConfig(repository.config.first().copy(scribbleToErase = true))
        assertTrue(repository.config.first().scribbleToErase)
    }
}
