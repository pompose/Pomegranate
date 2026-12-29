package com.chow.pomegranate.repository

import com.chow.pomegranate.data.local.AcademicSnapshotDao
import com.chow.pomegranate.data.local.AcademicSnapshotEntity
import com.chow.pomegranate.service.foundation.Semester
import com.chow.pomegranate.session.LocalAccount
import com.chow.pomegranate.session.SessionExpiredException
import com.chow.pomegranate.session.SessionManager
import com.chow.pomegranate.session.SessionState
import com.chow.pomegranate.session.isLoggedInWithWait
import com.chow.pomegranate.session.isSecondClassroomLoggedInWithWait
import com.chow.pomegranate.utils.campusZone
import com.chow.pomegranate.utils.runSuspendCatching
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import org.koin.core.annotation.Single
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

internal data class SavedAcademicData<T>(val value: T, val syncedAtMillis: Long)

/** 只以成功写入的快照计时，手动刷新始终绕过期限。 */
internal enum class SyncPolicy {
    OnEntry, Daily, Weekly, Manual;

    fun reuse(savedAt: Long, now: Instant = Clock.System.now()): Boolean {
        val saved = Instant.fromEpochMilliseconds(savedAt)
        if (saved > now) return false
        return when (this) {
            OnEntry -> false
            Daily -> {
                val zone = campusZone
                saved.toLocalDateTime(zone).date == now.toLocalDateTime(zone).date
            }
            Weekly -> now - saved < 7.days
            Manual -> true
        }
    }
}

internal fun Semester.syncPolicy(current: SyncPolicy) = if (this < Semester.now()) SyncPolicy.Manual else current

@Single
class AcademicSnapshotRepository(
    private val dao: AcademicSnapshotDao,
    private val codecDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val json = Json { ignoreUnknownKeys = true }

    // 演示数据改为 16 周授课、18 周考试。只隔离自动生成的旧日程，保留手动添加和导入的内容。
    private fun LocalAccount.storageKey(key: String): String {
        if (!isDemo) return key
        return when (key.substringBefore(':')) {
            "exam", "personal_timetable", "campus_calendar" -> "demo_schedule_v2:$key"
            else -> key
        }
    }

    suspend fun <T> read(account: LocalAccount, key: String, serializer: KSerializer<T>): T? =
        readSnapshot(account, key, serializer)?.value

    internal fun <T> observe(account: LocalAccount, key: String, serializer: KSerializer<T>) =
        dao.observePayload(account.userId, account.storageKey(key), account.isDemo).distinctUntilChanged().map { payload ->
            payload?.let { withContext(codecDispatcher) { json.decodeFromString(serializer, it) } }
        }

    internal fun <T> observeSnapshot(account: LocalAccount, key: String, serializer: KSerializer<T>) =
        dao.observeSnapshot(account.userId, account.storageKey(key), account.isDemo).distinctUntilChanged().map { snapshot ->
            snapshot?.let {
                val value = withContext(codecDispatcher) { json.decodeFromString(serializer, it.payload) }
                SavedAcademicData(value, it.syncedAtMillis)
            }
        }

    internal suspend fun <T> readSnapshot(
        account: LocalAccount,
        key: String,
        serializer: KSerializer<T>,
    ): SavedAcademicData<T>? =
        runSuspendCatching {
            val snapshot = dao.get(account.userId, account.storageKey(key), account.isDemo) ?: return null
            val value = withContext(codecDispatcher) { json.decodeFromString(serializer, snapshot.payload) }
            SavedAcademicData(value, snapshot.syncedAtMillis)
        }.getOrNull()

    suspend fun <T> save(account: LocalAccount, key: String, serializer: KSerializer<T>, value: T) {
        val payload = withContext(codecDispatcher) { json.encodeToString(serializer, value) }
        dao.save(
            AcademicSnapshotEntity(
                account.userId, account.storageKey(key), account.isDemo, payload, Clock.System.now().toEpochMilliseconds(),
            )
        )
    }

    internal fun observeSemesters(account: LocalAccount, prefix: String) =
        account.storageKey(prefix).let { storedPrefix ->
            dao.observeKeys(account.userId, account.isDemo, storedPrefix).map { keys ->
                keys.mapNotNull { key -> runCatching { Semester.parse(key.removePrefix(storedPrefix)) }.getOrNull() }
                    .sortedDescending()
            }
        }

    internal suspend fun delete(account: LocalAccount, key: String) =
        dao.delete(account.userId, account.isDemo, account.storageKey(key))

    internal suspend fun <T> sync(
        session: SessionManager,
        account: LocalAccount,
        key: String,
        serializer: KSerializer<T>,
        secondClassroom: Boolean = false,
        fetch: suspend () -> T,
    ): T {
        if (!session.canSync(account, secondClassroom)) throw SessionExpiredException()
        val result = fetch()
        if (!session.canSync(account, secondClassroom)) throw SessionExpiredException()
        save(account, key, serializer, result)
        return result
    }
}

internal suspend fun SessionManager.canSync(account: LocalAccount, secondClassroom: Boolean = false): Boolean {
    val serviceState = if (secondClassroom) secondClassroomState else state
    return localAccount.first() == account && userId.value == account.userId && serviceState.value == SessionState.Active
}

internal suspend fun SessionManager.awaitSync(
    account: LocalAccount, secondClassroom: Boolean = false, manual: Boolean = false,
): Boolean {
    if (localAccount.first() != account) return false
    val loggedIn = if (secondClassroom) isSecondClassroomLoggedInWithWait(manual) else isLoggedInWithWait(manual)
    return loggedIn && canSync(account, secondClassroom)
}
