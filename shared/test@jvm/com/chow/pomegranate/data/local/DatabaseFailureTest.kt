package com.chow.pomegranate.data.local

import androidx.room3.Room
import androidx.sqlite.execSQL
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking

class DatabaseFailureTest {
    @Test
    fun damagedFileIsPreservedAndCanBeRetriedAfterRepair() = runBlocking {
        val directory = Files.createTempDirectory("room-damaged-").toFile()
        val file = directory.resolve("pomegranate.db")
        val bytes = "invalid SQLite file".repeat(512).toByteArray()
        try {
            file.writeBytes(bytes)
            val db = Room.databaseBuilder<AppDatabase>(file.path).openDatabase()
            try {
                val failure = assertFails { db.preferenceDao().checkReady() }
                assertEquals(DatabaseFailure.Corrupt, DatabaseFailure.classify(failure))
                assertContentEquals(bytes, file.readBytes())
                // 模拟用户在应用外恢复有效的旧库，再用同一个 Room 实例重试。
                check(file.renameTo(directory.resolve("damaged.db")))
                platformSQLiteDriver().createVersionOneDatabase(file.path)
                assertEquals(1, db.preferenceDao().checkReady())
                assertEquals("kept", db.preferenceDao().value("existing-preference"))
            } finally {
                db.close()
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun newerSchemaIsNeverRecreated() = runBlocking {
        val directory = Files.createTempDirectory("room-newer-").toFile()
        val path = directory.resolve("pomegranate.db").path
        val driver = platformSQLiteDriver()
        try {
            driver.createVersionOneDatabase(path)
            driver.open(path).use { it.execSQL("PRAGMA user_version=99") }
            val db = Room.databaseBuilder<AppDatabase>(path).openDatabase()
            try {
                val failure = assertFails { db.preferenceDao().checkReady() }
                assertEquals(DatabaseFailure.Migration, DatabaseFailure.classify(failure))
            } finally {
                db.close()
            }
            driver.open(path).use { connection ->
                connection.prepare("SELECT value FROM app_preferences WHERE key = 'existing-preference'").use {
                    check(it.step())
                    assertEquals("kept", it.getText(0))
                }
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun classifiesErrorsWithoutExposingDetailsOrSwallowingCancellation() {
        assertEquals(DatabaseFailure.Storage, DatabaseFailure.classify(Exception("SQLITE_FULL")))
        assertEquals(DatabaseFailure.Busy, DatabaseFailure.classify(Exception(Exception("database is locked"))))
        assertEquals(DatabaseFailure.Unknown, DatabaseFailure.classify(Exception("/private/user.db")))
        assertFailsWith<CancellationException> { DatabaseFailure.classify(CancellationException()) }
    }
}
