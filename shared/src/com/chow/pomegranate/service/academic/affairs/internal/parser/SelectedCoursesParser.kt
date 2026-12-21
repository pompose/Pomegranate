package com.chow.pomegranate.service.academic.affairs.internal.parser

import com.chow.pomegranate.service.academic.affairs.model.SelectedCourse
import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Element
import io.ktor.http.parseQueryString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 已选课程解析器。
 */
internal object SelectedCoursesParser {
    private val dropLabels = setOf("退课", "退选", "退課", "退選")
    private val dropFunctions = setOf("xstkoper", "xsxktk", "tuike", "xstk", "tk", "deletexk")
    private val validId = Regex("""[A-Za-z0-9_-]+""")
    private val operationId = Regex("""[?&]jx0404id=([A-Za-z0-9_-]+)(?=[&'"#)\s]|$)""", RegexOption.IGNORE_CASE)
    private val dropCall = Regex(
        """(?:javascript:\s*)?(?:return\s+)?(?:window\.)?(\w+)\(\s*(?:this\s*,\s*)?['"]([A-Za-z0-9_-]+)['"]\s*(?:,\s*this\s*)?\)\s*;?""",
        RegexOption.IGNORE_CASE,
    )

    // 操作列位置不固定。只接受明确的退课操作，不能用课程编号或详情链接代替教学班 ID。
    private fun Element.dropIds(): Set<String> = buildSet {
        for (control in select("a[href], [onclick], [data-jx0404id]")) {
            if (control.hasAttr("disabled") || control.hasClass("disabled") || control.attr("aria-disabled") == "true") continue
            val labels = listOf(control.text(), control.attr("title"), control.attr("value"), control.attr("aria-label"))
            if (labels.any { it.contains("不可退") || it.contains("不能退") || it.contains("禁止退") }) continue
            val drop = labels.any { it.trim() in dropLabels }
            if (drop) control.attr("data-jx0404id").takeIf(validId::matches)?.let { add(it) }
            val href = control.attr("href")
            // 与 1.3.5 一致地解码普通 URL 参数，同时容忍缺失或格式不完整的链接。
            if ('?' in href && (drop || href.contains("xstkOper?", ignoreCase = true))) {
                val query = href.substringAfter('?').substringBefore('#')
                runCatching { parseQueryString(query).getAll("jx0404id") }.getOrNull()
                    .orEmpty().filter(validId::matches).forEach { add(it) }
            }
            for (source in listOf(href, control.attr("onclick"))) {
                if (drop || source.contains("xstkOper?", ignoreCase = true)) {
                    operationId.findAll(source).forEach { add(it.groupValues[1]) }
                }
                val (function, id) = dropCall.matchEntire(source.trim())?.destructured ?: continue
                if (function.lowercase() in dropFunctions || drop && id.length == 15 && id.any(Char::isDigit)) add(id)
            }
        }
    }

    // 每个换行对应一次排课，不能用 text() 把所有教室拼成同一行。
    private fun Element.scheduleLines(): String? {
        if (selectFirst("br") == null) return text().takeIf(String::isNotBlank)
        val copy = clone()
        copy.select("br").forEach { it.after("\n") }
        return copy.wholeText().lineSequence().map(String::trim).filter(String::isNotBlank)
            .joinToString("\n").takeIf(String::isNotEmpty)
    }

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
            val ids = cells.drop(7).flatMap { it.dropIds() }.distinct()
            SelectedCourse(
                id = ids.singleOrNull().orEmpty(),
                courseId = cells[0].text(),
                name = cells[1].text(),
                credits = credits,
                attribute = cells[3].text(),
                teacher = cells[4].text(),
                timeString = cells[5].scheduleLines(),
                classroom = cells[6].scheduleLines(),
            )
        }
    }
}
