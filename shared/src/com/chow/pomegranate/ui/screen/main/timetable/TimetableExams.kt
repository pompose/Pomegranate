package com.chow.pomegranate.ui.screen.main.timetable

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chow.pomegranate.Res
import com.chow.pomegranate.exam_import_badge
import com.chow.pomegranate.service.academic.affairs.model.CourseExam
import com.chow.pomegranate.service.academic.affairs.model.TimetableCourse
import com.chow.pomegranate.service.foundation.Campus
import com.chow.pomegranate.timetable_exam
import com.chow.pomegranate.today_conflict
import com.chow.pomegranate.ui.component.CourseCardColors
import com.chow.pomegranate.ui.component.ExamCardInfo
import com.chow.pomegranate.ui.component.TimetableCourseCard
import com.chow.pomegranate.ui.component.courseNameText
import com.chow.pomegranate.ui.screen.campusmap.campusInLocation
import com.chow.pomegranate.ui.screen.exam.ExamCountdown
import com.chow.pomegranate.ui.screen.exam.locationText
import com.chow.pomegranate.ui.screen.exam.timeRange
import com.chow.pomegranate.ui.theme.examColors
import com.chow.pomegranate.utils.timeFormat
import kotlinx.datetime.LocalDateTime
import org.jetbrains.compose.resources.stringResource

internal fun TimetableCourse.startLabel(campus: Campus): String {
    val site = if (isAudited) classroom?.let(::campusInLocation) ?: campus else campus
    return sections.minOrNull()?.let { sectionTimeRanges(site).getOrNull(it - 1)?.first }.orEmpty()
}

// 节次只用于定位。课间、午休和晚间空档中的考试保留在日期下方，不能挪到别的时段。
internal fun CourseExam.gridSections(campus: Campus): IntRange? {
    val start = timeFormat.format(startTime.time)
    val end = timeFormat.format(endTime.time)
    val times = sectionTimeRanges(campus)
    val first = times.indexOfFirst { start < it.second && it.first < end }
    if (first < 0) return null
    val last = times.indexOfLast { start < it.second && it.first < end }
    return (first + 1)..(last + 1)
}

internal data class ExamBlock(val sections: IntRange, val exams: List<CourseExam>)

/** 同一格可能有多场短考。合并绘制，点开看全天详情，不把共用一格判作时间冲突。 */
internal fun examBlocks(exams: List<CourseExam>, campus: Campus): List<ExamBlock> = buildList {
    for (exam in exams.sortedBy { it.startTime }) {
        val range = exam.gridSections(campus) ?: continue
        val previous = lastOrNull()
        if (previous != null && previous.sections.last >= range.first) {
            val merged = previous.sections.first..maxOf(range.last, previous.sections.last)
            set(lastIndex, ExamBlock(merged, previous.exams + exam))
        } else add(ExamBlock(range, listOf(exam)))
    }
}

internal fun CourseExam.conflictsWith(
    exams: List<CourseExam>, courses: List<TimetableCourse>, week: Int, campus: Campus,
): Boolean {
    if (exams.any { it != this && it.startTime < endTime && startTime < it.endTime }) return true
    return courses.any { course ->
        val site = if (course.isAudited) course.classroom?.let(::campusInLocation) ?: campus else campus
        course.dayOfWeek == startTime.dayOfWeek && course.isInWeek(week) &&
            gridSections(site)?.any { it in course.sections } == true
    }
}

@Composable
internal fun ExamStrip(
    exams: List<CourseExam>,
    now: LocalDateTime?,
    onExam: (CourseExam) -> Unit,
    horizontalPadding: Dp = 0.dp,
) {
    if (exams.isEmpty() || now == null) return
    LazyRow(contentPadding = PaddingValues(horizontal = horizontalPadding), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(exams) { exam ->
            val colors = MaterialTheme.colorScheme.examColors(exam.endTime <= now)
            FilledTonalButton(
                onClick = { onExam(exam) },
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = colors.container, contentColor = colors.content,
                ),
            ) {
                val label = stringResource(if (exam.imported) Res.string.exam_import_badge else Res.string.timetable_exam)
                Text("$label · ${exam.startTime.date}  ${exam.timeRange()}  ${courseNameText(exam.courseName)}")
            }
        }
    }
}

@Composable
internal fun WeekExamCard(
    exam: CourseExam,
    count: Int,
    finished: Boolean,
    wide: Boolean,
    palette: CourseCardColors?,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val badge = stringResource(if (exam.imported) Res.string.exam_import_badge else Res.string.timetable_exam)
    val label = if (count > 1) "$badge +${count - 1}" else badge
    TimetableCourseCard(
        name = exam.courseName,
        classroom = exam.classroom.ifBlank { exam.locationText() },
        modifier = modifier,
        wide = wide,
        count = count,
        compactWeek = !wide,
        colorOverride = palette,
        exam = ExamCardInfo(label, exam.timeRange(), finished),
        onClick = onClick,
    )
}

@Composable
internal fun DayExamCard(
    exam: CourseExam,
    now: LocalDateTime,
    conflict: Boolean,
    palette: CourseCardColors?,
    onClick: () -> Unit,
) {
    TimetableDayCard(
        time = exam.timeRange(),
        label = stringResource(Res.string.timetable_exam),
        title = courseNameText(exam.courseName),
        room = exam.locationText().takeIf { it.isNotBlank() },
        palette = palette,
        examColors = MaterialTheme.colorScheme.examColors(exam.endTime <= now),
        onClick = onClick,
    ) { metadataColor ->
        ProvideTextStyle(MaterialTheme.typography.labelLarge.copy(color = metadataColor)) {
            if (exam.imported) Text(stringResource(Res.string.exam_import_badge))
            if (conflict) Text(stringResource(Res.string.today_conflict))
            ExamCountdown(exam, now)
        }
    }
}
