package com.chow.pomegranate.service.academic.affairs.internal.parser

import com.chow.pomegranate.service.academic.affairs.model.SelectedCourse
import com.fleeksoft.ksoup.Ksoup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 已选课程解析器。
 */
internal object SelectedCoursesParser {
    private val operationId = Regex("""[?&]jx0404id=([A-Za-z0-9_-]+)(?=[&'"#)]|$)""")

    suspend fun parse(html: String): List<SelectedCourse> = withContext(Dispatchers.Default) {
        val table = Ksoup.parse(html).select("table").firstOrNull { table ->
            table.select("tr").any { it.childrenSize() >= 7 }
        } ?: error("未找到已选课程列表")

        table.select("tr").mapIndexedNotNull { index, row ->
            val cells = row.children()
            if (cells.isEmpty() || cells[0].tagName() == "th" ||
                cells.size == 1 && cells[0].hasAttr("colspan")
            ) return@mapIndexedNotNull null
            val credits = cells.getOrNull(2)?.text()?.toDoubleOrNull()
            if (index == 0 && credits == null) return@mapIndexedNotNull null
            check(cells.size >= 7 && credits != null) { "已选课程格式异常" }

            // 不允许退课时操作栏可能为空。保留课程，绝不把课程编号当作教学班操作 ID。
            val href = cells.getOrNull(8)?.selectFirst("a[href]")?.attr("href").orEmpty()
            SelectedCourse(
                id = operationId.find(href)?.groupValues?.get(1).orEmpty(),
                courseId = cells[0].text(),
                name = cells[1].text(),
                credits = credits,
                attribute = cells[3].text(),
                teacher = cells[4].text(),
                timeString = cells[5].text().takeIf(String::isNotBlank),
                classroom = cells[6].text().takeIf(String::isNotBlank),
            )
        }
    }
}
