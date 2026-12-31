package com.chow.pomegranate

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import com.chow.pomegranate.data.local.PreferenceKeys
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.LocalAppLanguage
import com.chow.pomegranate.i18n.text
import com.chow.pomegranate.repository.*
import com.chow.pomegranate.service.academic.affairs.model.TimetableCourse
import com.chow.pomegranate.service.academic.affairs.model.parseCompleteWeekRanges
import com.chow.pomegranate.utils.campusZone
import com.chow.pomegranate.utils.timeFormat
import com.chow.pomegranate.service.foundation.Campus
import com.chow.pomegranate.service.foundation.Semester
import com.chow.pomegranate.session.LocalAccount
import com.chow.pomegranate.session.SessionManager
import com.chow.pomegranate.ui.screen.campusmap.campusInLocation
import com.chow.pomegranate.ui.theme.ThemeMode
import com.chow.pomegranate.ui.theme.themePrimaryColor
import com.chow.pomegranate.ui.screen.main.timetable.TimetableDisplay
import com.chow.pomegranate.ui.screen.main.timetable.sectionTimeRanges
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.StringResource
import org.koin.compose.koinInject
import org.koin.core.annotation.Single

/** Scoped to one app window. A cold launch may receive the tap before either navigation stack exists. */
class TodayNavigation {
    internal var pending by mutableStateOf(false)
    fun open() { pending = true }
}

internal val LocalTodayNavigation = staticCompositionLocalOf<TodayNavigation?> { null }
internal val LocalOpenToday = staticCompositionLocalOf<(() -> Unit)?> { null }

// Only display fields cross the extension boundary. No account IDs, teachers, notes or session data.
@Serializable
data class TodayLesson(
    val start: String, val end: String, val name: String, val room: String,
    val exam: Boolean = false,
)

@Serializable
data class TodayDay(
    val date: String, val label: String, val week: String, val lessons: List<TodayLesson>,
    val notice: String? = null,
) {
    fun focus(time: String): Int {
        val exam = lessons.indexOfFirst { it.exam && it.start <= time && time < it.end }
        return if (exam >= 0) exam else lessons.indexOfFirst { it.end > time }
    }

    fun conflictRange(time: String): IntRange? {
        val index = lessons.indexOfFirst { it.end > time }
        val first = lessons.getOrNull(index) ?: return null
        val at = maxOf(time, first.start)
        val last = lessons.indexOfLast { it.start <= at && at < it.end }
        return if (last > index) index..last else null
    }

    fun conflict(time: String) = conflictRange(time) != null

    // Keep the current (or next) class on screen, including when the list is truncated.
    fun visibleIndices(time: String, limit: Int): IntRange {
        val index = focus(time).takeIf { it >= 0 } ?: lessons.size
        val first = index.coerceAtMost((lessons.size - limit).coerceAtLeast(0))
        return first until minOf(first + limit, lessons.size)
    }
}

@Serializable
data class TodaySchedule(
    val title: String, val live: String, val next: String, val done: String,
    val empty: String, val free: String, val unavailable: String, val days: List<TodayDay>, val language: String = "zh-Hans",
    val conflict: String = "时间冲突", val theme: TodayTheme? = null,
    // Older snapshots only have class labels. Keep the fallback in the snapshot's language.
    val examLive: String = live, val examNext: String = next, val scheduleDone: String = done,
) {
    fun status(lesson: TodayLesson, time: String): String = when {
        lesson.exam -> if (time < lesson.start) examNext else examLive
        time < lesson.start -> next
        else -> live
    }

    fun encode() = Json.encodeToString(this)
    fun day(date: String) = days.firstOrNull { it.date == date }
    companion object {
        private val reader = Json { ignoreUnknownKeys = true }
        fun decode(json: String) = reader.decodeFromString<TodaySchedule>(json)
    }
}

internal fun TimetableCourse.hasUncertainSchedule(week: Int): Boolean {
    val ranges = parseCompleteWeekRanges(weeksString) ?: return true
    return ranges.any { week in it } && (sections.isEmpty() || sections.any { it !in 1..12 } || name.isBlank())
}

