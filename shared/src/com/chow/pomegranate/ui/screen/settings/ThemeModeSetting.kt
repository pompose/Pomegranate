package com.chow.pomegranate.ui.screen.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.chow.pomegranate.Res
import com.chow.pomegranate.auto
import com.chow.pomegranate.dark
import com.chow.pomegranate.light
import com.chow.pomegranate.theme_mode
import com.chow.pomegranate.ui.theme.LocalThemePrimary
import com.chow.pomegranate.ui.theme.ThemeMode
import com.materialkolor.rememberDynamicMaterialThemeState
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ThemeModeSetting(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    // 预览统一使用浅色主色，浅色模式下直接复用当前色板。
    val accent = if (colors.surface.luminance() > colors.onSurface.luminance()) colors.primary
    else rememberDynamicMaterialThemeState(
        primary = LocalThemePrimary.current, isDark = false,
    ).colorScheme.primary
    val description = stringResource(Res.string.theme_mode)
    Row(
        modifier.selectableGroup().semantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ThemeMode.entries.forEach { mode ->
            val selected = themeMode == mode
            val label = when (mode) {
                ThemeMode.Auto -> Res.string.auto
                ThemeMode.Light -> Res.string.light
                ThemeMode.Dark -> Res.string.dark
            }
            Surface(
                selected = selected,
                onClick = { if (!selected) onThemeModeChange(mode) },
                modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                shape = MaterialTheme.shapes.large,
                color = if (selected) colors.primaryContainer else colors.surfaceContainerLow,
                contentColor = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                border = if (selected) BorderStroke(2.dp, colors.primary) else null,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Canvas(Modifier.fillMaxWidth().height(68.dp)) {
                        when (mode) {
                            ThemeMode.Light -> landscape(accent, night = false)
                            ThemeMode.Dark -> landscape(accent, night = true)
                            ThemeMode.Auto -> {
                                clipRect(right = center.x) { landscape(accent, night = false) }
                                clipRect(left = center.x) { landscape(accent, night = true) }
                            }
                        }
                    }
                    Row(
                        Modifier.padding(vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ThemeCheckmark(selected)
                        Text(
                            stringResource(label),
                            style = MaterialTheme.typography.labelLarge,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ThemeCheckmark(selected: Boolean) {
    val motion = MaterialTheme.motionScheme
    AnimatedVisibility(
        visible = selected,
        enter = expandHorizontally(motion.fastSpatialSpec(), expandFrom = Alignment.CenterHorizontally, clip = false) +
            scaleIn(motion.fastSpatialSpec()) + fadeIn(motion.fastEffectsSpec()),
        exit = shrinkHorizontally(motion.fastSpatialSpec(), shrinkTowards = Alignment.CenterHorizontally, clip = false) +
            scaleOut(motion.fastSpatialSpec()) + fadeOut(motion.fastEffectsSpec()),
    ) {
        Icon(Icons.Rounded.CheckCircle, null, Modifier.padding(end = 4.dp).size(16.dp))
    }
}

// 三幅图共用山脊轮廓，自动模式的昼夜两半在中线衔接。
private fun DrawScope.landscape(accent: Color, night: Boolean) {
    val w = size.width
    val h = size.height
    val sky = if (night) lerp(accent, Color.Black, .64f) else lerp(accent, Color.White, .83f)
    drawRect(sky)
    if (night) {
        val moon = Offset(.72f * w, .32f * h)
        drawCircle(Color(0xFFFFF1CA), .155f * h, moon)
        drawCircle(sky, .14f * h, moon + Offset(.06f * h, -.06f * h))
        drawCircle(Color.White, 1.dp.toPx(), Offset(.18f * w, .38f * h))
        drawCircle(Color.White, 1.dp.toPx(), Offset(.48f * w, .19f * h))
        drawCircle(Color.White, 1.dp.toPx(), Offset(.89f * w, .53f * h))
        drawCircle(Color.White, .7.dp.toPx(), Offset(.56f * w, .42f * h))
        drawCircle(Color.White, .7.dp.toPx(), Offset(.34f * w, .27f * h))
    } else {
        drawCircle(Color(0xFFFFC65C), .15f * h, Offset(.27f * w, .33f * h))
        drawCircle(Color.White, .09f * h, Offset(.7f * w, .36f * h))
        drawRoundRect(Color.White, Offset(.56f * w, .35f * h), Size(.29f * w, .1f * h), CornerRadius(h))
    }
    val ridge = Path().apply {
        moveTo(0f, h * .53f)
        cubicTo(w * .4f, h * .37f, w * .59f, h * .99f, w, h * .7f)
        lineTo(w, h)
        lineTo(0f, h)
        close()
    }
    drawPath(ridge, lerp(sky, accent, .54f))
    val hill = Path().apply {
        moveTo(0f, h * .86f)
        cubicTo(w * .4f, h * .95f, w * .56f, h * .49f, w, h * .61f)
        lineTo(w, h)
        lineTo(0f, h)
        close()
    }
    drawPath(hill, if (night) accent else lerp(accent, Color.White, .22f))
}
