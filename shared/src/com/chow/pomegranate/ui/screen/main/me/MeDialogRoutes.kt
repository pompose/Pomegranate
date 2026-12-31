package com.chow.pomegranate.ui.screen.main.me

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.chow.pomegranate.ui.component.LocalSnackbarHostState
import com.chow.pomegranate.ui.navigation.BottomSheetSceneStrategy
import com.chow.pomegranate.ui.navigation.LocalBackStack
import kotlinx.serialization.Serializable
import org.koin.compose.viewmodel.koinViewModel

@Serializable
data class ThemeColorRoute(val initialHex: String? = null) : NavKey

@Serializable
data object AvatarActionsRoute : NavKey

fun EntryProviderScope<NavKey>.meDialogEntries() {
    entry<ThemeColorRoute>(metadata = BottomSheetSceneStrategy.bottomSheet()) { route ->
        ThemeColorDestination(route)
    }
    entry<AvatarActionsRoute>(metadata = BottomSheetSceneStrategy.bottomSheet()) {
        val stack = LocalBackStack.current
        AvatarSheet(onSaved = {
            if (stack.lastOrNull() == AvatarActionsRoute) stack.removeLastOrNull()
        })
    }
}

@Composable
private fun ThemeColorDestination(
    route: ThemeColorRoute,
    viewModel: MeViewModel = koinViewModel()
) {
    val backStack = LocalBackStack.current
    var draft by rememberSaveable { mutableStateOf(route.initialHex) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // 颜色草稿由目的地保存，确认后才持久化，返回/点击外部不会留下未保存的主题。
    ThemeColorSheet(
        selected = draft?.toColor(),
        saving = saving,
        onColorChange = { draft = it.toHexString() },
        onSave = {
            if (!saving) {
                saving = true
                viewModel.saveThemeColor(draft?.toColor()) { failure ->
                    saving = false
                    if (failure == null) {
                        if (backStack.lastOrNull() == route) backStack.removeLastOrNull()
                    } else error = failure.message
                }
            }
        },
        onReset = { draft = null })
    // 保存失败使用应用级反馈，不另开弹窗。
    val snackbar = LocalSnackbarHostState.current
    LaunchedEffect(error) { error?.let { snackbar.showSnackbar(it) } }
}
