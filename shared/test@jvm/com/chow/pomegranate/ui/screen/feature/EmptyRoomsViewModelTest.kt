package com.chow.pomegranate.ui.screen.feature

import androidx.lifecycle.viewModelScope
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.chow.pomegranate.data.local.AppDatabase
import com.chow.pomegranate.repository.*
import com.chow.pomegranate.service.academic.affairs.demo.MockAcademicAffairs
import com.chow.pomegranate.service.academic.affairs.model.Timetable
import com.chow.pomegranate.service.academic.affairs.model.TimetableCourse
import com.chow.pomegranate.service.foundation.Semester
import com.chow.pomegranate.session.LocalAccount
import com.chow.pomegranate.session.SessionState
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.builtins.ListSerializer
import java.util.concurrent.Executors
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class EmptyRoomsViewModelTest {
    private val demo = MockAcademicAffairs(0, 0)
    private val session = TimetableTestSession()
    private val storage = MemorySchoolTimetableStorage()
    private val school = SchoolTimetableRepository(demo, storage, session)
    private val semester = Semester.now()
    private val snapshots = memoryAcademicSnapshots()
    private val personal = TimetableRepository(demo, session, snapshots)
    private lateinit var weeks: AcademicWeekRepository

    private fun withModel(
        timetables: SchoolTimetableRepository = school,
        check: suspend EmptyRoomsViewModel.() -> Unit,
    ) = runBlocking {
        val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        Dispatchers.setMain(main)
        val database = Room.inMemoryDatabaseBuilder<AppDatabase>()
            .setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()
        try {
            withContext(main) {
                val preferences = AppPreferenceRepository(database)
                weeks = AcademicWeekRepository(preferences)
                val exams = PersonalExamRepository(
                    snapshots, personal, preferences, SavedExamDisplayPreferences(preferences), ExamRepository(demo), session,
                )
                val model = EmptyRoomsViewModel(timetables, session, weeks, preferences, personal, exams)
                try {
                    withTimeout(15_000) {
                        val _ = model.state.first { !it.loading }
                        model.check()
                    }
                } finally {
                    model.viewModelScope.coroutineContext[Job]?.cancelAndJoin()
                }
            }
        } finally {
            database.close()
            Dispatchers.resetMain()
            main.close()
        }
    }

    @Test
    fun personalDataFollowsAccountWeekAndLocalEdits() = withModel {
        val first = LocalAccount("demo")
        val second = LocalAccount("other")
        val data = demo.enrollment.getTimetable(semester).copy(userId = first.userId)
        val key = "personal_timetable:$semester"
        assertNull(state.value.personal)
        snapshots.save(first, key, Timetable.serializer(), data)
        val _ = state.first { it.personal?.courses == data.courses }
        weeks.set(9)
        val _ = state.first { it.week == 9 }
        val selected = data.courses.first().copy(name = "Selected", isFromSelection = true)
        snapshots.save(first, "selection_courses:$semester", ListSerializer(TimetableCourse.serializer()), listOf(selected))
        personal.setAutoGeneration(first, true)
        val _ = state.first { it.personal?.courses?.contains(selected) == true }
        personal.setAutoGeneration(first, false)
        val _ = state.first { it.personal?.courses == data.courses }
        val extra = data.courses.first().copy(name = "Audit")
        personal.setCourseAudited(first, semester, extra, true)
        val _ = state.first { it.personal?.courses?.last()?.isAudited == true }
        weeks.set(10)
        val _ = state.first { it.week == 10 }
        snapshots.save(second, key, Timetable.serializer(), data)
        session.userId.value = second.userId
        assertNull(state.first { it.owner == second && !it.loading }.personal)
        val other = data.copy(userId = second.userId, courses = listOf(extra))
        snapshots.save(second, key, Timetable.serializer(), other)
        val _ = state.first { it.personal?.courses == other.courses }
        personal.deleteSaved(second, semester)
        val _ = state.first { it.personal == null }
        session.userId.value = null
        assertNull(state.first { it.owner == null }.personal)
    }

    @Test
    fun guestImportValidatesBeforeSavingAndRefreshesRooms() {
        session.userId.value = null
        session.state.value = SessionState.Inactive
        withModel {
            assertTrue(state.value.loginRequired)
            val data = demo.enrollment.getCourseTimetable(semester)
            prepareImport({ byteArrayOf(1) }) { fail() }
            val _ = state.first { it.importError == RoomImportError.InvalidFile }
            prepareImport({ data.copy(semester = semester.previous()).exportSchoolFile() }) { fail() }
            val _ = state.first { it.importError == RoomImportError.WrongSemester }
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
            refresh()
            assertTrue(state.value.refreshing)
            assertEquals(loaded.schedules, state.value.schedules)
            val refreshed = state.first { !it.loading }
            assertFalse(refreshed.refreshing)
            assertTrue(refreshed.imported)
            assertEquals(loaded.savedAt, refreshed.savedAt)
            assertEquals(loaded.schedules, refreshed.schedules)
        }
    }

    @Test
    fun signedInImportIsOnlyReplacedByManualRefresh() = runBlocking {
        val original = demo.enrollment.getCourseTimetable(semester)
        val imported = original.copy(courses = original.courses.take(1))
        school.importTimetable(school.owner(), imported)
        withModel {
            assertTrue(state.value.imported)
            val previous = state.value
            refresh()
            assertTrue(state.value.refreshing)
            assertEquals(previous.schedules, state.value.schedules)
            val updated = state.first { !it.loading && !it.imported }
            assertFalse(updated.refreshing)
            assertEquals(original.roomSchedules(), updated.schedules)
            assertEquals(original, school.readSaved().single().timetable)
        }
    }

    @Test
    fun failedRefreshPreservesResultsAndReportsOnlyOnce() = runBlocking {
        val data = demo.enrollment.getCourseTimetable(semester)
        school.importTimetable(school.owner(), data)
        val resume = CompletableDeferred<Unit>()
        var failReads = false
        var attempts = 0
        val source = object : SchoolTimetableStorage by storage {
            override suspend fun read(owner: String): Map<String, SavedSchoolTimetable> {
                if (!failReads) return storage.read(owner)
                attempts++
                resume.await()
                error("read failed")
            }
        }
        withModel(SchoolTimetableRepository(demo, source, session)) {
            val previous = state.value
            failReads = true
            coroutineScope {
                val feedback = async(start = CoroutineStart.UNDISPATCHED) { refreshFailures.first() }
                refresh()
                refresh()
                assertTrue(state.value.refreshing)
                resume.complete(Unit)
                feedback.await()
            }
            assertEquals(1, attempts)
            assertEquals(previous, state.first { !it.loading })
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
