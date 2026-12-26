package com.chow.pomegranate.ui.screen.transcript

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import com.chow.pomegranate.Res
import com.chow.pomegranate.course_count_and_credits
import com.chow.pomegranate.repository.credit
import com.chow.pomegranate.transcript_cumulative_gpa
import com.chow.pomegranate.transcript_excluded
import com.chow.pomegranate.transcript_gpa_courses
import com.chow.pomegranate.transcript_gpa_credits
import com.chow.pomegranate.transcript_gpa_estimate
import com.chow.pomegranate.transcript_gpa_method
import com.chow.pomegranate.transcript_gpa_semesters
import com.chow.pomegranate.transcript_gpa_short
import com.chow.pomegranate.transcript_gpa_title
import com.chow.pomegranate.transcript_term_gpa
import com.chow.pomegranate.ui.component.AnimatedLazyColumn
import com.chow.pomegranate.ui.component.BackIconButton
import com.chow.pomegranate.ui.component.PomTooltipBox
import com.chow.pomegranate.ui.component.PomTopAppBar
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.view_details
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.stringResource

@Serializable
internal data class TranscriptGpaRoute(
    val cumulative: TranscriptGpa,
    val semesters: Map<String, TranscriptGpa>,
    val selectedSemester: String?,
) : NavKey

internal fun List<CourseGradeGroup>.gpaRoute(
    cumulative: TranscriptGpa,
    selectedSemester: String?,
): TranscriptGpaRoute {
    val semesters = flatMap { group -> group.attempts.map { it.grade.semester } }
        .distinct().sortedDescending().map { it.toString() }
    return TranscriptGpaRoute(cumulative, semesters.associateWith { estimateGpa(it) }, selectedSemester)
}

@Composable
internal fun TranscriptGpaSummary(cumulative: TranscriptGpa, term: TranscriptGpa?, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClickLabel = stringResource(Res.string.view_details), onClick = onClick)
            .padding(start = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FlowRow(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(Res.string.transcript_gpa_short),
                style = MaterialTheme.typography.labelLarge,
                color = colors.onSurfaceVariant,
            )
            if (term != null) GpaMetric(stringResource(Res.string.transcript_term_gpa), term)
            GpaMetric(stringResource(Res.string.transcript_cumulative_gpa), cumulative)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
    }
}

@Composable
private fun GpaMetric(label: String, gpa: TranscriptGpa) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            gpa.average?.formatGpa() ?: "—",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TranscriptGpaScreen(route: TranscriptGpaRoute) {
    val backStack = LocalBackStack.current
    val colors = MaterialTheme.colorScheme
    val terms = remember(route) { route.semesters.keys.sorted() }
    val showTrend = route.semesters.values.count { it.average != null } > 1
    var selected by rememberSaveable(route) {
        mutableStateOf(route.selectedSemester ?: terms.lastOrNull { route.semesters[it]?.average != null })
    }
    Scaffold(topBar = {
        PomTopAppBar(
            title = { Text(stringResource(Res.string.transcript_gpa_title)) },
            navigationIcon = { BackIconButton(onClick = { backStack.removeLastOrNull() }) },
            actions = {
                val description = stringResource(Res.string.transcript_gpa_method)
                PomTooltipBox(tooltip = { PlainTooltip { Text(description) } }) {
                    IconButton(onClick = {
                        if (backStack.lastOrNull() == route) backStack.add(TranscriptGpaRulesRoute)
                    }) {
                        Icon(Icons.Outlined.Calculate, description)
                    }
                }
            },
        )
    }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            AnimatedLazyColumn(
                modifier = Modifier.widthIn(max = 640.dp).fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item { CumulativeGpa(route.cumulative) }
                item {
                    Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceContainerLow) {
                        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                            FlowRow(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                itemVerticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    stringResource(Res.string.transcript_gpa_semesters),
                                    Modifier.padding(end = 12.dp).semantics { heading() },
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                if (showTrend) selected?.let { semester ->
                                    val average = route.semesters[semester]?.average?.formatGpa() ?: "—"
                                    Text(
                                        "$semester  ·  $average",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = colors.primary,
                                    )
                                }
                            }
                            if (showTrend) {
                                SemesterTrend(terms, route.semesters, selected, onSelect = { selected = it })
                            }
                            terms.asReversed().forEach { semester ->
                                val isSelected = semester == selected
                                val modifier = if (showTrend) Modifier.selectable(
                                    selected = isSelected,
                                    onClick = { selected = semester },
                                ) else Modifier
                                SemesterRow(
                                    semester, route.semesters.getValue(semester),
                                    selected = isSelected && showTrend,
                                    modifier = modifier,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CumulativeGpa(gpa: TranscriptGpa) {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    Surface(shape = MaterialTheme.shapes.extraLarge, color = colors.secondaryContainer) {
        Column(Modifier.fillMaxWidth().padding(20.dp)) {
            Text(stringResource(Res.string.transcript_gpa_estimate), style = typography.titleSmall)
            FlowRow(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Row(Modifier.padding(end = 12.dp)) {
                    Text(
                        gpa.average?.formatGpa() ?: "—",
                        Modifier.alignByBaseline(),
                        style = typography.displayMedium,
                        color = colors.primary,
                    )
                    Text(" / 5.00", Modifier.alignByBaseline(), style = typography.titleMedium)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    GpaStat(stringResource(Res.string.transcript_gpa_courses), gpa.courseCount.toString())
                    GpaStat(stringResource(Res.string.transcript_gpa_credits), credit(gpa.credits))
                }
            }
            if (gpa.excludedCount > 0) {
                Text(
                    stringResource(Res.string.transcript_excluded, gpa.excludedCount),
                    Modifier.padding(top = 6.dp),
                    style = typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun GpaStat(label: String, value: String) {
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Text(value, style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
private fun SemesterRow(semester: String, gpa: TranscriptGpa, selected: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    Surface(
        modifier = Modifier.padding(horizontal = 8.dp),
        shape = MaterialTheme.shapes.medium,
        color = if (selected) colors.primaryContainer else colors.surfaceContainerLow,
    ) {
        Row(
            modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(semester, style = typography.titleSmall)
                Text(
                    stringResource(Res.string.course_count_and_credits, gpa.courseCount.toString(), credit(gpa.credits)),
                    style = typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                if (gpa.excludedCount > 0) {
                    Text(stringResource(Res.string.transcript_excluded, gpa.excludedCount), style = typography.bodySmall)
                }
            }
            Text(gpa.average?.formatGpa() ?: "—", style = typography.titleLarge)
        }
    }
}