internal fun todayLessons(
    courses: List<TimetableCourse>, day: DayOfWeek, week: Int, campus: Campus,
    edits: Map<String, TimetableCourseCustomization>,
    names: ClassroomReplacements, rooms: ClassroomReplacements,
    audit: String = "蹭课", selected: String = "选课",
): List<TodayLesson> {
    if (week !in 1..MAX_ACADEMIC_WEEK) return emptyList()
    val display = TimetableDisplay.of(courses.filter {
        it.dayOfWeek == day && !it.hasUncertainSchedule(week)
    }, week, customizations = edits)
    val overrides = display.displayCustomizations(edits)
    return display.courses.values.flatMap { it[day].orEmpty() }.distinct().flatMap { course ->
        val edit = overrides[course.lessonKey()]
        val site = if (course.isAudited) course.classroom?.let(::campusInLocation) ?: campus else campus
        val times = sectionTimeRanges(site)
        val prefix = when {
            course.isAudited -> "[$audit] "
            course.isFromSelection -> "[$selected] "
            else -> ""
        }
        // Section 5 and 9 begin new sessions even when the previous section is present.
        val periods = course.sections.filter { it in 1..times.size }.sorted()
        periods.filter { it - 1 !in periods || (it - 1) % 4 == 0 }.map { first ->
            var last = first
            while (last % 4 != 0 && last + 1 in periods) last++
            TodayLesson(
                times[first - 1].first, times[last - 1].second,
                prefix + names.format(course.name, edit?.name).ifBlank { course.name },
                rooms.format(course.classroom.orEmpty(), edit?.classroom),
            )
        }
    }.sortedBy { it.start }
}

