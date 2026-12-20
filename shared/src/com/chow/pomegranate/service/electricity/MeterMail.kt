package com.chow.pomegranate.service.electricity

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import com.chow.pomegranate.ui.theme.themePrimaryColor
import com.materialkolor.dynamicColorScheme
import kotlin.math.roundToInt

internal class MeterMail(val subject: String, val text: String, val html: String)

// 后台任务没有 Compose 上下文，使用与应用相同的种子色和 MaterialKolor 配置。
internal class MeterMailColors(primary: String?, dark: Boolean) {
    private val scheme = dynamicColorScheme(primary = primary.themePrimaryColor(), isDark = dark, isAmoled = true)
    private val surface = if (dark) scheme.surfaceContainerLow else scheme.surfaceContainerLowest
    val background = (if (dark) scheme.surface else scheme.surfaceContainerLow).htmlColor()
    val card = surface.htmlColor()
    val text = scheme.onSurface.htmlColor()
    val secondaryText = scheme.onSurfaceVariant.htmlColor()
    val outline = scheme.outlineVariant.htmlColor()
    val primary = scheme.primary.htmlColor()
    val bar = scheme.primary.copy(alpha = 0.52f).compositeOver(surface).htmlColor()
    val error = scheme.error.htmlColor()
    val errorContainer = scheme.errorContainer.htmlColor()
    val onErrorContainer = scheme.onErrorContainer.htmlColor()

    private fun Color.htmlColor() = "#" + (toArgb() and 0xffffff).toString(16).padStart(6, '0')
}

private fun MeterOptions.subject(title: String): String {
    val dorm = electricityRoomFor(null, room) ?: return title
    return "宿舍（${dorm.building.displayNumber}-${dorm.roomNumber}）${title.removePrefix("宿舍")}"
}

internal fun MeterOptions.confirmationMail(colors: MeterMailColors): MeterMail {
    val reports = listOfNotNull(
        if (daily) "日报" else null,
        if (weekly) "周报" else null,
        if (monthly) "月报" else null,
    ).joinToString("、")
    val selected = listOfNotNull(
        if (low) "低电量提醒（低于 $threshold 度）" else null,
        reports.ifEmpty { null },
    ).joinToString("、")
    val content = buildString {
        append("""<div style="color:${colors.text};font-size:24px;font-weight:bold;line-height:36px">用电提醒已开启</div>""")
        append("""<div style="color:${colors.secondaryText};margin:5px 0 18px">你将通过此邮箱收到以下提醒。</div>""")
        if (low) append(colors.settingRow("低电量提醒", "低于 ${threshold.escaped()} 度时提醒"))
        if (reports.isNotEmpty()) append(colors.settingRow("用电报告", reports))
    }
    return MeterMail(
        subject("用电订阅确认"),
        "已验证 $roomLabel 的用电提醒邮箱。\n订阅内容为$selected。\n$manageHint",
        colors.mailLayout(roomLabel, card(content, colors.card)),
    )
}

internal fun MeterOptions.reminderMail(messages: List<MeterMessage>, colors: MeterMailColors): MeterMail {
    val ordered = messages.sortedByDescending { it is MeterLowBalance }
    val text = ordered.joinToString("\n\n") { "${it.title}\n${it.text}" }
    val cards = ordered.joinToString("") {
        when (it) {
            is MeterLowBalance -> it.lowBalanceCard(colors)
            is MeterReport -> it.reportCard(colors)
        }
    }
    val title = ordered.singleOrNull()?.title ?: "宿舍用电提醒"
    return MeterMail(subject(title), "$roomLabel\n$text", colors.mailLayout(roomLabel, cards))
}

private const val manageHint = "可在小石榴的用电查询页面更改或关闭提醒。"
private const val table = """role="presentation" cellpadding="0" cellspacing="0" border="0" width="100%""""

private fun String.escaped() = replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    .replace("\"", "&quot;").replace("'", "&#39;")

// 邮件客户端可能会过滤样式表和外部图片，排版只依赖内联样式和表格。
private fun MeterMailColors.mailLayout(room: String, cards: String) = """
    <!doctype html>
    <html lang="zh-CN"><head><meta charset="UTF-8">
    <meta name="viewport" content="width=device-width,initial-scale=1"></head>
    <body style="margin:0;background:$background;color:$text;font:15px/1.6 -apple-system,'PingFang SC','Microsoft YaHei',Arial,sans-serif">
    <table $table bgcolor="$background"><tr><td align="center" style="padding:24px 12px">
    <table $table style="max-width:540px;text-align:left;color:$text">
    <tr><td style="padding:0 6px 16px">
    <table $table><tr>
    <td style="font-size:19px;font-weight:bold;color:$primary">小石榴</td>
    <td align="right" style="font-size:14px;color:$secondaryText">${room.escaped()}</td>
    </tr></table>
    </td></tr>
    $cards
    <tr><td style="padding:6px;color:$secondaryText;font-size:13px">$manageHint</td></tr>
    </table></td></tr></table>
    </body></html>
""".trimIndent()

