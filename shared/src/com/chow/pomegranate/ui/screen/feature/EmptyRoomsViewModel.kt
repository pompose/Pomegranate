package com.chow.pomegranate.ui.screen.feature

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chow.pomegranate.data.local.PreferenceKeys
import com.chow.pomegranate.repository.AcademicWeekRepository
import com.chow.pomegranate.repository.AppPreferenceRepository
import com.chow.pomegranate.repository.SavedSchoolTimetable
import com.chow.pomegranate.repository.SchoolTimetableRepository
import com.chow.pomegranate.repository.awaitSync
import com.chow.pomegranate.repository.currentLocalDate
import com.chow.pomegranate.repository.decodeSchoolFile
import com.chow.pomegranate.repository.reuseWithoutSync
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.core.annotation.KoinViewModel

internal enum class RoomImportError { InvalidFile, WrongSemester, SaveFailed }

internal data class EmptyRoomsState(
    val schedules: List<RoomSchedule> = emptyList(),
    val importing: Boolean = false,
    val importError: RoomImportError? = null,
    val savedAt: Long? = null,
    val imported: Boolean = false,
    val loading: Boolean = true,
    val loginRequired: Boolean = false,
    val failed: Boolean = false,
    val week: Int = 0,
    val campus: Campus = Campus.Canton,
)

@KoinViewModel
internal class EmptyRoomsViewModel(
    private val timetables: SchoolTimetableRepository,
    private val session: SessionManager,
    private val weeks: AcademicWeekRepository,
    private val preferences: AppPreferenceRepository,
) : ViewModel() {
    val today = currentLocalDate()
    private val semester = Semester.at(today)
    private val mutableState = MutableStateFlow(EmptyRoomsState())
    val state: StateFlow<EmptyRoomsState> = mutableState
    private var account: LocalAccount? = null
    private var request: Job? = null
    private var importJob: Job? = null
    private var pending: Pair<String, CourseTimetable>? = null
    val preview get() = pending?.second

    init {
        viewModelScope.launch {
            combine(session.localAccount, session.state) { owner, status -> owner to status }
                .distinctUntilChanged().collect { (owner, status) ->
                    if (request == null || owner != account) {
                        importJob?.cancel()
                        pending = null
                        account = owner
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
        if (!state.value.loading && !state.value.importing) load(account, account != null)
    }

    private fun load(owner: LocalAccount?, refresh: Boolean) {
        request?.cancel()
        if (!refresh) mutableState.value = EmptyRoomsState()
        request = viewModelScope.launch(academicAction(refresh)) {
            try {
                mutableState.value = state.value.copy(loading = true, failed = false)
                if (!refresh) {
                    val preferred = preferences.get(PreferenceKeys.CAMPUS)?.toIntOrNull()
                    mutableState.value = state.value.copy(
                        week = weeks.get(today),
                        campus = Campus.entries.getOrNull(preferred ?: -1) ?: Campus.Canton,
                    )
                    val saved = timetables.readSavedEntry(owner, semester)
                    if (saved != null) {
                        display(saved)
                        if (owner == null || saved.reuseWithoutSync()) return@launch
                    }
                }
                if (owner == null || !session.awaitSync(owner, manual = refresh)) {
                    mutableState.value = state.value.copy(loginRequired = true)
                    return@launch
                }
                timetables.syncForDisplay(semester, refresh, owner)
                val updated = checkNotNull(timetables.readSavedEntry(owner, semester))
                if (updated.savedAt != state.value.savedAt || refresh) display(updated)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableState.value = state.value.copy(failed = true)
            } finally {
                if (account == owner && isActive) mutableState.value = state.value.copy(loading = false)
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
