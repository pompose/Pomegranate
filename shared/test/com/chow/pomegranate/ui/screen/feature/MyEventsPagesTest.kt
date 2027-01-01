package com.chow.pomegranate.ui.screen.feature

import com.chow.pomegranate.repository.LocalAcademicLoad
import com.chow.pomegranate.repository.StudyCatalogRepository
import com.chow.pomegranate.repository.TimetableTestSession
import com.chow.pomegranate.repository.memoryAcademicSnapshots
import com.chow.pomegranate.service.academic.affairs.demo.MockAcademicAffairs
import com.chow.pomegranate.service.extracurricular.api.ExtracurricularActivity
import com.chow.pomegranate.service.extracurricular.demo.MockExtracurricularActivity
import com.chow.pomegranate.service.extracurricular.model.EventState
import com.chow.pomegranate.service.extracurricular.model.MyEvent
import com.chow.pomegranate.session.LocalAccount
import com.chow.pomegranate.ui.component.StudyRecord
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.builtins.ListSerializer
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class MyEventsPagesTest {
    @Test
    fun onlyFirstCategoryShowsCacheAndRevisitsReuseRequestsUntilRefresh() = runTest {
        val snapshots = memoryAcademicSnapshots()
        val owner = LocalAccount("demo")
        val service = MockExtracurricularActivity(100)
        val calls = mutableListOf<EventState>()
        val counted = object : ExtracurricularActivity by service {
            override val activity = object : ExtracurricularActivity.Activity by service.activity {
                override suspend fun getMyEvents(state: EventState, page: Int): List<MyEvent> {
                    calls += state
                    return service.activity.getMyEvents(state, page)
                }
            }
        }
        val repository = StudyCatalogRepository(MockAcademicAffairs(0, 0), counted)
        val pages = MyEventsPages(this, TimetableTestSession(), snapshots, repository)
        pages.reset(owner)
        for (filter in EventState.entries) {
            snapshots.save(owner, "my_events:${filter.name}", ListSerializer(StudyRecord.serializer()), emptyList())
            pages.load(filter)
            runCurrent()
            val cached = pages.results.value.getValue(filter)
            assertIs<LocalAcademicLoad.Data<*>>(cached.result)
            if (filter == EventState.Enrolled) assertNotNull(cached.status.timestamp)
            else assertEquals(QueryCacheStatus(), cached.status)
            pages.load(filter)
        }
        advanceUntilIdle()
        for (filter in EventState.entries) {
            pages.load(filter)
            assertEquals(QueryCacheStatus(), pages.results.value.getValue(filter).status)
        }
        advanceUntilIdle()
        assertEquals(EventState.entries.toList(), calls)
        pages.load(EventState.Finished, manual = true)
        runCurrent()
        val refreshing = pages.results.value.getValue(EventState.Finished)
        assertTrue(refreshing.refreshing)
        assertNull(refreshing.status.timestamp)
        advanceUntilIdle()
        assertEquals(EventState.entries + EventState.Finished, calls)
        assertFalse(pages.results.value.getValue(EventState.Finished).refreshing)
    }

    @Test
    fun changingAccountsCancelsOldRequestsAndResetsTheNotice() = runTest {
        val session = TimetableTestSession()
        val snapshots = memoryAcademicSnapshots()
        val repository = StudyCatalogRepository(MockAcademicAffairs(0, 0), MockExtracurricularActivity(100))
        val pages = MyEventsPages(this, session, snapshots, repository)
        pages.reset(LocalAccount("demo"))
        pages.load(EventState.Ongoing)
        runCurrent()
        val next = LocalAccount("other")
        session.userId.value = next.userId
        pages.reset(next)
        assertTrue(pages.results.value.isEmpty())
        snapshots.save(next, "my_events:Finished", ListSerializer(StudyRecord.serializer()), emptyList())
        pages.load(EventState.Finished)
        runCurrent()
        assertNotNull(pages.results.value.getValue(EventState.Finished).status.timestamp)
        advanceUntilIdle()
        assertEquals(setOf(EventState.Finished), pages.results.value.keys)
    }
}
