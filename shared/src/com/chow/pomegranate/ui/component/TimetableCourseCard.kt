package com.chow.pomegranate.ui.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chow.pomegranate.Res
import com.chow.pomegranate.audit_course
import com.chow.pomegranate.audit_course_badge
import com.chow.pomegranate.course_outside_selected_week
import com.chow.pomegranate.overlapping_courses_hint
import com.chow.pomegranate.selection_course_badge
import com.chow.pomegranate.selection_generated
import com.chow.pomegranate.service.academic.affairs.model.TimetableCourse
import com.chow.pomegranate.ui.theme.examColors
import org.jetbrains.compose.resources.stringResource

internal data class CourseCardColors(
    val container: Color,
    val content: Color? = null,
    val border: BorderStroke? = null,
)

internal data class ExamCardInfo(val label: String, val time: String, val finished: Boolean)

internal enum class CourseBadge { Selection, Audit }

internal val LocalVisibleCourseBadges = compositionLocalOf { CourseBadge.entries.toSet() }

/** 角标只说明卡片上显示的课程，其他重叠课次在详情中分别标注。 */
internal val TimetableCourse.badge: CourseBadge?
    get() = when {
        isFromSelection -> CourseBadge.Selection
        isAudited -> CourseBadge.Audit
        else -> null
    }

