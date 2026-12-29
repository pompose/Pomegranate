package com.chow.pomegranate.ui.screen.main.timetable

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.chow.pomegranate.Res
import com.chow.pomegranate.close
import com.chow.pomegranate.service.academic.affairs.model.CourseExam
import com.chow.pomegranate.service.academic.affairs.model.TimetableCourse
import com.chow.pomegranate.timetable_card_style_classic
import com.chow.pomegranate.timetable_card_style_colorful
import com.chow.pomegranate.timetable_card_style_neutral
import com.chow.pomegranate.timetable_card_style_primary
import com.chow.pomegranate.timetable_card_style_theme
import com.chow.pomegranate.timetable_day_card_style
import com.chow.pomegranate.timetable_week_card_style
import com.chow.pomegranate.ui.component.CourseCardColors
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal enum class TimetableCardStyle(val label: StringResource) {
    Classic(Res.string.timetable_card_style_classic),
    Primary(Res.string.timetable_card_style_primary),
    Theme(Res.string.timetable_card_style_theme),
    Neutral(Res.string.timetable_card_style_neutral),
    Colorful(Res.string.timetable_card_style_colorful);

    companion object {
        val dayStyles = entries.filterNot { it == Theme }
        val weekStyles = entries.filterNot { it == Neutral }

        fun fromPreference(value: String?): TimetableCardStyle? = entries.firstOrNull { it.name == value }
    }

    fun courseColors(
        courses: List<TimetableCourse>, colors: ColorScheme, exams: List<CourseExam> = emptyList(),
    ): Map<String, CourseCardColors> {
        val names = courses.map { it.name }
        if (exams.isEmpty()) return colorsForNames(names, colors)
        val extra = exams.map { it.courseName }.toSet() - names.toSet()
        if (this != Colorful) return colorsForNames(names + extra, colors)
        // 考试独有的科目排在课程之后，避免开关考试导致已有课程换色。
        return colorfulPalette(names.distinct().sorted() + extra.sorted(), colors)
    }

    fun colorsForNames(names: List<String>, colors: ColorScheme): Map<String, CourseCardColors> = when (this) {
        Theme, Neutral -> emptyMap()
        Primary, Classic -> {
            val palette = if (this == Classic) colors.classicCourseColors() else CourseCardColors(colors.primaryContainer)
            names.associateWith { palette }
        }
        Colorful -> colorfulPalette(names.distinct().sorted(), colors)
    }

    private fun colorfulPalette(names: List<String>, colors: ColorScheme) =
        names.mapIndexed { index, name -> name to CourseCardColors(colors.colorfulCourseColor(index)) }.toMap()
}

// 预先与页面底色混合，避免重叠标记和非本周课程透过前景卡片。
private fun ColorScheme.classicCourseColors() = CourseCardColors(
    container = secondaryContainer.copy(alpha = .4f).compositeOver(surface),
    content = primary,
    border = BorderStroke(1.5.dp, surfaceVariant),
)

private val courseHues = listOf(211f, 149f, 29f, 282f, 178f, 348f, 56f, 248f, 108f, 6f, 195f, 315f, 78f, 265f, 132f, 330f)

private fun ColorScheme.colorfulCourseColor(index: Int): Color {
    val hue = courseHues[index % courseHues.size]
    return if (surface.luminance() < .5f) Color.hsl(hue, .48f, .22f) else Color.hsl(hue, .66f, .88f)
}

@Composable
internal fun TimetableCardStyleDialog(
    dayView: Boolean,
    selected: TimetableCardStyle,
    onSelect: (TimetableCardStyle) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val swatchShape = MaterialTheme.shapes.extraSmall
    val title = if (dayView) Res.string.timetable_day_card_style else Res.string.timetable_week_card_style
    val styles = if (dayView) TimetableCardStyle.dayStyles else TimetableCardStyle.weekStyles
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            Column(Modifier.selectableGroup()) {
                for (style in styles) {
                    val swatches = when (style) {
                        TimetableCardStyle.Primary -> List(3) { colors.primaryContainer }
                        TimetableCardStyle.Theme -> listOf(
                            colors.primaryContainer, colors.tertiaryContainer, colors.secondaryContainer
                        )
                        TimetableCardStyle.Colorful -> List(3) { colors.colorfulCourseColor(it) }
                        TimetableCardStyle.Classic -> listOf(
                            colors.classicCourseColors().container, colors.surfaceVariant, colors.primary
                        )
                        TimetableCardStyle.Neutral -> List(3) { colors.surfaceContainerLow }
                    }
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .selectable(selected == style, role = Role.RadioButton, onClick = { onSelect(style) }),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = selected == style, onClick = null)
                        Text(stringResource(style.label), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            for (swatch in swatches) {
                                Box(Modifier.size(14.dp).background(swatch, swatchShape)
                                    .border(0.5.dp, colors.outlineVariant, swatchShape))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
    )
}
