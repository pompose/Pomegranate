package com.chow.pomegranate.ui.screen.transcript

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chow.pomegranate.Res
import com.chow.pomegranate.service.foundation.Semester
import com.chow.pomegranate.transcript_first_term_short
import com.chow.pomegranate.transcript_second_term_short
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.Scroll
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModel
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianLayerRangeProvider
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.data.LineCartesianLayerModel
import com.patrykandpatrick.vico.compose.cartesian.layer.LineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLine
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.marker.CartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.marker.CartesianMarkerController
import com.patrykandpatrick.vico.compose.cartesian.marker.Interaction
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoScrollState
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoZoomState
import com.patrykandpatrick.vico.compose.common.Fill
import com.patrykandpatrick.vico.compose.common.Insets
import com.patrykandpatrick.vico.compose.common.ProvideVicoTheme
import com.patrykandpatrick.vico.compose.common.component.ShapeComponent
import com.patrykandpatrick.vico.compose.common.component.rememberLineComponent
import com.patrykandpatrick.vico.compose.common.component.rememberTextComponent
import com.patrykandpatrick.vico.compose.common.data.ExtraStore
import com.patrykandpatrick.vico.compose.m3.common.rememberM3VicoTheme
import org.jetbrains.compose.resources.stringResource
import kotlin.math.ceil
import kotlin.math.floor

/** 显示刻度，至少保留 1 个绩点的跨度，避免放大很小的波动。 */
internal fun trendScale(values: List<Double>): List<Double> {
    val low = floor(values.min() * 2 - .25).coerceAtLeast(0.0) / 2
    val high = ceil(values.max() * 2 + .25).coerceAtMost(10.0) / 2
    val top = maxOf(high, low + 1).coerceAtMost(5.0)
    val bottom = minOf(low, top - 1)
    val span = top - bottom
    val intervals = if (span % 1.5 == 0.0) 3 else 2
    return (0..intervals).map { top - span * it / intervals }
}

/** 每段连续成绩独立成线，缺失学期保留横坐标，不补零或跨空档连线。 */
internal fun semesterTrendModel(values: List<Double?>): LineCartesianLayerModel =
    LineCartesianLayerModel.build {
        var start = 0
        values.forEachIndexed { index, value ->
            if (value == null) {
                start = index + 1
            } else if (values.getOrNull(index + 1) == null) {
                series((start..index).toList(), values.subList(start, index + 1).filterNotNull())
            }
        }
    }

private val ActivePointSize = 18.dp
private val LabelGap = 10.dp

internal data class SemesterAxisLabels(val labels: List<String>, val width: Dp)

@Composable
internal fun semesterAxisLabels(
    terms: List<String>,
    ticks: List<Double>,
    chartWidth: Dp,
    style: TextStyle,
): SemesterAxisLabels {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    fun measure(labels: List<String>): SemesterAxisLabels {
        val width = labels.maxOf { measurer.measure(it, style, softWrap = false).size.width }
        return SemesterAxisLabels(labels, with(density) { width.toDp() })
    }
    val verticalAxis = measure(ticks.map { it.formatGpa(singleCourse = true) })
    val plotWidth = chartWidth - verticalAxis.width - 8.dp
    fun fits(axis: SemesterAxisLabels) =
        axis.width * terms.size + LabelGap * (terms.size - 1) <= plotWidth

    val full = measure(terms)
    if (fits(full)) return full
    val semesters = remember(terms) { terms.map(Semester::parse) }
    @Composable
    fun abbreviated(includeEndYear: Boolean) = measure(semesters.map { semester ->
        val year = semester.year.toString().takeLast(2)
        val years = if (includeEndYear) "$year/${(semester.year + 1).toString().takeLast(2)}" else year
        val label = when (semester.term) {
            Semester.Term.First -> Res.string.transcript_first_term_short
            Semester.Term.Second -> Res.string.transcript_second_term_short
        }
        stringResource(label, years)
    })
    val short = abbreviated(includeEndYear = true)
    return if (fits(short)) short else abbreviated(includeEndYear = false)
}

