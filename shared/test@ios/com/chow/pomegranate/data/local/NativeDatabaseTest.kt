package com.chow.pomegranate.data.local

import androidx.room3.Room
import androidx.sqlite.driver.NativeSQLiteDriver
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.runBlocking
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

@OptIn(ExperimentalForeignApi::class)
class NativeDatabaseTest {
    @Test
    fun migrationConcurrentWritesAndRemovalRollbackSurviveReopening() = runBlocking {
        val directory = NSTemporaryDirectory() + "/" + NSUUID().UUIDString
        check(NSFileManager.defaultManager.createDirectoryAtPath(directory, true, null, null))
        try {
            verifyDatabaseReopens("$directory/pomegranate.db", platformSQLiteDriver())
        } finally {
            NSFileManager.defaultManager.removeItemAtPath(directory, null)
        }
    }

    @Test
    fun systemSQLiteKeepsExistingRowsAndPersistsRoomWrites() = runBlocking {
        val directory = NSTemporaryDirectory() + "/" + NSUUID().UUIDString
        val files = NSFileManager.defaultManager
        check(files.createDirectoryAtPath(directory, true, null, null))
        val path = "$directory/pomegranate.db"
        try {
            val driver = assertIs<NativeSQLiteDriver>(platformSQLiteDriver())
            driver.createVersionOneDatabase(path)
            val snapshot = AcademicSnapshotEntity("saved-user", "timetable", false, "课表", 123L)
            val first = Room.databaseBuilder<AppDatabase>(path).openDatabase()
            try {
                assertEquals("kept", first.preferenceDao().value("existing-preference"))
                assertEquals("saved-user", first.userDao().activeUser()?.userId)
                first.preferenceDao().put(AppPreferenceEntity("existing-preference", "更新"))
                first.academicSnapshotDao().save(snapshot)
            } finally {
                first.close()
            }
            val reopened = Room.databaseBuilder<AppDatabase>(path).openDatabase()
            try {
                assertEquals("更新", reopened.preferenceDao().value("existing-preference"))
                assertEquals(snapshot, reopened.academicSnapshotDao().get("saved-user", "timetable", false))
                reopened.userDao().removeAccount("saved-user")
                assertNull(reopened.academicSnapshotDao().get("saved-user", "timetable", false))
            } finally {
                reopened.close()
            }
        } finally {
            files.removeItemAtPath(directory, null)
        }
    }
}
