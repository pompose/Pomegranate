package com.chow.pomegranate.reminder

import com.chow.pomegranate.*
import com.chow.pomegranate.data.local.AppDatabase
import com.chow.pomegranate.data.local.PreferenceKeys
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.AppLanguageSettings
import com.chow.pomegranate.i18n.text
import com.chow.pomegranate.repository.*
import com.chow.pomegranate.service.academic.affairs.demo.demoCampusCalendar
import com.chow.pomegranate.service.academic.affairs.model.CourseExam
import com.chow.pomegranate.service.academic.affairs.model.TimetableCourse
import com.chow.pomegranate.service.foundation.Campus
import com.chow.pomegranate.service.foundation.Semester
import com.chow.pomegranate.session.LocalAccount
import com.chow.pomegranate.ui.screen.main.timetable.sectionTimeRanges
import com.chow.pomegranate.utils.toCampusInstant
import com.chow.pomegranate.utils.timeFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.*
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.StringResource
import org.koin.core.annotation.Single
import kotlin.time.Clock
import kotlin.uuid.Uuid

internal val leadMinutes = listOf(10, 15, 30)
internal val reminderMinuteRange = 1..1440
private const val SETTINGS = "class_reminder"
private const val DEMO_OWNER = "class_reminder_demo_owner"

@Serializable
internal data class ReminderSettings(
    val enabled: Boolean = false,
    val minutes: Int = 15,
    // An opaque identifier keeps student IDs out of platform notifications and intents.
    val token: String = "",
    val skipThrough: Long = 0,
    val alarm: Boolean = false,
    val skippedStarts: List<Long> = emptyList(),
    val exams: Boolean = false,
    // Legacy settings used one alarm choice for both switches.
    val examAlarm: Boolean = exams && alarm,
    // Snapshots saved before the separate exam controls inherit the shared values.
    val examMinutes: Int = minutes,
    val examSkipThrough: Long = skipThrough,
    val skippedExams: List<Long> = skippedStarts,
) {
    val active get() = enabled || exams
    val wantsAlarm get() = enabled && alarm || exams && examAlarm

    fun change(enabled: Boolean, minutes: Int, now: Long, examMinutes: Int = this.examMinutes): ReminderSettings {
        require(minutes in reminderMinuteRange && examMinutes in reminderMinuteRange)
        // A shorter lead must not ring again for a class whose old alert has already fallen due.
        val cutoff = if (this.enabled) maxOf(skipThrough, now + this.minutes * 60_000L) else skipThrough
        val examCutoff = if (exams) maxOf(examSkipThrough, now + this.examMinutes * 60_000L) else examSkipThrough
        return copy(
            enabled = enabled, minutes = minutes, token = token.ifEmpty { Uuid.random().toString() },
            skipThrough = cutoff, examMinutes = examMinutes, examSkipThrough = examCutoff,
        )
    }
}

internal data class ClassAlert(
    val start: Long, val fire: Long, val title: String, val body: String, val ring: Boolean = false,
    val classStart: Long? = start, val examStart: Long? = null,
) {
    fun due(now: Long) = now in fire until start
}

internal data class ReminderPlan(
    val owner: LocalAccount? = null,
    val settings: ReminderSettings = ReminderSettings(),
    val alerts: List<ClassAlert> = emptyList(),
    val channel: String = "",
    val hint: StringResource? = null,
    val stopLabel: String = "",
    val skipLabel: String = "",
    val previewLabel: String = "",
) {
    fun upcoming(now: Long) = alerts.filter { it.fire > now }

    fun useAlarm(exactAllowed: Boolean) = owner != null && settings.wantsAlarm && exactAllowed
}

@Single
internal class ClassReminders(private val database: AppDatabase) {
    private val snapshots = AcademicSnapshotRepository(database.academicSnapshotDao())
    private val preferences = AppPreferenceRepository(database)
    private val weeks = AcademicWeekRepository(preferences)
    private val names = ClassroomReplacementRepository(preferences)
    private val edits = TimetableCustomizationRepository(preferences)
    private val writes = Mutex()
    val failed = MutableStateFlow(false)
    val current = MutableStateFlow<ReminderPlan?>(null)

    // A cold receiver must use the demo account that armed the alarm, never a real account
    // with the same ID. Clear the saved pointer on logout or when leaving demo mode.
    private fun account(demo: DemoModeRepository?) = combine(
        database.userDao().observeActiveUserId(), preferences.observe(PreferenceKeys.DEMO_MODE),
        demo?.demoAccount?.map { it?.userId } ?: preferences.observe(DEMO_OWNER),
    ) { id, enabled, activeDemo ->
        if (enabled == "true") activeDemo?.let { LocalAccount(it, isDemo = true) }
        else id?.let { LocalAccount(it) }
    }.distinctUntilChanged().onEach { owner ->
        if (demo != null) {
            val id = owner?.takeIf { it.isDemo }?.userId
            if (preferences.get(DEMO_OWNER) != id) preferences.set(DEMO_OWNER, id)
        }
    }

