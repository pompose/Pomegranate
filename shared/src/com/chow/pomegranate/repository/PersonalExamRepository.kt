package com.chow.pomegranate.repository

import com.chow.pomegranate.data.local.PreferenceKeys
import com.chow.pomegranate.service.academic.affairs.model.CourseExam
import com.chow.pomegranate.service.academic.affairs.model.ExamSchedule
import com.chow.pomegranate.service.academic.affairs.model.Timetable
import com.chow.pomegranate.service.foundation.Semester
import com.chow.pomegranate.session.LocalAccount
import com.chow.pomegranate.session.SessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import org.koin.core.annotation.Single

internal val manualSerializer = ListSerializer(CourseExam.serializer())

// Serialize the editor and desktop integrations to avoid replacing a newer manual list.
private val manualWrites = Mutex()

internal suspend fun AcademicSnapshotRepository.editManualExams(
    owner: LocalAccount, term: Semester, edit: suspend (List<CourseExam>) -> List<CourseExam>,
) = manualWrites.withLock {
    val key = "exam_manual:$term"
    val current = observe(owner, key, manualSerializer).first().orEmpty()
    val updated = edit(current)
    if (updated.isEmpty()) delete(owner, key) else save(owner, key, manualSerializer, updated)
}

internal fun ExamSchedule.personalExams(
    manual: List<CourseExam>, selected: List<CourseExam>, showImportsWithOfficial: Boolean,
): ExamSchedule {
    val includeImports = exams.isEmpty() || showImportsWithOfficial
    return withImports(manual).withImports(if (includeImports) selected else emptyList())
}

/** 提醒和课表共用个人场次筛选，是否在课表中显示不影响通知。 */
internal fun AcademicSnapshotRepository.personalExams(
    owner: LocalAccount,
    term: Semester,
    display: ExamDisplayPreferences,
    timetable: Flow<Timetable?> = savedTimetable(owner, term),
): Flow<List<CourseExam>> {
    val selected = combine(
        observe(owner, "exam_import:$term", ExamTable.serializer()),
        timetable,
    ) { table, saved ->
        val courses = saved?.takeIf { it.semester == term && (owner.isDemo || it.userId == owner.userId) }
        table?.match(courses?.courses.orEmpty(), browseAll = true)
            .orEmpty().filter { it.selected }.map { it.exam }
    }
    return combine(
        observe(owner, "exam:$term", ExamSchedule.serializer()),
        observe(owner, "exam_manual:$term", manualSerializer),
        selected, display.showImportsWithOfficial,
    ) { saved, manual, imported, showImports ->
        val official = saved?.takeIf { it.semester == term && (owner.isDemo || it.userId == owner.userId) }
            ?: ExamSchedule(owner.userId, term, emptyList())
        official.personalExams(manual.orEmpty(), imported, showImports).exams
            .distinct().sortedBy { it.startTime }
    }
}

/** 课表和今日课表只消费个人场次。浏览全校考表时未选中的行不属于个人日程。 */
@Single
class PersonalExamRepository(
    private val snapshots: AcademicSnapshotRepository,
    private val timetables: TimetableRepository,
    private val preferences: AppPreferenceRepository,
    private val display: ExamDisplayPreferences,
    private val exams: ExamRepository,
    private val session: SessionManager,
) {
    internal val enabled = preferences.observe(PreferenceKeys.TIMETABLE_SHOW_EXAMS)
        .map { it != "false" }.distinctUntilChanged()

    internal suspend fun setEnabled(value: Boolean) {
        preferences.set(PreferenceKeys.TIMETABLE_SHOW_EXAMS, value.toString())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    internal fun observe(owner: LocalAccount, term: Semester): Flow<List<CourseExam>> =
        enabled.flatMapLatest { visible ->
            if (!visible) return@flatMapLatest flowOf(emptyList())
            snapshots.personalExams(owner, term, display, timetables.observeSaved(owner, term))
        }.distinctUntilChanged().flowOn(Dispatchers.Default)

    private val requests = Mutex()

    // 只有打开课表时才补同步。小组件只观察本地数据，不触发登录或网络请求。
    internal suspend fun refresh(owner: LocalAccount, term: Semester, manual: Boolean) = requests.withLock {
        if (term != Semester.now() || !session.canSync(owner)) return@withLock
        val key = "exam:$term"
        if (!manual) {
            val saved = snapshots.readSnapshot(owner, key, ExamSchedule.serializer())
            if (saved != null && SyncPolicy.Daily.reuse(saved.syncedAtMillis)) return@withLock
        }
        snapshots.sync(session, owner, key, ExamSchedule.serializer()) {
            exams.getExamSchedule(term).also {
                check(it.semester == term && (owner.isDemo || it.userId == owner.userId))
            }
        }
        Unit
    }
}
