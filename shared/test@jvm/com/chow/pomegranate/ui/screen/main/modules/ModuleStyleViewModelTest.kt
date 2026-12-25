package com.chow.pomegranate.ui.screen.main.modules

import androidx.lifecycle.viewModelScope
import androidx.room3.Room
import com.chow.pomegranate.data.local.AppDatabase
import com.chow.pomegranate.data.local.PreferenceKeys
import com.chow.pomegranate.data.local.openDatabase
import com.chow.pomegranate.repository.AppPreferenceRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class ModuleStyleViewModelTest {
    @Test
    fun recreatedCollectorStartsWithSavedStyle() = runTest {
        val database = Room.inMemoryDatabaseBuilder<AppDatabase>().openDatabase()
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val preferences = AppPreferenceRepository(database)
            preferences.set(PreferenceKeys.MODULE_STYLE, ModuleStyle.Classic2025.id)
            val model = ModuleStyleViewModel(preferences)
            try {
                assertNull(model.style.value)
                assertEquals(ModuleStyle.Classic2025, model.style.first { it != null })
                assertEquals(ModuleStyle.Classic2025, model.style.first())

                preferences.set(PreferenceKeys.MODULE_STYLE, ModuleStyle.Index.id)
                model.style.first { it == ModuleStyle.Index }
                assertEquals(ModuleStyle.Index, model.style.first())
            } finally {
                model.viewModelScope.coroutineContext[Job]?.cancelAndJoin()
            }
        } finally {
            Dispatchers.resetMain()
            database.close()
        }
    }
}
