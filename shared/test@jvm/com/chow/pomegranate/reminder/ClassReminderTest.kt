package com.chow.pomegranate.reminder

import androidx.navigation3.runtime.NavKey
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.chow.pomegranate.data.local.AppDatabase
import com.chow.pomegranate.data.local.PreferenceKeys
import com.chow.pomegranate.data.local.UserEntity
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.repository.*
import com.chow.pomegranate.savedStateConfiguration
import com.chow.pomegranate.service.academic.affairs.demo.MockAcademicAffairs
import com.chow.pomegranate.service.academic.affairs.model.CourseExam
import com.chow.pomegranate.service.academic.affairs.model.ExamSchedule
import com.chow.pomegranate.service.academic.affairs.model.Timetable
import com.chow.pomegranate.service.academic.affairs.model.TimetableCourse
import com.chow.pomegranate.service.foundation.Campus
import com.chow.pomegranate.service.foundation.Semester
import com.chow.pomegranate.session.LocalAccount
import com.chow.pomegranate.utils.toCampusInstant
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.produceIn
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.serialization.PolymorphicSerializer
import kotlinx.serialization.json.Json
import kotlin.test.*

class ClassReminderTest {
    private val day = LocalDate(2026, 9, 7)
    private val course = TimetableCourse("工程制图", "教师", "1-4周(单)", "北楼 301", day.dayOfWeek, setOf(1, 2))
    private val weeks = AcademicWeekRepository.WidgetWeeks(AcademicWeekAnchor(1, day), null)
    private val options = ReminderSettings(true, 15, "opaque")

    private suspend fun alerts(
        vararg classes: TimetableCourse, campus: Campus = Campus.Canton,
        calendar: AcademicWeekRepository.WidgetWeeks = weeks, settings: ReminderSettings = options,
        edits: Map<String, TimetableCourseCustomization> = emptyMap(),
    ) = classAlerts(day, settings, classes.toList(), calendar, campus, edits, emptyList(), AppLanguage.English)

    @Test
    fun datesHoursAndConflictsRespectTheActualTeachingWeek() = runBlocking {
        val part = course.copy(weeksString = "1-2周", sections = setOf(3, 4))
        val other = course.copy(name = "英语", classroom = "南楼 102", weeksString = "2周")
        val results = alerts(course, course, part, other, course.copy(weeksString = "1周,停课"),
            course.copy(weeksString = "", sections = setOf(5)))
        assertEquals(listOf("08:00", "08:00", "10:00", "08:00"), results.map { it.title.take(5) })
        val first = results.first()
        assertEquals(LocalDateTime(2026, 9, 7, 7, 45).toCampusInstant().toEpochMilliseconds(), first.fire)
        assertEquals("北楼 301", first.body)
        assertFalse(first.due(first.fire - 1))
        assertTrue(first.due(first.fire))
        assertFalse(first.due(first.start))
        assertEquals(results.drop(1), ReminderPlan(alerts = results).upcoming(first.fire))
        val overlap = alerts(other, course.copy(weeksString = "2周"), campus = Campus.Foshan).single()
        assertTrue(overlap.title.startsWith("08:30"))
        assertContains(overlap.body, "英语 · 南楼 102")
        assertContains(overlap.body, "工程制图 · 北楼 301")
        val halves = alerts(course.copy(sections = setOf(4, 5, 7, 8, 9), weeksString = "1周"))
        assertEquals(listOf("10:55", "14:10", "16:10", "18:40"), halves.map { it.title.take(5) })
    }

