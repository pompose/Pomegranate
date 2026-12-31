package com.chow.pomegranate.ui.screen.feature

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chow.pomegranate.data.local.PreferenceKeys
import com.chow.pomegranate.repository.AcademicWeekRepository
import com.chow.pomegranate.repository.AppPreferenceRepository
import com.chow.pomegranate.repository.PersonalExamRepository
import com.chow.pomegranate.repository.SavedSchoolTimetable
import com.chow.pomegranate.repository.SchoolTimetableRepository
import com.chow.pomegranate.repository.TimetableRepository
import com.chow.pomegranate.repository.awaitSync
import com.chow.pomegranate.repository.currentLocalDate
import com.chow.pomegranate.repository.decodeSchoolFile
import com.chow.pomegranate.repository.reuseWithoutSync
import com.chow.pomegranate.repository.withAuditedCourses
import com.chow.pomegranate.repository.withSelectionCourses
import com.chow.pomegranate.service.academic.affairs.model.CourseTimetable
import com.chow.pomegranate.service.foundation.Campus
import com.chow.pomegranate.service.foundation.Semester
import com.chow.pomegranate.session.LocalAccount
import com.chow.pomegranate.session.SessionManager
import com.chow.pomegranate.session.SessionState
import com.chow.pomegranate.session.academicAction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import org.koin.core.annotation.KoinViewModel

internal enum class RoomImportError { InvalidFile, WrongSemester, SaveFailed }

internal data class EmptyRoomsState(
    val owner: LocalAccount? = null,
    val personal: RoomPersonalSchedule? = null,
    val schedules: List<RoomSchedule> = emptyList(),
    val importing: Boolean = false,
    val importError: RoomImportError? = null,
    val savedAt: Long? = null,
    val imported: Boolean = false,
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val loginRequired: Boolean = false,
    val failed: Boolean = false,
    val week: Int = 0,
    val campus: Campus = Campus.Canton,
)

internal fun observeRoomPlan(
    owner: LocalAccount,
    term: Semester,
    personal: TimetableRepository,
    exams: PersonalExamRepository,
) = combine(
    personal.observeSaved(owner, term),
    personal.observeSelectionCourses(owner, term),
    personal.observeAuditedCourses(owner, term),
    exams.observe(owner, term),
) { official, selected, audited, tests ->
    if (official != null && (official.semester != term || !owner.isDemo && official.userId != owner.userId)) {
        return@combine null
    }
    val enrolled = official.withSelectionCourses(owner, term, selected)
    if (enrolled?.courses.isNullOrEmpty()) return@combine null
    val courses = enrolled.withAuditedCourses(owner, term, audited)?.courses.orEmpty()
    RoomPersonalSchedule(courses, tests)
}

