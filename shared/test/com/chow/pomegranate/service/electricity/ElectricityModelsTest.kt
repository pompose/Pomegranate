package com.chow.pomegranate.service.electricity

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ElectricityModelsTest {
    private val building14 = ELECTRICITY_BUILDINGS.first { it.number == "14" }

    @Test
    fun threeDigitRoomUsesTheSelectedBuildingPrefix() {
        val room = assertNotNull(electricityRoomFor(building14, "607"))
        assertEquals("14607", room.code)
        assertEquals("607", room.roomNumber)
        assertEquals("14", room.building.number)
    }

    @Test
    fun fiveDigitCodeInfersAndOverridesTheBuilding() {
        val room = assertNotNull(electricityRoomFor(building14, "15607"))
        assertEquals("15", room.building.number)
        assertEquals("15607", room.code)
        assertEquals("607", room.roomNumber)
    }

    @Test
    fun mailLabelsExplainTheRoomCodeWithoutDroppingLeadingZeros() {
        assertEquals("14 栋 607 室（14607）", MeterOptions(room = "14607").roomLabel)
        assertEquals("6 栋 105 室（06105）", MeterOptions(room = "06105").roomLabel)
    }

    @Test
    fun invalidRoomInputIsRejected() {
        assertNull(electricityRoomFor(null, "607"))
        assertNull(electricityRoomFor(building14, "60"))
        assertNull(electricityRoomFor(building14, "6007"))
        assertNull(electricityRoomFor(building14, "09607"))
    }

    @Test
    fun dailyUsageIsTheDifferenceBetweenCumulativeReadings() {
        val records = listOf(
            record("2026-12-18", remaining = "54.94", total = "448.78"),
            record("2026-12-19", remaining = "52.08", total = "451.64"),
        )
        val usage = electricityUsageFor(records, LocalDate(2026, 12, 19), LocalDate(2026, 12, 19))
        assertEquals(1, usage.days.size)
        assertEquals(2.86, usage.days.single().usage!!, 1e-9)
        assertEquals(2.86, usage.totalUsage!!, 1e-9)
        assertEquals("52.08", usage.days.single().remaining)
    }

    @Test
    fun aTopUpChangesTheBalanceButNotTheMeasuredConsumption() {
        val day = LocalDate(2026, 12, 16)
        val before = record("2026-12-15", remaining = "67.37", total = "436.35")
        val after = record("2026-12-16", remaining = "61.05", total = "442.67")
        val toppedUp = after.copy(remaining = "161.05", totalPurchase = "603.72")
        for (reading in listOf(after, toppedUp)) {
            val usage = electricityUsageFor(listOf(before, reading), day, day)
            assertEquals(6.32, usage.days.single().usage!!, 1e-9)
            assertEquals(6.32, usage.totalUsage!!, 1e-9)
        }
    }

    @Test
    fun missingPreviousReadingsLeaveFirstDayUnknown() {
        val records = listOf(record("2026-12-19", remaining = "52.08", total = "451.64"))
        val usage = electricityUsageFor(records, LocalDate(2026, 12, 19), LocalDate(2026, 12, 19))
        assertNull(usage.days.single().usage)
        assertNull(usage.totalUsage)
    }

    @Test
    fun valuesUseTwoDecimalsWithoutPlatformFormatting() {
        assertEquals("2.86", formatElectricityValue(2.86))
        assertEquals("0.00", formatElectricityValue(0.0))
        assertEquals("-1.50", formatElectricityValue(-1.5))
        assertEquals("20", formatElectricityThreshold(20.0))
    }

    @Test
    fun emailValidationRejectsInvalidOrInjectedAddresses() {
        assertTrue(isElectricityEmailValid("student@example.com"))
        assertFalse(isElectricityEmailValid("student@"))
        assertFalse(isElectricityEmailValid("student@example.com\r\nBcc: other@example.com"))
    }

    @Test
    fun gapsAndCounterResetsAreNotReportedAsDailyConsumption() {
        val rows = listOf(
            record("2026-12-16", "40", "100"),
            record("2026-12-18", "32", "108"),
            record("2026-12-19", "31", "1"),
        )
        val result = electricityUsageFor(rows, LocalDate(2026, 12, 18), LocalDate(2026, 12, 19))
        assertNull(result.totalUsage)
        assertTrue(result.hasMissingUsage)
    }

    private fun record(date: String, remaining: String, total: String) = ElectricityRecord(
        date = LocalDate.parse(date),
        remaining = remaining,
        totalUsage = total,
        totalPurchase = "503.72",
        time = "10:00",
    )
}
