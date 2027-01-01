package com.chow.pomegranate.ui.screen.main.modules

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.plus
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.ContactPhone
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.chow.pomegranate.ui.screen.main.LocalSideNavigation
import org.jetbrains.compose.resources.stringResource

// 保留 Punica 2.0.1 的前 13 个入口位置，其余功能按当前模块页顺序追加。
private val punicaModules = listOf(
    Module.EmergencyContact, Module.AcademicNotice,
    Module.UsefulWebsites, Module.CourseSelection,
    Module.ExamSchedule, Module.CET,
    Module.Transcript, Module.Extracurricular,
    Module.Teachers, Module.CourseTimetable,
    Module.AcademicPlan, Module.AcademicProgress,
    Module.OTP,
)

internal val classicModules2025 = punicaModules +
    (moduleSectionsFor(false).flatten() - punicaModules.toSet() - Module.CampusNetwork) +
    (if (campusVpnAvailable) listOf(Module.CampusVpn) else emptyList()) + Module.CampusNetwork

@Composable
internal fun ClassicModules2025(onOpen: (Module) -> Unit) {
    Scaffold { insets ->
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val compact = maxWidth < 600.dp
            val gap = 16.dp
            // Punica 的 160/120dp 单元格各含两侧 8dp 的留白。
            val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            val minWidth = if (compact) 84.dp + 60.dp * scale else 104.dp * scale
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minWidth),
                modifier = Modifier.fillMaxSize(),
                contentPadding = insets + PaddingValues(
                    start = gap, top = gap, end = gap,
                    bottom = if (LocalSideNavigation.current == null) 104.dp else gap,
                ),
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                items(classicModules2025, key = { it.name }) { module ->
                    ClassicModuleCard(module, compact) { onOpen(module) }
                }
            }
        }
    }
}

@Composable
private fun ClassicModuleCard(module: Module, compact: Boolean, onClick: () -> Unit) {
    val icon = when (module) {
        Module.EmergencyContact -> Icons.Outlined.ContactPhone
        Module.UsefulWebsites -> Icons.Outlined.StarOutline
        Module.ExamSchedule -> Icons.AutoMirrored.Outlined.Assignment
        Module.Transcript -> Icons.AutoMirrored.Outlined.ReceiptLong
        else -> module.icon
    }
    val colors = MaterialTheme.colorScheme
    val label = stringResource(module.compactLabel)
    val fullName = stringResource(module.label)
    val labelModifier = if (label == fullName) Modifier else Modifier.clearAndSetSemantics {
        contentDescription = fullName
    }
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        tonalElevation = 0.5.dp,
        shadowElevation = 1.dp,
    ) {
        Box(Modifier.fillMaxWidth()) {
            if (compact) {
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(
                        start = 16.dp, end = if (module.experimental) 26.dp else 16.dp, top = 8.dp, bottom = 8.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        modifier = Modifier.size(36.dp),
                        shape = CircleShape,
                        tonalElevation = 2.dp,
                        shadowElevation = 2.dp,
                    ) {
                        Icon(icon, contentDescription = null, modifier = Modifier.padding(8.dp), tint = colors.onSurface)
                    }
                    Text(label, modifier = labelModifier, color = colors.primary, style = MaterialTheme.typography.titleMedium)
                }
            } else {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(icon, contentDescription = null, tint = colors.onSurface)
                    Text(label, modifier = labelModifier, color = colors.primary, style = MaterialTheme.typography.bodyLarge)
                }
            }
            if (module.experimental) ExperimentalModuleBadge()
        }
    }
}
