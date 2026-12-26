package com.chow.pomegranate.ui.screen.transcript

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.*
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.chow.pomegranate.Res
import com.chow.pomegranate.close_grade_details
import com.chow.pomegranate.collapse
import com.chow.pomegranate.course_information
import com.chow.pomegranate.course_overview
import com.chow.pomegranate.credits
import com.chow.pomegranate.exam_grade
import com.chow.pomegranate.got_it
import com.chow.pomegranate.expand
import com.chow.pomegranate.grade_details
import com.chow.pomegranate.grade_history
import com.chow.pomegranate.grade_point
import com.chow.pomegranate.no_course_overview
import com.chow.pomegranate.not_passed
import com.chow.pomegranate.overall_grade
import com.chow.pomegranate.repository.credit
import com.chow.pomegranate.repository.fields
import com.chow.pomegranate.service.academic.affairs.model.LevelGrade
import com.chow.pomegranate.transcript_cumulative_gpa_basis
import com.chow.pomegranate.transcript_gpa_attempts
import com.chow.pomegranate.transcript_gpa_average
import com.chow.pomegranate.transcript_gpa_conversion
import com.chow.pomegranate.transcript_gpa_method
import com.chow.pomegranate.transcript_gpa_retakes
import com.chow.pomegranate.transcript_term_gpa_basis
import com.chow.pomegranate.ui.component.*
import com.chow.pomegranate.ui.navigation.AlertDialogSceneStrategy
import com.chow.pomegranate.ui.navigation.BottomSheetSceneStrategy
import com.chow.pomegranate.ui.navigation.DialogListDetailSceneStrategy
import com.chow.pomegranate.ui.navigation.LocalBackStack
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.stringResource

private const val GradeBreakdownTitle = "成绩构成"

@Serializable
internal data class TranscriptDetailRoute(
    val detail: StudyDetailRoute,
    val score: String,
    val failed: Boolean = false,
    val history: List<TranscriptGradeRecord> = emptyList(),
) : NavKey {
    val isLevelGrade: Boolean get() = detail.id.startsWith("level:")
}

@Serializable
internal data class TranscriptGradeRecord(
    val detail: StudyDetailRoute,
    val score: String,
    val failed: Boolean,
    val gpaScope: GpaScope? = null,
)

@Serializable
internal enum class GpaScope { Semester, Cumulative }

@Serializable
internal data object TranscriptGpaRulesRoute : NavKey

@Serializable
internal data class TranscriptOverviewRoute(val description: String) : NavKey

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
internal fun EntryProviderScope<NavKey>.transcriptDetailEntries() {
    val detailPane = ListDetailSceneStrategy.detailPane(sceneKey = "transcript")
    entry<TranscriptDetailRoute>(metadata = { route ->
        detailPane + if (route.isLevelGrade) {
            DialogListDetailSceneStrategy.metadata()
        } else {
            BottomSheetSceneStrategy.adaptiveDetail(scrollBottomInset = true)
        }
    }) { TranscriptDetail(it) }
    entry<TranscriptGpaRulesRoute>(metadata = AlertDialogSceneStrategy.alertDialog()) {
        TranscriptInfoDialog(it, stringResource(Res.string.transcript_gpa_method)) {
            GpaCalculationGuide()
        }
    }
    entry<TranscriptOverviewRoute>(metadata = AlertDialogSceneStrategy.alertDialog()) { route ->
        TranscriptInfoDialog(route, stringResource(Res.string.course_overview)) {
            Text(route.description.ifBlank { stringResource(Res.string.no_course_overview) })
        }
    }
}

@Composable
private fun GpaCalculationGuide() {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(Res.string.transcript_gpa_conversion))
        Text(stringResource(Res.string.transcript_gpa_average))
        Column {
            Text(stringResource(Res.string.transcript_gpa_retakes))
            Text(stringResource(Res.string.transcript_gpa_attempts))
        }
    }
}

@Composable
private fun TranscriptInfoDialog(route: NavKey, title: String, content: @Composable () -> Unit) {
    val backStack = LocalBackStack.current
    val dismiss: () -> Unit = {
        if (backStack.lastOrNull() == route) backStack.removeLastOrNull()
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(title) },
        text = {
            SelectionContainer(Modifier.verticalScroll(rememberScrollState()), content = content)
        },
        confirmButton = {
            TextButton(onClick = dismiss) { Text(stringResource(Res.string.got_it)) }
        },
    )
}

internal fun MutableList<NavKey>.openTranscriptDetail(route: TranscriptDetailRoute) {
    if (lastOrNull() is TranscriptDetailRoute) removeAt(lastIndex)
    add(route)
}

internal fun CourseGradeGroup.detailRoute(): TranscriptDetailRoute {
    val countedId = gpaGrade(selectedSemester)?.attemptId
    val main = displayed.detailRecord(includeCourseInfo = true)
    return TranscriptDetailRoute(
        main.detail,
        main.score,
        main.failed,
        history = attempts.asReversed().mapNotNull { attempt ->
            if (attempt.id == displayed.id) return@mapNotNull null
            val scope = when {
                attempt.id != countedId -> null
                selectedSemester == null -> GpaScope.Cumulative
                else -> GpaScope.Semester
            }
            attempt.detailRecord(gpaScope = scope)
        },
    )
}

