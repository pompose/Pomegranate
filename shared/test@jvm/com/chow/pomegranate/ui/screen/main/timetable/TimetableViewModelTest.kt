package com.chow.pomegranate.ui.screen.main.timetable

import androidx.lifecycle.viewModelScope
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.chow.pomegranate.Res
import com.chow.pomegranate.course_round_unavailable
import com.chow.pomegranate.data.local.AppDatabase
import com.chow.pomegranate.data.local.PreferenceKeys
import com.chow.pomegranate.repository.*
import com.chow.pomegranate.service.academic.affairs.api.AcademicAffairs
import com.chow.pomegranate.service.academic.affairs.model.CourseRoundUnavailable
import com.chow.pomegranate.service.academic.affairs.model.CourseSearchParam
import com.chow.pomegranate.service.academic.affairs.model.CourseSelectCategory
import com.chow.pomegranate.service.academic.affairs.model.CourseSearchResponse
import com.chow.pomegranate.service.academic.affairs.demo.MockAcademicAffairs
import com.chow.pomegranate.service.academic.affairs.internal.RoutedAcademicAffairs
import com.chow.pomegranate.service.foundation.Semester
import com.chow.pomegranate.session.*
import com.chow.pomegranate.session_expired
import com.chow.pomegranate.ui.component.CourseBadge
import com.chow.pomegranate.ui.screen.feature.CourseSelectionUiState
import com.chow.pomegranate.ui.screen.feature.CourseSelectionViewModel
import com.chow.pomegranate.ui.screen.feature.awaitCourseOpening
import com.chow.pomegranate.utils.campusZone
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*
import kotlinx.datetime.*
import java.nio.file.Files
import kotlin.io.path.deleteIfExists
import kotlin.test.*
import kotlin.time.Clock

