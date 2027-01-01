package com.chow.pomegranate.ui.component

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
internal fun ProgressCourseSummary(
    title: String,
    credits: String,
    attribute: String = "",
    note: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: @Composable () -> Unit = { ProgressChevron() },
) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxWidth < 312.dp * scale
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) {
                leading()
                Spacer(Modifier.width(8.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = type.titleMedium)
                if (compact) Text(
                    listOf(attribute, credits).filter { it.isNotBlank() }.joinToString(" · "),
                    style = type.bodySmall, color = colors.onSurfaceVariant,
                )
                if (note != null) Text(note, style = type.bodySmall, color = colors.onSurfaceVariant)
            }
            if (!compact) {
                if (attribute.isNotBlank()) Text(
                    attribute, Modifier.width(50.dp * scale).padding(start = 6.dp),
                    style = type.bodyMedium, color = colors.onSurfaceVariant, textAlign = TextAlign.End,
                )
                Text(
                    credits, Modifier.widthIn(min = 68.dp * scale, max = this@BoxWithConstraints.maxWidth * .36f).padding(start = 6.dp),
                    style = type.bodyMedium, textAlign = TextAlign.End,
                )
            }
            Spacer(Modifier.width(5.dp))
            trailing()
        }
    }
}

@Composable
internal fun ProgressChevron() {
    Icon(
        Icons.AutoMirrored.Rounded.KeyboardArrowRight, null,
        Modifier.size(20.dp), tint = MaterialTheme.colorScheme.outline,
    )
}
