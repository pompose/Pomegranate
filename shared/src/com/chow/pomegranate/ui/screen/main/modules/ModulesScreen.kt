package com.chow.pomegranate.ui.screen.main.modules

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.plus
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation3.runtime.NavKey
import com.chow.pomegranate.Res
import com.chow.pomegranate.data.local.PreferenceKeys
import com.chow.pomegranate.experimental_badge
import com.chow.pomegranate.modules_academic_management
import com.chow.pomegranate.modules_daily_academic
import com.chow.pomegranate.modules_tools
import com.chow.pomegranate.repository.AppPreferenceRepository
import com.chow.pomegranate.save_failed
import com.chow.pomegranate.ui.component.LocalSnackbarHostState
import com.chow.pomegranate.ui.component.scaleBetween
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.screen.campusmap.CampusMapRoute
import com.chow.pomegranate.ui.screen.campusmap.prepareCampusMaps
import com.chow.pomegranate.ui.screen.career.CareerTalkRoute
import com.chow.pomegranate.ui.screen.cet.CetRoute
import com.chow.pomegranate.ui.screen.contact.ContactRoute
import com.chow.pomegranate.ui.screen.electricity.ElectricityRoute
import com.chow.pomegranate.ui.screen.exam.ExamRoute
import com.chow.pomegranate.ui.screen.feature.AcademicAlertRoute
import com.chow.pomegranate.ui.screen.feature.AcademicPlanRoute
import com.chow.pomegranate.ui.screen.feature.AcademicProgramRoute
import com.chow.pomegranate.ui.screen.feature.AcademicProgressRoute
import com.chow.pomegranate.ui.screen.feature.CampusCalendarRoute
import com.chow.pomegranate.ui.screen.feature.CourseSelectionRoute
import com.chow.pomegranate.ui.screen.feature.CourseTimetableRoute
import com.chow.pomegranate.ui.screen.feature.EmptyRoomsRoute
import com.chow.pomegranate.ui.screen.feature.ExemptionRoute
import com.chow.pomegranate.ui.screen.feature.ExtracurricularRoute
import com.chow.pomegranate.ui.screen.feature.GraduationAuditRoute
import com.chow.pomegranate.ui.screen.feature.TeachersRoute
import com.chow.pomegranate.ui.screen.library.LibraryRoute
import com.chow.pomegranate.ui.screen.main.LocalSideNavigation
import com.chow.pomegranate.ui.screen.notice.NoticeRoute
import com.chow.pomegranate.ui.screen.otp.OtpRoute
import com.chow.pomegranate.ui.screen.transcript.TranscriptRoute
import com.chow.pomegranate.ui.screen.websites.WebsitesRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

@Serializable
data object ModulesRoute : NavKey

// 入口宽度只随窗口连续变化。增减一列时不再把剩余宽度重新平分给所有入口。
internal fun moduleTileWidth(windowWidth: Dp, fontScale: Float): Dp {
    val minimum = 76.dp * fontScale.coerceAtLeast(1f)
    val preferred = if (windowWidth < 400.dp) {
        windowWidth.scaleBetween(346.dp, 400.dp, 76.dp, 88.dp)
    } else {
        windowWidth.scaleBetween(400.dp, 1040.dp, 88.dp, 96.dp)
    }
    return maxOf(minimum, preferred)
}

private val CardLabelSize = TextAutoSize.StepBased(10.sp, 12.sp)
private val StickerLabelSize = TextAutoSize.StepBased(10.sp, 14.sp)
// 将行间的一部分留白移进按钮内，避免贴纸阴影被按钮轮廓截断。
private val StickerPadding = 6.dp
private val StickerRowGap = 14.dp - StickerPadding * 2
private val SectionSpacing = 32.dp

internal val moduleSections = listOf(
    listOf(
        Module.CareerTalks, Module.Teachers, Module.CampusMap, Module.EmergencyContact,
        Module.UsefulWebsites, Module.OTP, Module.Library, Module.CampusCard,
    ),
    listOf(
        Module.AcademicProgram, Module.AcademicPlan, Module.Exemption, Module.GraduationAudit,
        Module.AcademicAlert, Module.AcademicProgress, Module.Extracurricular,
    ),
    listOf(
        Module.CampusCalendar, Module.AcademicNotice, Module.CourseSelection, Module.CourseTimetable,
        Module.CET, Module.Transcript, Module.ExamSchedule, Module.EmptyRooms,
    ),
)

private val maxColumns = moduleSections.maxOf { it.size }