    @Test
    fun calendarBoundariesUnknownWeeksAndLeadChangesNeverReplay() = runBlocking {
        val first = alerts(course).first()
        val changed = options.change(true, 5, first.fire + 1)
        assertEquals(alerts(course).last().start, alerts(course, settings = changed).single().start)
        val resumed = options.change(false, 15, first.fire).change(true, 5, first.fire + 1)
        assertEquals(alerts(course, settings = changed), alerts(course, settings = resumed))
        assertTrue(alerts(course, calendar = weeks.copy(anchor = null)).isEmpty())
        assertTrue(alerts(course.copy(weeksString = "21周"), calendar = weeks).isEmpty())
        assertEquals(1, alerts(course, calendar = weeks.copy(dates = CampusCalendarRepository.Dates(day, day))).size)
        val january = LocalDate(2027, 1, 18)
        val januaryWeeks = weeks.copy(anchor = AcademicWeekAnchor(1, january))
        val end = classAlerts(january, options, listOf(course), januaryWeeks, Campus.Canton, emptyMap(),
            emptyList(), AppLanguage.English)
        assertEquals(1, end.size)
        val edit = TimetableCourseCustomization("新楼 207", "私人备注", "制图")
        val edited = alerts(course, edits = mapOf(course.lessonKey() to edit)).first()
        assertEquals("08:00  制图", edited.title)
        assertEquals("新楼 207", edited.body)
    }

    @Test
    fun customLeadTimesIncludePreviousDayAndRejectInvalidMinutes() = runBlocking {
        assertEquals(listOf(10, 15, 30), leadMinutes)
        for (minutes in listOf(1, 5, 17, 60, 1440)) {
            val settings = options.change(true, minutes, 0)
            val next = alerts(course, settings = settings).first()
            assertEquals(minutes * 60_000L, next.start - next.fire)
        }
        for (minutes in listOf(-1, 0, 1441)) {
            assertFailsWith<IllegalArgumentException> { options.change(true, minutes, 0) }
        }
    }

    @Test
    fun alarmRequiresOptInActiveAccountAndExactAccess() {
        val legacy = Json.decodeFromString<ReminderSettings>("""{"enabled":true,"minutes":10,"token":"existing"}""")
        assertEquals(10, legacy.examMinutes)
        val plan = ReminderPlan(LocalAccount("student"), legacy)
        assertFalse(plan.useAlarm(true))
        val alarm = plan.copy(settings = legacy.copy(alarm = true).change(true, 15, 0))
        assertTrue(alarm.useAlarm(true))
        assertFalse(alarm.useAlarm(false))
        assertFalse(alarm.copy(settings = alarm.settings.change(false, 15, 0)).useAlarm(true))
        assertTrue(alarm.copy(owner = LocalAccount("student", true)).useAlarm(true))
        assertFalse(alarm.copy(owner = null).useAlarm(true))
    }

