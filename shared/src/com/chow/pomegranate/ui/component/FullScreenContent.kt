package com.chow.pomegranate.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.plus
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.ErrorOutline
import androidx.compose.material.icons.twotone.Inbox
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chow.pomegranate.Res
import com.chow.pomegranate.error
import com.chow.pomegranate.i18n.AcademicInputException
import com.chow.pomegranate.i18n.AcademicStateException
import com.chow.pomegranate.i18n.loginMessageResource
import com.chow.pomegranate.no_academic_data
import org.jetbrains.compose.resources.stringResource

/**
 * 页面级加载动画尺寸。
 *
 * Material 3 的加载指示器容器默认就是 48dp；显式写死是为了保证每个页面调用
 * [LoadingContent] 时大小完全一致，不会因为外部约束不同而变样。
 */
val LoadingContentIndicatorSize: Dp = 48.dp

/**
 * 行内加载动画尺寸，用于按钮、列表页脚等位置。
 */
val InlineLoadingIndicatorSize: Dp = 24.dp

/**
 * 统一的加载动画。
 *
 * 全屏与行内都走这里，避免各处 `LoadingIndicator()` 默认尺寸不一致。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PomLoadingIndicator(
    modifier: Modifier = Modifier,
    size: Dp = LoadingContentIndicatorSize,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    LoadingIndicator(
        modifier = modifier.size(size),
        color = color,
    )
}

/**
 * 加载中内容。
 */
@Composable
fun LoadingContent(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues.Zero,
    size: Dp = LoadingContentIndicatorSize,
) {
    Box(
        modifier = modifier.fillMaxSize().padding(contentPadding),
        contentAlignment = Alignment.Center,
    ) {
        PomLoadingIndicator(size = size)
    }
}

/**
 * 加载失败内容。
 */
@Composable
fun ErrorContent(
    throwable: Throwable,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues.Zero,
    message: String? = null,
    actions: (@Composable () -> Unit)? = null,
) {
    ErrorContent(
        message = message ?: when (throwable) {
            is AcademicStateException -> throwable.message ?: stringResource(throwable.resource)
            is AcademicInputException -> stringResource(throwable.resource, *throwable.arguments)
            else -> throwable.loginMessageResource?.let { stringResource(it) }
                ?: throwable.message ?: throwable.toString()
        },
        modifier = modifier,
        contentPadding = contentPadding,
        actions = actions,
    )
}

@Composable
fun ErrorContent(
    message: String,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues.Zero,
    actions: (@Composable () -> Unit)? = null,
) {
    AnimatedLazyColumn(
        modifier = modifier.fillMaxSize().padding(16.dp),
        contentPadding = contentPadding + PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(
            space = 16.dp,
            alignment = Alignment.CenterVertically,
        ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item {
            // 图标
            Icon(
                Icons.TwoTone.ErrorOutline,
                contentDescription = stringResource(Res.string.error),
                modifier = Modifier.size(48.dp),
            )
        }

        item { Text(message, textAlign = TextAlign.Center) }
        if (actions != null) item { actions() }
    }
}

@Composable
internal fun InlineErrorCard(message: String, detail: String? = null) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(message, style = MaterialTheme.typography.titleSmall)
            if (!detail.isNullOrBlank()) Text(detail, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** 整页空状态。保持列表滚动能力，支持下拉刷新和小窗口内的操作按钮。 */
@Composable
fun EmptyContent(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues.Zero,
    message: String = stringResource(Res.string.no_academic_data),
    icon: ImageVector? = Icons.TwoTone.Inbox,
    description: String? = null,
    actions: (@Composable () -> Unit)? = null,
) {
    AnimatedLazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.Center,
    ) {
        item {
            EmptyMessage(message, icon = icon, description = description, actions = actions)
        }
    }
}

/** 已在列表或弹窗内时直接使用，内容随文字增高，不嵌套滚动容器。 */
@Composable
internal fun EmptyMessage(
    message: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = Icons.TwoTone.Inbox,
    description: String? = null,
    actions: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier.fillMaxWidth().padding(24.dp).wrapContentWidth().widthIn(max = 360.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (actions == null && icon != null) {
            ExpressiveIconBadge(
                icon = icon,
                variant = 3,
                pressed = false,
                modifier = Modifier.size(72.dp),
                iconSize = 34.dp,
                contentColor = colors.primary,
            )
            Spacer(Modifier.height(16.dp))
        }
        Text(
            message,
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
            color = colors.onSurface,
            textAlign = TextAlign.Center,
        )
        if (description != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                description,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        if (actions != null) {
            Spacer(Modifier.height(16.dp))
            actions()
        }
    }
}

/** 空白页与数据管理面板共用同一款导入按钮。 */
@Composable
internal fun FileImportButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    busy: Boolean = false,
) {
    FilledTonalButton(onClick = onClick, enabled = enabled && !busy) {
        if (busy) PomLoadingIndicator(size = ButtonDefaults.IconSize)
        else Text(label, textAlign = TextAlign.Center)
    }
}
