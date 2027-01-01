package com.chow.pomegranate.ui.screen.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.chow.pomegranate.*
import com.chow.pomegranate.service.update.AppRelease
import com.chow.pomegranate.ui.component.AnimatedLazyColumn
import com.chow.pomegranate.ui.component.ExpressiveIconBadge
import org.jetbrains.compose.resources.stringResource

private val listPrefix = Regex("""^(?:[-*+]|\d+[.)])\s+""")
private val markdownLink = Regex("""!?\[([^\]]*)\]\([^)]*\)""")
private val downloadHeading = Regex("""^#{1,6}\s*(下载说明|下載說明|Downloads?)\s*$""", RegexOption.IGNORE_CASE)

/** 只取发布说明的正文，跳过自动生成的对比链接、提交记录和各平台下载说明。 */
internal fun releaseHighlights(notes: String): List<String> {
    val bullets = mutableListOf<String>()
    var paragraph: String? = null
    for (raw in notes.lineSequence()) {
        val line = raw.trim()
        if (line.startsWith("<details", ignoreCase = true) || downloadHeading.matches(line)) break
        if (line.isBlank() || line.startsWith('#') || line.startsWith('<') || line.startsWith("![") ||
            line.startsWith("http") || markdownLink.matches(line) || line.endsWith("以下保留原始提交记录。")
        ) continue
        val body = line.replaceFirst(listPrefix, "")
        val text = body.replace(markdownLink) { it.groupValues[1] }
            .replace("**", "").replace("`", "").trim()
        if (text.isBlank() || text == "---") continue
        if (line != body) {
            bullets.add(text)
            if (bullets.size == 2) break
        } else if (paragraph == null) paragraph = text
    }
    return bullets.ifEmpty { listOfNotNull(paragraph) }
}

@Composable
internal fun VersionTimeline(
    releases: List<AppRelease>,
    state: LazyListState,
    selectedTag: String?,
    update: VersionUpdateAction?,
    onOpen: (String) -> Unit,
) {
    val compact = LocalDensity.current.fontScale > 1.3f
    AnimatedLazyColumn(
        modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
        state = state,
        contentPadding = PaddingValues(start = 12.dp, end = 16.dp, top = 16.dp) +
            WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues(),
    ) {
        itemsIndexed(releases, key = { _, release -> release.tag }) { index, release ->
            VersionRow(
                release = release,
                first = index == 0,
                last = index == releases.lastIndex,
                selected = selectedTag?.let { it == release.tag },
                update = update?.takeIf { it.tag == release.tag },
                compact = compact,
                onClick = { onOpen(release.tag) },
            )
        }
        if (releases.none { it.installed }) item {
            Text(
                stringResource(Res.string.installed_version_value, BuildConfig.versionName),
                modifier = Modifier.padding(start = 52.dp, top = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private val AppRelease.installed get() = version == BuildConfig.versionName.removePrefix("v")

@Composable
private fun VersionRow(
    release: AppRelease,
    first: Boolean,
    last: Boolean,
    selected: Boolean?,
    update: VersionUpdateAction?,
    compact: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val highlights = remember(release.notes) { releaseHighlights(release.notes) }
    val date = remember(release.publishedAt) { release.publishedDate() }
    val featured = selected ?: first
    val highlight by animateColorAsState(
        if (featured) colors.primaryContainer.copy(alpha = .57f) else Color.Transparent,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "Release highlight",
    )
    val prominent = first && selected == null && !compact
    val canUpdate = update != null
    val marker = when {
        canUpdate -> Icons.Rounded.Download
        release.installed -> Icons.Rounded.Check
        first || selected == true -> Icons.Rounded.AutoAwesome
        else -> null
    }
    val centerY = if (prominent) 36.dp else 30.dp
    val track = colors.outlineVariant
    Row(
        modifier = Modifier.fillMaxWidth().drawBehind {
            val x = if (layoutDirection == LayoutDirection.Ltr) 18.dp.toPx() else size.width - 18.dp.toPx()
            val y = centerY.toPx()
            val radius = if (marker == null) 9.dp.toPx() else 21.dp.toPx()
            if (!first) drawLine(track, Offset(x, 0f), Offset(x, y - radius), 1.5.dp.toPx())
            if (!last) drawLine(track, Offset(x, y + radius), Offset(x, size.height), 1.5.dp.toPx())
        },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.padding(top = centerY - 18.dp).size(36.dp), contentAlignment = Alignment.Center) {
            if (marker != null) {
                ExpressiveIconBadge(
                    icon = marker, variant = if (canUpdate) 2 else 3, pressed = pressed,
                    modifier = Modifier.size(34.dp), iconSize = 19.dp,
                    containerColor = if (featured) colors.primary else colors.primaryContainer,
                    contentColor = if (featured) colors.onPrimary else colors.onPrimaryContainer,
                )
            } else Box(Modifier.size(10.dp).background(if (pressed) colors.primary else track, CircleShape))
        }
        Surface(
            onClick = onClick,
            interactionSource = interaction,
            color = highlight,
            contentColor = colors.onSurface,
            shape = RoundedCornerShape(topStart = 8.dp, topEnd = 24.dp, bottomEnd = 24.dp, bottomStart = 24.dp),
            modifier = Modifier.weight(1f).padding(bottom = 6.dp).semantics { if (selected != null) this.selected = selected },
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = if (prominent) 18.dp else 14.dp),
                verticalArrangement = Arrangement.spacedBy(if (prominent) 12.dp else 6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        VersionTitle(release, prominent, canUpdate, date.takeUnless { prominent })
                    }
                    if (!prominent && selected == null) Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowRight, null,
                        modifier = Modifier.size(20.dp), tint = colors.onSurfaceVariant,
                    )
                }
                for (text in highlights.take(if (prominent) 2 else 1)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (prominent && highlights.size > 1) {
                            Box(Modifier.padding(top = 8.dp).size(5.dp).background(colors.primary, CircleShape))
                        }
                        Text(
                            text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (featured) colors.onSurface else colors.onSurfaceVariant,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (prominent || update != null) FlowRow(
                    Modifier.fillMaxWidth(),
                    itemVerticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = if (prominent) Arrangement.SpaceBetween else Arrangement.End,
                ) {
                    if (prominent) Text(
                        date.orEmpty(), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge,
                    )
                    if (update != null) {
                        Button(onClick = update.onClick) { Text(update.label) }
                    } else {
                        Box(Modifier.size(34.dp).background(colors.primary, CircleShape), contentAlignment = Alignment.Center) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(20.dp), tint = colors.onPrimary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun VersionTitle(
    release: AppRelease,
    featured: Boolean,
    canUpdate: Boolean,
    date: String? = null,
    inDetails: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            release.tag,
            modifier = Modifier.semantics { heading() },
            style = if (featured) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (featured) colors.primary else colors.onSurface,
        )
        val label = when {
            release.installed -> Res.string.currently_installed
            canUpdate -> Res.string.can_update
            release.prerelease -> Res.string.prerelease
            else -> null
        }
        if (label != null) Text(
            stringResource(label), style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.background(if (inDetails) colors.primaryContainer else colors.surface, CircleShape)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            color = colors.primary,
        )
        if (date != null) Text(date, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}