    suspend fun save(
        owner: LocalAccount, enabled: Boolean? = null, minutes: Int? = null, demo: DemoModeRepository? = null,
        alarm: Boolean? = null, exams: Boolean? = null, examAlarm: Boolean? = null, examMinutes: Int? = null,
    ) = writes.withLock {
        val old = snapshots.read(owner, SETTINGS, ReminderSettings.serializer()) ?: ReminderSettings()
        check(account(demo).first() == owner)
        val updated = old.change(
            enabled ?: old.enabled, minutes ?: old.minutes, Clock.System.now().toEpochMilliseconds(), examMinutes ?: old.examMinutes,
        )
        snapshots.save(owner, SETTINGS, ReminderSettings.serializer(), updated.copy(
            alarm = alarm ?: old.alarm, exams = exams ?: old.exams, examAlarm = examAlarm ?: old.examAlarm,
        ))
    }

    // A notification action is valid only for the same account and the same pending alarm.
    suspend fun skipAlarm(plan: ReminderPlan, alert: ClassAlert, now: Long) = writes.withLock {
        val owner = plan.owner ?: return@withLock
        if (!alert.ring || alert.fire <= now || alert !in plan.alerts) return@withLock
        if (account(null).first() != owner) return@withLock
        val saved = snapshots.read(owner, SETTINGS, ReminderSettings.serializer()) ?: return@withLock
        if (!saved.active || saved != plan.settings) return@withLock
        snapshots.save(owner, SETTINGS, ReminderSettings.serializer(), saved.copy(
            skippedStarts = saved.skippedStarts.filter { it > now } + listOfNotNull(alert.classStart),
            skippedExams = saved.skippedExams.filter { it > now } + listOfNotNull(alert.examStart),
        ))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun plans(date: LocalDate, demo: DemoModeRepository? = null): Flow<ReminderPlan> = account(demo).flatMapLatest { owner ->
        if (owner == null) return@flatMapLatest flowOf(ReminderPlan())
        snapshots.observe(owner, SETTINGS, ReminderSettings.serializer()).flatMapLatest { value ->
            val settings = value?.takeIf {
                it.minutes in reminderMinuteRange && it.examMinutes in reminderMinuteRange && it.token.isNotBlank()
            } ?: ReminderSettings()
            if (settings.active) schedule(owner, settings, date)
            else flowOf(ReminderPlan(owner, settings))
        }
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    private fun schedule(owner: LocalAccount, settings: ReminderSettings, date: LocalDate): Flow<ReminderPlan> {
        val term = Semester.at(date)
        val sample = if (owner.isDemo) demoCampusCalendar(term).duration else null
        val calendar = snapshots.observe(owner, "$CampusCalendarPrefix$term", CampusCalendarRepository.Dates.serializer())
            .map { saved -> saved ?: sample?.let { CampusCalendarRepository.Dates(it.start, it.endInclusive) } }
        val appearance = combine(
            preferences.observe(PreferenceKeys.CAMPUS), names.rules, edits.observe(timetableOwnerKey(owner.userId, term)),
        ) { site, rules, changes ->
            Triple(Campus.entries.getOrNull(site?.toIntOrNull() ?: -1) ?: Campus.Canton, rules, changes)
        }.distinctUntilChanged()
        val exams = if (settings.exams) snapshots.personalExams(owner, term, SavedExamDisplayPreferences(preferences))
            else flowOf(emptyList())
        val classes = if (settings.enabled) snapshots.personalCourses(owner, term) else flowOf(emptyList())
        return combine(
            classes, weeks.savedWeeks(owner, date, term, calendar),
            appearance, AppLanguageSettings(preferences).language, exams,
        ) { courses, teaching, (campus, rules, changes), language, personalExams ->
            val hint = when {
                !settings.enabled -> null
                courses.isEmpty() -> Res.string.class_reminder_sync
                teaching.anchor == null -> Res.string.class_reminder_week
                else -> null
            }
            val lessons = if (hint != null || !settings.enabled) emptyList()
                else classAlerts(date, settings, courses, teaching, campus, changes, rules, language)
            val alerts = withExamAlerts(lessons, personalExams, date, settings, rules, language)
            ReminderPlan(
                owner, settings, alerts, language.text(Res.string.class_reminder), hint,
                stopLabel = if (settings.wantsAlarm) language.text(Res.string.class_reminder_stop) else "",
                skipLabel = if (settings.wantsAlarm) language.text(Res.string.class_reminder_skip) else "",
                previewLabel = if (settings.wantsAlarm) language.text(Res.string.class_reminder_upcoming) else "",
            )
        }
    }
}

// Exams have their own dates, independent of teaching weeks, holidays and period boundaries.
internal suspend fun withExamAlerts(
    classes: List<ClassAlert>, exams: List<CourseExam>, today: LocalDate, settings: ReminderSettings,
    rules: List<ClassroomReplacementRule>, language: AppLanguage,
): List<ClassAlert> {
    if (exams.isEmpty()) return classes
    val names = ClassroomReplacements(rules, NameReplacementTarget.Course)
    val rooms = ClassroomReplacements(rules)
    val label = language.text(Res.string.timetable_exam)
    val unknown = language.text(Res.string.class_reminder_room)
    val alerts = exams.mapNotNull { exam ->
        val date = exam.startTime.date
        if (date < today || Semester.at(date) != Semester.at(today) || exam.endTime <= exam.startTime) return@mapNotNull null
        val start = exam.startTime.toCampusInstant().toEpochMilliseconds()
        if (start <= settings.examSkipThrough || start in settings.skippedExams) return@mapNotNull null
        val campus = when (exam.campus) {
            Campus.Canton -> language.text(Res.string.campus_canton)
            Campus.Foshan -> language.text(Res.string.campus_foshan)
            null -> exam.importedCampuses.distinct().joinToString("、")
        }
        val room = listOf(campus, rooms.format(exam.classroom)).filter { it.isNotBlank() }.joinToString(" · ")
        val title = "${timeFormat.format(exam.startTime.time)}  $label · ${names.format(exam.courseName)}"
        ClassAlert(start, start - settings.examMinutes * 60_000L, title, room.ifBlank { unknown },
            settings.examAlarm, classStart = null, examStart = start)
    }
    // Different lead times can reverse delivery order or make unrelated starts fire together.
    return (alerts + classes).distinct().groupBy { it.fire }.values.map { simultaneous ->
        val first = simultaneous.first()
        val sameStart = simultaneous.all { it.start == first.start }
        if (simultaneous.size == 1) first else first.copy(
            start = simultaneous.minOf { it.start },
            classStart = simultaneous.firstNotNullOfOrNull { it.classStart },
            examStart = simultaneous.firstNotNullOfOrNull { it.examStart },
            ring = simultaneous.any { it.ring },
            title = if (!sameStart) simultaneous.joinToString(" / ") { it.title } else
                simultaneous.joinToString(" / ") { it.title.substringAfter("  ") }.let {
                first.title.substringBefore("  ") + "  " + it
            },
            body = simultaneous.joinToString("\n") {
                val name = if (sameStart) it.title.substringAfter("  ") else it.title
                "$name · ${it.body}"
            },
        )
    }.sortedBy { it.fire }
}

internal suspend fun classAlerts(
    today: LocalDate,
    settings: ReminderSettings,
    courses: List<TimetableCourse>,
    teaching: AcademicWeekRepository.WidgetWeeks,
    campus: Campus,
    edits: Map<String, TimetableCourseCustomization>,
    rules: List<ClassroomReplacementRule>,
    language: AppLanguage,
): List<ClassAlert> {
    val term = Semester.at(today)
    val names = ClassroomReplacements(rules, NameReplacementTarget.Course)
    val rooms = ClassroomReplacements(rules)
    val audit = language.text(Res.string.audit_course)
    val selected = language.text(Res.string.today_selection)
    val unknown = language.text(Res.string.class_reminder_room)
    val byDay = courses.groupBy { it.dayOfWeek }
    return buildList {
        var day = today
        while (Semester.at(day) == term) {
            val date = day
            day = day.plus(DatePeriod(days = 1))
            val week = teaching.week(date)?.takeIf { it > 0 } ?: continue
            val classes = byDay[date.dayOfWeek] ?: continue
            val lessons = todayLessons(classes, date.dayOfWeek, week, campus, edits, names, rooms, audit, selected)
            // Adjacent fragments may have different week ranges but run together on this date.
            val starts = lessons.distinct().filterNot { next ->
                lessons.any { prior ->
                    prior.name == next.name && prior.room == next.room && prior.start < next.start &&
                        (prior.end > next.start || adjacent(prior.end, next.start))
                }
            }
            for ((time, group) in starts.groupBy { it.start }) {
                val start = LocalDateTime(date, LocalTime.parse(time)).toCampusInstant().toEpochMilliseconds()
                if (start <= settings.skipThrough || start in settings.skippedStarts) continue
                val title = "$time  " + group.map { it.name }.distinct().joinToString(" / ")
                val body = group.distinctBy { it.name to it.room }.joinToString("\n") {
                    val room = it.room.ifBlank { unknown }
                    if (group.size == 1) room else "${it.name} · $room"
                }
                add(ClassAlert(start, start - settings.minutes * 60_000L, title, body, settings.alarm))
            }
        }
    }
}

private val consecutiveTimes = Campus.entries.flatMap { campus ->
    sectionTimeRanges(campus).chunked(4).flatMap { block ->
        block.zipWithNext { before, after -> before.second to after.first }
    }
}.toSet()

private fun adjacent(end: String, start: String) = end to start in consecutiveTimes
