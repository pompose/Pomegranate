package com.chow.pomegranate.data.local

import androidx.sqlite.execSQL
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LargePreferenceTest {
    @Test
    fun platformDriverReadsMultiMegabyteSchoolTimetableRow() {
        val value = "课".repeat(1024 * 1024) + "📚"
        platformSQLiteDriver().open(":memory:").use { db ->
            db.execSQL("CREATE TABLE app_preferences (`key` TEXT NOT NULL PRIMARY KEY, value TEXT NOT NULL)")
            db.prepare("INSERT INTO app_preferences VALUES ('school_timetables:guest', ?)").use {
                it.bindText(1, value)
                it.step()
            }
            db.prepare("SELECT value FROM app_preferences WHERE `key` = ? LIMIT 1").use {
                it.bindText(1, "school_timetables:guest")
                assertTrue(it.step())
                assertEquals(value, it.getText(0))
            }
        }
    }
}
