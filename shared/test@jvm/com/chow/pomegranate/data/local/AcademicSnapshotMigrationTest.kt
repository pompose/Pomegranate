package com.chow.pomegranate.data.local

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.chow.pomegranate.repository.AcademicSnapshotRepository
import com.chow.pomegranate.repository.TimetableRepository
import com.chow.pomegranate.repository.TimetableTestSession
import com.chow.pomegranate.service.academic.affairs.demo.MockAcademicAffairs
import com.chow.pomegranate.service.academic.affairs.model.Timetable
import com.chow.pomegranate.service.foundation.Semester
import com.chow.pomegranate.session.LocalAccount
import com.chow.pomegranate.session.SessionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.serializer
import java.nio.file.Files
import kotlin.io.path.deleteIfExists
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AcademicSnapshotMigrationTest {
    @Test
    fun previousDemoSchedulesDoNotHideManualExamsOrAffectRealAccounts() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<AppDatabase>()
            .setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()
        try {
            val dao = db.academicSnapshotDao()
            val snapshots = AcademicSnapshotRepository(dao)
            val demo = LocalAccount("same-id", isDemo = true)
            val real = demo.copy(isDemo = false)
            val term = Semester.now()
            val serializer = String.serializer()
            suspend fun old(key: String, demoMode: Boolean) {
                dao.save(AcademicSnapshotEntity(demo.userId, key, demoMode, "\"old\"", 1L))
            }
            for (prefix in listOf("exam:", "personal_timetable:", "campus_calendar:")) {
                val key = "$prefix$term"
                old(key, true)
                old(key, false)
                assertNull(snapshots.read(demo, key, serializer))
                assertNull(snapshots.observe(demo, key, serializer).first())
                assertEquals(emptyList(), snapshots.observeSemesters(demo, prefix).first())
                snapshots.save(demo, key, serializer, "new")
                assertEquals("new", snapshots.observeSnapshot(demo, key, serializer).first()?.value)
                assertEquals(listOf(term), snapshots.observeSemesters(demo, prefix).first())
                snapshots.delete(demo, key)
                assertNull(snapshots.read(demo, key, serializer))
                assertEquals("old", snapshots.read(real, key, serializer))
            }
            for (key in listOf("exam_manual:$term", "exam_import:$term", "selection_courses:$term")) {
                old(key, true)
                assertEquals("old", snapshots.read(demo, key, serializer))
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun migrationConcurrentWritesAndRemovalRollbackSurviveReopening() = runBlocking {
        val directory = Files.createTempDirectory("room-reopen-").toFile()
        try {
            verifyDatabaseReopens("$directory/pomegranate.db", platformSQLiteDriver())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun upgradesExistingDataAndKeepsSavedSemestersIsolatedAfterReopening() = runBlocking {
        val file = Files.createTempFile("academic-snapshots-", ".db")
        val driver = BundledSQLiteDriver()
        try {
            driver.createVersionOneDatabase(file.toString())
            suspend fun withDatabase(block: suspend (AppDatabase) -> Unit) {
                val db = Room.databaseBuilder<AppDatabase>(file.toString())
                    .setDriver(driver).setQueryCoroutineContext(Dispatchers.IO).build()
                try {
                    block(db)
                } finally {
                    db.close()
                }
            }

            val owner = LocalAccount("saved-user")
            val previous = Semester.now().previous()
            val timetable = MockAcademicAffairs(0, 0).enrollment.getTimetable(previous).copy(userId = owner.userId)
            val demo = owner.copy(isDemo = true)
            val session = TimetableTestSession().apply {
                userId.value = owner.userId
                state.value = SessionState.Inactive
            }
            withDatabase { db ->
                assertEquals("kept", db.preferenceDao().value("existing-preference"))
                assertEquals(owner.userId, db.userDao().activeUser()?.userId)
                val snapshots = AcademicSnapshotRepository(db.academicSnapshotDao())
                snapshots.save(owner, "personal_timetable:$previous", Timetable.serializer(), timetable)
                snapshots.save(demo, "personal_timetable:$previous", Timetable.serializer(), timetable)
            }
            withDatabase { db ->
                val repository = TimetableRepository(MockAcademicAffairs(0, 0), session, AcademicSnapshotRepository(db.academicSnapshotDao()))
                assertEquals(listOf(previous), repository.observeSavedSemesters(owner).first())
                assertEquals(timetable, repository.readSaved(owner, previous))
                assertNull(repository.readSaved(owner, previous.next()))
                assertNull(repository.readSaved(LocalAccount("another-user"), previous))
                repository.deleteSaved(owner, previous)
                assertEquals(emptyList(), repository.observeSavedSemesters(owner).first())
                assertEquals(timetable, repository.readSaved(demo, previous))
                db.userDao().removeAccount(owner.userId)
                assertNull(db.userDao().activeUser())
            }
        } finally {
            file.deleteIfExists()
        }
    }
}
