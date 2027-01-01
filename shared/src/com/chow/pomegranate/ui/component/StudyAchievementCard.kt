package com.chow.pomegranate.ui.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Pending
import androidx.compose.material.icons.rounded.PendingActions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.chow.pomegranate.Res
import com.chow.pomegranate.credits
import com.chow.pomegranate.points_short
import com.chow.pomegranate.progress_course_count
import com.chow.pomegranate.progress_credit_fraction
import com.chow.pomegranate.progress_credit_gap
import com.chow.pomegranate.progress_credits_met
import com.chow.pomegranate.progress_unconfirmed
import com.chow.pomegranate.repository.credit
import com.chow.pomegranate.requirement_met
import com.chow.pomegranate.requirement_not_met
import com.chow.pomegranate.ui.navigation.LocalBackStack
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun StudyAchievementCard(
    record: StudyRecord,
    icon: ImageVector,
    index: Int,
    onClick: (() -> Unit)?
) {
    val result = record.achievement ?: return
    val selected = isStudyTwoPane() &&
        LocalBackStack.current.lastOrNull().studyDetailRoute()?.id == record.id
    if (record.detail.academicProgress != null) {
        AcademicCreditCard(record, selected = selected, onClick = onClick)
        return
    }
    val content: @Composable (Boolean) -> Unit = { pressed ->
        val unit = when (result.unit) {
            "学分" -> stringResource(Res.string.credits)
            "分" -> stringResource(Res.string.points_short)
            else -> result.unit
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExpressiveIconBadge(icon, index, pressed, Modifier.size(32.dp), iconSize = 18.dp)
            FlowRow(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.padding(end = 8.dp)) {
                    Text(record.title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${credit(result.earned)} / ${credit(result.required)} $unit",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                AchievementStatus(result)
            }
            if (onClick != null) Icon(
                Icons.AutoMirrored.Rounded.ArrowForward,
                null,
                Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (onClick != null) ExpressiveActionCard(onClick, selected = selected) { content(it) }
    else Card(
        Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(.5.dp, MaterialTheme.colorScheme.outlineVariant)
    ) { content(false) }
}

@Composable
internal fun AcademicCreditCard(
    record: StudyRecord,
    selected: Boolean,
    onClick: (() -> Unit)?,
) {
    val result = record.achievement ?: return
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val content: @Composable () -> Unit = {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CreditRing(result)
            FlowRow(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(record.title, Modifier.padding(end = 6.dp), style = type.titleMedium)
                if (result.completed != true) {
                    Text(creditStatusLabel(result), style = type.bodySmall, color = colors.onSurfaceVariant)
                }
            }
            if (onClick != null) ProgressChevron()
        }
    }
    if (onClick != null) ExpressiveActionCard(onClick, selected = selected) { content() }
    else Surface(
        shape = MaterialTheme.shapes.large, color = colors.surfaceContainerLow,
        border = BorderStroke(.5.dp, colors.outlineVariant), content = content,
    )
}

// 缓存的页签保留卡片布局，只让当前页的波浪持续刷新。
internal val LocalProgressWavesEnabled = compositionLocalOf { true }

@Composable
private fun CreditRing(result: StudyAchievement) {
    val colors = MaterialTheme.colorScheme
    val size = 40.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        when (result.completed) {
            true -> Icon(
                Icons.Rounded.Check, stringResource(Res.string.progress_credits_met),
                Modifier.fillMaxSize().background(colors.primaryContainer, CircleShape).padding(size * .22f),
                tint = colors.onPrimaryContainer,
            )
            null -> Icon(
                Icons.Rounded.Pending, null,
                Modifier.fillMaxSize().background(colors.surfaceContainerHigh, CircleShape).padding(size * .22f),
                tint = colors.onSurfaceVariant,
            )
            false -> {
                val earned = result.earned ?: return@Box
                val required = result.required ?: return@Box
                val fraction = if (required > 0) (earned / required).coerceIn(0.0, 1.0) else 0.0
                val density = LocalDensity.current
                val stroke = remember(density) { Stroke(with(density) { 3.dp.toPx() }, cap = StrokeCap.Round) }
                CircularWavyProgressIndicator(
                    progress = { fraction.toFloat() }, modifier = Modifier.fillMaxSize(),
                    stroke = stroke, trackStroke = stroke, gapSize = 2.dp,
                    amplitude = studyWaveAmplitude,
                    waveSpeed = if (LocalProgressWavesEnabled.current) WavyProgressIndicatorDefaults.CircularWavelength else 0.dp,
                )
                // 未达标时不向上取整成 100%。读屏使用圆环自带的进度语义。
                Text(
                    "${(fraction * 100).toInt().coerceAtMost(99)}%", Modifier.clearAndSetSemantics {},
                    style = MaterialTheme.typography.labelSmall, maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun progressCourseCount(count: Int) =
    pluralStringResource(Res.plurals.progress_course_count, count, count)

// 学分允许小数。复数资源按是否正好为 1 选词，实际数值保留原精度。
private fun creditQuantity(value: Double?) = if (value == 1.0) 1 else 2

@Composable
internal fun progressCreditFraction(earned: Double?, required: Double?) = pluralStringResource(
    Res.plurals.progress_credit_fraction, creditQuantity(required), credit(earned), credit(required),
)

@Composable
internal fun progressCreditGap(remaining: Double?) = pluralStringResource(
    Res.plurals.progress_credit_gap, creditQuantity(remaining), credit(remaining),
)

@Composable
internal fun creditStatusLabel(result: StudyAchievement) = when (result.completed) {
    true -> stringResource(Res.string.progress_credits_met)
    false -> progressCreditGap(result.remaining)
    null -> stringResource(Res.string.progress_unconfirmed)
}

@Composable
private fun achievementLabel(completed: Boolean?) = stringResource(
    when (completed) {
        true -> Res.string.requirement_met
        false -> Res.string.requirement_not_met
        null -> Res.string.progress_unconfirmed
    }
)

@Composable
internal fun AchievementStatus(result: StudyAchievement) {
    val completed = result.completed
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.small,
        color = when (completed) {
            true -> colors.secondaryContainer; false -> colors.tertiaryContainer; null -> colors.surfaceContainerHigh
        },
        contentColor = when (completed) {
            true -> colors.onSecondaryContainer; false -> colors.onTertiaryContainer; null -> colors.onSurfaceVariant
        }
    ) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                if (completed == true) Icons.Rounded.CheckCircle else Icons.Rounded.PendingActions,
                null,
                Modifier.size(16.dp)
            )
            Text(achievementLabel(completed), style = MaterialTheme.typography.labelMedium)
        }
    }
}