@OptIn(ExperimentalCoroutinesApi::class)
class TimetableViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun teardown() {
        Dispatchers.resetMain()
    }

    @Test
    fun aNewSessionStartsOnTodayInsteadOfThePreviouslyBrowsedWeek() = runTest(dispatcher) {
        withFixture { preferences, service, _, model ->
            preferences.set(PreferenceKeys.WEEK, "8")
            val owner = service.enrollment.getTimetable(Semester.now()).ownerKey()
            preferences.set("timetable_last_week:$owner", "9")
            val first = model()
            val _ = first.uiState.first { it is TimetableUiState.Success }
            advanceUntilIdle()
            val today = Clock.System.now().toLocalDateTime(campusZone).date
            assertEquals(8, first.week.value)
            assertEquals(today, first.focusedDate.value)
            first.setWeek(9)
            first.selectDate(today.plus(DatePeriod(days = 7)))
            val reopened = model()
            val _ = reopened.uiState.first { it is TimetableUiState.Success }
            advanceUntilIdle()
            assertEquals(8, reopened.week.value)
            assertEquals(today, reopened.focusedDate.value)
            assertEquals(today.dayOfWeek.ordinal, reopened.selectedDay.value)
            assertEquals(8, AcademicWeekRepository(preferences).get(today))
        }
    }

    @Test
    fun cachedExamsWaitForCoursesThenUseTheGridIfTheRequestFails() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        var fail = false
        withFixture(onRequest = { operation ->
            if (operation == "enrollment.getTimetable" && fail) {
                gate.await()
                error("Course request failed")
            }
        }) { preferences, service, repository, model ->
            val semester = Semester.now()
            val expected = service.enrollment.getExamSchedule(semester).exams
            AcademicWeekRepository(preferences).set(18)
            val previous = model()
            val _ = previous.uiState.first { it is TimetableUiState.Success && it.exams == expected }
            previous.viewModelScope.cancel()
            repository.deleteSaved(LocalAccount(MockAcademicAffairs.USER_ID), semester)
            fail = true
            val screen = model()
            advanceUntilIdle()
            assertIs<TimetableUiState.Loading>(screen.uiState.value)
            gate.complete(Unit)
            val ready = screen.uiState.filterIsInstance<TimetableUiState.Success>()
            val fallback = ready.first { it.exams.isNotEmpty() }
            assertTrue(fallback.examOnly)
            assertEquals(18, fallback.week)
            assertTrue(fallback.timetable.courses.isEmpty())
            assertEquals(expected, fallback.exams)
            assertNull(repository.readSaved(LocalAccount(MockAcademicAffairs.USER_ID), semester))
            screen.setWeek(17)
            screen.setShowExams(false)
            val _ = screen.uiState.first { it is TimetableUiState.Error }
            screen.setShowExams(true)
            assertEquals(17, ready.first { it.examOnly }.week)
            fail = false
            screen.refresh()
            val restored = ready.first { !it.examOnly }
            assertEquals(17, restored.week)
            assertTrue(restored.timetable.courses.isNotEmpty())
            assertEquals(expected, restored.exams)
        }
    }

    @Test
    fun deletingOnlyTheCourseSnapshotKeepsExamsInTheTimetable() = runTest(dispatcher) {
        withFixture { preferences, _, repository, model ->
            val semester = Semester.now()
            AcademicWeekRepository(preferences).set(0)
            val screen = model()
            val ready = screen.uiState.filterIsInstance<TimetableUiState.Success>()
            val original = ready.first { it.exams.isNotEmpty() }
            repository.deleteSaved(LocalAccount(MockAcademicAffairs.USER_ID), semester)
            screen.onOfflineTimetableDeleted(semester)
            val fallback = ready.first { it.examOnly }
            assertEquals(0, fallback.week)
            assertEquals(original.exams, fallback.exams)
            assertTrue(fallback.timetable.courses.isEmpty())
            screen.setShowExams(false)
            val _ = screen.uiState.first { it == TimetableUiState.NotSaved }
        }
    }

    @Test
    fun examPreferenceControlsSyncAndRestoresTheSamePersonalSchedule() = runTest(dispatcher) {
        var requests = 0
        val refreshed = CompletableDeferred<Unit>()
        withFixture(onRequest = {
            if (it == "enrollment.getExamSchedule" && ++requests == 2) refreshed.complete(Unit)
        }) { preferences, _, _, model ->
            preferences.set(PreferenceKeys.TIMETABLE_SHOW_EXAMS, "false")
            val viewModel = model()
            val _ = viewModel.uiState.first { it is TimetableUiState.Success }
            advanceUntilIdle()
            assertEquals(0, requests)
            viewModel.setShowExams(true)
            val states = viewModel.uiState.filterIsInstance<TimetableUiState.Success>()
            val saved = states.first { it.exams.isNotEmpty() }.exams
            assertEquals(1, requests)
            viewModel.setShowExams(false)
            val _ = states.first { it.exams.isEmpty() }
            viewModel.setShowExams(true)
            assertEquals(saved, states.first { it.exams.isNotEmpty() }.exams)
            advanceUntilIdle()
            assertEquals(1, requests)
            viewModel.refresh()
            refreshed.await()
            advanceUntilIdle()
            assertEquals(2, requests)
        }
    }

    @Test
    fun badgeVisibilityIsIndependentAndRestoredAlongsideOtherWeeks() = runTest(dispatcher) {
        withFixture { _, _, _, model ->
            val first = model()
            advanceUntilIdle()
            assertEquals(setOf(CourseBadge.Selection, CourseBadge.Audit), first.visibleBadges.value)
            first.setBadgeVisible(CourseBadge.Selection, false)
            first.setShowOtherWeeks(true)
            advanceUntilIdle()
            assertEquals(setOf(CourseBadge.Audit), first.visibleBadges.value)

            val reopened = model()
            advanceUntilIdle()
            assertEquals(setOf(CourseBadge.Audit), reopened.visibleBadges.value)
            assertTrue(reopened.showOtherWeeks.value)
            reopened.setBadgeVisible(CourseBadge.Audit, false)
            advanceUntilIdle()
            assertTrue(reopened.visibleBadges.value.isEmpty())
            reopened.setBadgeVisible(CourseBadge.Selection, true)
            advanceUntilIdle()
            val restored = model()
            advanceUntilIdle()
            assertEquals(setOf(CourseBadge.Selection), restored.visibleBadges.value)
            assertTrue(restored.showOtherWeeks.value)
        }
    }

    @Test
    fun chosenDayAndWeekViewsAreRestoredByNewSessions() = runTest(dispatcher) {
        withFixture { preferences, _, _, model ->
            val first = model()
            advanceUntilIdle()
            assertNull(first.dayView.value)

            first.setDayView(true)
            val _ = preferences.observe(PreferenceKeys.TIMETABLE_DAY_VIEW).first { it == "true" }
            val reopened = model()
            assertEquals(true, reopened.dayView.first { it != null })

            reopened.setDayView(false)
            val _ = preferences.observe(PreferenceKeys.TIMETABLE_DAY_VIEW).first { it == "false" }
            assertEquals(false, model().dayView.first { it != null })
        }
    }

    @Test
    fun returningToTheTimetableDoesNotReplayTheSameTimestamp() = runTest(dispatcher) {
        var requests = 0
        withFixture(onRequest = { if (it == "enrollment.getTimetable") requests++ }) { _, _, _, model ->
            val screen = model()
            val timestamp = assertNotNull(screen.cachedAtMillis.first { it != null })
            assertTrue(screen.consumeTimestamp(timestamp))
            repeat(3) {
                screen.updateDate(Clock.System.now().toLocalDateTime(campusZone).date)
                advanceUntilIdle()
                assertEquals(timestamp, screen.cachedAtMillis.value)
                assertFalse(screen.consumeTimestamp(timestamp))
            }
            assertEquals(1, requests)
            val reopened = model()
            assertEquals(timestamp, reopened.cachedAtMillis.first { it != null })
            assertTrue(reopened.consumeTimestamp(timestamp))
            assertEquals(1, requests)
            reopened.refresh()
            advanceUntilIdle()
            assertEquals(2, requests)
        }
    }

    @Test
    fun timestampFollowsTheSavedTimetableAcrossRefreshAndReopen() = runTest(dispatcher) {
        withFixture { _, _, repository, model ->
            val screen = model()
            val semester = Semester.now()
            val account = LocalAccount(MockAcademicAffairs.USER_ID)
            val _ = screen.cachedAtMillis.first { it != null }
            screen.refresh()
            val _ = screen.isRefreshing.first { it }
            val _ = screen.isRefreshing.first { !it }
            val saved = assertNotNull(repository.cachedTimetable(account, semester))
            assertEquals(saved.syncedAtMillis, screen.cachedAtMillis.value)
            val reopened = model()
            assertEquals(saved.syncedAtMillis, reopened.cachedAtMillis.first { it != null })
            assertFalse(reopened.isUpdating.value)
            reopened.onOfflineTimetableDeleted(semester)
            advanceUntilIdle()
            assertNull(reopened.cachedAtMillis.value)
        }
    }

    @Test
    fun refreshKeepsTemporaryNavigationAndReturningToTodayResetsIt() = runTest(dispatcher) {
        withFixture { preferences, _, _, model ->
            preferences.set(PreferenceKeys.WEEK, "8")
            val viewModel = model()
            val _ = viewModel.uiState.first { it is TimetableUiState.Success }
            advanceUntilIdle()
            val today = Clock.System.now().toLocalDateTime(campusZone).date
            val nextWeek = today.plus(DatePeriod(days = 7))
            viewModel.setWeek(9)
            viewModel.selectDate(nextWeek)
            viewModel.refresh()
            advanceUntilIdle()
            assertEquals(9, viewModel.week.value)
            assertEquals(nextWeek, viewModel.focusedDate.value)
            viewModel.returnToToday()
            assertEquals(8, viewModel.week.value)
            assertEquals(today, viewModel.focusedDate.value)
            assertEquals(8, AcademicWeekRepository(preferences).get(today))
        }
    }

    @Test
    fun crossingIntoAnotherWeekUpdatesTheCalendarWithoutSavingTemporaryBrowsing() =
        runTest(dispatcher) {
            withFixture { preferences, _, _, model ->
                val today = LocalDate(2026, 11, 8)
                AcademicWeekRepository(preferences).set(8, today)
                val viewModel = model()
                viewModel.updateDate(today)
                val _ = viewModel.uiState.first { it is TimetableUiState.Success }
                advanceUntilIdle()
                viewModel.setWeek(12)
                val nextWeek = today.plus(DatePeriod(days = 7))
                viewModel.updateDate(nextWeek)
                advanceUntilIdle()
                assertEquals(9, viewModel.currentWeek.value)
                assertEquals(9, viewModel.week.value)
                assertEquals(nextWeek, viewModel.focusedDate.value)
                assertEquals(8, AcademicWeekRepository(preferences).get(today))
            }
        }

    @Test
    fun courseSearchFallsBackToServerOnlyWhenUnfilteredAndDebouncesQuickInput() = runTest(dispatcher) {
        withFixture { preferences, demo, repository, _ ->
            val session = LoggedInTimetableSession()
            val requests = mutableListOf<CourseSearchParam.CrossGrade>()
            val service = object : AcademicAffairs by demo {
                override val courseSystem = object : AcademicAffairs.CourseSystem by demo.courseSystem {
                    override suspend fun searchCourses(params: CourseSearchParam) =
                        demo.courseSystem.searchCourses(params).also {
                            if (params is CourseSearchParam.CrossGrade) requests += params
                        }
                }
            }
            val selection = CourseSelectionRepository(service, session, memoryAcademicSnapshots())
            val workspace = CourseSelectionWorkspace(preferences, session, DemoModeRepository(preferences), selection)
            val rules = ClassroomReplacementRepository(preferences)
            rules.save(null, "大学体育", "大体", NameReplacementTarget.Course)
            val screen = CourseSelectionViewModel(selection, session, repository, workspace, rules)
            try {
                suspend fun settled() = screen.uiState.first {
                    it is CourseSelectionUiState.Success && !it.isSearching && !screen.isRefreshing.value
                } as CourseSelectionUiState.Success
                val general = screen.uiState.first {
                    it is CourseSelectionUiState.Success && it.searchResults.isNotEmpty()
                } as CourseSelectionUiState.Success
                val category = CourseSelectCategory.CrossGrade
                val preview = screen.categoryPage(general, category)
                assertTrue(preview.needsFilters)
                assertFalse(preview.isSearching)
                assertTrue(preview.searchResults.isEmpty())
                val uncached = screen.categoryPage(general, CourseSelectCategory.Optional)
                assertTrue(uncached.isSearching)
                assertTrue(uncached.searchResults.isEmpty())
                assertSame(general, screen.uiState.value)
                screen.submitKeyword(CourseSelectCategory.General, "只在本地")
                screen.search(category = category)
                assertTrue(settled().needsFilters)
                assertTrue(requests.isEmpty())
                screen.submitKeyword(category, "大")
                screen.submitKeyword(category, "大体")
                assertFalse(settled().appendError)
                assertEquals("大学体育", requests.single().query)
                screen.search("大体", filters = CourseSearchFilters(expandAliases = false))
                assertFalse(settled().appendError)
                assertEquals("大体", requests.last().query)
                screen.search("羽球", filters = CourseSearchFilters(courseName = "体育", teacher = "张"))
                assertFalse(settled().appendError)
                assertEquals("体育", requests.last().query)
                assertEquals("张", requests.last().teacher)
                screen.search("网球")
                assertFalse(settled().appendError)
                assertEquals(3, requests.size)
                screen.search(category = CourseSelectCategory.General)
                assertEquals("只在本地", settled().query)
                screen.search(category = category)
                assertEquals("网球", settled().query)
                screen.search(filters = CourseSearchFilters())
                assertTrue(settled().needsFilters)
                assertEquals("", settled().query)
                assertEquals(3, requests.size)
            } finally {
                screen.viewModelScope.cancel()
            }
        }
    }

    @Test
    fun courseAppendIgnoresStaleEventsAndRetriesTheFailedPage() = runTest(dispatcher) {
        withFixture { preferences, demo, repository, _ ->
            val session = LoggedInTimetableSession()
            val requests = mutableListOf<Int>()
            val service = object : AcademicAffairs by demo {
                override val courseSystem = object : AcademicAffairs.CourseSystem by demo.courseSystem {
                    override suspend fun searchCourses(params: CourseSearchParam): CourseSearchResponse {
                        val index = params.pageIndex
                        requests += index
                        if (index == 2 && requests.count { it == 2 } == 1) error("offline")
                        val page = demo.courseSystem.searchCourses(CourseSearchParam.General(pageSize = 20))
                        val course = page.items.first().copy(
                            id = "id-$index", name = if (index == 0 || index == 5) "羽毛球" else "篮球",
                        )
                        return page.copy(items = listOf(course), filteredCount = 120)
                    }
                }
            }
            val selection = CourseSelectionRepository(service, session, memoryAcademicSnapshots())
            val workspace = CourseSelectionWorkspace(preferences, session, DemoModeRepository(preferences), selection)
            val screen = CourseSelectionViewModel(
                selection, session, repository, workspace, ClassroomReplacementRepository(preferences),
            )
            try {
                suspend fun settled() = screen.uiState.first {
                    it is CourseSelectionUiState.Success && !it.isSearching && !screen.isRefreshing.value
                } as CourseSelectionUiState.Success
                val _ = screen.uiState.first { it is CourseSelectionUiState.Success && it.searchResults.isNotEmpty() }
                val initial = settled()
                screen.search("羽球")
                val filtered = settled()
                screen.continueSearch(initial)
                screen.continueSearch(filtered)
                screen.continueSearch(filtered)
                val failed = settled()
                assertTrue(failed.appendError)
                assertEquals(listOf(0, 1, 2), requests)
                assertEquals(filtered.searchResults, failed.searchResults)
                screen.continueSearch(failed)
                assertEquals(failed.searchVersion, settled().searchVersion)
                screen.continueSearch(failed, retry = true)
                val resumed = settled()
                assertFalse(resumed.appendError)
                assertTrue(resumed.hasMore)
                assertEquals(listOf(0, 1, 2, 2, 3, 4), requests)
                screen.continueSearch(filtered)
                assertEquals(resumed.searchVersion, settled().searchVersion)
                screen.continueSearch(resumed)
                val end = settled()
                assertFalse(end.hasMore)
                assertEquals(listOf("id-0", "id-5"), end.searchResults.map { it.id })
                screen.continueSearch(end)
                assertEquals(end.searchVersion, settled().searchVersion)
                assertEquals(listOf(0, 1, 2, 2, 3, 4, 5), requests)
            } finally {
                screen.viewModelScope.cancel()
            }
        }
    }

    @Test
    fun courseLoginFailuresAllowRetryAndResumeAfterSigningIn() = runTest(dispatcher) {
        withFixture { preferences, demo, repository, _ ->
            val session = object : SessionManager by LoggedInTimetableSession() {
                override val state = MutableStateFlow<SessionState>(SessionState.Inactive)
                var attempts = 0
                override suspend fun prepareLogin(secondClassroom: Boolean, manual: Boolean): Boolean? {
                    assertTrue(manual)
                    if (++attempts == 1) throw java.io.IOException("offline")
                    state.value = SessionState.Active
                    return true
                }
            }
            val selection = CourseSelectionRepository(demo, session, memoryAcademicSnapshots())
            val workspace = CourseSelectionWorkspace(preferences, session, DemoModeRepository(preferences), selection)
            val screen = CourseSelectionViewModel(selection, session, repository, workspace, ClassroomReplacementRepository(preferences))
            try {
                assertIs<CourseSelectionUiState.LoginFailed>(screen.uiState.first { it !is CourseSelectionUiState.Loading })
                screen.refresh()
                val _ = screen.uiState.first { it is CourseSelectionUiState.Success }
                assertEquals(2, session.attempts)
                session.state.value = SessionState.Expired
                assertEquals(
                    CourseSelectionUiState.LoginFailed(Res.string.session_expired),
                    screen.uiState.first { it is CourseSelectionUiState.LoginFailed },
                )
                session.state.value = SessionState.Active
                val _ = screen.uiState.first { it is CourseSelectionUiState.Success }
                assertEquals(2, session.attempts)
            } finally {
                screen.viewModelScope.cancel()
            }
        }
    }

    @Test
    fun checksAccelerateBeforeOpeningAndSkipMissedSlots() = runTest(dispatcher) {
        val target = Clock.System.now()
        suspend fun schedule(duration: Long): List<Long> {
            val start = currentTime
            val attempts = mutableListOf<Long>()
            fun remaining() = duration - (currentTime - start)
            awaitCourseOpening(
                target,
                now = { target - remaining().milliseconds },
                onEarlyCheck = { attempts.add(remaining()) },
            ) {}
            assertEquals(0L, remaining())
            return attempts
        }
        assertEquals(listOf(5000L, 2500L, 1000L, 500L), schedule(6100))
        assertEquals(listOf(800L, 500L), schedule(800))
        assertTrue(schedule(0).isEmpty())
    }

    @Test
    fun slowEarlyCheckReleasesEntranceAtOpeningWithoutUsingARetry() = checkSlowOpening(manual = false)

    @Test
    fun slowManualRefreshDoesNotDelayOpeningOrReloadCoursesAfterEntry() = checkSlowOpening(manual = true)

    private fun checkSlowOpening(manual: Boolean) = runTest(dispatcher) {
        withFixture { preferences, demo, repository, _ ->
            val session = LoggedInTimetableSession()
            val active = demo.courseSystem.getEntrances().single()
            val scheduled = active.copy(
                id = "",
                startTime = (Clock.System.now() + 5000.milliseconds).toLocalDateTime(campusZone),
            )
            var lists = 0
            var selectedLoads = 0
            var cancelled = false
            val service = object : AcademicAffairs by demo {
                override val courseSystem = object : AcademicAffairs.CourseSystem by demo.courseSystem {
                    override suspend fun getSelectedCourses() = demo.courseSystem.getSelectedCourses().also {
                        selectedLoads++
                    }

                    override suspend fun getEntrances() = when (++lists) {
                        1 -> listOf(scheduled)
                        2 -> try {
                            delay(8500)
                            listOf(scheduled)
                        } finally {
                            cancelled = !currentCoroutineContext().isActive
                        }
                        else -> listOf(active)
                    }
                }
            }
            val selection = CourseSelectionRepository(service, session, memoryAcademicSnapshots())
            val workspace = CourseSelectionWorkspace(preferences, session, DemoModeRepository(preferences), selection)
            val screen = CourseSelectionViewModel(selection, session, repository, workspace, ClassroomReplacementRepository(preferences))
            try {
                val waiting = screen.uiState.first { it is CourseSelectionUiState.Waiting } as CourseSelectionUiState.Waiting
                val start = currentTime
                if (manual) screen.refresh() else screen.checkOpening(waiting, early = true)
                runCurrent()
                repeat(3) { screen.refresh() }
                screen.checkOpening(waiting, early = true)
                assertEquals(2, lists)
                advanceTimeBy(5000)
                screen.checkOpening(waiting)
                runCurrent()
                assertEquals(5000L, currentTime - start)
                assertTrue(cancelled)
                assertEquals(3, lists)
                assertIs<CourseSelectionUiState.Success>(screen.uiState.value)
                assertEquals(1, selectedLoads)
                screen.refresh()
                advanceUntilIdle()
                assertEquals(2, selectedLoads)
            } finally {
                screen.viewModelScope.cancel()
            }
        }
    }

    @Test
    fun earlySuccessStillWinsWhenOpeningRequestStallsAndEarlyFailuresPreserveRetries() = runTest(dispatcher) {
        withFixture { preferences, demo, repository, _ ->
            for (scenario in listOf("stalled", "rejected", "bothFailed")) {
                val earlySuccess = scenario != "bothFailed"
                val session = LoggedInTimetableSession()
                val gate = CompletableDeferred<Unit>()
                var dueCancelled = false
                val round = demo.courseSystem.getEntrances().single().copy(
                    startTime = (Clock.System.now() + 1.minutes).toLocalDateTime(campusZone),
                )
                var attempts = 0
                var lists = 0
                val service = object : AcademicAffairs by demo {
                    override val courseSystem = object : AcademicAffairs.CourseSystem by demo.courseSystem {
                        override suspend fun getEntrances() = if (++lists == 1) listOf(round) else emptyList()
                        override suspend fun enterCourseSystem(id: String, entryLink: String?) {
                            attempts++
                            if (attempts == 1) throw CourseRoundUnavailable(Res.string.course_round_unavailable)
                            if (attempts == 3 && scenario == "rejected") {
                                throw CourseRoundUnavailable(Res.string.course_round_unavailable)
                            }
                            if (attempts == 3 && scenario == "stalled") {
                                try {
                                    awaitCancellation()
                                } finally {
                                    dueCancelled = true
                                }
                            }
                            gate.await()
                            if (!earlySuccess) throw java.io.IOException("busy")
                        }
                    }
                }
                val selection = CourseSelectionRepository(service, session, memoryAcademicSnapshots())
                val workspace = CourseSelectionWorkspace(preferences, session, DemoModeRepository(preferences), selection)
                val screen = CourseSelectionViewModel(selection, session, repository, workspace, ClassroomReplacementRepository(preferences))
                try {
                    val waiting = screen.uiState.first { it is CourseSelectionUiState.Waiting } as CourseSelectionUiState.Waiting
                    screen.checkOpening(waiting, early = true)
                    val _ = screen.isRefreshing.first { !it }
                    assertSame(waiting, screen.uiState.value)
                    assertEquals(1, attempts)
                    screen.checkOpening(waiting, early = true)
                    screen.checkOpening(waiting, early = true)
                    runCurrent()
                    assertEquals(2, attempts)
                    val due = launch { screen.checkOpening(waiting) }
                    runCurrent()
                    assertEquals(3, attempts)
                    assertFalse(due.isCompleted)
                    repeat(3) { screen.refresh() }
                    gate.complete(Unit)
                    due.join()
                    val result = screen.uiState.first { it !== waiting }
                    if (earlySuccess) {
                        assertIs<CourseSelectionUiState.Success>(result)
                        assertEquals(round, selection.enterRound())
                        assertEquals(scenario == "stalled", dueCancelled)
                    } else {
                        // 两路都失败时，从首次重试开始，不立即发送第三个请求。
                        assertIs<CourseSelectionUiState.Waiting>(result)
                        assertEquals(1, result.retryNumber)
                    }
                    assertEquals(1, lists)
                    assertEquals(3, attempts)
                } finally {
                    screen.viewModelScope.cancel()
                }
            }
        }
    }

    @Test
    fun refreshAndCountdownEnterOnceWhenThePortalPublishesTheLink() = runTest(dispatcher) {
        withFixture { preferences, demo, repository, _ ->
            // 未公布时间时手动刷新，已公布时覆盖立即成功、重试成功、重试耗尽及会话过期。
            for ((scheduled, failures) in listOf(false to 0, true to 0, true to 2, true to 4, true to -1)) {
                val loginModes = mutableListOf<Boolean>()
                val session = object : SessionManager by LoggedInTimetableSession() {
                    override suspend fun prepareLogin(secondClassroom: Boolean, manual: Boolean): Boolean {
                        assertFalse(secondClassroom)
                        loginModes.add(manual)
                        return false
                    }

                    override suspend fun awaitLogin() = prepareLogin(false, false)
                }
                var open = false
                var entries = 0
                var lists = 0
                val service = object : AcademicAffairs by demo {
                    override val courseSystem = object : AcademicAffairs.CourseSystem by demo.courseSystem {
                        override suspend fun getEntrances() = demo.courseSystem.getEntrances().let { rounds ->
                            lists++
                            when {
                                open -> rounds
                                !scheduled -> emptyList()
                                else -> listOf(rounds.single().copy(
                                    id = "",
                                    startTime = (Clock.System.now() + 1.minutes).toLocalDateTime(campusZone),
                                ))
                            }
                        }

                        override suspend fun enterCourseSystem(id: String, entryLink: String?) {
                            entries++
                            if (failures == -1) throw SessionExpiredException()
                            if (entries <= failures) throw java.io.IOException("busy")
                            demo.courseSystem.enterCourseSystem(id, entryLink)
                        }
                    }
                }
                val selection = CourseSelectionRepository(service, session, memoryAcademicSnapshots())
                val workspace = CourseSelectionWorkspace(preferences, session, DemoModeRepository(preferences), selection)
                val screen = CourseSelectionViewModel(selection, session, repository, workspace, ClassroomReplacementRepository(preferences))
                try {
                    val waiting = screen.uiState.first { it is CourseSelectionUiState.Waiting } as CourseSelectionUiState.Waiting
                    assertEquals(scheduled, waiting.nextRound != null)
                    assertEquals(0, entries)
                    assertEquals(listOf(true), loginModes)
                    if (!scheduled) {
                        screen.checkOpening(waiting)
                        val _ = screen.uiState.first { it !== waiting }
                        assertEquals(listOf(true, false), loginModes)
                    }
                    loginModes.clear()
                    open = true
                    var last = screen.uiState.value as CourseSelectionUiState.Waiting
                    if (scheduled) {
                        val start = currentTime
                        val ticks = mutableListOf<Long>()
                        awaitCourseOpening(waiting.retryAt, {
                            waiting.retryAt - 1250.milliseconds + (currentTime - start).milliseconds
                        }) { ticks.add(it) }
                        assertEquals(listOf(2L, 1L, 0L), ticks)
                        assertEquals(1250L, currentTime - start)
                        screen.checkOpening(waiting)
                    } else {
                        screen.refresh()
                    }
                    val retries = failures.coerceIn(0, 3)
                    repeat(retries) { index ->
                        val retry = screen.uiState.first { it !== last } as CourseSelectionUiState.Waiting
                        assertEquals(index + 1, retry.retryNumber)
                        assertTrue((retry.retryAt - Clock.System.now()).inWholeMilliseconds in
                            ((1000L shl index) - 500)..(1000L shl index))
                        last = retry
                        screen.checkOpening(retry)
                    }
                    val result = screen.uiState.first { it !== last }
                    when (failures) {
                        -1 -> assertEquals(CourseSelectionUiState.LoginFailed(Res.string.session_expired), result)
                        in 0..3 -> assertIs<CourseSelectionUiState.Success>(result)
                        else -> assertIs<CourseSelectionUiState.Error>(result)
                    }
                    screen.checkOpening(waiting)
                    runCurrent()
                    assertEquals(listOf(true) + List(retries) { false }, loginModes)
                    assertEquals((if (scheduled) 2 else 3) + retries, lists)
                    assertEquals(1 + retries, entries)
                } finally {
                    screen.viewModelScope.cancel()
                }
            }
        }
    }

    @Test
    fun coursePagesLoadAndRetryIndependentlyAfterEnteringOnce() = runTest(dispatcher) {
        withFixture { preferences, demo, repository, _ ->
            val session = LoggedInTimetableSession()
            val creditGate = CompletableDeferred<Unit>()
            var entries = 0
            var selections = 0
            var searches = 0
            var credits = 0
            val service = object : AcademicAffairs by demo {
                override val courseSystem = object : AcademicAffairs.CourseSystem by demo.courseSystem {
                    override suspend fun enterCourseSystem(id: String, entryLink: String?) {
                        entries++
                        demo.courseSystem.enterCourseSystem(id, entryLink)
                    }

                    override suspend fun getCreditSummary() = demo.courseSystem.getCreditSummary().also {
                        creditGate.await()
                        if (++credits == 1) error("Bad encoding")
                    }

                    override suspend fun getSelectedCourses() = demo.courseSystem.getSelectedCourses().also {
                        if (++selections == 1) error("No child at index: 0")
                    }

                    override suspend fun searchCourses(params: CourseSearchParam) =
                        demo.courseSystem.searchCourses(params).also {
                            if (++searches == 1) error("Search unavailable")
                        }
                }
            }
            val selection = CourseSelectionRepository(service, session, memoryAcademicSnapshots())
            val workspace = CourseSelectionWorkspace(preferences, session, DemoModeRepository(preferences), selection)
            val screen = CourseSelectionViewModel(selection, session, repository, workspace, ClassroomReplacementRepository(preferences))
            fun state() = assertIs<CourseSelectionUiState.Success>(screen.uiState.value)
            try {
                val _ = screen.uiState.first { it is CourseSelectionUiState.Success && it.selectedFailed && it.appendError }
                assertNull(state().overview.selectedCourses)
                assertNull(state().overview.credits)
                screen.search("")
                screen.loadTimetable()
                val _ = screen.uiState.first { it is CourseSelectionUiState.Success && it.searchResults.isNotEmpty() && it.timetable != null }
                assertTrue(state().selectedFailed)
                val results = state().searchResults
                creditGate.complete(Unit)
                val _ = screen.uiState.first { it is CourseSelectionUiState.Success && it.creditsFailed }
                screen.loadSelected()
                val _ = screen.uiState.first { it is CourseSelectionUiState.Success && it.overview.selectedCourses != null }
                assertTrue(state().creditsFailed)
                assertEquals(1, credits)
                assertTrue(workspace.state.value.selectedIds.isNotEmpty())
                screen.loadCredits()
                val _ = screen.uiState.first { it is CourseSelectionUiState.Success && it.overview.credits != null }
                assertFalse(state().creditsFailed || state().selectedFailed)
                assertEquals(results, state().searchResults)
                assertNotNull(state().timetable)
                assertEquals(listOf(1, 2, 2, 2), listOf(entries, searches, selections, credits))
            } finally {
                screen.viewModelScope.cancel()
            }
        }
    }

    @Test
    fun selectionGridIsViewableWithoutGeneratingUntilEnabled() = runTest(dispatcher) {
        withFixture { preferences, service, repository, model ->
            val timetable = model()
            val initial = timetable.uiState.first { it is TimetableUiState.Success } as TimetableUiState.Success
            val session = LoggedInTimetableSession()
            val selection = CourseSelectionRepository(service, session, memoryAcademicSnapshots())
            val workspace = CourseSelectionWorkspace(preferences, session, DemoModeRepository(preferences), selection)
            val screen = CourseSelectionViewModel(selection, session, repository, workspace, ClassroomReplacementRepository(preferences))
            try {
                val owner = LocalAccount(MockAcademicAffairs.USER_ID)
                assertEquals(false, timetable.autoGenerateTimetable.first { it != null })
                val _ = screen.uiState.first { it is CourseSelectionUiState.Success && !it.isSearching }
                assertNull(assertIs<CourseSelectionUiState.Success>(screen.uiState.value).timetable)
                screen.loadTimetable()
                val _ = screen.uiState.first { it is CourseSelectionUiState.Success && it.timetable != null }
                advanceUntilIdle()
                assertTrue(repository.observeSelectionSemesters(owner).first().isEmpty())
                assertEquals(initial.timetable, repository.readSaved(owner, initial.timetable.semester))

                timetable.setAutoGenerateTimetable(true)
                val _ = timetable.autoGenerateTimetable.first { it == true }
                assertEquals(true, model().autoGenerateTimetable.first { it != null })
                advanceUntilIdle()
                assertTrue(repository.observeSelectionSemesters(owner).first().isEmpty())
                assertEquals(initial.timetable, assertIs<TimetableUiState.Success>(timetable.uiState.value).timetable)
                screen.refresh()
                val updated = timetable.uiState.first {
                    it is TimetableUiState.Success && it.timetable.courses.any { course -> course.isFromSelection }
                } as TimetableUiState.Success
                assertEquals(initial.timetable.courses, updated.timetable.courses.filterNot { it.isFromSelection })
                assertEquals(initial.timetable, repository.readSaved(owner, initial.timetable.semester))
                timetable.setAutoGenerateTimetable(false)
                val _ = timetable.uiState.first { it is TimetableUiState.Success && it.timetable == initial.timetable }
                val reopened = model().uiState.first { it is TimetableUiState.Success } as TimetableUiState.Success
                assertEquals(initial.timetable, reopened.timetable)
                timetable.setAutoGenerateTimetable(true)
                val _ = timetable.uiState.first { it is TimetableUiState.Success && it.timetable == updated.timetable }

                val selected = service.courseSystem.getSelectedCourses()
                for (course in selected) assertTrue(selection.drop(course.id).isSuccess)
                screen.refresh()
                val _ = timetable.uiState.first { it is TimetableUiState.Success && it.timetable == initial.timetable }
                assertTrue(repository.observeSelectionSemesters(owner).first().isEmpty())
                timetable.setAutoGenerateTimetable(false)
                val _ = timetable.autoGenerateTimetable.first { it == false }
                assertEquals(false, model().autoGenerateTimetable.first { it != null })
            } finally {
                screen.viewModelScope.cancel()
            }
        }
    }

    @Test
    fun anOpenPersonalTimetableShowsAndRemovesAnAuditedMeetingWithoutRefreshing() = runTest(dispatcher) {
        withFixture { _, service, repository, model ->
            val viewModel = model()
            val initial = viewModel.uiState.first { it is TimetableUiState.Success } as TimetableUiState.Success
            val account = LocalAccount(initial.timetable.userId)
            val semester = initial.timetable.semester
            val enrolled = initial.timetable.courses.first { it.dayOfWeek == DayOfWeek.TUESDAY }
            val schoolCourses = service.enrollment.getCourseTimetable(semester).courses
            val duplicate = schoolCourses.first { it.matchesEnrolledMeeting(enrolled) }
            assertFalse(repository.setCourseAudited(account, semester, duplicate, added = true))

            val freeCourse = schoolCourses.first { it.name == "中国书法鉴赏" }
            assertTrue(initial.timetable.courses.none { it.dayOfWeek == freeCourse.dayOfWeek && it.sections.any(freeCourse.sections::contains) })

            val course = schoolCourses.first {
                it.dayOfWeek == enrolled.dayOfWeek && it.sections == enrolled.sections && !it.matchesEnrolledMeeting(enrolled)
            }

            repository.setCourseAudited(account, semester, course, added = true)
            val withAudit = viewModel.uiState.first { state ->
                state is TimetableUiState.Success && state.timetable.courses.any { it.isAudited }
            } as TimetableUiState.Success
            assertEquals(initial.timetable.courses + course.copy(isAudited = true), withAudit.timetable.courses)

            repository.setCourseAudited(account, semester, course, added = false)
            val restored = viewModel.uiState.first { state ->
                state is TimetableUiState.Success && state.timetable == initial.timetable
            } as TimetableUiState.Success
            assertEquals(initial.week, restored.week)
        }
    }

    private suspend fun withFixture(
        onRequest: suspend (String) -> Unit = {},
        block: suspend (AppPreferenceRepository, MockAcademicAffairs, TimetableRepository, () -> TimetableViewModel) -> Unit,
    ) {
        val file = Files.createTempFile("timetable-navigation-", ".db")
        val database =
            Room.databaseBuilder<AppDatabase>(file.toString()).setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(dispatcher).build()
        val preferences = AppPreferenceRepository(database)
        val service = MockAcademicAffairs(0, 0)
        val session = LoggedInTimetableSession()
        val routed = RoutedAcademicAffairs { operation ->
            onRequest(operation)
            service
        }
        val snapshots = AcademicSnapshotRepository(database.academicSnapshotDao())
        val repository = TimetableRepository(routed, session, snapshots)
        val models = mutableListOf<TimetableViewModel>()
        try {
            block(preferences, service, repository) {
                TimetableViewModel(
                    repository,
                    preferences,
                    session,
                    TimetableCustomizationRepository(preferences),
                    AcademicWeekRepository(preferences),
                    PersonalExamRepository(
                        snapshots, repository, preferences, SavedExamDisplayPreferences(preferences),
                        ExamRepository(routed), session,
                    ),
                ).also(models::add)
            }
        } finally {
            models.forEach { it.viewModelScope.cancel() }
            dispatcher.scheduler.advanceUntilIdle()
            database.close()
            file.deleteIfExists()
        }
    }
}

private class LoggedInTimetableSession : SessionManager {
    override val userId = MutableStateFlow<String?>(MockAcademicAffairs.USER_ID)
    override val state = MutableStateFlow<SessionState>(SessionState.Active)
    override val accounts = MutableStateFlow(emptyList<Account>())
    override suspend fun awaitLogin(): Boolean = false
    override suspend fun getCaptcha(): ByteArray = error("Unused")
    override suspend fun signIn(request: LoginRequest) = SignInResult.Complete
    override suspend fun login(
        userId: String,
        password: String,
        secondClassroomPassword: String,
        captcha: String
    ) = Unit

    override suspend fun autoLogin() = Unit
    override suspend fun switchAccount(userId: String) = Unit
    override suspend fun deleteAccount(userId: String) = Unit
    override suspend fun refresh() = Unit
    override suspend fun logout() = Unit
}