@Composable
fun ModulesScreen() {
    LaunchedEffect(Unit) {
        try {
            prepareCampusMaps()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // 预加载失败时由地图页重新加载并提供重试。
        }
    }
    val preferences = koinInject<AppPreferenceRepository>()
    val snackbar = LocalSnackbarHostState.current
    val scope = rememberCoroutineScope()
    val saveFailed = stringResource(Res.string.save_failed)
    val backStack = LocalBackStack.current
    ModulesContent(LocalModuleStyle.current) { module ->
        scope.launch {
            runCatching { preferences.set(PreferenceKeys.LAST_MODULE, module.name) }
                .onFailure { snackbar.showSnackbar(it.message ?: saveFailed) }
        }
        backStack.add(module.route())
    }
}

@Composable
internal fun ModulesContent(style: ModuleStyle = ModuleStyle.Default, onOpen: (Module) -> Unit) {
    if (style == ModuleStyle.Classic2025) {
        ClassicModules2025(onOpen)
        return
    }
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < colors.onSurface.luminance()
    val stickers = style == ModuleStyle.Stickers
    val indexLayout = style == ModuleStyle.Index
    val rowSpacing = when {
        indexLayout -> 0.dp
        stickers -> StickerRowGap
        else -> 6.dp
    }
    val density = LocalDensity.current
    val fontScale = density.fontScale.coerceAtLeast(1f)
    val layoutDirection = LocalLayoutDirection.current
    Scaffold { innerPadding ->
        val background = if (stickers) Modifier.notebookDots(dark) else Modifier
        BoxWithConstraints(background.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            // 侧栏展开时预留其最终宽度，避免同一次拖动中网格先变宽、再变窄。
            val sideNavigation = LocalSideNavigation.current != null
            // 系统竖栏占用的是安全区，入口按实际可用宽度缩放。
            val windowWidth = if (sideNavigation) {
                maxWidth - innerPadding.calculateStartPadding(layoutDirection) -
                    innerPadding.calculateEndPadding(layoutDirection)
            } else {
                with(density) { LocalWindowInfo.current.containerSize.width.toDp() }
            }
            val tileWidth = moduleTileWidth(windowWidth, fontScale)
            val spacing = windowWidth.scaleBetween(400.dp, 680.dp, 6.dp, 8.dp)
            val sidePadding = windowWidth.scaleBetween(400.dp, 680.dp, 12.dp, 16.dp)
            // 贴纸按钮已含上下留白，避免在网格边缘重复计算。
            val edgePadding = if (stickers) 16.dp - StickerPadding else 16.dp
            val contentPadding = innerPadding + PaddingValues(
                start = sidePadding,
                top = edgePadding,
                end = sidePadding,
                bottom = if (sideNavigation) edgePadding else 104.dp,
            )
            val padding = contentPadding.calculateStartPadding(layoutDirection) +
                contentPadding.calculateEndPadding(layoutDirection)
            val contentWidth = maxWidth - padding
            val singleColumn = if (indexLayout) {
                contentWidth < 280.dp * fontScale
            } else {
                contentWidth < tileWidth * 2 + spacing
            }
            val maxGridWidth = if (indexLayout) {
                600.dp + padding
            } else with(density) {
                // 与 FixedSize 一样逐项取整，避免宽屏因像素取整多换一行。
                (tileWidth.roundToPx() * maxColumns + spacing.roundToPx() * (maxColumns - 1)).toDp() + padding
            }
            val columns = when {
                singleColumn -> GridCells.Fixed(1)
                indexLayout -> GridCells.Fixed(2)
                else -> GridCells.FixedSize(tileWidth)
            }
            LazyVerticalGrid(
                columns = columns,
                modifier = Modifier.widthIn(max = maxGridWidth).fillMaxSize(),
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(rowSpacing),
                horizontalArrangement = Arrangement.spacedBy(spacing, Alignment.CenterHorizontally),
            ) {
                moduleSections.forEachIndexed { index, modules ->
                    if (index > 0 || style == ModuleStyle.Cards) {
                        item(key = "gap-$index", span = { GridItemSpan(maxLineSpan) }) {
                            ModuleSectionBreak(style, index)
                        }
                    }
                    items(modules, key = { it.name }) { module ->
                        ModuleItem(
                            module = module,
                            onClick = { onOpen(module) },
                            style = style,
                            section = index,
                            dark = dark,
                            horizontal = singleColumn || indexLayout,
                            modifier = Modifier.animateItem(
                                fadeInSpec = null,
                                placementSpec = tween(150),
                                fadeOutSpec = null,
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ModuleSectionBreak(style: ModuleStyle, section: Int) {
    when (style) {
        ModuleStyle.Cards -> {
            val title = when (section) {
                0 -> Res.string.modules_tools
                1 -> Res.string.modules_academic_management
                else -> Res.string.modules_daily_academic
            }
            Text(
                stringResource(title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 4.dp, top = if (section == 0) 0.dp else 16.dp, bottom = 4.dp),
            )
        }
        ModuleStyle.Index -> {
            val color = MaterialTheme.colorScheme.outlineVariant
            Spacer(Modifier.fillMaxWidth().height(20.dp).drawBehind {
                val dash = 3.dp.toPx()
                drawLine(
                    color, Offset(0f, center.y), Offset(size.width, center.y),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash)),
                )
            })
        }
        // 网格在占位行的上下各加一次行距。
        else -> Spacer(Modifier.height(SectionSpacing - StickerPadding * 2 - StickerRowGap * 2))
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ModuleItem(
    module: Module,
    onClick: () -> Unit,
    style: ModuleStyle,
    section: Int,
    dark: Boolean,
    horizontal: Boolean,
    modifier: Modifier = Modifier,
) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) .97f else 1f,
        MaterialTheme.motionScheme.fastSpatialSpec(), label = "Module press"
    )
    val cards = style == ModuleStyle.Cards
    val colors = MaterialTheme.colorScheme
    TextButton(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().graphicsLayer { scaleX = scale; scaleY = scale },
        shape = MaterialTheme.shapes.large,
        colors = ButtonDefaults.textButtonColors(
            containerColor = if (cards) colors.surfaceContainerLow else Color.Transparent,
            contentColor = colors.onSurface,
        ),
        contentPadding = PaddingValues(
            horizontal = 4.dp,
            vertical = when {
                cards -> 8.dp
                style == ModuleStyle.Stickers -> StickerPadding
                else -> 0.dp
            },
        ),
        interactionSource = interactions,
    ) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val badge: @Composable () -> Unit = {
                ModuleBadge(module, style, section, pressed, dark)
            }
            val fullName = stringResource(module.label)
            val label = stringResource(module.compactLabel)
            val labelModifier = if (label == fullName) Modifier else Modifier.clearAndSetSemantics {
                contentDescription = fullName
            }
            if (horizontal) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    badge()
                    Text(label, modifier = labelModifier)
                }
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    badge()
                    Text(
                        label,
                        modifier = labelModifier,
                        maxLines = 1,
                        autoSize = if (cards) CardLabelSize else StickerLabelSize,
                        textAlign = TextAlign.Center,
                        style = if (cards) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                    )
                }
            }
            if (module.experimental) {
                Box(Modifier.align(Alignment.TopEnd)) {
                    ExperimentalModuleBadge(MaterialTheme.shapes.small, compact = !horizontal)
                }
            }
        }
    }
}

