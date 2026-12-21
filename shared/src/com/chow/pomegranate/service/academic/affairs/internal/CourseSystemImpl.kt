package com.chow.pomegranate.service.academic.affairs.internal

import com.chow.pomegranate.Res
import com.chow.pomegranate.course_round_invalid
import com.chow.pomegranate.course_round_unavailable
import com.chow.pomegranate.service.academic.affairs.api.AcademicAffairs
import com.chow.pomegranate.service.academic.affairs.internal.parser.CourseDropLogsParser
import com.chow.pomegranate.service.academic.affairs.internal.parser.CourseSystemEntranceParser
import com.chow.pomegranate.service.academic.affairs.internal.parser.CreditSummaryParser
import com.chow.pomegranate.service.academic.affairs.internal.parser.SelectedCoursesParser
import com.chow.pomegranate.service.academic.affairs.internal.parser.SelectedCourseTimetableParser
import com.chow.pomegranate.service.academic.affairs.model.CourseDropLog
import com.chow.pomegranate.service.academic.affairs.model.CourseOperateResult
import com.chow.pomegranate.service.academic.affairs.model.CourseSearchParam
import com.chow.pomegranate.service.academic.affairs.model.CourseSearchResponse
import com.chow.pomegranate.service.academic.affairs.model.CourseSelectCategory
import com.chow.pomegranate.service.academic.affairs.model.CourseSelectPriority
import com.chow.pomegranate.service.academic.affairs.model.CourseSystemEntrance
import com.chow.pomegranate.service.academic.affairs.model.CourseRoundUnavailable
import com.chow.pomegranate.service.academic.affairs.model.CreditSummary
import com.chow.pomegranate.service.academic.affairs.model.SelectedCourse
import com.chow.pomegranate.service.academic.affairs.model.courseSelectionId
import com.fleeksoft.ksoup.Ksoup
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.http.URLBuilder
import io.ktor.http.encodeURLParameter
import io.ktor.http.parameters
import kotlinx.coroutines.flow.StateFlow
import kotlinx.datetime.isoDayNumber
import kotlinx.serialization.json.Json

/**
 * 教务系统选课系统模块实现。
 */
internal class CourseSystemImpl(
    private val httpClient: HttpClient,
    private val userId: StateFlow<String?>,
) : AcademicAffairs.CourseSystem {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    override suspend fun getEntrances(): List<CourseSystemEntrance> {
        val html = httpClient.get("/jsxsd/xsxk/xklc_list?a=1&b=2").courseText()

        return CourseSystemEntranceParser.parse(html, userId = userId.requireAcademicUserId())
    }

    override suspend fun enterCourseSystem(id: String, entryLink: String?) {
        // 新轮次保留教务页的查询参数，仍由客户端负责教务域名和 WebVPN 路由。
        val link = entryLink?.let { URLBuilder(it).build() }
        val endpoint = "/jsxsd/xsxk/xsxk_index"
        val response = if (link != null && link.parameters.getAll("jx0502zbid") == listOf(id) &&
            link.encodedPath.substringAfterLast('/') in setOf("xsxk_index", "xsxk_index.do")
        ) {
            val path = if (link.encodedPath.endsWith(".do")) "$endpoint.do" else endpoint
            httpClient.get("$path?${link.encodedQuery}")
        } else {
            httpClient.get(endpoint) { parameter("jx0502zbid", id) }
        }
        when (val message = Ksoup.parse(response.courseText()).body().text().trim()) {
            "当前未开放选课，具体请查看学校选课通知！" -> throw CourseRoundUnavailable(Res.string.course_round_unavailable, message)
            "选课操作失败！错误内容:ORA-01403: no data found" ->
                throw CourseRoundUnavailable(Res.string.course_round_invalid)
        }
    }

    override suspend fun getCreditSummary(): CreditSummary {
        val html = httpClient.get("/jsxsd/xsxk/xsxk_tzsm").courseText()

        return CreditSummaryParser.parse(html)
    }

    override suspend fun getSelectedCourses(): List<SelectedCourse> {
        val html = httpClient.get("/jsxsd/xsxkjg/comeXkjglb").courseText()

        return SelectedCoursesParser.parse(html)
    }

    override suspend fun getSelectedCourseTimetable() =
        SelectedCourseTimetableParser.parse(
            httpClient.get("/jsxsd/xsxkjg/xsxkkb").courseText()
        )

    override suspend fun getCourseDropLogs(): List<CourseDropLog> {
        val html = httpClient.get("/jsxsd/xsxkjg/getTkrzList").courseText()

        return CourseDropLogsParser.parse(html)
    }

    override suspend fun searchCourses(params: CourseSearchParam): CourseSearchResponse {
        // 选课课程分类
        val category = when (params) {
            is CourseSearchParam.Basic -> CourseSelectCategory.Basic
            is CourseSearchParam.CrossGrade -> CourseSelectCategory.CrossGrade
            is CourseSearchParam.General -> CourseSelectCategory.General
            is CourseSearchParam.Interprofessional -> CourseSelectCategory.Interprofessional
            is CourseSearchParam.Professional -> CourseSelectCategory.Professional
            is CourseSearchParam.Optional -> CourseSelectCategory.Optional
        }

        val body = httpClient.submitForm(
            "jsxsd/xsxkkc/xsxk${category.searchRoute}xk",
            parameters {
                append("iDisplayStart", "${params.pageSize * params.pageIndex}")
                append("iDisplayLength", "${params.pageSize}")
            },
        ) {
            when (params) {
                is CourseSearchParam.CourseSearchExtraParam -> {
                    parameter("kcxx", params.query.encodeURLParameter())
                    parameter("skls", params.teacher.encodeURLParameter())
                    parameter("skxq", params.dayOfWeek?.isoDayNumber ?: "")
                    parameter("skjc", params.section?.let { "$it-" } ?: "")
                    parameter("sfym", params.filterFull)
                    parameter("sfct", params.filterConflicts)

                    if (params is CourseSearchParam.General) {
                        parameter("xq", params.campus?.courseSelectionId.orEmpty())
                    }
                }

                else -> {}
            }
        }.courseText()

        return json.decodeFromString(body)
    }

    override suspend fun selectCourse(
        id: String,
        category: CourseSelectCategory,
        priority: CourseSelectPriority?,
    ): CourseOperateResult = httpClient.get("/jsxsd/xsxkkc/${category.operateRoute}xkOper") {
        parameter("jx0404id", id)
        parameter("xkzy", priority?.id ?: "")
        parameter("trjf", "")
        parameter("cxxdlx", "1")
    }.let { json.decodeFromString(it.courseText()) }

    override suspend fun dropCourse(id: String): CourseOperateResult =
        httpClient.get("/jsxsd/xsxkjg/xstkOper") {
            parameter("jx0404id", id)
        }.let { json.decodeFromString(it.courseText()) }
}
