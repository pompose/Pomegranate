package com.chow.pomegranate

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.chow.pomegranate.data.local.AppDatabase
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.repository.*
import com.chow.pomegranate.service.academic.affairs.demo.MockAcademicAffairs
import com.chow.pomegranate.service.academic.affairs.model.CourseExam
import com.chow.pomegranate.service.academic.affairs.model.ExamSchedule
import com.chow.pomegranate.service.academic.affairs.model.Timetable
import com.chow.pomegranate.service.foundation.Campus
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import com.chow.pomegranate.service.academic.affairs.model.TimetableCourse
import com.chow.pomegranate.service.foundation.Semester
import com.chow.pomegranate.session.LocalAccount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TodayScheduleRepositoryTest {
    @Test
    fun examsArePersonalReactiveAndIndependentOfTheTeachingCalendar() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<AppDatabase>()
            .setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()
        try {
            val session = TimetableTestSession()
            val owner = LocalAccount("student")
            session.userId.value = owner.userId
            val today = currentLocalDate()
            val term = Semester.at(today)
            val preferences = AppPreferenceRepository(db)
            val snapshots = memoryAcademicSnapshots()
            val service = MockAcademicAffairs(0, 0)
            val tables = TimetableRepository(service, session, snapshots)
            val visibility = SavedExamDisplayPreferences(preferences)
            val exams = PersonalExamRepository(snapshots, tables, preferences, visibility, ExamRepository(service), session)
            val schedule = TodayScheduleRepository(
                session, tables, TimetableCustomizationRepository(preferences),
                ClassroomReplacementRepository(preferences), preferences, AcademicWeekRepository(preferences), exams,
            )
            val start = LocalDateTime(today, LocalTime(12, 15))
            val end = LocalDateTime(today, LocalTime(13, 45))
            val exam = CourseExam("x", "数学", start, end, Campus.Canton, "101")
            val imported = ExamTable(listOf(ExamRecord("b", "英语", "", "老师", "", "佛山", start, end)))
            val options = imported.match(emptyList(), browseAll = true)
            val id = today.toString()
            snapshots.save(owner, "exam_import:$term", ExamTable.serializer(), imported)
            withTimeout(15_000) {
                val data = schedule.observe(AppLanguage.SimplifiedChinese)
                assertNull(data.first().day(id))
                snapshots.save(owner, "exam_import:$term", ExamTable.serializer(), imported.choose(options.single()))
                assertTrue(data.first().day(id)!!.lessons.single().name.contains("英语"))
                snapshots.save(owner, "exam_manual:$term", manualSerializer, listOf(exam.copy(manualId = "private-id")))
                snapshots.save(owner, "exam:$term", ExamSchedule.serializer(), ExamSchedule(owner.userId, term, listOf(exam)))
                // WidgetKit reads the JSON directly, without Kotlin's default values.
                suspend fun checkWidgetLabels(language: AppLanguage, label: String, next: String, live: String, done: String) {
                    val snapshot = schedule.observe(language).first()
                    val lesson = snapshot.day(id)!!.lessons.single()
                    assertEquals("[$label] 数学", lesson.name)
                    assertEquals(next, snapshot.status(lesson, "12:00"))
                    assertEquals(live, snapshot.status(lesson, "13:00"))
                    val json = Json.parseToJsonElement(snapshot.encode()).jsonObject
                    assertEquals(next, json.getValue("examNext").jsonPrimitive.content)
                    assertEquals(live, json.getValue("examLive").jsonPrimitive.content)
                    assertEquals(done, json.getValue("scheduleDone").jsonPrimitive.content)
                }
                checkWidgetLabels(AppLanguage.SimplifiedChinese, "考试", "下一场", "考试中", "今日安排已结束")
                checkWidgetLabels(AppLanguage.TraditionalChinese, "考試", "下一場", "考試中", "今日安排已結束")
                checkWidgetLabels(AppLanguage.English, "Exam", "Next exam", "In exam", "Done for today")
                val updates = data.produceIn(this)
                try {
                    val official = updates.receive()
                    val lesson = official.day(id)!!.lessons.single()
                    assertTrue(lesson.exam)
                    assertEquals("12:15", lesson.start)
                    assertEquals("13:45", lesson.end)
                    assertTrue(lesson.room.contains("101"))
                    assertFalse("private-id" in official.encode())
                    assertEquals(lesson, TodaySchedule.decode(official.encode()).day(id)!!.lessons.single())
                    visibility.setShowImportsWithOfficial(true)
                    assertEquals(2, updates.receive().day(id)!!.lessons.size)
                    exams.setEnabled(false)
                    assertNull(updates.receive().day(id))
                    exams.setEnabled(true)
                    assertEquals(2, updates.receive().day(id)!!.lessons.size)
                    session.userId.value = "other"
                    assertNull(updates.receive().day(id))
                } finally {
                    updates.cancel()
                }
            }
        } finally {
            db.close()
        }
    }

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
            val service = MockAcademicAffairs(0, 0)
            val tables = TimetableRepository(service, session, snapshots)
            val exams = PersonalExamRepository(
                snapshots, tables, preferences, SavedExamDisplayPreferences(preferences), ExamRepository(service), session,
            )
            val repository = TodayScheduleRepository(session, tables, TimetableCustomizationRepository(preferences),
                ClassroomReplacementRepository(preferences), preferences, weeks, exams)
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
