package com.chow.pomegranate.service.academic.affairs.internal

import com.chow.pomegranate.network.ConnectionMode
import com.chow.pomegranate.network.ServiceConnection
import com.chow.pomegranate.network.WebVpnUrlRouter
import com.chow.pomegranate.network.installServiceTransport
import com.chow.pomegranate.repository.TimetableTestSession
import com.chow.pomegranate.service.academic.affairs.internal.parser.CourseSystemEntranceParser
import com.chow.pomegranate.service.academic.affairs.internal.parser.SelectedCoursesParser
import com.chow.pomegranate.session.installSessionCheck
import com.chow.pomegranate.ui.screen.feature.record
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.defaultRequest
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class CourseEntryTest {
    @Test
    fun publishedTimeWithoutALinkIsAvailableForCountdownOnly() = runTest {
        val round = CourseSystemEntranceParser.parse("""
            <table id="tbKxkc"><tr><td>2026-2027-1</td><td>第二轮</td>
            <td>2026-12-21 09:00:30</td><td>2026-12-25 16:00</td><td></td><td></td><td>未开始</td></tr></table>
        """, "student").single()
        assertEquals("", round.id)
        assertNull(round.entryLink)
        assertEquals(30, round.startTime.second)
    }

    @Test
    fun dropControlsUseOnlyAnUnambiguousTeachingClassId() = runTest {
        fun row(action: String) = """
            <tr><td>101</td><td>高数</td><td>2.5</td><td>必修</td>
            <td>教师</td><td></td><td></td><td>$action</td></tr>
        """
        val courses = SelectedCoursesParser.parse("""
            <table>
            ${row("""<a href="javascript:deleteXk('202612345678901')">退课</a>""")}
            ${row("""<a href='view?jx0404id=other'>详情</a><button onclick="return xstkOper('class-2', this);">退课</button>""")}
            ${row("""<a href="xstkOper?jx0404id=class%2D4">退课</a>""")}
            ${row("""<button data-jx0404id='class-3'>退选</button>""")}
            ${row("""<a href='view?jx0404id=other'>详情</a>""")}
            ${row("""<button disabled onclick="tuike('blocked')">退课</button>""")}
            ${row("""<a href='xstkOper?jx0404id=a' onclick="xstk('b')">退课</a>""")}
            ${row("""<a href="javascript:tk('a','b')">退课</a>""")}
            </table>
        """)
        assertEquals(listOf("202612345678901", "class-2", "class-4", "class-3", "", "", "", ""), courses.map { it.id })
        assertTrue(courses.take(4).all { it.record().detail.action?.drop == true })
    }

    @Test
    fun selectedRowsWithoutAnOperationAreReadOnlyAndDoNotHideOtherCourses() = runTest {
        fun row(action: String) = """
            <tr><td>101</td><td>高数</td><td>2.5</td><td>必修</td>
            <td>教师</td><td></td><td></td><td></td><td>$action</td></tr>
        """
        val courses = SelectedCoursesParser.parse("""
            <table><thead><tr><th>课程编号</th></tr></thead><tbody>
            ${row("")}
            ${row("不可退课")}
            ${row("<a href='#'>详情</a>")}
            ${row("<span><a href='xstkOper?x=1&amp;jx0404id=abc-123&amp;y=0'>退课</a></span>")}
            <tr><td colspan="9">合计</td></tr>
            </tbody></table>
        """)
        assertEquals(4, courses.size)
        courses.take(3).forEach {
            assertEquals("高数", it.name)
            assertNull(it.record().detail.action)
        }
        assertEquals("abc-123", courses.last().record().detail.action?.id)
        assertFailsWith<IllegalStateException> { SelectedCoursesParser.parse("<body>系统繁忙</body>") }
    }

    @Test
    fun malformedAndUnpublishedRoundsDoNotHideAnAvailableLegacyLink() = runTest {
        fun row(term: String, link: String) = """
            <tr><td>$term</td><td>首轮</td><td>2026-12-21 09:00</td><td>2026-12-25 16:00</td>
            <td></td><td></td><td>$link</td></tr>
        """
        val link = "<a href='/jsxsd/xsxk/xsxk_index?jx0502zbid=valid'>进入</a>"
        val rows = row("未公布", "") + row("无效学期", link) + row("2026-2027-1", link)
        val rounds = CourseSystemEntranceParser.parse("<table>$rows</table>", "student")
        assertEquals("valid", rounds.single().id)
    }

    @Test
    fun legacyChinesePageSurvivesBothLoginChecksAndPreservesTheFirstRound() = runTest {
        val router = WebVpnUrlRouter()
        val client = HttpClient(MockEngine { request ->
            val url = router.original(request.url)
            if (url.encodedPath == "/jsxsd/xsxk/xsxk_index") {
                assertEquals("r1", url.parameters["jx0502zbid"])
                assertEquals("a+b", url.parameters["extra"])
                return@MockEngine respond("选课系统")
            }
            assertEquals("/jsxsd/xsxk/xklc_list", url.encodedPath)
            assertEquals("1", url.parameters["a"])
            assertEquals("2", url.parameters["b"])
            val start = "<table id='tbKxkc'><thead><tr><th>学期</th></tr></thead><tbody><tr><td>2026-2027-1</td><td>"
            val end = """</td><td>2026-12-21 09:00</td><td>2026-12-25 16:00</td><td></td><td></td>
                <td><span><a href="/jsxsd/xsxk/xsxk_index?jx0502zbid=r1&amp;extra=a%2Bb">Go</a></span></td></tr></tbody></table>"""
            // “选课”的 GBK 字节，服务端误标 UTF-8。
            val name = byteArrayOf(0xd1.toByte(), 0xa1.toByte(), 0xbf.toByte(), 0xce.toByte())
            respond(start.encodeToByteArray() + name + end.encodeToByteArray(),
                headers = headersOf(HttpHeaders.ContentType, "text/html; charset=UTF-8"))
        }) {
            defaultRequest { url("http://jwxt.gdufe.edu.cn") }
            installSessionCheck(lazyOf(TimetableTestSession()))
            installServiceTransport(router, { ServiceConnection(ConnectionMode.WebVpn) })
        }
        try {
            val courses = CourseSystemImpl(client, MutableStateFlow("student"))
            val entrance = courses.getEntrances().single()
            assertEquals("选课", entrance.name)
            assertEquals("r1", entrance.id)
            courses.enterCourseSystem(entrance.id, entrance.entryLink)
        } finally {
            client.close()
        }
    }
}
