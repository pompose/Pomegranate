package com.chow.pomegranate.ui.screen.login

import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chow.pomegranate.Res
import com.chow.pomegranate.ui.component.ExpandableContent
import com.chow.pomegranate.ui.component.AppSnackbarHost
import com.chow.pomegranate.ui.component.LocalSnackbarHostState
import com.chow.pomegranate.edit_nickname
import com.chow.pomegranate.webvpn_verification
import org.jetbrains.compose.resources.stringResource

internal enum class LoginFieldSize(val height: Dp, val gap: Dp) {
    Regular(64.dp, 8.dp),
    Compact(62.dp, 6.dp),
    Short(58.dp, 4.dp),
}

internal data class LoginFormSize(
    val field: LoginFieldSize,
    val maxCaptchaWidth: Dp,
) {
    val optionalField = if (field == LoginFieldSize.Regular) LoginFieldSize.Compact else field
    val itemGap = when (field) {
        LoginFieldSize.Regular -> 12.dp
        LoginFieldSize.Compact -> 8.dp
        LoginFieldSize.Short -> 4.dp
    }
    val spaceBelowOptions = when (field) {
        LoginFieldSize.Regular -> 12.dp
        LoginFieldSize.Compact -> 8.dp
        LoginFieldSize.Short -> 6.dp
    }
}

/** 整组输入框只展开一次，后面的表单项直接跟随这一组的实际高度。 */
@Composable
internal fun LoginExtraFields(
    expanded: Boolean,
    gap: Dp,
    content: @Composable (Transition<Boolean>) -> Unit,
) {
    val transition = updateTransition(expanded, label = "Login extra fields")
    transition.ExpandableContent {
        Column(Modifier.padding(top = gap), verticalArrangement = Arrangement.spacedBy(gap)) {
            content(transition)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WebVpnVerificationSheet(
    busy: Boolean,
    snackbar: SnackbarHostState,
    onCancel: () -> Unit,
    content: @Composable () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onCancel,
        sheetState = rememberBottomSheetState(
            SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
        sheetMaxWidth = 560.dp,
        sheetGesturesEnabled = !busy,
        properties = ModalBottomSheetProperties(
            shouldDismissOnBackPress = !busy, shouldDismissOnClickOutside = !busy,
        ),
    ) {
        CompositionLocalProvider(LocalSnackbarHostState provides snackbar) {
            Box(Modifier.fillMaxWidth().imePadding()) {
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp).padding(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    Text(stringResource(Res.string.webvpn_verification), style = MaterialTheme.typography.titleLarge)
                    content()
                }
                AppSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}

/** 只移动页头。输入框始终在同一个列表内，键盘改变可见高度时也不切换分栏。 */
@Composable
internal fun LoginLayout(
    windowHeight: Dp,
    split: Boolean,
    back: @Composable () -> Unit,
    showHeader: Boolean,
    header: @Composable (compact: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    content: LazyListScope.(LoginFormSize) -> Unit,
) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.TopCenter) {
        // 外层 imePadding 已经避让键盘，左右两栏只需补齐剩余的系统安全距离。
        val bottomInset = WindowInsets.safeDrawing.exclude(WindowInsets.ime)
            .asPaddingValues().calculateBottomPadding()
        val short = split && windowHeight < 500.dp
        val width = maxWidth.coerceAtMost(if (split) 700.dp else 520.dp)
        val formWidth = if (split) (width * .64f).coerceIn(332.dp, 448.dp) else width
        val side = if (split && formWidth < 420.dp) 12.dp else 20.dp
        // maxHeight 会随软键盘动画变化，Logo 档位只取决于窗口本身。
        val compactHeader = if (split) windowHeight < 330.dp || width < 600.dp else windowHeight < 820.dp
        val field = when {
            short -> LoginFieldSize.Short
            windowHeight < 850.dp -> LoginFieldSize.Compact
            else -> LoginFieldSize.Regular
        }
        val size = LoginFormSize(
            field = field,
            maxCaptchaWidth = ((formWidth - side * 2) * .36f).coerceIn(80.dp, 132.dp),
        )
        Row(Modifier.width(width).fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
            if (split) {
                Column(
                    Modifier.weight(1f).padding(horizontal = 4.dp).padding(bottom = bottomInset),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    header(compactHeader)
                }
            }
            // 展开组件已逐帧改变高度，额外的列表位移动画会让按钮滞后。
            LazyColumn(
                modifier = Modifier.width(formWidth).fillMaxHeight(),
                contentPadding = PaddingValues(
                    start = side,
                    top = when {
                        split -> 0.dp
                        field == LoginFieldSize.Compact -> 4.dp
                        else -> (windowHeight - 800.dp).coerceIn(4.dp, 12.dp)
                    },
                    end = side,
                    bottom = if (split) bottomInset else bottomInset + 12.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(
                    size.itemGap,
                    if (split) Alignment.CenterVertically else Alignment.Top,
                ),
            ) {
                if (showHeader && !split) item(key = "loginHeader") {
                    Column(Modifier.padding(top = if (compactHeader) 10.dp else 16.dp)) {
                        header(compactHeader)
                    }
                }
                content(size)
            }
        }
        if (split) Box(Modifier.align(Alignment.TopStart).padding(start = 4.dp)) { back() }
    }
}

@Composable
internal fun LoginIdentity(
    name: String,
    system: String,
    compact: Boolean,
    split: Boolean,
    enabled: Boolean,
    onEdit: () -> Unit,
    connectionButton: @Composable RowScope.() -> Unit,
) {
    Box(
        Modifier.fillMaxWidth().loginHeaderDetail()
            .padding(top = (loginTitleGap(compact, split) - 10.dp).coerceAtLeast(0.dp)),
        contentAlignment = Alignment.Center,
    ) {
        TextButton(
            onClick = onEdit, enabled = enabled,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
            contentPadding = PaddingValues(horizontal = 12.dp),
        ) {
            Spacer(Modifier.width(24.dp))
            Text(
                name, Modifier.weight(1f, fill = false).semantics { heading() },
                style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.Outlined.Edit, stringResource(Res.string.edit_nickname), Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (split) Text(
        system, Modifier.fillMaxWidth().loginHeaderDetail(),
        textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(
        modifier = Modifier.fillMaxWidth().loginHeaderDetail(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        content = connectionButton,
    )
}

internal fun loginTitleGap(compact: Boolean, split: Boolean): Dp {
    val gap = if (compact) 6.dp else 14.dp
    return if (split) gap else gap + 10.dp
}

// 键盘上移时保留剩余空间，避免隐藏标题或操作行时，居中的 Logo 突然向下跳。
internal fun Modifier.loginHeaderDetail() = layout { measurable, constraints ->
    val child = measurable.measure(constraints.copy(maxHeight = Constraints.Infinity))
    layout(child.width, child.height.coerceAtMost(constraints.maxHeight)) {
        if (child.height <= constraints.maxHeight) child.placeRelative(0, 0)
    }
}
