package com.chow.pomegranate.service.electricity

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.Parameters
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import io.ktor.http.parseQueryString
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

class ElectricityClientTest {
    private val room = assertNotNull(
        electricityRoomFor(ELECTRICITY_BUILDINGS.first { it.id == "1711" }, "607")
    )

    @Test
    fun checkOpensTheRoomAndReadsEveryRecordPage() = runTest {
        var selectCalls = 0
        val engine = MockEngine { request ->
            when {
                request.method == HttpMethod.Get && request.url.encodedPath == "/cgcSims/login.do" ->
                    respond(
                        LOGIN_PAGE,
                        headers = headersOf(HttpHeaders.SetCookie, "JSESSIONID=one; Path=/cgcSims"),
                    )
                request.method == HttpMethod.Post && request.url.encodedPath == "/cgcSims/login.do" -> {
                    val form = request.form()
                    assertEquals("14栋", form["buildingName"])
                    assertEquals("1711", form["buildingId"])
                    assertEquals("14607", form["roomName"])
                    respond(ROOM_PAGE)
                }
                request.method == HttpMethod.Post && request.url.encodedPath == "/cgcSims/selectList.do" -> {
                    selectCalls++
                    val form = request.form()
                    assertEquals("0", form["hiddenType"])
                    assertEquals("2026-12-13", form["beginTime"])
                    assertEquals("2026-12-20", form["endTime"])
                    assertEquals("2", form["type"])
                    assertEquals("1852", form["roomId"])
                    assertEquals("14607               ", form["roomName"])
                    assertEquals("14栋", form["building"])
                    when (request.url.parameters["pageNo"]) {
                        null -> respond(RECORDS_PAGE_1)
                        "2" -> respond(RECORDS_PAGE_2)
                        else -> error("Unexpected page: ${request.url}")
                    }
                }
                else -> error("Unexpected request: ${request.method} ${request.url}")
            }
        }
        val client = ElectricityClient(engine)
        try {
            val latest = client.check(room, LocalDate(2026, 12, 20))
            assertEquals(2, selectCalls)
            assertEquals("52.08", latest.latest?.remaining)
            assertEquals("2026-12-19", latest.latest?.date.toString())
            assertEquals(2, latest.recent.size)
        } finally {
            client.close()
            engine.close()
        }
    }

    @Test
    fun invalidRoomIsReportedAsRoomNotFound() = runTest {
        val engine = MockEngine { request ->
            when {
                request.method == HttpMethod.Get -> respond(LOGIN_PAGE)
                request.method == HttpMethod.Post && request.url.encodedPath == "/cgcSims/login.do" ->
                    respond(LOGIN_PAGE)
                else -> error("Unexpected request: ${request.method} ${request.url}")
            }
        }
        val client = ElectricityClient(engine)
        try {
            val error = assertFailsWith<ElectricityException> {
                client.check(room, LocalDate(2026, 12, 20))
            }
            assertEquals(ElectricityFailure.RoomNotFound, error.failure)
        } finally {
            client.close()
            engine.close()
        }
    }

    @Test
    fun customRoomUsesTheServerBuildingIdAndKeepsTheFiveDigitCode() = runTest {
        val custom = assertNotNull(electricityRoomFor(electricityBuildingFor("29"), "607"))
        assertEquals("29607", custom.code)
        assertEquals(custom, electricityRoomFor(null, "29607"))
        val engine = MockEngine { request ->
            when {
                request.method == HttpMethod.Get ->
                    respond("""<select name="buildingId"><option value="8123">29栋</option></select>""")
                request.url.encodedPath.endsWith("/login.do") -> {
                    assertEquals("8123", request.form()["buildingId"])
                    assertEquals("29607", request.form()["roomName"])
                    respond(ROOM_PAGE.replace("14607", "29607"))
                }
                else -> respond(RECORDS_PAGE_2)
            }
        }
        val client = ElectricityClient(engine)
        try {
            client.check(custom, LocalDate(2026, 12, 20))
        } finally {
            client.close()
            engine.close()
        }
    }

    @Test
    fun unknownOrAmbiguousCustomBuildingNeverSubmitsTheRoom() = runTest {
        val engine = MockEngine { request ->
            assertEquals(HttpMethod.Get, request.method)
            respond("""<select id="buildingId"><option value="1">29</option><option value="2">29</option></select>""")
        }
        val client = ElectricityClient(engine)
        try {
            for (number in listOf("29607", "30607")) {
                val error = assertFailsWith<ElectricityException> {
                    client.check(assertNotNull(electricityRoomFor(null, number)), LocalDate(2026, 12, 20))
                }
                assertEquals(ElectricityFailure.BuildingNotFound, error.failure)
            }
        } finally {
            client.close()
            engine.close()
        }
    }

    @Test
    fun buildingNumberIsPaddedOnlyForTheSchool() {
        val building = assertNotNull(electricityBuildingFor("6"))
        assertEquals("6", building.displayNumber)
        assertEquals("06栋", building.name)
        assertEquals("06607", electricityRoomFor(building, "607")?.code)
    }

    private fun HttpRequestData.form(): Parameters =
        parseQueryString((body as OutgoingContent.ByteArrayContent).bytes().decodeToString())

    companion object {
        private const val LOGIN_PAGE = """<form name="loginForm"></form>"""

        private const val ROOM_PAGE = """
            <form name="selectListForm">
              <input type="hidden" name="roomId" value="1852">
              <input type="hidden" name="roomName" value="14607               ">
            </form>
        """

        private const val RECORDS_PAGE_1 = """
            <form name="selectListForm">
              <table id="oTable">
                <tr><td>序号</td><td>房名</td><td>剩余电量</td><td>总用电量</td><td>总购电量</td><td>日期</td></tr>
                <tr><td>1</td><td>14607</td><td>54.94</td><td>448.78</td><td>503.72</td><td>2026-12-18 10:00:01.0</td></tr>
                <tr><td colspan="7"><a onclick="action='/cgcSims/selectList.do?pageNo=2'">next</a></td></tr>
              </table>
            </form>
        """

        private const val RECORDS_PAGE_2 = """
            <form name="selectListForm">
              <table id="oTable">
                <tr><td>序号</td><td>房名</td><td>剩余电量</td><td>总用电量</td><td>总购电量</td><td>日期</td></tr>
                <tr><td>2</td><td>14607</td><td>52.08</td><td>451.64</td><td>503.72</td><td>2026-12-19 10:00:00.0</td></tr>
                <tr><td colspan="7">当前页: 2 / 2</td></tr>
              </table>
            </form>
        """
    }
}