private fun card(content: String, background: String) = """
    <tr><td style="padding-bottom:12px">
    <table $table bgcolor="$background" style="border-radius:20px">
    <tr><td style="padding:22px">$content</td></tr>
    </table></td></tr>
""".trimIndent()

private fun MeterMailColors.settingRow(label: String, value: String) = """
    <table $table style="border-top:1px solid $outline"><tr>
    <td style="color:$text;padding:13px 0;font-weight:bold;width:40%">$label</td>
    <td align="right" style="padding:13px 0;color:$primary">$value</td>
    </tr></table>
""".trimIndent()

private fun MeterLowBalance.lowBalanceCard(colors: MeterMailColors) = card(
    """
    <div style="color:${colors.onErrorContainer};font-size:18px;font-weight:bold">$title</div>
    <div style="color:${colors.onErrorContainer};font-size:36px;font-weight:bold;line-height:1.5;margin:10px 0 4px">
    <span style="font-size:15px">剩余</span> ${latest.remaining.escaped()} <span style="font-size:16px">度</span>
    </div>
    <div style="color:${colors.error}">已低于 ${threshold.escaped()} 度，请及时充值。</div>
    <div style="color:${colors.onErrorContainer};font-size:13px;margin-top:16px">抄表时间　${latest.readingAt.escaped()}</div>
    """.trimIndent(),
    background = colors.errorContainer,
)

private fun MeterReport.reportCard(colors: MeterMailColors): String {
    val daily = usage.days.size == 1
    val period = if (daily) usage.start.toString() else "${usage.start} 至 ${usage.end}"
    return card(
        """
        <div style="color:${colors.text};font-size:20px;font-weight:bold">${title.escaped()}</div>
        <div style="color:${colors.secondaryText};font-size:14px;margin:3px 0 18px">$period</div>
        <table $table style="table-layout:fixed"><tr>
        ${colors.metric(if (daily) "当日用电" else "累计用电", consumption)}
        ${if (daily) colors.metric("抄表时剩余", usage.days.single().remaining) else colors.metric("日均用电", average)}
        </tr></table>
        ${if (daily) "" else colors.usageChart(usage.days)}
        """.trimIndent(),
        background = colors.card,
    )
}

private fun MeterMailColors.metric(label: String, value: String) = """
    <td valign="top">
    <div style="font-size:14px;color:$secondaryText">$label</div>
    <div style="color:$primary;font-size:26px;line-height:1.5;font-weight:bold;overflow-wrap:anywhere">
    ${value.escaped()} <span style="font-size:14px">度</span></div>
    </td>
""".trimIndent()

private fun MeterMailColors.usageChart(days: List<ElectricityDay>): String {
    val peak = days.maxOf { it.usage ?: 0.0 }
    if (peak == 0.0) return ""
    val gap = if (days.size <= 7) 5 else 1
    val bars = days.joinToString("") { day ->
        val amount = day.usage ?: 0.0
        val height = (amount / peak * 76).roundToInt().coerceAtLeast(1)
        val color = when (amount) {
            0.0 -> outline
            peak -> primary
            else -> bar
        }
        """
        <td valign="bottom" height="76" style="padding:0 ${gap}px">
        <div title="${day.date} · ${formatElectricityValue(amount)} 度"
            style="font-size:1px;line-height:1px;height:${height}px;background:$color;border-radius:4px 4px 0 0">&nbsp;</div>
        </td>
        """.trimIndent()
    }
    return """
        <table $table style="margin-top:20px;font-size:13px;color:$secondaryText"><tr>
        <td>每日用电</td><td align="right">最高 ${formatElectricityValue(peak)} 度</td>
        </tr></table>
        <table $table style="margin-top:12px;table-layout:fixed;border-bottom:1px solid $outline"><tr>$bars</tr></table>
        <table $table style="margin-top:6px;color:$secondaryText;font-size:12px"><tr>
        <td>${days.first().date.toString().takeLast(5)}</td><td align="right">${days.last().date.toString().takeLast(5)}</td>
        </tr></table>
    """.trimIndent()
}