@Single
internal class TodayScheduleRepository(
    private val session: SessionManager,
    private val timetables: TimetableRepository,
    private val edits: TimetableCustomizationRepository,
    private val replacements: ClassroomReplacementRepository,
    private val preferences: AppPreferenceRepository,
    private val weeks: AcademicWeekRepository,
    private val exams: PersonalExamRepository,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observe(language: AppLanguage): Flow<TodaySchedule> {
        val dates = flow {
            while (true) {
                emit(currentLocalDate())
                delay(60_000)
            }
        }.distinctUntilChanged()
        val theme = combine(
            preferences.observe(PreferenceKeys.PRIMARY_COLOR),
            preferences.observe(PreferenceKeys.THEME_MODE),
        ) { primary, mode -> primary to mode }.distinctUntilChanged().map { (primary, mode) ->
            TodayTheme.from(primary.themePrimaryColor(), ThemeMode.entries.getOrNull(mode?.toIntOrNull() ?: -1) ?: ThemeMode.Auto)
        }
        val schedule = combine(session.localAccount, dates) { account, date -> account to date }
            .distinctUntilChanged().flatMapLatest { (account, date) ->
                if (account == null) flow { emit(language.snapshot(Res.string.login_required)) }
                else saved(account, date, language)
            }.retryWhen { _, _ ->
                // A failed read must clear the previous account's widget, not leave old classes on screen.
                emit(language.snapshot(Res.string.today_sync))
                delay(60_000)
                true
            }.distinctUntilChanged()
        return combine(schedule, theme) { data, colors -> data.copy(theme = colors) }.flowOn(Dispatchers.Default)
    }

    internal fun saved(
        owner: LocalAccount, today: LocalDate, language: AppLanguage,
        start: LocalDate = today, dayCount: Int = 42,
    ): Flow<TodaySchedule> {
        val term = Semester.at(today)
        val timetable = combine(
            timetables.observeSavedSnapshot(owner, term),
            timetables.observeSelectionCourses(owner, term),
            timetables.observeAuditedCourses(owner, term),
        ) { saved, selected, audited ->
            val table = saved?.value?.takeIf { it.semester == term && (owner.isDemo || it.userId == owner.userId) }
            val synced = if (table == null || table.courses.isEmpty()) null else
                Instant.fromEpochMilliseconds(saved.syncedAtMillis).toLocalDateTime(campusZone).date
            table.withSelectionCourses(owner, term, selected).withAuditedCourses(owner, term, audited) to synced
        }
        return combine(
            combine(timetable, exams.observe(owner, term)) { table, exams -> table to exams },
            weeks.savedWeeks(owner, today),
            preferences.observe(PreferenceKeys.CAMPUS), replacements.rules,
            edits.observe(timetableOwnerKey(owner.userId, term)),
        ) { (saved, personal), calendar, site, rules, changes ->
            val (table, synced) = saved
            val unavailable = if (table != null && calendar.anchor == null) Res.string.set_current_week else Res.string.today_sync
            if (personal.isEmpty() && (table == null || calendar.anchor == null)) {
                return@combine language.snapshot(unavailable)
            }
            val campus = Campus.entries.getOrNull(site?.toIntOrNull() ?: -1) ?: Campus.Canton
            val names = ClassroomReplacements(rules, NameReplacementTarget.Course)
            val rooms = ClassroomReplacements(rules)
            val audit = language.text(Res.string.audit_course)
            val selected = language.text(Res.string.today_selection)
            val byDay = table?.courses.orEmpty().groupBy { it.dayOfWeek }
            val examLabel = language.text(Res.string.timetable_exam)
            val tentative = language.text(Res.string.exam_import_badge)
            val examDays = personal.groupBy { it.startTime.date }
            val savedLabel = synced?.let { language.text(Res.string.today_saved, "${it.month.ordinal + 1}/${it.day}") }
            val days = buildList {
                // Allow the OS to roll over while the app is closed, never repeat the last week.
                for (offset in 0 until dayCount) {
                    val date = start.plus(DatePeriod(days = offset))
                    if (Semester.at(date) != term) break
                    val week = calendar.week(date)?.takeIf { it > 0 }
                    val todayExams = examDays[date].orEmpty()
                    if (week == null && todayExams.isEmpty()) continue
                    val label = if (language == AppLanguage.English) {
                        date.dayOfWeek.name.take(3).lowercase().replaceFirstChar { it.uppercase() } +
                            " ${date.month.ordinal + 1}/${date.day}"
                    } else {
                        "${date.month.ordinal + 1}月${date.day}日 周${"一二三四五六日"[date.dayOfWeek.ordinal]}"
                    }
                    val courses = byDay[date.dayOfWeek].orEmpty()
                    val classes = todayLessons(courses, date.dayOfWeek, week ?: 0, campus, changes, names, rooms, audit, selected)
                    val entries = todayExams.map { exam ->
                        val location = if (exam.imported) exam.importedCampuses.joinToString("、") else {
                            val siteName = when (exam.campus) {
                                Campus.Canton -> language.text(Res.string.campus_canton)
                                Campus.Foshan -> language.text(Res.string.campus_foshan)
                                null -> ""
                            }
                            listOf(siteName, rooms.format(exam.classroom)).filter { it.isNotBlank() }.joinToString(" · ")
                        }
                        TodayLesson(
                            timeFormat.format(exam.startTime.time), timeFormat.format(exam.endTime.time),
                            "[${if (exam.imported) tentative else examLabel}] ${names.format(exam.courseName)}",
                            location, exam = true,
                        )
                    }
                    val lessons = (entries + classes).sortedBy { it.start }
                    val uncertain = week == null || courses.any { it.hasUncertainSchedule(week) }
                    // Missing days prompt a sync. Only a complete timetable can confirm a free day.
                    if (lessons.isEmpty() && (synced == null || uncertain)) continue
                    val notice = when {
                        owner.isDemo -> language.text(Res.string.today_demo)
                        uncertain -> language.text(Res.string.today_check)
                        synced == null -> language.text(Res.string.today_partial)
                        synced != date -> savedLabel
                        else -> null
                    }
                    val weekLabel = week?.let { language.text(Res.string.week_of, it) }.orEmpty()
                    add(TodayDay(date.toString(), label, weekLabel, lessons, notice))
                }
            }
            language.snapshot(unavailable, days)
        }
    }

    private suspend fun AppLanguage.snapshot(
        message: StringResource, days: List<TodayDay> = emptyList(),
    ) = TodaySchedule(
        text(Res.string.today_title), text(Res.string.today_live), text(Res.string.today_next),
        text(Res.string.today_done), text(Res.string.today_empty), text(Res.string.today_free), text(message), days, tag,
        text(Res.string.today_conflict),
        examLive = text(Res.string.today_exam_live), examNext = text(Res.string.today_exam_next),
        scheduleDone = text(Res.string.today_schedule_done),
    )
}

@Composable
internal fun PublishTodaySchedule(publish: (TodaySchedule) -> Unit) {
    val repository = koinInject<TodayScheduleRepository>()
    val language = LocalAppLanguage.current
    val callback by rememberUpdatedState(publish)
    LaunchedEffect(repository, language) {
        repository.observe(language).collect { callback(it) }
    }
}
