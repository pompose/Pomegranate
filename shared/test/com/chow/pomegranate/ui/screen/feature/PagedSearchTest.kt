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
import com.chow.pomegranate.service.foundation.Campus
import com.chow.pomegranate.service.extracurricular.demo.MockExtracurricularActivity
import com.chow.pomegranate.service.extracurricular.model.EventState
import com.chow.pomegranate.ui.component.StudyRecord
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class PagedSearchTest {
    @Test
    fun quickSearchUsesTheServerOnlyUntilFiltersAreApplied() = runTest {
        val repository = CourseSelectionRepository(MockAcademicAffairs(0, 0), TimetableTestSession(), memoryAcademicSnapshots())
        val state = CourseSelectionUiState.Success(CourseSelectionOverview(repository.enterRound()))
        for (category in CourseSelectCategory.entries) {
            val empty = state.withFilters(category, CourseSearchFilters(expandAliases = false))
            val requiresInput = category in listOf(
                CourseSelectCategory.Professional, CourseSelectCategory.CrossGrade, CourseSelectCategory.Interprofessional,
            )
            assertEquals(requiresInput, empty.needsFilters)
            val typed = empty.copy(query = " 毛概 ")
            assertFalse(typed.needsFilters)
            assertEquals(if (requiresInput) "毛概" else "", typed.serverFilters.courseName)
            assertEquals(if (requiresInput) "" else " 毛概 ", typed.localQuery)
            if (category.supportsCourseFilters) {
                val filters = CourseSearchFilters(teacher = "张", courseName = "体育")
                val filtered = typed.withFilters(category, filters).copy(query = "羽球")
                assertEquals(filters, filtered.serverFilters)
                assertEquals("羽球", filtered.localQuery)
            }
        }
    }

    @Test
    fun limitedSearchResumesAfterAnEmptyBatchAndIsolatesServerQueries() = runTest {
        val repository = CourseSelectionRepository(MockAcademicAffairs(0, 0), TimetableTestSession(), memoryAcademicSnapshots())
        val state = CourseSelectionUiState.Success(
            CourseSelectionOverview(repository.enterRound()), category = CourseSelectCategory.CrossGrade, query = "体育",
        )
        val pages = CourseCategoryPages()
        val page = repository.searchPage("").copy(filteredCount = 100)
        val requests = mutableListOf<Int>()
        val filtered = state.withFilters(state.category, CourseSearchFilters(courseName = "体育")).copy(query = "羽球")
        suspend fun batch(start: Int) = loadCourseMatches("羽球", start, maxPages = 3) { index ->
            pages.page(filtered, index) {
                requests += index
                val name = if (index == 3) "羽毛球" else "篮球"
                page.copy(items = listOf(page.items.first().copy(name = name)))
            }
        }
        val first = batch(0)
        assertTrue(first.items.isEmpty())
        assertTrue(first.hasMore)
        assertEquals(listOf(0, 1, 2), requests)
        assertEquals(CourseSearchProgress(3, 100), pages.progress(filtered.copy(query = "网球")))
        assertEquals(CourseSearchProgress(), pages.progress(state.copy(query = "毛概")))
        assertEquals(3, pages.nextPage(filtered.copy(query = "网球")))
        assertEquals(0, pages.nextPage(state.copy(query = "毛概")))
        assertEquals("羽毛球", batch(first.lastPage + 1).items.single().name)
        assertEquals(CourseSearchProgress(4, 100), pages.progress(filtered))
        assertEquals(listOf(0, 1, 2, 3), requests)
    }

    @Test
    fun switchingAndResettingOnlyAffectsTheTargetCategory() = runTest {
        val repository = CourseSelectionRepository(MockAcademicAffairs(0, 0), TimetableTestSession(), memoryAcademicSnapshots())
        val general = CourseSelectCategory.General
        val cross = CourseSelectCategory.Interprofessional
        val tuesday = CourseSearchFilters(teacher = "王", weekday = 2, filterFull = true)
        val friday = CourseSearchFilters(weekday = 5, filterConflicts = true)
        val state = CourseSelectionUiState.Success(CourseSelectionOverview(repository.enterRound()), query = "音乐").withFilters(general, tuesday)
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
    fun localCampusFiltersReusePagesAndNeverTriggerAnEmptyServerQuery() = runTest {
        val repository = CourseSelectionRepository(MockAcademicAffairs(0, 0), TimetableTestSession(), memoryAcademicSnapshots())
        val start = CourseSelectionUiState.Success(CourseSelectionOverview(repository.enterRound()))
        val campus = CourseSearchFilters(campus = Campus.Foshan)
        assertEquals(Campus.Foshan, start.withFilters(CourseSelectCategory.General, campus).serverFilters.campus)
        val page = repository.searchPage("")
        for (category in CourseSelectCategory.entries.filter { it.requiresFilters }) {
            val empty = start.withFilters(category, campus)
            assertTrue(empty.needsFilters)
            val quick = empty.copy(query = "体育")
            assertEquals("体育", quick.serverFilters.courseName)
            assertNull(quick.serverFilters.campus)
            val pages = CourseCategoryPages()
            val result = loadCourseMatches(quick.localQuery, 0, maxPages = 3, campus = quick.localCampus) { index ->
                pages.page(quick, index) {
                    val course = page.items.first().copy(id = "id-$index", campusId = if (index == 0) "1" else "2")
                    page.copy(items = listOf(course), filteredCount = 40)
                }
            }
            assertEquals(listOf("id-1"), result.items.map { it.id })
            val other = quick.withFilters(category, campus.copy(campus = Campus.Canton))
            assertEquals("体育", other.query)
            assertEquals(2, pages.nextPage(other))
            assertEquals("id-0", pages.localMatches(other)?.items?.single()?.id)
            val reset = other.withFilters(category, CourseSearchFilters())
            assertEquals(2, pages.localMatches(reset)?.items?.size)
        }
    }

    @Test
    fun categoryKeywordsStayLocalAndAreClearedWhenTheirMeaningChanges() = runTest {
        val repository = CourseSelectionRepository(MockAcademicAffairs(0, 0), TimetableTestSession(), memoryAcademicSnapshots())
        val general = CourseSelectCategory.General
        val start = CourseSelectionUiState.Success(CourseSelectionOverview(repository.enterRound()), query = "王 一教")
        for (category in CourseSelectCategory.entries.filter { it.requiresFilters }) {
            val empty = start.withFilters(category)
            assertTrue(empty.needsFilters)
            val quick = empty.copy(query = "毛概")
            assertEquals("王 一教", quick.withFilters(general).query)
            assertEquals("毛概", quick.withFilters(general).withFilters(category).query)
            val literal = quick.withFilters(category, CourseSearchFilters(expandAliases = false))
            assertEquals("毛概", literal.serverFilters.courseName)
            val filtered = literal.withFilters(category, CourseSearchFilters(teacher = "张"))
            assertEquals("", filtered.localQuery)
            val local = filtered.copy(query = "羽球")
            assertEquals("羽球", local.withFilters(category, CourseSearchFilters(weekday = 2)).localQuery)
            val reset = local.withFilters(category, CourseSearchFilters())
            assertTrue(reset.needsFilters)
            assertEquals("", reset.serverFilters.courseName)
        }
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
    fun progressCountsEachPageOnceAndDoesNotUseTheUnfilteredTotalForAFilter() = runTest {
        val repository = CourseSelectionRepository(MockAcademicAffairs(0, 0), TimetableTestSession(), memoryAcademicSnapshots())
        val state = CourseSelectionUiState.Success(CourseSelectionOverview(repository.enterRound()))
        val pages = CourseCategoryPages()
        val page = repository.searchPage("").copy(filteredCount = -1, totalCount = 150)
        pages.page(state, 0) { page }
        pages.page(state.copy(query = "音乐"), 0) { error("cached") }
        assertEquals(CourseSearchProgress(20, 150), pages.progress(state))
        val filtered = state.withFilters(state.category, CourseSearchFilters(weekday = 2))
        pages.page(filtered, 0) { page }
        assertEquals(CourseSearchProgress(20), pages.progress(filtered))
        pages.clear()
        assertEquals(CourseSearchProgress(), pages.progress(filtered))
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
