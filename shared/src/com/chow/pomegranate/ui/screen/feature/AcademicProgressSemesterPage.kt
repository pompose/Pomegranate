package com.chow.pomegranate.ui.screen.feature

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chow.pomegranate.Res
import com.chow.pomegranate.all_semesters
import com.chow.pomegranate.progress_semester_number
import com.chow.pomegranate.progress_unspecified_semester
import com.chow.pomegranate.progress_unspecified_short
import com.chow.pomegranate.recommended_semester_with_source
import com.chow.pomegranate.repository.StudyGroup
import com.chow.pomegranate.service.foundation.Semester
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun AcademicProgressSemesterPage(
    groups: List<StudyGroup>,
    year: Int?,
    listState: LazyStaggeredGridState,
    bottomInset: Dp,
    currentSemester: Semester,
    query: String,
    onFiltersPinned: (Boolean) -> Unit = {},
) {
    val courses = remember(groups, year) { SemesterCourses(groups, year) }
    val options = remember(courses) {
        buildList {
            add(null)
            addAll(courses.semesters)
            if (courses.hasUnspecified) add(0)
        }
    }
    val current = remember(courses, currentSemester) { courses.numberFor(currentSemester) }
    // null 是用户可以主动选择的“全部学期”，仅首次进入时预选本学期。
    var selection by rememberSaveable(year) { mutableStateOf(current) }
    val selected = if (selection in options) selection else current
    val rows = remember(courses, selected, query) { courses.rows(selected, query) }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val focus = LocalFocusManager.current
        val pinFilters = maxHeight - bottomInset >= 184.dp * scale
        SideEffect { onFiltersPinned(pinFilters) }
        ProgressCourseList(
            id = "by-semester",
            courses = rows,
            hasUnconfirmed = courses.hasUnconfirmed,
            listState = listState,
            bottomInset = bottomInset,
            headerState = null,
            showSemester = selected == null,
            header = {},
            leadingFilter = {
                SemesterPicker(year, options, selected, current) { number ->
                    focus.clearFocus()
                    if (selected != number) {
                        selection = number
                        listState.requestScrollToItem(0)
                    }
                }
            },
            pinFilters = pinFilters,
        )
    }
}

@Composable
private fun SemesterPicker(
    year: Int?,
    options: List<Int?>,
    selected: Int?,
    current: Int?,
    onSelect: (Int?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    Box {
        val description = semesterLabel(year, selected)
        AcademicSemesterChip(
            label = {
                Text(semesterPickerLabel(year, selected), Modifier.clearAndSetSemantics { contentDescription = description })
            },
            expanded = expanded,
        ) {
            focus.clearFocus()
            expanded = true
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            for (number in options) {
                AcademicSemesterMenuItem(
                    label = semesterLabel(year, number),
                    isSelected = selected == number,
                    isCurrent = number != null && number == current,
                ) {
                    expanded = false
                    onSelect(number)
                }
            }
        }
    }
}

@Composable
internal fun semesterPickerLabel(year: Int?, number: Int?): String = when {
    number == 0 -> stringResource(Res.string.progress_unspecified_short)
    year != null && number != null -> suggestedSemester(year, number).toString()
    else -> semesterLabel(year, number)
}

@Composable
private fun semesterLabel(year: Int?, number: Int?): String = when {
    number == null -> stringResource(Res.string.all_semesters)
    number == 0 -> stringResource(Res.string.progress_unspecified_semester)
    year == null -> stringResource(Res.string.progress_semester_number, number)
    else -> stringResource(Res.string.recommended_semester_with_source, suggestedSemester(year, number).toString(), number)
}