@KoinViewModel
internal class EmptyRoomsViewModel(
    private val timetables: SchoolTimetableRepository,
    private val session: SessionManager,
    private val weeks: AcademicWeekRepository,
    private val preferences: AppPreferenceRepository,
    private val personal: TimetableRepository,
    private val exams: PersonalExamRepository,
) : ViewModel() {
    private val dates = MutableStateFlow(currentLocalDate())
    private var semester = Semester.at(dates.value)
    private var observation: Job? = null
    private val mutableState = MutableStateFlow(EmptyRoomsState())
    val state: StateFlow<EmptyRoomsState> = mutableState
    private val mutableRefreshFailures = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val refreshFailures = mutableRefreshFailures.asSharedFlow()
    private var account: LocalAccount? = null
    private var request: Job? = null
    private var importJob: Job? = null
    private var pending: Pair<String, CourseTimetable>? = null
    val preview get() = pending?.second

    init {
        viewModelScope.launch {
            combine(session.localAccount, session.state, dates) { owner, status, date -> Triple(owner, status, date) }
                .distinctUntilChanged().collect { (owner, status, date) ->
                    if (request == null || owner != account || semester != Semester.at(date)) {
                        semester = Semester.at(date)
                        importJob?.cancel()
                        pending = null
                        account = owner
                        mutableState.value = EmptyRoomsState(owner = owner)
                        observeSchedule(owner, semester)
                        load(owner, false)
                    } else if (status == SessionState.Active && state.value.loginRequired) {
                        load(owner, false)
                    }
                }
        }
        // 从全校课表返回时，接收同一账号刚导入或更新的课表。
        viewModelScope.launch {
            timetables.savedByOwner.collect { saved ->
                val entries = saved[timetables.owner()] ?: return@collect
                val entry = entries.find { it.timetable.semester == semester }
                if (!state.value.loading && entry?.savedAt != state.value.savedAt) load(account, false)
            }
        }
    }

    fun updateDate(date: LocalDate) {
        dates.value = date
    }

    private fun observeSchedule(owner: LocalAccount?, term: Semester) {
        observation?.cancel()
        observation = viewModelScope.launch {
            launch {
                weeks.observe(dates).catch { emit(0) }.collect { week ->
                    mutableState.value = state.value.copy(week = week)
                }
            }
            if (owner == null) return@launch
            // 只订阅当前账号、本学期的本地数据。全校课表的导入和刷新不改写个人课表。
            observeRoomPlan(owner, term, personal, exams).catch { emit(null) }.collect { plan ->
                mutableState.value = state.value.copy(personal = plan)
            }
        }
    }

    fun prepareImport(open: suspend () -> ByteArray?, showPreview: () -> Unit) {
        if (state.value.loading || state.value.importing || pending != null) return
        importJob = viewModelScope.launch {
            mutableState.value = state.value.copy(importing = true, importError = null)
            try {
                val key = timetables.owner()
                val bytes = open() ?: return@launch
                val data = withContext(Dispatchers.Default) { decodeSchoolFile(bytes) }
                if (data.semester != semester) {
                    mutableState.value = state.value.copy(importError = RoomImportError.WrongSemester)
                    return@launch
                }
                pending = key to data
                showPreview()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableState.value = state.value.copy(importError = RoomImportError.InvalidFile)
            } finally {
                mutableState.value = state.value.copy(importing = false)
            }
        }
    }

    fun cancelImport() {
        pending = null
    }

    fun confirmImport() {
        val (key, data) = pending ?: return
        pending = null
        importJob = viewModelScope.launch {
            mutableState.value = state.value.copy(importing = true)
            try {
                timetables.importTimetable(key, data)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableState.value = state.value.copy(importError = RoomImportError.SaveFailed)
            } finally {
                mutableState.value = state.value.copy(importing = false)
            }
        }
    }

    fun refresh() {
        if (!state.value.loading && !state.value.importing && pending == null) load(account, refresh = true)
    }

    private fun load(owner: LocalAccount?, refresh: Boolean) {
        request?.cancel()
        val current = state.value
        mutableState.value = if (refresh) {
            current.copy(loading = true, refreshing = current.savedAt != null, failed = false, loginRequired = false)
        } else {
            EmptyRoomsState(owner = owner, personal = current.personal, week = current.week, campus = current.campus)
        }
        request = viewModelScope.launch(academicAction(refresh)) {
            try {
                if (!refresh) {
                    val preferred = preferences.get(PreferenceKeys.CAMPUS)?.toIntOrNull()
                    mutableState.value = state.value.copy(
                        campus = Campus.entries.getOrNull(preferred ?: -1) ?: Campus.Canton,
                    )
                }
                // 访客手动刷新只重读本地文件，读取期间保留原列表和筛选。
                if (!refresh || owner == null) {
                    val saved = timetables.readSavedEntry(owner, semester)
                    if (saved != null) {
                        display(saved)
                        if (owner == null || saved.reuseWithoutSync()) return@launch
                    }
                }
                if (owner == null) {
                    mutableState.value = state.value.copy(
                        loginRequired = true, schedules = emptyList(), savedAt = null, imported = false,
                    )
                    return@launch
                }
                if (!session.awaitSync(owner, manual = refresh)) {
                    mutableState.value = state.value.copy(loginRequired = true)
                    return@launch
                }
                timetables.syncForDisplay(semester, refresh, owner)
                val updated = checkNotNull(timetables.readSavedEntry(owner, semester))
                if (updated.savedAt != state.value.savedAt || refresh) display(updated)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (state.value.refreshing) mutableRefreshFailures.tryEmit(Unit)
                else mutableState.value = state.value.copy(failed = true)
            } finally {
                if (account == owner && isActive) {
                    mutableState.value = state.value.copy(loading = false, refreshing = false)
                }
            }
        }
    }

    private suspend fun display(entry: SavedSchoolTimetable) {
        val schedules = withContext(Dispatchers.Default) { entry.timetable.roomSchedules() }
        mutableState.value = state.value.copy(
            schedules = schedules,
            savedAt = entry.savedAt,
            imported = entry.imported,
            loginRequired = false,
        )
    }
}
