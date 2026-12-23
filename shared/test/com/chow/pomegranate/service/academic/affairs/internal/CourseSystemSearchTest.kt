package com.chow.pomegranate.service.academic.affairs.internal

import com.chow.pomegranate.service.academic.affairs.model.CourseSearchParam
import com.chow.pomegranate.service.academic.affairs.model.CourseSelectCategory
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CourseSystemSearchTest {
    @Test
    fun bothSearchFieldsTravelInOneRequestPerCategory() = runTest {
        val requests = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            requests += request.url.encodedPath
            assertEquals("Math", request.url.parameters["kcxx"])
            assertEquals("Chen", request.url.parameters["skls"])
            respond("""{"aaData":[]}""")
        }) { defaultRequest { url("https://academic.example.test") } }
        try {
            val api = CourseSystemImpl(client, MutableStateFlow("student"))
            api.searchCourses(CourseSearchParam.General(query = "Math", teacher = "Chen"))
            api.searchCourses(CourseSearchParam.Professional(query = "Math", teacher = "Chen"))
            api.searchCourses(CourseSearchParam.CrossGrade(query = "Math", teacher = "Chen"))
            api.searchCourses(CourseSearchParam.Interprofessional(query = "Math", teacher = "Chen"))
            assertEquals(listOf("Ggxxk", "Bxqjh", "Knj", "Faw").map { "/jsxsd/xsxkkc/xsxk${it}xk" }, requests)
        } finally {
            client.close()
        }
    }

    @Test
    fun selectAndDropUseTeachingClassIdAndRespectServerRejection() = runTest {
        val id = "202612345678901"
        var drops = 0
        val client = HttpClient(MockEngine { request ->
            val params = request.url.parameters
            when (request.url.encodedPath) {
                "/jsxsd/xsxkkc/xsxkGgxxkxk" -> respond("""{"aaData":[${courseRow(id)}]}""")
                "/jsxsd/xsxkkc/ggxxkxkOper" -> {
                    assertEquals(HttpMethod.Get, request.method)
                    assertEquals(id, params["jx0404id"])
                    assertEquals("", params["xkzy"])
                    assertEquals("", params["trjf"])
                    assertEquals("1", params["cxxdlx"])
                    respond("""{"success":true}""")
                }
                "/jsxsd/xsxkjg/comeXkjglb" -> respond(
                    """<table><tr><td>001</td><td>测试课程</td><td>2</td><td>选修</td>
                       <td>测试教师</td><td></td><td></td><td></td>
                       <td><a href="javascript:deleteXk('$id')">退课</a></td></tr></table>"""
                )
                "/jsxsd/xsxkjg/xstkOper" -> {
                    assertEquals(HttpMethod.Get, request.method)
                    assertEquals(listOf(id), params.getAll("jx0404id"))
                    if (++drops == 1) respond("""{"success":true}""")
                    else respond("""{"success":false,"message":"课程已退"}""")
                }
                else -> error("Unexpected request ${request.url}")
            }
        }) { defaultRequest { url("https://academic.example.test") } }
        try {
            val api = CourseSystemImpl(client, MutableStateFlow("student"))
            val course = api.searchCourses(CourseSearchParam.General()).items.single()
            assertTrue(api.selectCourse(course.id, CourseSelectCategory.General, null).isSuccess)
            val selected = api.getSelectedCourses().single()
            assertTrue(api.dropCourse(selected.id).isSuccess)
            val repeated = api.dropCourse(selected.id)
            assertFalse(repeated.isSuccess)
            assertEquals("课程已退", repeated.message)
        } finally {
            client.close()
        }
    }

    @Test
    fun searchKeepsCoursesWhenOptionalDetailsAreMissingOrNull() = runTest {
        val rows = listOf(
            courseRow("missing"),
            courseRow("null", """, "ctsm":null,"zxs":null,"jg0101id":null,"skdd":null,"kkapList":null"""),
            courseRow("empty", ", \"ctsm\":\"\", \"jg0101id\":\"\""),
            courseRow(
                "present",
                """, "ctsm":"与已选课程冲突", "zxs":32, "jg0101id":"01,02", "skdd":"教学楼 101",
                   "isdel":"1", "kkapList":[{"kkzc":"1-16","xq":3,"skjcmc":"3-4","jsmc":"教学楼 101"}]""",
            ),
        )
        val client = HttpClient(MockEngine { request ->
            assertEquals("/jsxsd/xsxkkc/xsxkGgxxkxk", request.url.encodedPath)
            respond(
                """{"aaData":[${rows.joinToString()}],"sEcho":"1","iTotalRecords":24,"iTotalDisplayRecords":4}""",
                headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Html.toString()),
            )
        }) {
            defaultRequest { url("https://academic.example.test") }
            install(ContentNegotiation) {
                json(Json {
                    ignoreUnknownKeys = true
                    isLenient = true
                }, contentType = ContentType.Text.Html)
            }
        }

        val response = try {
            CourseSystemImpl(client, MutableStateFlow("student")).searchCourses(CourseSearchParam.General())
        } finally {
            client.close()
        }

        assertEquals("1", response.echo)
        assertEquals(24, response.totalCount)
        assertEquals(4, response.filteredCount)
        val (missing, explicitNull, empty, present) = response.items
        assertEquals(listOf("missing", "null", "empty", "present"), response.items.map { it.id })
        for (course in listOf(missing, explicitNull)) {
            assertNull(course.conflictDescription)
            assertNull(course.totalHours)
            assertNull(course.teacherIds)
            assertNull(course.classroom)
            assertNull(course.schedules)
            assertTrue(course.isOpenForSelection)
            assertFalse(course.isDeleted)
        }
        assertEquals("", empty.conflictDescription)
        assertEquals("", empty.teacherIds)
        assertEquals("与已选课程冲突", present.conflictDescription)
        assertEquals(32, present.totalHours)
        assertEquals("01,02", present.teacherIds)
        assertEquals("教学楼 101", present.classroom)
        assertEquals("教学楼 101", present.schedules?.single()?.classroom)
        assertTrue(present.isDeleted)
    }

    @Test
    fun searchAcceptsPunicaRowsWithoutPagingMetadata() = runTest {
        val client = HttpClient(MockEngine {
            respond("""{"aaData":[${courseRow("c1", """, "njxzList":null""")}]}""")
        }) { defaultRequest { url("https://academic.example.test") } }
        try {
            val result = CourseSystemImpl(client, MutableStateFlow("student")).searchCourses(CourseSearchParam.General())
            assertEquals("c1", result.items.single().id)
            assertEquals(-1, result.filteredCount)
        } finally {
            client.close()
        }
    }

    private fun courseRow(id: String, optionalFields: String = "") = """
        {"jx0404id":"$id", "kch":"001", "kcmc":"测试课程", "xf":2, "skls":"测试教师",
         "sksj":"1-16周 星期三 3-4节", "xqid":1, "xxrs":45, "syrs":5,
         "dwmc":"测试学院", "sfkfxk":"1", "sfYx":"0", "ksfs":"01" $optionalFields}
    """.trimIndent()
}