/** 首页和选课总表共用课程配色、圆角及名称/地点层级。 */
@Composable
internal fun TimetableCourseCard(
    name: String,
    classroom: String?,
    modifier: Modifier = Modifier,
    teacher: String? = null,
    colorKey: String = name,
    wide: Boolean = false,
    selected: Boolean = false,
    otherWeek: Boolean = false,
    count: Int = 1,
    compactMetadata: Boolean = false,
    compactWeek: Boolean = false,
    nameOverride: String? = null,
    classroomOverride: String? = null,
    colorOverride: CourseCardColors? = null,
    badge: CourseBadge? = null,
    exam: ExamCardInfo? = null,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val displayName = courseNameText(name, nameOverride)
    val displayRoom = classroomOverride ?: classroom?.let { room ->
        if (compactWeek) LocalClassroomReplacements.current.formatForTimetable(room, ::compactTimetableClassroom)
        else classroomText(room)
    }
    val examColors = exam?.let { colors.examColors(it.finished) }
    val palette = colorOverride.takeUnless { otherWeek }
    val color = palette?.container ?: when ((colorKey.hashCode() and Int.MAX_VALUE) % 3) {
        0 -> colors.primaryContainer
        1 -> colors.tertiaryContainer
        else -> colors.secondaryContainer
    }
    val shape = MaterialTheme.shapes.medium
    val containerColor = when {
        otherWeek -> colors.surfaceContainerLow
        examColors != null -> examColors.container
        badge == CourseBadge.Audit -> mutedTimetableCardColor(color, colors.surface)
        else -> color
    }
    val darkTheme = colors.surface.luminance() < .5f
    val description = listOfNotNull(
        stringResource(Res.string.course_outside_selected_week).takeIf { otherWeek },
        stringResource(Res.string.overlapping_courses_hint, count).takeIf { count > 1 },
        stringResource(Res.string.audit_course).takeIf { badge == CourseBadge.Audit },
        stringResource(Res.string.selection_generated).takeIf { badge == CourseBadge.Selection },
    ).joinToString(", ")
    Box(modifier.semantics(mergeDescendants = true) { stateDescription = description }) {
        // 灰边直接贴着前卡外沿，偏移量就是露出的宽度。角标始终裁剪在前卡内。
        if (count > 1) {
            val edgeWidth = 1.dp
            val layerOutline = if (darkTheme) colors.outline else colors.outlineVariant
            Box(Modifier.matchParentSize().offset(x = edgeWidth, y = -edgeWidth).background(layerOutline, shape))
        }
        Surface(
            onClick = onClick, modifier = Modifier.fillMaxSize(), shape = shape,
            color = containerColor,
            contentColor = if (otherWeek) colors.onSurfaceVariant else examColors?.content ?: palette?.content ?: colors.onSurface,
            border = if (selected) BorderStroke(1.5.dp, colors.primary) else palette?.border
        ) {
            // Draw on the actual surface, inside its minimum touch target, so narrow phone tiles align too.
            BoxWithConstraints(Modifier.fillMaxSize().then(if (otherWeek) Modifier.drawWithCache {
                val strokeWidth = 1.dp.toPx()
                val inset = strokeWidth / 2
                val outline = shape.createOutline(
                    Size(
                        (size.width - strokeWidth).coerceAtLeast(0f),
                        (size.height - strokeWidth).coerceAtLeast(0f)
                    ),
                    layoutDirection, this,
                )
                val stroke = Stroke(
                    width = strokeWidth,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
                )
                onDrawWithContent {
                    drawContent()
                    translate(inset, inset) { drawOutline(outline, colors.outline, style = stroke) }
                }
            } else Modifier).then(if (exam == null) Modifier else Modifier.clearAndSetSemantics {
                contentDescription = listOfNotNull(exam.label, displayName, exam.time, displayRoom).joinToString(" ")
            }).padding(contentPadding)) {
                val compactWide = wide && maxHeight < 104.dp
                val smallCell = compactMetadata && maxWidth < 40.dp
                val horizontalPadding = if (wide) 8.dp else if (compactWeek || compactMetadata) 2.dp else 4.dp
                val verticalPadding = if (wide) 8.dp else if (compactMetadata) 2.dp else 4.dp
                val spacing = if (exam != null) 2.dp else if (compactWeek) 6.dp else 4.dp
                val typography = MaterialTheme.typography
                val compactText = typography.labelSmall.copy(lineHeight = 13.sp, letterSpacing = 0.sp)
                val nameStyle = when {
                    wide -> typography.titleSmall
                    compactWeek -> compactText
                    smallCell -> typography.labelSmall
                    else -> typography.bodySmall
                }
                val roomStyle = when {
                    wide -> typography.bodySmall
                    compactWeek -> compactText.copy(fontWeight = FontWeight.Normal)
                    else -> typography.labelSmall
                }
                val density = LocalDensity.current
                val textAlign = if (compactWeek) TextAlign.Center else TextAlign.Start
                val nameLineHeight = with(density) { nameStyle.lineHeight.toDp() }
                val roomLineHeight = with(density) { roomStyle.lineHeight.toDp() }
                val badgeInset = if (exam == null) 0.dp else with(density) { 10.sp.toDp() + 2.dp }
                val available = maxHeight - verticalPadding * 2 - badgeInset
                val splitTime = maxWidth < 86.dp * density.fontScale
                val timeLines = if (splitTime) 2 else 1
                val timeHeight = roomLineHeight * timeLines + spacing
                val showTime = exam != null && available >= nameLineHeight + timeHeight
                val roomLines = if (exam != null) {
                    ((available - nameLineHeight * 2 - timeHeight - spacing) / roomLineHeight).toInt().coerceIn(0, 2)
                } else if (compactWeek) {
                    // 留出两行给课名，教室可用剩余行数显示楼栋和门牌号。
                    val roomHeight = maxHeight - verticalPadding * 2 - spacing - nameLineHeight * 2
                    (roomHeight / roomLineHeight).toInt().coerceIn(1, 4)
                } else 2
                val showRoom = if (exam != null) roomLines > 0 else !compactMetadata || maxHeight >= 64.dp
                Column(
                    Modifier.fillMaxSize().padding(top = badgeInset)
                        .padding(horizontal = horizontalPadding, vertical = verticalPadding),
                    verticalArrangement = Arrangement.spacedBy(
                        spacing,
                        if (compactWeek) Alignment.CenterVertically else Alignment.Top,
                    )
                ) {
                    BoxWithConstraints(Modifier.weight(1f, fill = !compactWeek)) {
                        val lines = (maxHeight / nameLineHeight).toInt()
                            .coerceIn(1, if (wide) 3 else 4)
                        Text(
                            displayName,
                            modifier = Modifier.fillMaxWidth(),
                            style = nameStyle,
                            textAlign = textAlign,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = lines,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (exam != null && showTime) {
                        Text(
                            if (splitTime) exam.time.replace("–", "\n") else exam.time,
                            modifier = Modifier.fillMaxWidth(),
                            style = roomStyle.copy(fontFeatureSettings = "tnum"),
                            textAlign = textAlign,
                            maxLines = timeLines,
                            softWrap = false,
                        )
                    }
                    displayRoom?.takeIf { showRoom && it.isNotBlank() }?.let {
                        Text(
                            it,
                            modifier = Modifier.fillMaxWidth(),
                            style = roomStyle,
                            textAlign = textAlign,
                            maxLines = roomLines,
                            overflow = TextOverflow.Ellipsis,
                            color = examColors?.content ?: palette?.content ?: colors.onSurfaceVariant
                        )
                    }
                    if (wide && !compactWide) teacher?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                badge?.let { TimetableCourseBadge(it, Modifier.align(Alignment.TopEnd)) }
                if (exam != null && examColors != null) {
                    TimetableCornerBadge(
                        exam.label, Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = 3.dp),
                        examColors.badge, examColors.onBadge,
                    )
                }
            }
        }
    }
}

internal fun mutedTimetableCardColor(base: Color, surface: Color): Color = lerp(base, surface, .35f)

@Composable
internal fun TimetableCourseBadge(badge: CourseBadge, modifier: Modifier = Modifier) {
    if (badge !in LocalVisibleCourseBadges.current) return
    val selected = badge == CourseBadge.Selection
    val colors = MaterialTheme.colorScheme
    TimetableCornerBadge(
        stringResource(if (selected) Res.string.selection_course_badge else Res.string.audit_course_badge),
        modifier,
        if (selected) colors.primary else colors.tertiaryContainer,
        if (selected) colors.onPrimary else colors.onTertiaryContainer,
    )
}

@Composable
private fun TimetableCornerBadge(label: String, modifier: Modifier, color: Color, contentColor: Color) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.extraSmall,
        color = color,
        contentColor = contentColor,
    ) {
        Text(
            label,
            Modifier.padding(start = 1.5.dp, end = 4.dp, top = 1.dp, bottom = 0.5.dp),
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 7.sp, lineHeight = 8.sp, letterSpacing = 0.sp,
            ),
            maxLines = 1,
        )
    }
}

// 单独排教室号。教务系统把楼栋代码写在括号里时，门牌号仍在括号之后。
private val buildingAndRoom = Regex(
    """^([\u4e00-\u9fff]+[楼樓教]|北[二三四五2345])[ \u3000]*""" +
        """(?:(?:\([A-Z]{2,4}\d{0,2}\)|（[A-Z]{2,4}\d{0,2}）)[ \u3000]*)?([A-Za-z]*\d.*)$"""
)

// 门牌号后的中文用途说明只在紧凑课表隐藏，保留 402-1 等子房间号。
private val roomWithDescription = Regex("""^([A-Za-z]*\d+[A-Za-z]?(?:-\d+)?)\s*[-－—]\s*[\u4e00-\u9fff].*$""")

internal fun compactTimetableClassroom(value: String): String {
    if ('\n' in value) return value.lines().joinToString("\n") { room ->
        compactTimetableClassroom(room).replace("\n", "")
    }
    val match = buildingAndRoom.matchEntire(value) ?: return value
    val (_, building, room) = match.groupValues
    val number = roomWithDescription.matchEntire(room)?.groupValues?.get(1) ?: room
    return "$building\n$number"
}
