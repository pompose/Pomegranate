package com.chow.pomegranate

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.chow.pomegranate.data.local.AppDatabase
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.repository.*
import com.chow.pomegranate.service.academic.affairs.demo.MockAcademicAffairs
import com.chow.pomegranate.service.academic.affairs.model.Timetable
import com.chow.pomegranate.service.academic.affairs.model.TimetableCourse
import com.chow.pomegranate.service.foundation.Semester
import com.chow.pomegranate.session.LocalAccount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TodayScheduleRepositoryTest {
    @Test
    fun onlyConfirmedFreeDaysShowEmptyAndSigningOutClearsEveryDay() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<AppDatabase>()
            .setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()
        try {
            val session = TimetableTestSession().apply { userId.value = null }
            val owner = LocalAccount("student")
            val date = currentLocalDate()
            val term = Semester.at(date)
            val preferences = AppPreferenceRepository(db)
            val weeks = AcademicWeekRepository(preferences).apply { set(2, date) }
            val snapshots = memoryAcademicSnapshots()
            val tables = TimetableRepository(MockAcademicAffairs(0, 0), session, snapshots)
            val repository = TodayScheduleRepository(session, tables, TimetableCustomizationRepository(preferences),
                ClassroomReplacementRepository(preferences), preferences, weeks)
            val course = TimetableCourse("测试课程", null, "2周", "实验楼 409", date.dayOfWeek, setOf(1, 2))
            suspend fun save(weeks: String) {
                val table = Timetable(owner.userId, term, listOf(course.copy(weeksString = weeks)), null)
                snapshots.save(owner, "personal_timetable:$term", Timetable.serializer(), table)
            }

            withTimeout(15_000) {
                val schedules = repository.observe(AppLanguage.SimplifiedChinese)
                val initial = schedules.first()
                assertEquals("登录后即可查看", initial.unavailable)
                assertTrue(initial.days.isEmpty())

                session.userId.value = owner.userId
                assertNull(schedules.first().day(date.toString()))
                tables.setCourseAudited(owner, term, course.copy(weeksString = "3周"), true)
                assertNull(schedules.first().day(date.toString()))
                save("待定")
                assertNull(schedules.first().day(date.toString()))
                save("4周")
                assertTrue(schedules.first().day(date.toString())!!.lessons.isEmpty())
                save("2周")
                val updates = schedules.produceIn(this)
                try {
                    assertEquals("实验楼 409", updates.receive().day(date.toString())!!.lessons.single().room)

                    session.userId.value = null
                    val signedOut = updates.receive()
                    assertEquals(initial, signedOut)
                    assertFalse("实验楼 409" in signedOut.encode())
                } finally {
                    updates.cancel()
                }
            }
        } finally {
            db.close()
        }
    }
}
