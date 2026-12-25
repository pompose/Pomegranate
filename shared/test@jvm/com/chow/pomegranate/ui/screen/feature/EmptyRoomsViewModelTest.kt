package com.chow.pomegranate.ui.screen.feature

import androidx.lifecycle.viewModelScope
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.chow.pomegranate.data.local.AppDatabase
import com.chow.pomegranate.repository.*
import com.chow.pomegranate.service.academic.affairs.demo.MockAcademicAffairs
import com.chow.pomegranate.service.foundation.Semester
import com.chow.pomegranate.session.SessionState
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import java.util.concurrent.Executors
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class EmptyRoomsViewModelTest {
    private val demo = MockAcademicAffairs(0, 0)
    private val session = TimetableTestSession()
    private val storage = MemorySchoolTimetableStorage()
    private val school = SchoolTimetableRepository(demo, storage, session)
    private val semester = Semester.now()

    private fun withModel(check: suspend EmptyRoomsViewModel.() -> Unit) = runBlocking {
        val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        Dispatchers.setMain(main)
        val database = Room.inMemoryDatabaseBuilder<AppDatabase>()
            .setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()
        try {
            withContext(main) {
                val preferences = AppPreferenceRepository(database)
                val model = EmptyRoomsViewModel(school, session, AcademicWeekRepository(preferences), preferences)
                try {
                    withTimeout(15_000) {
                        model.state.first { !it.loading }
                        model.check()
                    }
                } finally {
                    model.viewModelScope.cancel()
                }
            }
        } finally {
            database.close()
            Dispatchers.resetMain()
            main.close()
        }
    }

    @Test
    fun guestImportValidatesBeforeSavingAndRefreshesRooms() {
        session.userId.value = null
        session.state.value = SessionState.Inactive
        withModel {
            assertTrue(state.value.loginRequired)
            val data = demo.enrollment.getCourseTimetable(semester)
            prepareImport({ byteArrayOf(1) }) { fail() }
            state.first { it.importError == RoomImportError.InvalidFile }
            prepareImport({ data.copy(semester = semester.previous()).exportSchoolFile() }) { fail() }
            state.first { it.importError == RoomImportError.WrongSemester }
            val ready = CompletableDeferred<Unit>()
            prepareImport({ data.exportSchoolFile() }) { ready.complete(Unit) }
            ready.await()
            assertEquals(data, preview)
            assertTrue(school.readSaved().isEmpty())
            confirmImport()
            val loaded = state.first { it.imported && !it.loading }
            assertEquals(data.roomSchedules(), loaded.schedules)
            assertTrue(loaded.schedules.isNotEmpty())
            assertEquals(school.readSaved().single().savedAt, loaded.savedAt)
            assertFalse(loaded.loginRequired)
        }
    }

    @Test
    fun signedInImportIsOnlyReplacedByManualRefresh() = runBlocking {
        val original = demo.enrollment.getCourseTimetable(semester)
        val imported = original.copy(courses = original.courses.take(1))
        school.importTimetable(school.owner(), imported)
        withModel {
            assertTrue(state.value.imported)
            refresh()
            val updated = state.first { !it.loading && !it.imported }
            assertEquals(original.roomSchedules(), updated.schedules)
            assertEquals(original, school.readSaved().single().timetable)
        }
    }

    @Test
    fun recentDiskCacheStillSyncsOnceAndIsSharedWithSchoolTimetable() = runBlocking {
        val original = demo.enrollment.getCourseTimetable(semester)
        val old = original.copy(courses = original.courses.take(1))
        storage.write(school.owner(), mapOf(semester.toString() to SavedSchoolTimetable(old, kotlin.time.Clock.System.now().toEpochMilliseconds())))
        withModel {
            assertEquals(original.roomSchedules(), state.value.schedules)
            assertEquals(original, school.get(semester))
            assertEquals(school.readSaved().single().savedAt, state.value.savedAt)
        }
    }
}
