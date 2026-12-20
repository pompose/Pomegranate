package com.chow.pomegranate.repository

import com.chow.pomegranate.data.local.AppDatabase
import com.chow.pomegranate.service.foundation.Semester
import com.chow.pomegranate.session.LocalAccount
import com.chow.pomegranate.utils.runSuspendCatching
import kotlinx.datetime.LocalDate
import org.koin.core.annotation.Single

internal const val METER_HOLIDAY_UPDATES = "electricity_holiday_updates"

/** 后台只读校历已有数据，不要求教务登录，也不在查询前请求外网。 */
@Single
internal class MeterCalendarRepository(database: AppDatabase) {
    private val users = database.userDao()
    private val preferences = AppPreferenceRepository(database)
    private val snapshots = AcademicSnapshotRepository(database.academicSnapshotDao())

    suspend fun paused(date: LocalDate): Boolean {
        if (preferences.get(METER_HOLIDAY_UPDATES) != "false") return false
        return runSuspendCatching { isSemesterBreak(date) }.getOrDefault(false)
    }

    private suspend fun isSemesterBreak(date: LocalDate): Boolean {
        val owner = LocalAccount(users.activeUser()?.userId ?: return false)
        suspend fun dates(term: Semester) = snapshots.read(
            owner, "$CampusCalendarPrefix$term", CampusCalendarRepository.Dates.serializer(),
        )?.range()?.takeUnless { it.isEmpty() }

        // 只把两份相邻校历之间的空档判断为寒暑假，缺失的学期不能推断为放假。
        val term = Semester.at(date)
        val current = dates(term) ?: return false
        return when {
            date < current.start -> dates(term.previous())?.let { date > it.endInclusive } == true
            date > current.endInclusive -> dates(term.next())?.let { date < it.start } == true
            else -> false
        }
    }
}
