package com.chow.pomegranate.service.electricity

import com.fleeksoft.ksoup.Ksoup
import kotlinx.datetime.LocalDate

internal data class ElectricityRoomDetails(
    val roomId: String,
    val roomName: String,
)

internal data class ElectricityRecordsPage(
    val records: List<ElectricityRecord>,
    val pageCount: Int,
)

/**
 * 解析 SIMS 电控查询页面。
 *
 * 页面是 GB2312，客户端统一按 ISO-8859-1 解出后只需要数字、日期和 ASCII 标签，
 * 这样不依赖各平台对 GBK 的支持。房间中文名由应用本地楼栋列表生成，不从页面读取。
 */
internal object ElectricityParser {
    private val pageNoPattern = Regex("""pageNo=(\d+)""")
    private val datePattern = Regex("""\d{4}-\d{2}-\d{2}""")
    private val timePattern = Regex("""(\d{2}:\d{2})""")

    private val numberPattern = Regex("""[0-9]+""")

    fun resolveBuilding(html: String, requested: ElectricityBuilding): ElectricityBuilding? {
        val options = Ksoup.parse(html).select("select[name=buildingId] option, select#buildingId option")
        val matches = options.mapNotNull { option ->
            val id = option.attr("value").trim()
            val number = numberPattern.findAll(option.text()).singleOrNull()?.value ?: return@mapNotNull null
            if (id.isEmpty() || id.any { it !in '0'..'9' } || number.length > 2) return@mapNotNull null
            if (number.padStart(2, '0') == requested.roomPrefix) ElectricityBuilding(id, number) else null
        }.distinct()
        return when {
            matches.isNotEmpty() -> matches.singleOrNull()
            options.isEmpty() -> requested.takeIf { it.id.isNotBlank() }
            else -> null
        }
    }

    fun roomDetails(html: String): ElectricityRoomDetails? {
        val document = Ksoup.parse(html)
        val roomId = document.selectFirst("input[name=roomId]")?.attr("value")?.trim().orEmpty()
        if (roomId.isEmpty()) return null
        val roomName = document.selectFirst("input[name=roomName]")?.attr("value").orEmpty()
        return ElectricityRoomDetails(roomId, roomName)
    }

    fun recordsPage(html: String): ElectricityRecordsPage? {
        val document = Ksoup.parse(html)
        val table = document.selectFirst("table#oTable")
            ?: document.select("table").firstOrNull { candidate ->
                candidate.select("tr").any { row ->
                    val cells = row.select("td")
                    cells.size >= 6 && cells[0].text().trim().toIntOrNull() != null &&
                        datePattern.containsMatchIn(cells[5].text())
                }
            }
            ?: return null
        val records = table.select("tr").mapNotNull { row ->
            val cells = row.select("td")
            if (cells.size < 6) return@mapNotNull null
            if (cells[0].text().trim().toIntOrNull() == null) return@mapNotNull null
            val dateText = cells[5].text().trim()
            val date = runCatching { LocalDate.parse(dateText.take(10)) }.getOrNull() ?: return@mapNotNull null
            ElectricityRecord(
                date = date,
                remaining = cells[2].text().trim(),
                totalUsage = cells[3].text().trim(),
                totalPurchase = cells[4].text().trim(),
                time = timePattern.find(dateText)?.groupValues?.get(1).orEmpty(),
            )
        }
        val pageCount = pageNoPattern.findAll(html)
            .mapNotNull { it.groupValues.getOrNull(1)?.toIntOrNull() }
            .maxOrNull()
            ?.coerceAtLeast(1)
            ?: 1
        return ElectricityRecordsPage(records, pageCount)
    }

    fun hasLoginForm(html: String): Boolean = html.contains("loginForm") || html.contains("login.do?method=loginEn")
}
