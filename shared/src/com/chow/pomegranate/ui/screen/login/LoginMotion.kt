package com.chow.pomegranate.ui.screen.login

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.graphics.shapes.Morph
import coil3.compose.AsyncImage
import com.chow.pomegranate.Res
import com.chow.pomegranate.avatar
import com.chow.pomegranate.completed
import com.chow.pomegranate.ic_logo
import com.chow.pomegranate.ui.component.PomLoadingIndicator
import com.chow.pomegranate.ui.screen.main.me.avatarClick
import com.materialkolor.hct.Hct
import com.materialkolor.ktx.toColor
import com.materialkolor.ktx.toHct
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun LoginAvatar(
    compact: Boolean,
    success: State<Float>,
    avatarUri: String?,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val side = if (compact) 80.dp else 132.dp
    val colors = MaterialTheme.colorScheme
    val logo = painterResource(Res.drawable.ic_logo)
    val description = stringResource(Res.string.avatar)
    // 横屏键盘挤压可用高度时让上缘借用状态栏留白，下缘保持在键盘上方。
    Box(
        Modifier.fillMaxWidth().wrapContentHeight(Alignment.Bottom, unbounded = true),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.requiredSize(side).then(modifier).avatarClick(enabled, onClick)) {
            Box(Modifier.fillMaxSize().avatarOutline(success)) {
                if (avatarUri == null) {
                    Image(logo, description, Modifier.fillMaxSize())
                } else {
                    AsyncImage(
                        model = avatarUri, contentDescription = description,
                        placeholder = logo, error = logo, contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Surface(
                modifier = Modifier.align(Alignment.BottomEnd).padding(side * .04f)
                    .size(if (compact) 21.dp else 29.dp),
                shape = CircleShape, color = colors.surface,
            ) {
                Surface(Modifier.padding(2.dp), shape = CircleShape, color = colors.primary) {
                    Icon(Icons.Rounded.PhotoCamera, null, Modifier.padding(if (compact) 3.dp else 5.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Modifier.avatarOutline(success: State<Float>): Modifier {
    val morph = remember { Morph(MaterialShapes.Cookie7Sided, MaterialShapes.Circle) }
    val motion = rememberInfiniteTransition(label = "Avatar outline")
    val turn by motion.animateFloat(
        0f, 360f, infiniteRepeatable(tween(12000, easing = LinearEasing)), label = "Avatar rotation",
    )
    val roundness by motion.animateFloat(
        0f, 0f,
        infiniteRepeatable(keyframes {
            durationMillis = 4400
            // 先让七瓣轮廓转过 60°，再短暂收圆、舒展。
            0f at 2000 using FastOutSlowInEasing
            1f at 3200 using FastOutSlowInEasing
            0f at 4400
        }),
        label = "Avatar roundness",
    )
    val colors = MaterialTheme.colorScheme
    return drawWithCache {
        val stroke = Stroke(size.width * .022f)
        val gradient = Brush.linearGradient(listOf(colors.primary, colors.tertiary))
        val matrix = Matrix()
        // 仅变换裁剪路径，保持照片朝向、中心和表单布局不变。
        onDrawWithContent {
            val fraction = roundness + (1f - roundness) * success.value
            val path = morph.toPath(fraction)
            val side = size.minDimension - stroke.width * 2
            matrix.reset()
            matrix.translate(center.x, center.y)
            // 圆形无需旋转，避免登录完成后边缘仍随角度变化而抖动。
            if (fraction < 1f) matrix.rotateZ(turn)
            matrix.scale(side, side)
            matrix.translate(-.5f, -.5f)
            path.transform(matrix)
            clipPath(path) { this@onDrawWithContent.drawContent() }
            drawPath(path, gradient, alpha = .64f, style = stroke)
        }
    }
}

@Composable
internal fun LoginButton(
    text: String,
    busy: Boolean,
    signedIn: Boolean,
    success: State<Float>,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val active = busy || signedIn
    val defaults = ButtonDefaults.buttonColors()
    val disabled by animateFloatAsState(
        targetValue = if (!enabled && !active) 1f else 0f,
        animationSpec = tween(150),
        label = "Login button disabled",
    )
    val content = lerp(defaults.contentColor, defaults.disabledContentColor, disabled)
    val status = if (signedIn) stringResource(Res.string.completed) else text
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val fullWidth = maxWidth
        val contraction by animateFloatAsState(
            if (active) 1f else 0f,
            animationSpec = tween(190, easing = FastOutSlowInEasing),
            label = "Login button contraction",
        )
        val buttonWidth = lerp(fullWidth, 54.dp, contraction)
        val flowing = busy && !signedIn && contraction == 1f
        val container = if (flowing) Color.Transparent
            else lerp(defaults.containerColor, defaults.disabledContainerColor, disabled)
        Button(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.width(buttonWidth).heightIn(min = 54.dp)
                .then(if (flowing) Modifier.loginFlow(defaults.containerColor) else Modifier)
                .semantics {
                    if (active) {
                        contentDescription = status
                        liveRegion = LiveRegionMode.Polite
                    }
                },
            shape = CircleShape,
            contentPadding = PaddingValues(8.dp),
            colors = defaults.copy(
                containerColor = container,
                contentColor = content,
                disabledContainerColor = container,
                disabledContentColor = content,
            ),
        ) {
            when {
                signedIn -> Box(contentAlignment = Alignment.Center) {
                    if (success.value < .25f) {
                        PomLoadingIndicator(
                            modifier = Modifier.graphicsLayer {
                                val remaining = (1f - success.value * 4f).coerceIn(0f, 1f)
                                scaleX = remaining
                                scaleY = remaining
                                alpha = remaining
                            },
                            size = 32.dp, color = content,
                        )
                    }
                    LoginCheckmark(success)
                }
                busy -> PomLoadingIndicator(size = 32.dp, color = content)
                else -> Text(
                    text,
                    modifier = Modifier.wrapContentWidth(unbounded = true)
                        .widthIn(max = (fullWidth - 16.dp).coerceAtLeast(0.dp))
                        .graphicsLayer { alpha = (1f - contraction * 2.5f).coerceIn(0f, 1f) },
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}

@Composable
private fun LoginCheckmark(success: State<Float>) {
    val color = LocalContentColor.current
    Canvas(Modifier.size(28.dp)) {
        val progress = ((success.value - .24f) * 2.4f).coerceIn(0f, 1f)
        val start = Offset(size.width * .13f, size.height * .52f)
        val corner = Offset(size.width * .39f, size.height * .78f)
        val end = Offset(size.width * .88f, size.height * .24f)
        val stroke = 3.dp.toPx()
        if (progress > 0f) {
            drawLine(color, start, start + (corner - start) * (progress * 3).coerceAtMost(1f), stroke, StrokeCap.Round)
        }
        if (progress > 1f / 3) {
            drawLine(color, corner, corner + (end - corner) * ((progress * 3 - 1) / 2), stroke, StrokeCap.Round)
        }
    }
}

// 收成圆形后只旋转背景，中央的加载形状保持独立。
@Composable
private fun Modifier.loginFlow(base: Color): Modifier {
    val flow = rememberInfiniteTransition(label = "Login flow")
    val phase by flow.animateFloat(
        0f, 360f, infiniteRepeatable(tween(1250, easing = LinearEasing)), label = "Flow phase",
    )
    val intensity = remember { Animatable(0f) }
    LaunchedEffect(Unit) { intensity.animateTo(1f, tween(90)) }
    val palette = remember(base) {
        val seed = base.toHct()
        val contrast = if (seed.tone < 55) 1.0 else -1.0
        fun shade(hue: Double, light: Double) =
            Hct.from(seed.hue + hue, seed.chroma, seed.tone + light * contrast).toColor()
        listOf(base, shade(30.0, 5.0), shade(9.0, 12.0), shade(-34.0, 15.0), shade(-12.0, 3.0), base)
    }
    return drawWithCache {
        val gradient = Brush.sweepGradient(palette)
        onDrawBehind {
            drawCircle(base)
            rotate(phase) { drawCircle(gradient, alpha = intensity.value) }
        }
    }
}
