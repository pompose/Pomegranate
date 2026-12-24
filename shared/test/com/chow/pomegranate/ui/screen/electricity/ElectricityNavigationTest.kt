package com.chow.pomegranate.ui.screen.electricity

import androidx.navigation3.runtime.NavKey
import com.chow.pomegranate.savedStateConfiguration
import com.chow.pomegranate.service.electricity.demo.MockElectricity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.datetime.atTime
import com.chow.pomegranate.service.electricity.ElectricityDay
import com.chow.pomegranate.service.electricity.ElectricityFailure
import com.chow.pomegranate.service.electricity.ElectricityUsage
import com.chow.pomegranate.service.electricity.electricityRoomFor
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.serialization.PolymorphicSerializer
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ElectricityNavigationTest {
    private val today = LocalDate(2026, 1, 2)
    private val yesterday = LocalDate(2026, 1, 1)

    @Test
    fun sheetsSurviveNavigationRestoration() {
        val json = Json { serializersModule = savedStateConfiguration.serializersModule }
        val serializer = PolymorphicSerializer(NavKey::class)
        val routes = listOf(
            ElectricityRoute, ElectricityInfoRoute, ElectricityRoomsRoute, ElectricityAddRoomRoute, ElectricityRangeRoute(today, yesterday, today),
            MeterSettingsRoute("14607"), MeterSubscriptionsRoute,
            MeterAccountsRoute(), MeterAccountsRoute("14607"), MeterAccountRoute(),
            MeterAccountRoute("edit"), MeterRemoveAccountRoute("remove"), ElectricityRemoveRoomRoute("14607"),
            MeterNotificationRoute(settings = false), MeterNotificationRoute(settings = true),
            MeterLimitRoute("18"), MeterMailRoute("14607"), MeterTimeRoute(LocalTime(18, 25)),
            MeterTimeRoute(LocalTime(20, 45), "friend-id"),
            MeterTimeRoute(LocalTime(11, 30), refresh = true), MeterConfirmMailRoute("14607"),
        )
        for (route in routes) {
            val encoded = json.encodeToString(serializer, route)
            assertEquals(route, json.decodeFromString(serializer, encoded))
        }
    }

    @Test
    fun customPickerStartsEmptyAfterEveryPresetEvenWithAPreviousRange() {
        val monthStart = LocalDate(2025, 12, 3)
        for (tab in listOf(ElectricityTab.Yesterday, ElectricityTab.Week, ElectricityTab.Month)) {
            val state = ElectricityUiState(
                today = today,
                tab = tab,
                customRange = monthStart to yesterday,
            )
            val route = state.rangePickerRoute()
            assertNull(route.start)
            assertNull(route.end)
            assertEquals(today, route.initialDate)
        }
    }

    @Test
    fun editingACustomRangeKeepsBothDatesAndOpensOnTheStartMonth() {
        val start = LocalDate(2025, 12, 24)
        val state = ElectricityUiState(
            today = today, tab = ElectricityTab.Custom, customRange = start to yesterday,
        )
        val route = state.rangePickerRoute()
        assertEquals(start, route.initialDate)
        assertEquals(ElectricityRangeRoute(today, start, yesterday), route)
        assertEquals(ElectricityRangeRoute(today, start, start), state.copy(customRange = start to start).rangePickerRoute())
    }

    @Test
    fun presetPeriodsEndYesterdayAndMatchTheDailyCard() = runTest {
        val room = checkNotNull(electricityRoomFor(null, "14607"))
        val demo = MockElectricity { today.atTime(12, 0) }
        val daily = demo.usage(room, yesterday, yesterday).days.single()
        for ((tab, length) in listOf(ElectricityTab.Week to 7, ElectricityTab.Month to 30)) {
            val (start, end) = checkNotNull(tab.range(today))
            assertEquals(yesterday, end)
            val data = demo.usage(room, start, end)
            assertEquals(length, data.chartPoints().size)
            assertEquals(daily, data.days.last())
            assertTrue(data.days.map { it.usage }.distinct().size > 1)
        }
        val low = ElectricityUiState(today = today, room = room, latest = demo.check(room, today).latest)
        assertTrue(low.lowBalance)
    }

    @Test
    fun demoRefreshWaitsForTheMeterAndDoesNotReturnFutureReadings() = runTest {
        val room = checkNotNull(electricityRoomFor(null, "14607"))
        var time = today.atTime(9, 59)
        val mock = MockElectricity { time }
        val before = mock.check(room, today)
        assertEquals(yesterday, before.latest?.date)
        assertEquals(350L, testScheduler.currentTime)
        time = today.atTime(10, 0)
        val updated = mock.check(room, today)
        assertEquals(today, updated.latest?.date)
        assertEquals(before.latest, updated.recent.dropLast(1).last())
        time = today.atTime(16, 0)
        assertEquals(updated, mock.check(room, today))
    }

    @Test
    fun firstDemoFrameWaitsForBothRoomAndReading() {
        val initial = ElectricityUiState(today = today, demo = true)
        assertFalse(initial.showContent)
        val noRoom = initial.copy(roomsLoaded = true)
        assertTrue(noRoom.showContent)
        val loading = noRoom.copy(room = checkNotNull(electricityRoomFor(null, "14607")))
        assertFalse(loading.showContent)
        assertFalse(loading.copy(latestLoading = true).showContent)
        assertTrue(loading.copy(latestError = ElectricityFailure.Unreachable).showContent)
        val loaded = loading.copy(latestLoaded = true)
        assertTrue(loaded.showContent)
        assertTrue(loaded.copy(refreshing = true, latestLoading = true).showContent)
        assertTrue(loading.copy(demo = false).showContent)
    }

    @Test
    fun changingRoomsKeepsTheSelectedPeriodAndOnlyLoadsTheNewRoomData() {
        val first = checkNotNull(electricityRoomFor(null, "14607"))
        val second = checkNotNull(electricityRoomFor(null, "14608"))
        val initial = ElectricityUiState(today = today, demo = true).withRoom(first, today)
        assertFalse(initial.showContent)
        val settings = RoomMeterSettings(LocalTime(12, 15), 15.0)
        val selected = initial.copy(
            latestLoaded = true, tab = ElectricityTab.Custom, customRange = yesterday to today,
            roomSettings = mapOf(second.code to settings),
        ).withRoom(second, today)
        assertTrue(selected.showContent)
        assertFalse(selected.latestLoaded)
        assertEquals(ElectricityTab.Custom, selected.tab)
        assertEquals(yesterday to today, selected.rangeFor(ElectricityTab.Custom))
        assertEquals(settings.refreshTime, selected.refreshTime)
        assertEquals(15.0, selected.threshold)
    }

    @Test
    fun switchingPeriodsKeepsResultsAndIsolatesInFlightQueriesAndErrors() {
        val room = checkNotNull(electricityRoomFor(null, "14607"))
        val week = ElectricityTab.Week
        val month = ElectricityTab.Month
        val (start, end) = checkNotNull(week.range(today))
        val usage = ElectricityUsage(start, end, emptyList())
        val state = ElectricityUiState(today = today, room = room, tab = month)
            .withPage(week, UsagePage(usage))
            .withPage(month, UsagePage(loading = true))
        assertFalse(state.canRefresh)
        val back = state.copy(tab = week)
        assertTrue(back.canRefresh)
        val failed = back.withPage(month, UsagePage(error = ElectricityFailure.Unreachable))
        assertNull(failed.failure)
        assertEquals(usage, failed.pages[week]?.usage)
        assertEquals(ElectricityFailure.Unreachable, failed.copy(tab = month).failure)
        assertEquals(setOf(week), failed.forRefresh(today).pages.keys)
        assertTrue(failed.forRefresh(LocalDate(2026, 1, 3)).pages.isEmpty())
        assertTrue(failed.withRoom(electricityRoomFor(null, "14608"), today).pages.isEmpty())
    }

    @Test
    fun onlyChangingTheCustomDatesInvalidatesTheirResult() {
        val custom = ElectricityTab.Custom
        val week = ElectricityTab.Week
        val page = UsagePage(ElectricityUsage(yesterday, today, emptyList()))
        val state = ElectricityUiState(today = today)
            .withCustomRange(yesterday, today)
            .withPage(custom, page)
            .withPage(week, UsagePage(loading = true))
            .copy(tab = week)
        assertEquals(week.range(today), state.rangeFor(week))
        assertEquals(yesterday to today, state.rangeFor(custom))
        assertEquals(page, state.withCustomRange(yesterday, today).pages[custom])
        val changed = state.withCustomRange(today, today)
        assertEquals(custom, changed.tab)
        assertNull(changed.pages[custom])
        assertEquals(state.pages[week], changed.pages[week])
    }

    @Test
    fun missingDatesKeepTheirPositionInTheChart() {
        val start = LocalDate(2025, 12, 31)
        val usage = ElectricityUsage(
            start, today,
            listOf(ElectricityDay(start, 0.0, "15", "10:00"), ElectricityDay(today, null, "10", "10:00")),
        )
        val points = usage.chartPoints()
        assertEquals(listOf("12/31", "01/01", "01/02"), points.map { it.label })
        assertEquals(0.0, points.first().kWh)
        assertNull(points[1].kWh)
        assertNull(points.last().kWh)
    }
}
