package com.chow.pomegranate.ui.screen.feature

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.chow.pomegranate.Res
import com.chow.pomegranate.got_it
import com.chow.pomegranate.progress_calculation_note
import com.chow.pomegranate.progress_calculation_title
import com.chow.pomegranate.repository.StudyGroup
import com.chow.pomegranate.ui.component.StudyProgressCourse
import com.chow.pomegranate.ui.component.StudyRecord
import org.jetbrains.compose.resources.stringResource

internal val StudyProgressCourse.needsConfirmation: Boolean
    get() = completed == null || (completed == false && !exemption.isNullOrBlank())

private fun StudyRecord.priority() = when (achievement?.completed) {
    false -> 0
    null -> 1
    true -> if (detail.academicProgress?.courses.orEmpty().any { it.needsConfirmation }) 1 else 2
}

private val progressOrder = compareBy<StudyRecord> { it.priority() }.thenBy { it.title }

/** 模块合计来自教务。类别合计由课程推算，缺少成绩时不能把未知学分当作缺口。旧快照也走同一逻辑。 */
internal fun List<StudyGroup>.progressForDisplay(): List<StudyGroup> = mapIndexed { index, group ->
    val records = if (index == 1) group.records.map { record ->
        val progress = record.detail.academicProgress
        val result = record.achievement
        if (result?.completed == false && progress != null && progress.courses.any { it.needsConfirmation }) {
            record.copy(
                achievement = result.copy(earned = null),
                progress = null,
                detail = record.detail.copy(academicProgress = progress.copy(earned = null)),
            )
        } else record
    } else group.records
    group.copy(records = records.sortedWith(progressOrder))
}

internal fun StudyRecord.matchesProgressKeyword(keyword: String): Boolean =
    title.contains(keyword, ignoreCase = true) ||
        detail.academicProgress?.courses.orEmpty().any { it.matchesKeyword(keyword) }

@Composable
internal fun ProgressCalculationDialog(dismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(Res.string.progress_calculation_title)) },
        text = {
            Text(stringResource(Res.string.progress_calculation_note), Modifier.verticalScroll(rememberScrollState()))
        },
        confirmButton = { TextButton(onClick = dismiss) { Text(stringResource(Res.string.got_it)) } },
    )
}
