package com.chow.pomegranate.ui.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.toPath
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private enum class BadgeVariant(val polygon: RoundedPolygon) {
    Cookie(MaterialShapes.Cookie4Sided),
    Clover(MaterialShapes.Clover4Leaf),
    Gem(MaterialShapes.Gem),
    Scallop(MaterialShapes.Cookie9Sided);

    // 同一轮廓只在第一次按压时计算一次变形路径的对应关系。
    val morph by lazy { Morph(polygon, MaterialShapes.Circle) }
}

/** 共享的小型标识：主题配色、Material 形状、按压时平滑变圆。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveIconBadge(
    icon: ImageVector,
    variant: Int,
    pressed: Boolean,
    modifier: Modifier = Modifier,
    iconSize: Dp = 22.dp,
    containerColor: Color? = null,
    contentColor: Color? = null,
) {
    val badge = BadgeVariant.entries[variant.mod(BadgeVariant.entries.size)]
    val progress by animateFloatAsState(
        if (pressed) 1f else 0f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "Icon shape",
    )
    val fraction = progress.coerceIn(0f, 1f)
    val shape = if (fraction == 0f) {
        badge.polygon.toShape()
    } else {
        remember(badge, fraction) { BadgeShape(badge.morph, fraction) }
    }
    val colors = MaterialTheme.colorScheme
    val (container, content) = when (variant % 3) {
        0 -> colors.primaryContainer to colors.onPrimaryContainer
        1 -> colors.secondaryContainer to colors.onSecondaryContainer
        else -> colors.tertiaryContainer to colors.onTertiaryContainer
    }
    Surface(
        modifier = modifier.size(40.dp),
        shape = shape,
        color = containerColor ?: container,
        contentColor = contentColor ?: content,
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(iconSize)) }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private class BadgeShape(private val morph: Morph, private val progress: Float) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val path = morph.toPath(progress)
        path.transform(Matrix().apply { scale(size.width, size.height) })
        path.translate(size.center - path.getBounds().center)
        return Outline.Generic(path)
    }
}
