package com.chow.pomegranate.service.academic.affairs.internal.parser

import com.chow.pomegranate.service.academic.affairs.model.CourseSystemEntrance
import com.chow.pomegranate.service.foundation.Semester
import com.fleeksoft.ksoup.Ksoup
import io.ktor.http.URLBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalDateTime.Companion.Format
import kotlinx.datetime.format.char

/**
 * 选课系统入口解析器。
 */
internal object CourseSystemEntranceParser {
    private val dateTimeFormat by lazy {
        // yyyy-MM-dd HH:mm
        Format {
            year(); char('-')
            monthNumber(); char('-')
            day(); char(' ')
            hour(); char(':')
            minute()
        }
    }

    /**
     * 解析 [html] 为 [List]<[CourseSystemEntrance]>。
     *
     * @param html HTML
     * @param userId 学号
     */
    suspend fun parse(
        html: String,
        userId: String,
    ): List<CourseSystemEntrance> = withContext(Dispatchers.Default) {
        val document = Ksoup.parse(html)
        val table = document.getElementById("tbKxkc")
        // 旧选课中心的列表没有固定 id，未开放时只有 Logo。
        val rows = (table ?: document).select("tr")
        val entrances = mutableListOf<CourseSystemEntrance>()
        var invalid = false
        for (row in rows) {
            val cells = row.children()
            val link = cells.getOrNull(6)?.selectFirst("a[href*=jx0502zbid]")?.attr("href") ?: continue
            val round = runCatching {
                val id = URLBuilder(link).parameters["jx0502zbid"]?.takeIf(String::isNotBlank)
                    ?: return@runCatching null
                CourseSystemEntrance(
                    id = id,
                    userId = userId,
                    semester = Semester.parse(cells[0].text()),
                    name = cells[1].text(),
                    startTime = LocalDateTime.parse(cells[2].text(), dateTimeFormat),
                    endTime = LocalDateTime.parse(cells[3].text(), dateTimeFormat),
                    entryLink = link,
                )
            }.getOrNull()
            if (round != null) entrances += round else invalid = true
        }
        // 单个异常批次不能挡住其他有效入口，也不能把错误响应当成未开放。
        if (entrances.isEmpty() && (invalid || table == null && document.select("td").size != 1)) {
            error("无法读取选课轮次，请刷新后重试。")
        }
        entrances
    }
}
