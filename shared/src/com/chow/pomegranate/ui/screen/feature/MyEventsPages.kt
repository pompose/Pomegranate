package com.chow.pomegranate.ui.screen.feature

import com.chow.pomegranate.repository.AcademicSnapshotRepository
import com.chow.pomegranate.repository.LocalAcademicLoad
import com.chow.pomegranate.repository.StudyCatalogRepository
import com.chow.pomegranate.repository.loadLocalFirst
import com.chow.pomegranate.service.extracurricular.model.EventState
import com.chow.pomegranate.session.LocalAccount
import com.chow.pomegranate.session.SessionExpiredException
import com.chow.pomegranate.session.SessionManager
import com.chow.pomegranate.ui.component.StudyRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer

internal data class MyEventsPage(
    val result: LocalAcademicLoad<List<StudyRecord>>? = null,
    val refreshing: Boolean = false,
    val status: QueryCacheStatus = QueryCacheStatus(),
    val revision: Int = 0,
)

/** 分类的首屏和在途请求跟随第二课堂页面，翻页仍由各列表的 PagingSource 处理。 */
internal class MyEventsPages(
    private val scope: CoroutineScope,
    private val session: SessionManager,
    private val snapshots: AcademicSnapshotRepository,
    private val repository: StudyCatalogRepository,
) {
    var owner: LocalAccount? = null
        private set
    private val jobs = mutableMapOf<EventState, Job>()
    private val pages = MutableStateFlow<Map<EventState, MyEventsPage>>(emptyMap())
    val results = pages.asStateFlow()
    private val failures = MutableSharedFlow<Throwable>(extraBufferCapacity = 1)
    val refreshFailures = failures.asSharedFlow()

    fun reset(account: LocalAccount?) {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        pages.value = emptyMap()
        owner = account
    }

    fun load(filter: EventState, manual: Boolean = false) {
        val account = owner ?: return
        val previous = pages.value[filter]
        if (previous?.refreshing == true || !manual && (jobs[filter]?.isActive == true || previous?.result is LocalAcademicLoad.Data)) return
        jobs[filter]?.cancel()
        // 只有本次进入时的首个分类可以展示上次同步时间。
        val showTimestamp = pages.value.isEmpty() && !manual
        var page = MyEventsPage(
            result = previous?.result as? LocalAcademicLoad.Data,
            refreshing = manual,
            revision = previous?.revision ?: 0,
        )
        fun publish(next: MyEventsPage) {
            if (account != owner) return
            page = next
            pages.value = pages.value + (filter to page)
        }
        publish(page)
        jobs[filter] = scope.launch {
            snapshots.loadLocalFirst(
                session, account, "my_events:${filter.name}", ListSerializer(StudyRecord.serializer()),
                secondClassroom = true, manual = manual,
            ) {
                if (showTimestamp) publish(page.copy(status = page.status.copy(updating = true)))
                repository.myEvents(filter)
            }.collect { result ->
                val timestamp = (result as? LocalAcademicLoad.Data)?.cachedAtMillis
                when {
                    result is LocalAcademicLoad.Data -> {
                        if (manual && timestamp != null && page.result != null) return@collect
                        publish(MyEventsPage(
                            result = result, refreshing = manual && timestamp != null,
                            status = QueryCacheStatus(timestamp.takeIf { showTimestamp }),
                            revision = if (manual && timestamp == null) page.revision + 1 else page.revision,
                        ))
                    }
                    page.result is LocalAcademicLoad.Data -> {
                        publish(page.copy(refreshing = false, status = page.status.copy(updating = false)))
                        failures.tryEmit((result as? LocalAcademicLoad.Failure)?.error ?: SessionExpiredException())
                    }
                    else -> publish(MyEventsPage(result))
                }
            }
        }
    }
}