    @Test
    fun schedulesFollowEditsCancellationSwitchLogoutDemoAndDeletion() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<AppDatabase>().setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO).build()
        try {
            val date = LocalDate(2099, 9, 7)
            val term = Semester.at(date)
            val a = LocalAccount("student1")
            val b = LocalAccount("student2")
            val users = db.userDao()
            users.save(UserEntity(a.userId, isActive = true))
            users.save(UserEntity(b.userId))
            val prefs = AppPreferenceRepository(db)
            val schedules = ClassReminders(db)
            val data = AcademicSnapshotRepository(db.academicSnapshotDao())
            val lesson = course.copy(weeksString = "1周", dayOfWeek = date.dayOfWeek)
            suspend fun put(id: String, vararg classes: TimetableCourse) {
                data.save(a, "personal_timetable:$term", Timetable.serializer(), Timetable(id, term, classes.toList(), null))
            }
            withTimeout(15_000) {
                val stream = schedules.plans(date).produceIn(this)
                try {
                    assertFalse(stream.receive().settings.enabled)
                    put(b.userId, lesson)
                    schedules.save(a, enabled = true)
                    assertTrue(stream.receive().alerts.isEmpty())
                    put(a.userId, lesson)
                    assertTrue(stream.receive().alerts.isEmpty())
                    AcademicWeekRepository(prefs).set(1, date)
                    val first = stream.receive()
                    assertEquals("北楼 301", first.alerts.single().body)
                    schedules.save(a, minutes = 10)
                    assertEquals(first.alerts.single().fire + 300_000, stream.receive().alerts.single().fire)
                    prefs.set(PreferenceKeys.CAMPUS, Campus.Foshan.ordinal.toString())
                    assertTrue(stream.receive().alerts.single().title.startsWith("08:30"))
                    put(a.userId, lesson.copy(classroom = "北楼 402"))
                    assertEquals("北楼 402", stream.receive().alerts.single().body)
                    put(a.userId)
                    assertTrue(stream.receive().alerts.isEmpty())
                    put(a.userId, lesson)
                    assertEquals(1, stream.receive().alerts.size)
                    users.setActive(b.userId)
                    assertEquals(ReminderPlan(b), stream.receive())
                    assertFailsWith<IllegalStateException> { schedules.save(a, minutes = 30) }
                    users.setActive(a.userId)
                    assertEquals(10, stream.receive().settings.minutes)
                    prefs.set(PreferenceKeys.DEMO_MODE, "true")
                    assertEquals(ReminderPlan(), stream.receive())
                    prefs.set(PreferenceKeys.DEMO_MODE, "false")
                    assertEquals(1, stream.receive().alerts.size)
                    schedules.save(a, enabled = false)
                    assertTrue(stream.receive().alerts.isEmpty())
                    schedules.save(a, enabled = true)
                    assertEquals(1, stream.receive().alerts.size)
                    users.signOut()
                    assertEquals(ReminderPlan(), stream.receive())
                    users.removeAccount(a.userId)
                    users.save(UserEntity(a.userId, isActive = true))
                    assertEquals(ReminderPlan(a), schedules.plans(date).first())
                } finally {
                    stream.cancel()
                }
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun skipOnlyTheSelectedPendingAlarmEvenAfterReopening() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<AppDatabase>().setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO).build()
        try {
            val account = LocalAccount("sample")
            val date = LocalDate(2099, 9, 7)
            val term = Semester.at(date)
            val lesson = course.copy(dayOfWeek = date.dayOfWeek, weeksString = "1周")
            val later = lesson.copy(name = "英语", sections = setOf(5, 6))
            db.userDao().save(UserEntity(account.userId, isActive = true))
            AcademicWeekRepository(AppPreferenceRepository(db)).set(1, date)
            AcademicSnapshotRepository(db.academicSnapshotDao()).save(
                account, "personal_timetable:$term", Timetable.serializer(),
                Timetable(account.userId, term, listOf(lesson, later), null),
            )
            val reminders = ClassReminders(db)
            reminders.save(account, enabled = true, minutes = 17, alarm = true)
            val plan = reminders.plans(date).first()
            val (first, second) = plan.alerts
            reminders.skipAlarm(plan, first, first.fire)
            assertEquals(plan, reminders.plans(date).first())
            reminders.skipAlarm(plan, first, first.fire - 1)
            reminders.skipAlarm(plan, second, first.fire - 1)
            val restored = ClassReminders(db).plans(date).first()
            assertEquals(listOf(second), restored.alerts)
            assertTrue(restored.useAlarm(true))
            reminders.save(account, minutes = 10)
            assertEquals(second.start, reminders.plans(date).first().alerts.single().start)
        } finally {
            db.close()
        }
    }

    @Test
    fun demoRemindersSurviveColdDeliveryWithoutChangingRealReminders() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<AppDatabase>().setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO).build()
        try {
            val demo = DemoModeRepository(AppPreferenceRepository(db))
            val reminders = ClassReminders(db)
            val account = LocalAccount(DEFAULT_DEMO_ID, isDemo = true)
            val real = LocalAccount(DEFAULT_DEMO_ID)
            db.userDao().save(UserEntity(real.userId, isActive = true))
            reminders.save(real, enabled = true, minutes = 5)
            demo.setEnabled(true)
            val term = Semester.at(day)
            val timetable = MockAcademicAffairs(0).enrollment.getTimetable(term)
            AcademicSnapshotRepository(db.academicSnapshotDao())
                .save(account, "personal_timetable:$term", Timetable.serializer(), timetable)
            assertEquals(ReminderPlan(account), reminders.plans(day, demo).first())
            reminders.save(account, enabled = true, minutes = 17, demo = demo, alarm = true)
            val preview = reminders.plans(day, demo).first()
            assertTrue(preview.settings.alarm)
            assertTrue(preview.useAlarm(true))
            assertTrue(preview.alerts.first().title.contains("数据结构"))
            assertEquals(17 * 60_000L, preview.alerts.first().let { it.start - it.fire })
            assertEquals(preview, ClassReminders(db).plans(day).first())
            val first = preview.alerts.first()
            reminders.skipAlarm(preview, first, first.fire - 1)
            assertFalse(first in ClassReminders(db).plans(day).first().alerts)
            demo.demoAccount.value = demo.demoAccount.value!!.copy(userId = "2")
            assertFalse(reminders.plans(day, demo).first().settings.enabled)
            assertEquals("2", reminders.plans(day).first().owner?.userId)
            demo.demoAccount.value = null
            assertNull(reminders.plans(day, demo).first().owner)
            assertNull(reminders.plans(day).first().owner)
            assertFailsWith<IllegalStateException> { reminders.save(account, enabled = false, demo = demo) }
            demo.setEnabled(false)
            val restored = reminders.plans(day, demo).first()
            assertEquals(real, restored.owner)
            assertEquals(5, restored.settings.minutes)
            assertFalse(restored.settings.alarm)
            assertEquals(restored, reminders.plans(day).first())
        } finally {
            db.close()
        }
    }

    @Test
    fun examAndClassAlarmModesAreIndependentAndLegacyChoicesSurvive() = runBlocking {
        val legacy = Json.decodeFromString<ReminderSettings>("""{"enabled":true,"exams":true,"alarm":true}""")
        assertTrue(legacy.examAlarm)
        val exam = CourseExam("M", "高数", LocalDateTime(2026, 9, 7, 8, 0),
            LocalDateTime(2026, 9, 7, 10, 0), Campus.Canton, "北楼 602")
        for (classesRing in listOf(false, true)) for (examsRing in listOf(false, true)) {
            val settings = options.copy(exams = true, alarm = classesRing, examAlarm = examsRing)
            assertEquals(settings, Json.decodeFromString<ReminderSettings>(Json.encodeToString(settings)))
            val first = alerts(course, settings = settings).first()
            assertEquals(classesRing, first.ring)
            val separate = withExamAlerts(emptyList(), listOf(exam), day, settings, emptyList(), AppLanguage.English)
            assertEquals(examsRing, separate.single().ring)
            val overlap = withExamAlerts(listOf(first), listOf(exam), day, settings, emptyList(), AppLanguage.English)
            assertEquals(classesRing || examsRing, overlap.single().ring)
            assertFalse(settings.copy(enabled = false, exams = false).wantsAlarm)
        }
    }

    @Test
    fun independentLeadsSortByFireTimeAndOnlyMergeSimultaneousNotifications() = runBlocking<Unit> {
        val settings = options.copy(exams = true, examAlarm = true, examMinutes = 30)
        val first = alerts(course, settings = settings).first()
        val exam = CourseExam("M", "高数", LocalDateTime(2026, 9, 7, 8, 10),
            LocalDateTime(2026, 9, 7, 10, 0), Campus.Canton, "北楼 602")
        suspend fun mixed(minute: Int) = withExamAlerts(
            listOf(first), listOf(exam.copy(startTime = LocalDateTime(2026, 9, 7, 8, minute))),
            day, settings, emptyList(), AppLanguage.English,
        )
        assertEquals(listOf(first.fire - 300_000, first.fire), mixed(10).map { it.fire })
        assertEquals(listOf(true, false), mixed(0).map { it.ring })
        val merged = mixed(15).single()
        assertTrue(merged.title.contains("08:00") && merged.title.contains("08:15"))
        assertEquals(first.start, merged.classStart)
        assertEquals(first.start + 900_000, merged.examStart)
        assertTrue(merged.ring)
        val edited = settings.change(true, 10, first.fire - 1)
        assertEquals(30, edited.examMinutes)
        assertEquals(edited, Json.decodeFromString<ReminderSettings>(Json.encodeToString(edited)))
        assertTrue(edited.skipThrough < first.start && edited.examSkipThrough > first.start)
        assertFailsWith<IllegalArgumentException> { settings.change(true, 10, 0, examMinutes = 1441) }
    }

    @Test
    fun examsUsePersonalTimesAndRemainIndependentOfClassesAndWeekCalibration() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<AppDatabase>().setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO).build()
        try {
            val reminders = ClassReminders(db)
            val owner = LocalAccount("42")
            db.userDao().save(UserEntity(owner.userId, isActive = true))
            val data = AcademicSnapshotRepository(db.academicSnapshotDao())
            val term = Semester.at(day)
            val exam = CourseExam("M", "高数", LocalDateTime(2026, 9, 7, 8, 0),
                LocalDateTime(2026, 9, 7, 10, 0), Campus.Canton, "北楼 602")
            suspend fun official(vararg values: CourseExam) {
                data.save(owner, "exam:$term", ExamSchedule.serializer(), ExamSchedule(owner.userId, term, values.toList()))
            }
            AppPreferenceRepository(db).set(PreferenceKeys.TIMETABLE_SHOW_EXAMS, "false")
            official(exam, exam)
            assertTrue(reminders.plans(day).first().alerts.isEmpty())
            reminders.save(owner, minutes = 10)
            reminders.save(owner, exams = true, examMinutes = 17, examAlarm = true)
            val plan = reminders.plans(day).first()
            assertEquals(10, plan.settings.minutes)
            assertEquals(17, plan.settings.examMinutes)
            assertFalse(plan.settings.enabled)
            assertTrue(plan.useAlarm(true))
            val alert = plan.alerts.single()
            assertTrue(alert.title.contains("高数") && alert.body.contains("北楼 602"))
            assertEquals(LocalDateTime(2026, 9, 7, 7, 43).toCampusInstant().toEpochMilliseconds(), alert.fire)
            val changed = exam.copy(startTime = LocalDateTime(2026, 9, 7, 8, 47), classroom = "南楼 508")
            official(changed)
            assertTrue(reminders.plans(day).first().alerts.single().body.contains("南楼 508"))
            official()
            assertTrue(reminders.plans(day).first().alerts.isEmpty())
            data.save(owner, "exam_manual:$term", manualSerializer, listOf(changed.copy(manualId = "1")))
            assertEquals("08:47", reminders.plans(day).first().alerts.single().title.take(5))
            assertTrue(reminders.plans(LocalDate(2026, 9, 8)).first().alerts.isEmpty())
            // Edits while active also exclude already elapsed alerts from this historical fixture.
            reminders.save(owner, minutes = 12)
            val updated = reminders.plans(day).first().settings
            assertEquals(12, updated.minutes)
            assertEquals(17, updated.examMinutes)
            reminders.save(owner, exams = false)
            assertFalse(reminders.plans(day).first().settings.active)
            val merged = withExamAlerts(alerts(course).take(1), listOf(exam), day, options, emptyList(), AppLanguage.English)
            assertTrue(merged.single().title.contains("Exam"))
            assertTrue(merged.single().body.contains("北楼 301") && merged.single().body.contains("北楼 602"))
        } finally {
            db.close()
        }
    }

    @Test
    fun routeRestoresWithoutAnyPersonalInformation() {
        val json = Json { serializersModule = savedStateConfiguration.serializersModule }
        val serializer = PolymorphicSerializer(NavKey::class)
        assertEquals(ClassReminderRoute, json.decodeFromString(serializer, json.encodeToString(serializer, ClassReminderRoute)))
    }
}