@Composable
private fun ExperimentalModuleBadge(
    shape: Shape,
    compact: Boolean,
) {
    val label = stringResource(Res.string.experimental_badge)
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
    ) {
        if (compact) {
            Icon(
                imageVector = Icons.Rounded.Science,
                contentDescription = label,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 3.dp).size(12.dp),
            )
        } else {
            Text(
                text = label,
                modifier = Modifier.padding(start = 4.dp, end = 8.dp, top = 1.dp, bottom = 1.dp),
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp),
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        }
    }
}

/**
 * 返回模块对应的路由。
 */
private fun Module.route(): NavKey = when (this) {
    Module.OTP -> OtpRoute
    Module.EmergencyContact -> ContactRoute
    Module.AcademicNotice -> NoticeRoute
    Module.UsefulWebsites -> WebsitesRoute
    Module.CampusMap -> CampusMapRoute()
    Module.Library -> LibraryRoute
    Module.CampusCard -> ElectricityRoute
    Module.CareerTalks -> CareerTalkRoute
    Module.ExamSchedule -> ExamRoute
    Module.CET -> CetRoute
    Module.Transcript -> TranscriptRoute
    Module.CourseSelection -> CourseSelectionRoute
    Module.AcademicAlert -> AcademicAlertRoute
    Module.GraduationAudit -> GraduationAuditRoute
    Module.Exemption -> ExemptionRoute
    Module.Extracurricular -> ExtracurricularRoute
    Module.Teachers -> TeachersRoute
    Module.CampusCalendar -> CampusCalendarRoute
    Module.CourseTimetable -> CourseTimetableRoute
    Module.EmptyRooms -> EmptyRoomsRoute
    Module.AcademicPlan -> AcademicPlanRoute
    Module.AcademicProgress -> AcademicProgressRoute
    Module.AcademicProgram -> AcademicProgramRoute
}