@Composable
internal fun SemesterTrend(
    terms: List<String>,
    semesters: Map<String, TranscriptGpa>,
    selected: String?,
    onSelect: (String) -> Unit,
) {
    val values = remember(terms, semesters) { terms.map { semesters[it]?.average } }
    val ticks = remember(values) { trendScale(values.filterNotNull()) }
    val model = remember(values) { CartesianChartModel(semesterTrendModel(values)) }
    val colors = MaterialTheme.colorScheme
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = colors.onSurfaceVariant)
    val ranges = remember(terms, ticks) {
        CartesianLayerRangeProvider.fixed(
            minX = 0.0, maxX = terms.lastIndex.toDouble(), minY = ticks.last(), maxY = ticks.first(),
        )
    }
    // 选中状态和下方学期列表共享。Vico 负责命中数据点，数值沿用标题栏展示。
    val controller = remember(terms, onSelect) {
        CartesianMarkerController { interaction, targets ->
            if (interaction is Interaction.Tap) {
                targets.firstOrNull()?.let { onSelect(terms[it.x.toInt()]) }
            }
            false
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().clearAndSetSemantics {}.padding(horizontal = 16.dp, vertical = 8.dp)) {
        val axis = semesterAxisLabels(terms, ticks, maxWidth, labelStyle)
        val scroll = rememberVicoScrollState(initialScroll = Scroll.Absolute.End)
        LaunchedEffect(selected, scroll.maxValue) {
            val index = terms.indexOf(selected)
            if (index >= 0 && scroll.maxValue > 0f) {
                scroll.scroll(Scroll.Absolute.x(index.toDouble(), bias = .5f))
            }
        }
        ProvideVicoTheme(rememberM3VicoTheme()) {
            val line = LineCartesianLayer.rememberLine(
                fill = LineCartesianLayer.LineFill.single(Fill(colors.primary)),
                stroke = LineCartesianLayer.LineStroke.Continuous(2.5.dp),
                areaFill = LineCartesianLayer.AreaFill.single(
                    Fill(Brush.verticalGradient(listOf(colors.primary.copy(alpha = .2f), Color.Transparent))),
                ),
                pointProvider = remember(colors, terms, selected) {
                    SemesterPoints(terms.indexOf(selected), colors.primary, colors.surfaceContainerLow)
                },
            )
            CartesianChartHost(
                chart = rememberCartesianChart(
                    rememberLineCartesianLayer(
                        lineProvider = LineCartesianLayer.LineProvider.series(line),
                        rangeProvider = ranges,
                        // 给相邻标签留出间距，学期过多时横向滚动，避免 Vico 自动跳过刻度。
                        pointSpacing = (axis.width + LabelGap - ActivePointSize).coerceAtLeast(0.dp),
                    ),
                    getXStep = { _, _, _ -> 1.0 },
                    startAxis = VerticalAxis.rememberStart(
                        line = null,
                        tick = null,
                        label = rememberTextComponent(style = labelStyle),
                        guideline = rememberLineComponent(Fill(colors.outlineVariant.copy(alpha = .6f)), 1.dp),
                        valueFormatter = CartesianValueFormatter { _, y, _ -> y.formatGpa(singleCourse = true) },
                        itemPlacer = remember(ticks) { VerticalAxis.ItemPlacer.count(count = { ticks.size }) },
                    ),
                    bottomAxis = HorizontalAxis.rememberBottom(
                        line = null,
                        tick = null,
                        guideline = null,
                        label = rememberTextComponent(style = labelStyle, margins = Insets(top = 6.dp)),
                        valueFormatter = CartesianValueFormatter { _, x, _ -> axis.labels[x.toInt()] },
                    ),
                    marker = remember { object : CartesianMarker {} },
                    markerController = controller,
                ),
                model = model,
                scrollState = scroll,
                zoomState = rememberVicoZoomState(zoomEnabled = false),
                modifier = Modifier.fillMaxWidth().height(152.dp),
            )
        }
    }
}

private class SemesterPoints(private val selected: Int, accent: Color, surface: Color) :
    LineCartesianLayer.PointProvider {
    private val normal = LineCartesianLayer.Point(
        ShapeComponent(Fill(surface), CircleShape, strokeFill = Fill(accent), strokeThickness = 2.dp),
        size = 8.dp,
    )
    private val active = LineCartesianLayer.Point(
        ShapeComponent(Fill(accent), CircleShape, strokeFill = Fill(accent.copy(alpha = .18f)), strokeThickness = 4.dp),
        size = ActivePointSize,
    )

    override fun getPoint(entry: LineCartesianLayerModel.Entry, extraStore: ExtraStore) =
        if (entry.x.toInt() == selected) active else normal

    override fun getLargestPoint(extraStore: ExtraStore) = active
}
