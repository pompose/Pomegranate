package com.chow.pomegranate.repository

import com.chow.pomegranate.session.LocalAccount
import com.chow.pomegranate.session.SessionManager
import com.chow.pomegranate.utils.toCampusInstant
import kotlin.time.Instant
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDateTime
import kotlinx.serialization.builtins.serializer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes

class SyncPolicyTest {
    @Test
    fun midnightInShanghaiStartsANewDayEvenWhenUtcDateIsUnchanged() {
        val midnight = Instant.parse("2026-12-11T16:00:00Z")
        assertEquals(midnight, LocalDateTime(2026, 12, 12, 0, 0).toCampusInstant())
        assertFalse(SyncPolicy.Daily.reuse((midnight - 1.minutes).toEpochMilliseconds(), midnight))
    }

    @Test
    fun dailyUsesCampusCalendarDaysAndWeeklyUsesSevenElapsedDays() {
        val now = LocalDateTime(2026, 12, 12, 0, 1).toCampusInstant()
        assertTrue(SyncPolicy.Daily.reuse((now - 1.minutes).toEpochMilliseconds(), now))
        assertFalse(SyncPolicy.Daily.reuse((now - 2.minutes).toEpochMilliseconds(), now))
        assertTrue(SyncPolicy.Weekly.reuse((now - 6.days).toEpochMilliseconds(), now))
        assertFalse(SyncPolicy.Weekly.reuse((now - 7.days).toEpochMilliseconds(), now))
        assertFalse(SyncPolicy.Weekly.reuse((now + 1.minutes).toEpochMilliseconds(), now))
    }

    @Test
    fun freshWeeklyDataSkipsAuthenticationAndExplicitRefreshBypassesCache() = runTest {
        val snapshots = memoryAcademicSnapshots()
        val owner = LocalAccount("demo")
        val session = object : SessionManager by TimetableTestSession() {
            override suspend fun awaitLogin(): Boolean = error("Unexpected automatic login")
        }
        snapshots.save(owner, "key", String.serializer(), "saved")
        suspend fun load(manual: Boolean) = snapshots.loadLocalFirst(
            session, owner, "key", String.serializer(), manual = manual, policy = SyncPolicy.Weekly,
        ) { "updated" }.toList().map { (it as LocalAcademicLoad.Data).value }

        assertEquals(listOf("saved"), load(false))
        assertEquals(listOf("saved", "updated"), load(true))
        assertEquals(listOf("updated"), load(false))
    }
}