private fun GradeAttempt.detailRecord(
    includeCourseInfo: Boolean = false,
    gpaScope: GpaScope? = null,
): TranscriptGradeRecord {
    val g = grade
    val sections = buildList {
        val breakdown = fields(
            "绩点" to g.gradePoint?.formatGpa(singleCourse = true),
            "平时成绩" to g.regularScore,
            "实验成绩" to g.labScore,
            "期末成绩" to g.finalScore,
        )
        if (breakdown.isNotEmpty()) add(StudySection(GradeBreakdownTitle, breakdown))
        if (includeCourseInfo) {
            add(
                StudySection(
                    "课程信息",
                    fields(
                        "课程编号" to g.courseId,
                        "学分" to credit(g.credits),
                        "学时" to credit(g.hours),
                        "考核方式" to g.assessment,
                        "课程属性" to g.attribute,
                        "课程性质" to g.category,
                        "通选课分类" to g.electiveCategory,
                        "成绩标识" to g.mark,
                        "备注" to g.note,
                    )
                )
            )
        }
    }
    return TranscriptGradeRecord(
        StudyDetailRoute(id, g.name, "${g.semester} · ${g.examCategory}", sections),
        g.score,
        g.isFailed,
        gpaScope,
    )
}

internal fun LevelGrade.detailRoute(index: Int) = TranscriptDetailRoute(
    StudyDetailRoute("level:$name:$date:$index", name, date.toString()), score,
)

@Composable
private fun TranscriptDetail(route: TranscriptDetailRoute) {
    val pane = isStudyTwoPane()
    val backStack = LocalBackStack.current
    val close: () -> Unit = { backStack.removeLastOrNull() }
    val content: @Composable (Modifier, PaddingValues) -> Unit = { modifier, padding ->
        if (route.isLevelGrade) {
            AnimatedLazyColumn(modifier, contentPadding = padding) {
                item { LevelGradeOverview(route) }
            }
        } else {
            CourseGradeDetails(route, modifier, padding)
        }
    }
    if (pane) Scaffold(topBar = {
        PomTopAppBar(
            title = { Text(stringResource(Res.string.grade_details)) },
            actions = { CloseGradeDetailButton(close) },
        )
    }) { padding ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            content(Modifier.widthIn(max = 640.dp).fillMaxSize(), padding + PaddingValues(20.dp))
        }
    } else if (route.isLevelGrade) {
        val maxHeight =
            with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() * .86f }
        Surface(
            Modifier.padding(horizontal = 24.dp, vertical = 16.dp).widthIn(max = 560.dp)
                .fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            content(Modifier.fillMaxWidth().heightIn(max = maxHeight), PaddingValues(24.dp))
        }
    } else {
        content(
            Modifier.fillMaxWidth(),
            PaddingValues(start = 20.dp, top = 4.dp, end = 20.dp, bottom = 24.dp) +
                WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues(),
        )
    }
}

@Composable
private fun CourseGradeDetails(
    route: TranscriptDetailRoute,
    modifier: Modifier,
    contentPadding: PaddingValues,
) {
    val sections = route.detail.sections
    val breakdown = sections.firstOrNull { it.title == GradeBreakdownTitle }?.fields.orEmpty()
    val info = sections.filter { it.title != GradeBreakdownTitle }.flatMap { it.fields }
    val courseCredits = info.firstOrNull { it.label == "学分" }?.value
    val metadata = info.filterNot { it.label == "学分" }
    AnimatedLazyColumn(
        modifier,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item { CourseGradeOverview(route, breakdown, courseCredits) }
        if (route.history.isNotEmpty()) {
            item(key = "gradeHistory") { GradeHistory(route.history) }
        }
        if (metadata.isNotEmpty()) {
            item(key = "courseInformation") {
                GradeSection(stringResource(Res.string.course_information), Icons.AutoMirrored.Rounded.MenuBook) {
                    Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { GradeMetadata(metadata) }
                }
            }
        }
    }
}

@Composable
private fun CloseGradeDetailButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(Icons.Rounded.Close, stringResource(Res.string.close_grade_details))
    }
}

@Composable
private fun CourseGradeOverview(route: TranscriptDetailRoute, breakdown: List<StudyField>, courseCredits: String?) {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val points = breakdown.firstOrNull { it.label == "绩点" }?.value
    val components = breakdown.filterNot { it.label == "绩点" }
    val gradeStatus = if (route.failed) stringResource(Res.string.not_passed) else null
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                courseNameText(route.detail.title),
                Modifier.semantics { heading() },
                style = typography.headlineSmall,
            )
            Text(
                localizedCourseGradeSummary(route.detail.summary),
                style = typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
        }
        Surface(shape = MaterialTheme.shapes.large, color = colors.surface) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    GradeValue(
                        stringResource(Res.string.overall_grade),
                        route.score,
                        Modifier.weight(1f).semantics { gradeStatus?.let { stateDescription = it } },
                        valueColor = if (route.failed) colors.error else colors.primary,
                        prominent = true,
                    )
                    if (points != null) {
                        GradeValue(stringResource(Res.string.grade_point), points, Modifier.weight(1f), prominent = true)
                    }
                    if (courseCredits != null) {
                        GradeValue(stringResource(Res.string.credits), courseCredits, Modifier.weight(1f), prominent = true)
                    }
                }
                if (components.isNotEmpty()) {
                    HorizontalDivider(color = colors.outlineVariant.copy(alpha = .6f))
                    GradeValues(components)
                }
            }
        }
    }
}

