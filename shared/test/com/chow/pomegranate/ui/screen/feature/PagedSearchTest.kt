package com.chow.pomegranate.ui.screen.feature

import androidx.paging.PagingSource
import com.chow.pomegranate.repository.TimetableTestSession
import com.chow.pomegranate.repository.memoryAcademicSnapshots
import com.chow.pomegranate.repository.CourseSearchFilters
import com.chow.pomegranate.repository.CourseSelectionOverview
import com.chow.pomegranate.repository.CourseSelectionRepository
import com.chow.pomegranate.repository.StudyCatalogRepository
import com.chow.pomegranate.service.academic.affairs.demo.MockAcademicAffairs
import com.chow.pomegranate.service.academic.affairs.model.CourseSelectCategory
import com.chow.pomegranate.service.extracurricular.demo.MockExtracurricularActivity
import com.chow.pomegranate.service.extracurricular.model.EventState
import com.chow.pomegranate.ui.component.StudyRecord
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class PagedSearchTest {
    @Test
    fun switchingSearchTypeKeepsOnlyTheVisibleText() {
        val teacherMode = CourseSearchTerms("丝路", "刘志宏").switchTo(byTeacher = true)
        assertEquals(CourseSearchTerms("", "丝路"), teacherMode)
        assertEquals(CourseSearchTerms("丝路", ""), teacherMode.switchTo(byTeacher = false))
        val edited = teacherMode.copy(teacher = "张三", course = "数学")
        assertEquals(CourseSearchTerms("张三", ""), edited.switchTo(byTeacher = false))
        assertEquals(CourseSearchTerms("", ""), CourseSearchTerms("", "刘志宏").switchTo(byTeacher = true))
        assertEquals(CourseSearchTerms("", ""), CourseSearchTerms("数学", "").switchTo(byTeacher = false))
    }

    @Test
    fun switchingSearchTypeChangesOneQueryAndPreservesOtherFilters() = runTest {
        val repository = CourseSelectionRepository(MockAcademicAffairs(0, 0), TimetableTestSession(), memoryAcademicSnapshots())
        val filters = CourseSearchFilters(teacher = "刘志宏", weekday = 4, filterConflicts = true)
        val current = CourseSelectionUiState.Success(CourseSelectionOverview(repository.enterRound()), query = "丝路")
            .withFilters(CourseSelectCategory.General, filters)
        val next = CourseSearchTerms(current.query, current.filters.teacher).switchTo(byTeacher = true)
        assertFalse(current.matchesInput(next.course, next.teacher))
        val submitted = current.copy(query = next.course, isSearching = true)
            .withFilters(current.category, current.filters.copy(teacher = next.teacher))
        assertTrue(submitted.matchesInput(next.course, next.teacher))
        assertEquals(filters.copy(teacher = "丝路"), submitted.filters)
    }

    @Test
    fun switchingAndResettingOnlyAffectsTheTargetCategory() = runTest {
        val repository = CourseSelectionRepository(MockAcademicAffairs(0, 0), TimetableTestSession(), memoryAcademicSnapshots())
        val general = CourseSelectCategory.General
        val cross = CourseSelectCategory.Interprofessional
        val tuesday = CourseSearchFilters(teacher = "王", weekday = 2, filterFull = true)
        val friday = CourseSearchFilters(weekday = 5, filterConflicts = true)
        val state = CourseSelectionUiState.Success(CourseSelectionOverview(repository.enterRound()), query = "音乐").withFilters(general, tuesday)
        assertTrue(state.copy(isSearching = true).matchesInput("音乐", " 王 "))
        assertFalse(state.matchesInput("音乐", "张"))
        assertFalse(state.matchesInput("音乐史", "王"))
        assertEquals(CourseSearchFilters(), state.withFilters(cross).filters)
        val changed = state.withFilters(cross, friday).withFilters(general)
        assertEquals(tuesday, changed.filters)
        assertEquals(friday, changed.filtersFor(cross))
        assertEquals("音乐", changed.query)
        assertFalse(changed.withFilters(general, preferenceMode = true).filters.filterFull)
        val reset = changed.withFilters(general, CourseSearchFilters())
        assertEquals(CourseSearchFilters(), reset.filters)
        assertFalse(reset.filters.filterConflicts)
        assertEquals(friday, reset.withFilters(cross).filters)
        assertEquals(CourseSearchFilters(), reset.withFilters(CourseSelectCategory.Basic, friday).filters)
    }

    @Test
    fun categoriesRestoreTheirOwnResultsAndServerPageOnlyForMatchingFilters() = runTest {
        val repository = CourseSelectionRepository(MockAcademicAffairs(0, 0), TimetableTestSession(), memoryAcademicSnapshots())
        val pages = CourseCategoryPages()
        val general = CourseSelectionUiState.Success(CourseSelectionOverview(repository.enterRound())).withFilters(CourseSelectCategory.General, CourseSearchFilters(weekday = 2))
        val basic = general.copy(category = CourseSelectCategory.Basic)
        val first = CourseMatches(repository.searchPage("").items, 0, true)
        val second = CourseMatches(repository.searchPage("", page = 1).items, 1, true)
        pages.store(general, first)
        pages.store(basic, CourseMatches(repository.searchPage("", basic.category, page = 2).items, 2, false))
        pages.store(general, second, pages[general])
        assertEquals(1, pages[general]?.lastPage)
        assertEquals((first.items + second.items).distinctBy { it.id }, pages[general]?.items)
        assertEquals(2, pages[basic]?.lastPage)
        assertEquals(false, pages[basic]?.hasMore)
        assertEquals(pages[basic], pages[basic.withFilters(basic.category, CourseSearchFilters())])
        assertNull(pages[general.withFilters(general.category, CourseSearchFilters())])
        assertNull(pages[basic.copy(query = "高数")])
        pages.clear()
        assertNull(pages[basic])
        assertNull(pages[general])
    }

    @Test
    fun findsCoursesEvenWhenOnlyALaterPageMatches() = runTest {
        val repository = CourseSelectionRepository(MockAcademicAffairs(0, 0), TimetableTestSession(), memoryAcademicSnapshots())
        for (category in listOf(CourseSelectCategory.Basic, CourseSelectCategory.Optional)) {
            val target = repository.searchPage("", category, page = 1).items.first()
            val pages = mutableListOf<Int>()
            val results = loadCourseMatches(target.name, 0) {
                pages += it
                repository.searchPage("", category, page = it)
            }
            assertEquals(listOf(0, 1), pages)
            assertTrue(results.items.any { it.id == target.id })
        }
    }

    @Test
    fun fuzzyTermsMatchInOrderAcrossDifferentFields() = runTest {
        val repository = CourseSelectionRepository(MockAcademicAffairs(0, 0), TimetableTestSession(), memoryAcademicSnapshots())
        val course = repository.searchPage("").items.first().copy(
            name = "高等数学", teacher = "刘志宏", courseId = "MA-101",
            classroom = "一教413", department = "数学学院", schedules = null,
        )
        for (text in listOf("", "  ", "高数", "刘宏", "一413", "数院", "ma101", " 高数  刘宏  ma1 ")) {
            assertTrue(CourseKeyword(text).matches(course), text)
        }
        for (text in listOf("数高", "高宏", "高数 张", "刘刘")) {
            assertFalse(CourseKeyword(text).matches(course), text)
        }
    }

    @Test
    fun basicCoursesReuseUnfilteredPagesUntilRefresh() = runTest {
        val repository = CourseSelectionRepository(MockAcademicAffairs(0, 0), TimetableTestSession(), memoryAcademicSnapshots())
        val state = CourseSelectionUiState.Success(CourseSelectionOverview(repository.enterRound()), category = CourseSelectCategory.Basic)
        val pages = CourseCategoryPages()
        val first = repository.searchPage("")
        val target = first.items.first().copy(id = "later", name = "丝路文明与世界遗产", teacher = "刘志宏")
        val requests = mutableListOf<Int>()
        suspend fun search(query: String, current: CourseSelectionUiState.Success = state) =
            loadCourseMatches(query, 0) { index ->
                pages.page(current.copy(query = query), index) {
                    requests += index
                    first.copy(items = if (index == 0) first.items else listOf(target), filteredCount = 21)
                }
            }
        assertNull(pages.localMatches(state))
        assertEquals(first.items, search("").items)
        assertNull(pages.localMatches(state.copy(query = "丝遗 刘宏")))
        assertEquals(listOf(0), requests)
        assertEquals(listOf(target), search("丝遗 刘宏").items)
        val refined = assertNotNull(pages.localMatches(state.copy(query = "刘志宏 丝路")))
        assertEquals(listOf(target), refined.items)
        assertFalse(refined.hasMore)
        assertEquals(first.items + target, pages.localMatches(state)?.items)
        assertTrue(search("不存在的课程").items.isEmpty())
        assertEquals(listOf(0, 1), requests)
        assertNull(pages.localMatches(state.copy(category = CourseSelectCategory.Optional)))
        pages.clear()
        assertNull(pages.localMatches(state))
        search("")
        assertEquals(listOf(0, 1, 0), requests)
    }

    @Test
    fun continuingSearchSkipsMoreThanThreeMissesAndStopsAtMatchOrEnd() = runTest {
        val repository = CourseSelectionRepository(MockAcademicAffairs(0, 0), TimetableTestSession(), memoryAcademicSnapshots())
        val page = repository.searchPage("").copy(filteredCount = 120)
        val target = page.items.first().copy(name = "丝路文明与世界遗产")
        val requests = mutableListOf<Int>()
        val batch = loadCourseMatches("丝遗", 1) {
            requests += it
            if (it == 4) page.copy(items = listOf(target)) else page
        }
        assertEquals(listOf(1, 2, 3, 4), requests)
        assertEquals(listOf(target), batch.items)
        assertTrue(batch.hasMore)
        requests.clear()
        val missing = loadCourseMatches("未出现过的关键词", 0) { requests += it; page }
        assertTrue(missing.items.isEmpty())
        assertFalse(missing.hasMore)
        assertEquals((0..5).toList(), requests)
    }

    @Test
    fun localSearchStopsWhenServerRepeatsFullPageWithoutCounts() = runTest {
        val repository = CourseSelectionRepository(MockAcademicAffairs(0, 0), TimetableTestSession(), memoryAcademicSnapshots())
        val state = CourseSelectionUiState.Success(CourseSelectionOverview(repository.enterRound()), category = CourseSelectCategory.Basic)
        val pages = CourseCategoryPages()
        val first = repository.searchPage("").copy(filteredCount = -1)
        val result = loadCourseMatches("不存在的课程", 0) { index ->
            check(index <= 1)
            pages.page(state, index) { first }
        }
        assertFalse(result.hasMore)
        assertEquals(1, result.lastPage)
        assertEquals(first.items, pages.localMatches(state)?.items)
    }

    @Test
    fun fullPageWithoutCountsStillAllowsSearchingLaterCourses() = runTest {
        val repository = CourseSelectionRepository(MockAcademicAffairs(0, 0), TimetableTestSession(), memoryAcademicSnapshots())
        val category = CourseSelectCategory.General
        val first = repository.searchPage("", category).copy(filteredCount = -1)
        val full = loadCourseMatches("", 0) { first }
        assertTrue(full.hasMore)
        val last = loadCourseMatches("", 1) { first.copy(items = first.items.take(2)) }
        assertFalse(last.hasMore)
    }

    @Test
    fun eventSearchContinuesAcrossEmptyMatchesAndStopsOnRepeatedPage() = runTest {
        val repository = StudyCatalogRepository(MockAcademicAffairs(0, 0), MockExtracurricularActivity(0))
        val first = repository.myEvents(EventState.Enrolled)
        val second = repository.myEvents(EventState.Enrolled, 2)
        val target = second.first()
        val params = PagingSource.LoadParams.Refresh<Int>(null, 20, false)
        val source = MyEventsSource(first, target.title, { it.id == target.id }) { second }
        val result = assertIs<PagingSource.LoadResult.Page<Int, StudyRecord>>(source.load(params))
        assertEquals(listOf(target), result.data)
        assertEquals(3, result.nextKey)
        val missing = MyEventsSource(first, "missing", { false }) { first }
        assertNull(assertIs<PagingSource.LoadResult.Page<Int, StudyRecord>>(missing.load(params)).nextKey)
    }
}
