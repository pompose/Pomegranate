package com.chow.pomegranate.service.academic.affairs.internal.parser

import com.chow.pomegranate.service.academic.affairs.model.SelectedCourseTimetable
import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Element

internal object SelectedCourseTimetableParser {
    private class Cell(val text: String)

    private fun Element.rows() = select("tr").filter { it.closest("table") == this }

    fun parse(html: String): SelectedCourseTimetable {
        val table = Ksoup.parse(html).select("table").firstOrNull { table ->
            table.rows().any { row ->
                row.children().count { it.tagName() == "td" || it.tagName() == "th" } >= 8
            }
        } ?: error("未找到已选课程课表，请刷新或重新登录。")
        val occupied = mutableMapOf<Int, MutableMap<Int, Cell>>()
        val rows = table.rows().mapIndexedNotNull { rowIndex, row ->
            val slots = occupied.getOrPut(rowIndex) { mutableMapOf() }
            var column = 0
            row.children().filter { it.tagName() == "td" || it.tagName() == "th" }.forEach { cell ->
                while (column in slots) column++
                val copy = cell.clone()
                copy.select("br").forEach { it.after("\n") }
                val value = Cell(copy.wholeText().lines().map(String::trim).filter(String::isNotBlank)
                    .joinToString("\n"))
                val rowSpan = cell.attr("rowspan").toIntOrNull()?.coerceIn(1, 24) ?: 1
                val colSpan = cell.attr("colspan").toIntOrNull()?.coerceIn(1, 21) ?: 1
                repeat(rowSpan) { r ->
                    val target = occupied.getOrPut(rowIndex + r) { mutableMapOf() }
                    repeat(colSpan) { c -> target[column + c] = value }
                }
                column += colSpan
            }
            val first = slots[0] ?: return@mapIndexedNotNull null
            val label = first.text.trim().removeSuffix("节")
                .trimEnd { it.isWhitespace() || it in ",，、－—–-" }
            if (!label.matches(Regex("""[0-9]+(?:\s*[,，、－—–-]\s*[0-9]+)*"""))) return@mapIndexedNotNull null

            // 一天可能占三个 HTML 列。按单元格身份保留相邻的同名课，不能只拿展开后的前七列。
            val columns = List(slots.size) { slots.getValue(it) }.dropWhile { it === first }
            val cells = columns.distinct()
            val days = when {
                cells.size == 7 -> cells.map { it.text }
                columns.isNotEmpty() && columns.size % 7 == 0 -> columns.chunked(columns.size / 7).map { day ->
                    day.distinct().map { it.text }.filter(String::isNotBlank).joinToString("\n\n")
                }
                else -> return@mapIndexedNotNull null
            }
            SelectedCourseTimetable.Row(label.replace(Regex("""\s*[,，、－—–-]\s*"""), "-"), days)
        }
        return SelectedCourseTimetable(rows)
    }
}
