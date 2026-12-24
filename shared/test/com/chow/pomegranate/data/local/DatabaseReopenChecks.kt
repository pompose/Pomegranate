package com.chow.pomegranate.data.local

import androidx.room3.Room
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.execSQL
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertNull

/** Exercise the same on-disk lifecycle with bundled SQLite and Apple's system SQLite. */
internal suspend fun verifyDatabaseReopens(path: String, driver: SQLiteDriver) {
    driver.createVersionOneDatabase(path)
    driver.open(path).use { connection ->
        connection.execSQL("INSERT INTO otp_accounts VALUES (42, '测试', 'label', 'fixture', 6, 30)")
        connection.execSQL("INSERT INTO extracurricular_sessions VALUES ('saved-user', 'fixture', '')")
    }
    suspend fun opened(action: suspend (AppDatabase) -> Unit) {
        val db = Room.databaseBuilder<AppDatabase>(path).openDatabase()
        try {
            action(db)
        } finally {
            db.close()
        }
    }
    val owner = "saved-user"
    val other = "second-user"
    val real = AcademicSnapshotEntity(owner, "timetable", false, "课表", 12L)
    val demo = real.copy(isDemo = true, payload = "演示")
    val second = real.copy(userId = other, payload = "另一账号")
    opened { db ->
        assertEquals("kept", db.preferenceDao().value("existing-preference"))
        assertEquals("测试", db.otpAccountDao().account(42)?.issuer)
        assertEquals("fixture", db.extracurricularSessionDao().session(owner)?.sessionId)
        db.userDao().save(UserEntity(other))
        db.userDao().setActive(other)
        coroutineScope {
            for (snapshot in listOf(real, demo, second)) launch { db.academicSnapshotDao().save(snapshot) }
            repeat(32) { i ->
                launch { db.preferenceDao().put(AppPreferenceEntity("key-$i", "周次-$i")) }
            }
        }
    }
    // Fail the second DELETE so that the transaction must restore the first one.
    driver.open(path).use { connection ->
        connection.execSQL("CREATE TRIGGER reject_delete BEFORE DELETE ON users BEGIN SELECT RAISE(ABORT, 'fixture'); END")
    }
    opened { db ->
        assertEquals(listOf(other), db.userDao().users().filter { it.isActive }.map { it.userId })
        assertFails { db.userDao().removeAccount(owner) }
    }
    driver.open(path).use { it.execSQL("DROP TRIGGER reject_delete") }
    opened { db ->
        assertEquals(real, db.academicSnapshotDao().get(owner, real.key, false))
        assertEquals(owner, db.userDao().user(owner)?.userId)
        db.userDao().removeAccount(owner)
        assertEquals(1, db.otpAccountDao().deleteAccounts(listOf(42L)))
        db.extracurricularSessionDao().remove(owner)
    }
    opened { db ->
        repeat(32) { i -> assertEquals("周次-$i", db.preferenceDao().value("key-$i")) }
        assertNull(db.userDao().user(owner))
        assertNull(db.academicSnapshotDao().get(owner, real.key, false))
        assertEquals(demo, db.academicSnapshotDao().get(owner, demo.key, true))
        assertEquals(second, db.academicSnapshotDao().get(other, second.key, false))
        assertNull(db.otpAccountDao().account(42))
        assertNull(db.extracurricularSessionDao().session(owner))
    }
    driver.open(path).use { connection ->
        connection.prepare("PRAGMA integrity_check").use { statement ->
            check(statement.step())
            assertEquals("ok", statement.getText(0))
        }
    }
}
