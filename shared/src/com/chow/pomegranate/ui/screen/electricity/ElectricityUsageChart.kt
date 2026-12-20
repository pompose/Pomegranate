package com.chow.pomegranate.ui.screen.electricity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.chow.pomegranate.Res
import com.chow.pomegranate.electricity_energy_unit
import com.chow.pomegranate.meter_average
import com.chow.pomegranate.meter_coverage
import com.chow.pomegranate.meter_insufficient
import com.chow.pomegranate.meter_total
import com.chow.pomegranate.service.electricity.ElectricityUsage
import com.chow.pomegranate.service.electricity.formatElectricityValue
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.Zoom
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModel
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianLayerRangeProvider
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.data.ColumnCartesianLayerModel
import com.patrykandpatrick.vico.compose.cartesian.layer.ColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.marker.DefaultCartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.marker.rememberDefaultCartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoScrollState
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoZoomState
import com.patrykandpatrick.vico.compose.common.Fill
import com.patrykandpatrick.vico.compose.common.ProvideVicoTheme
import com.patrykandpatrick.vico.compose.common.component.rememberLineComponent
import com.patrykandpatrick.vico.compose.common.component.rememberTextComponent
import com.patrykandpatrick.vico.compose.m3.common.rememberM3VicoTheme
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus
import org.jetbrains.compose.resources.stringResource

internal data class UsagePoint(val label: String, val kWh: Double?)

/** 保留缺测日期的横轴位置，缺测不计入日均。 */
internal fun ElectricityUsage.chartPoints(): List<UsagePoint> {
    val byDate = days.associateBy { it.date }
    return List((start.daysUntil(end) + 1).coerceAtLeast(0)) { index ->
        val date = start.plus(index, DateTimeUnit.DAY)
        UsagePoint(date.toString().substring(5).replace('-', '/'), byDate[date]?.usage)
    }
}

@Composable
internal fun UsageSummary(usage: ElectricityUsage) {
    val days = remember(usage) { usage.chartPoints() }
    val total = usage.totalUsage
    if (total == null) {
        Text(stringResource(Res.string.meter_insufficient), style = MaterialTheme.typography.bodyMedium)
        return
    }
    val count = days.count { it.kWh != null }
    if (count == 0) return
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(28.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        UsageMetric(stringResource(Res.string.meter_total), formatElectricityValue(total))
        if (days.size > 1) UsageMetric(stringResource(Res.string.meter_average), formatElectricityValue(total / count))
    }
    if (days.size > 1) {
        ProvideVicoTheme(rememberM3VicoTheme()) { UsageChart(days) }
    }
    if (count < days.size) {
        Text(
            stringResource(Res.string.meter_coverage, count, days.size),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun UsageMetric(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Text(
            stringResource(Res.string.electricity_energy_unit, value),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun UsageChart(days: List<UsagePoint>) {
    val model = remember(days) {
        val indices = days.indices.filter { days[it].kWh != null }
        CartesianChartModel(ColumnCartesianLayerModel.build {
            series(indices, indices.map { requireNotNull(days[it].kWh) })
        })
    }
    val labels = days.map { day ->
        day.label + "  " + (day.kWh?.let {
            stringResource(Res.string.electricity_energy_unit, formatElectricityValue(it))
        } ?: "—")
    }
    val compact = days.size > 7
    val labelStep = if (compact) (days.size + 4) / 5 else 2
    val column = rememberLineComponent(Fill(MaterialTheme.colorScheme.primary), if (compact) 6.dp else 16.dp)
    val ranges = remember(days) {
        val peak = days.maxOf { it.kWh ?: 0.0 }
        CartesianLayerRangeProvider.fixed(
            minX = 0.0, maxX = days.lastIndex.toDouble(), minY = 0.0, maxY = (peak * 1.15).coerceAtLeast(1.0),
        )
    }
    CartesianChartHost(
        chart = rememberCartesianChart(
            rememberColumnCartesianLayer(
                columnProvider = ColumnCartesianLayer.ColumnProvider.series(column),
                columnCollectionSpacing = if (compact) 3.dp else 14.dp,
                rangeProvider = ranges,
            ),
            getXStep = { _, _, _ -> 1.0 },
            startAxis = VerticalAxis.rememberStart(),
            bottomAxis = HorizontalAxis.rememberBottom(
                valueFormatter = CartesianValueFormatter { _, x, _ -> days.getOrNull(x.toInt())?.label.orEmpty() },
                itemPlacer = remember(labelStep) { HorizontalAxis.ItemPlacer.aligned(spacing = { labelStep }) },
                guideline = null,
            ),
            marker = rememberDefaultCartesianMarker(
                label = rememberTextComponent(
                    style = MaterialTheme.typography.labelLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                ),
                valueFormatter = DefaultCartesianMarker.ValueFormatter { _, targets ->
                    targets.firstOrNull()?.let { labels.getOrNull(it.x.toInt()) }.orEmpty()
                },
            ),
        ),
        model = model,
        scrollState = rememberVicoScrollState(scrollEnabled = days.size > 31),
        zoomState = rememberVicoZoomState(zoomEnabled = false, initialZoom = Zoom.Content),
        modifier = Modifier.fillMaxWidth().height(172.dp).semantics { contentDescription = labels.joinToString() },
    )
}