@Composable
private fun LevelGradeOverview(route: TranscriptDetailRoute) {
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(route.detail.title, style = MaterialTheme.typography.titleLarge)
            Text(
                route.detail.summary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.secondaryContainer,
        ) {
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    stringResource(Res.string.exam_grade),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge,
                )
                Text(route.score, Modifier.widthIn(max = 160.dp), style = MaterialTheme.typography.headlineMedium)
            }
        }
    }
}

@Composable
private fun GradeValues(fields: List<StudyField>) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val spacing = 12.dp
        val columnWidth = 56.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        val available = ((maxWidth + spacing) / (columnWidth + spacing)).toInt()
        val columns = when {
            available >= fields.size -> fields.size
            fields.size == 4 && available >= 2 -> 2
            else -> 1
        }
        if (columns <= 1 && fields.size > 1) {
            GradeMetadata(fields)
        } else {
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing),
                verticalArrangement = Arrangement.spacedBy(spacing),
                maxItemsInEachRow = columns.coerceAtLeast(1),
            ) {
                fields.forEach { field ->
                    GradeValue(studyLabel(field.label), field.value, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun GradeValue(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    prominent: Boolean = false,
) {
    val typography = MaterialTheme.typography
    Column(
        modifier.semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            label,
            style = typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        SelectionContainer {
            Text(
                transcriptLabel(value),
                style = if (prominent) typography.headlineMedium else typography.titleMedium,
                color = valueColor,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun GradeSection(title: String, icon: ImageVector, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        }
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface, content = content)
    }
}

@Composable
private fun GradeHistory(records: List<TranscriptGradeRecord>) {
    GradeSection(stringResource(Res.string.grade_history), Icons.Rounded.History) {
        Column {
            records.forEachIndexed { index, record ->
                if (index > 0) HorizontalDivider(
                    Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .6f),
                )
                key(record.detail.id) { GradeHistoryRow(record) }
            }
        }
    }
}

@Composable
private fun GradeHistoryRow(record: TranscriptGradeRecord) {
    val breakdown = record.detail.sections.firstOrNull { it.title == GradeBreakdownTitle }?.fields.orEmpty()
    var expanded by rememberSaveable(record.detail.id) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val gradeStatus = if (record.failed) stringResource(Res.string.not_passed) else null
    val semester = record.detail.summary.substringBefore(" · ")
    val examCategory = record.detail.summary.substringAfter(" · ", missingDelimiterValue = "")

    GradeDisclosureRow(
        expanded = expanded,
        onClick = if (breakdown.isNotEmpty()) ({ expanded = !expanded }) else null,
        modifier = Modifier.semantics { gradeStatus?.let { stateDescription = it } },
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(transcriptLabel(examCategory).ifBlank { semester }, style = typography.titleSmall)
            if (examCategory.isNotBlank()) {
                Text(semester, style = typography.bodySmall, color = colors.onSurfaceVariant)
            }
            if (record.gpaScope != null) {
                val label = when (record.gpaScope) {
                    GpaScope.Cumulative -> Res.string.transcript_cumulative_gpa_basis
                    GpaScope.Semester -> Res.string.transcript_term_gpa_basis
                }
                Text(
                    stringResource(label),
                    style = typography.bodySmall,
                    color = colors.primary,
                )
            }
        }
        Text(
            transcriptLabel(record.score),
            Modifier.widthIn(max = 100.dp),
            style = typography.titleMedium,
            color = if (record.failed) colors.error else colors.onSurface,
            textAlign = TextAlign.End,
        )
    }
    AnimatedVisibility(visible = expanded && breakdown.isNotEmpty()) {
        Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) { GradeValues(breakdown) }
    }
}

@Composable
private fun GradeDisclosureRow(
    expanded: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    val rowModifier = if (onClick == null) modifier else modifier.clickable(
        role = Role.Button,
        onClickLabel = stringResource(if (expanded) Res.string.collapse else Res.string.expand),
        onClick = onClick,
    )
    Row(
        rowModifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        content()
        if (onClick == null) Spacer(Modifier.size(20.dp)) else Icon(
            if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun GradeMetadata(fields: List<StudyField>) {
    Column {
        fields.forEach { field ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    studyLabel(field.label),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SelectionContainer(Modifier.weight(1.4f)) {
                    Text(
                        transcriptLabel(field.value),
                        Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.End,
                    )
                }
            }
        }
    }
}
