package com.chow.pomegranate.ui.screen.campusnetwork

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.byValue
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.result.LocalResultEventBus
import androidx.navigation3.runtime.result.ResultEffect
import com.chow.pomegranate.*
import com.chow.pomegranate.i18n.LocalAppLanguage
import com.chow.pomegranate.i18n.text
import com.chow.pomegranate.service.campusnetwork.*
import com.chow.pomegranate.session.Account
import com.chow.pomegranate.session.LocalAccount
import com.chow.pomegranate.session.SecureStore
import com.chow.pomegranate.session.SessionManager
import com.chow.pomegranate.ui.component.AccountSuggestions
import com.chow.pomegranate.ui.component.AppSnackbarHost
import com.chow.pomegranate.ui.component.LocalAppCoroutineScope
import com.chow.pomegranate.ui.component.LocalSnackbarHostState
import com.chow.pomegranate.ui.component.VisibilityIconButton
import com.chow.pomegranate.ui.navigation.AlertDialogSceneStrategy
import com.chow.pomegranate.ui.navigation.BottomSheetSceneStrategy
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.navigation.keepSheetStill
import com.chow.pomegranate.ui.navigation.popDestination
import com.chow.pomegranate.ui.screen.login.LoginField
import com.chow.pomegranate.ui.screen.login.LoginFieldSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

@Serializable
internal data object CampusNetworkRoute : NavKey

@Serializable
internal data object CampusNetworkInfoRoute : NavKey

@Serializable
internal data class CampusAccountRoute(val user: String? = null) : NavKey

@Serializable
internal data class ForgetCampusAccountRoute(val user: String) : NavKey

private data class ForgetConfirmed(val user: String)

@Composable
private fun campusAccountStore(demo: DemoCampusNetworkSession?): CampusAccountStore {
    if (demo != null) return demo.store
    val secure = koinInject<SecureStore>()
    return remember(secure) { CampusAccountStore(secure) }
}

internal fun EntryProviderScope<NavKey>.campusNetworkEntry(demo: DemoCampusNetworkSession?) {
    entry<CampusNetworkRoute> {
        key(demo) {
            CampusNetworkScreen(
                store = campusAccountStore(demo),
                checkStatus = { demo?.status ?: checkCampusNetwork() },
                login = { account -> demo?.login(account.username) ?: loginCampusNetwork(account) },
            )
        }
    }
    entry<CampusNetworkInfoRoute>(metadata = AlertDialogSceneStrategy.alertDialog()) {
        val stack = LocalBackStack.current
        fun dismiss() {
            if (stack.lastOrNull() == CampusNetworkInfoRoute) stack.popDestination()
        }
        AlertDialog(
            onDismissRequest = ::dismiss,
            title = { Text(stringResource(Res.string.description)) },
            text = { Text(stringResource(Res.string.campus_network_notice), Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = ::dismiss) { Text(stringResource(Res.string.got_it)) } },
        )
    }
    entry<CampusAccountRoute>(
        metadata = BottomSheetSceneStrategy.bottomSheet(maxWidth = 560.dp, scrollBottomInset = true),
    ) { route ->
        key(demo) {
            val session = koinInject<SessionManager>()
            val current by remember(session) { session.localAccount }.collectAsState(null)
            val accounts by session.accounts.collectAsState()
            val ids = campusStudentIds(current, accounts, demo != null)
            CampusNetworkSheet(campusAccountStore(demo), ids, route)
        }
    }
    entry<ForgetCampusAccountRoute>(metadata = AlertDialogSceneStrategy.alertDialog()) { route ->
        val stack = LocalBackStack.current
        val results = LocalResultEventBus.current
        fun dismiss() {
            if (stack.lastOrNull() == route) stack.popDestination()
        }
        AlertDialog(
            onDismissRequest = ::dismiss,
            title = { Text(stringResource(Res.string.campus_network_forget)) },
            text = { Text(stringResource(Res.string.campus_network_forget_message, route.user)) },
            confirmButton = {
                TextButton(onClick = {
                    if (stack.lastOrNull() == route) {
                        results.sendResult(ForgetConfirmed(route.user))
                        dismiss()
                    }
                }) { Text(stringResource(Res.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = ::dismiss) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}

// 教务和第二课堂共用本地账号列表。这里只取学号，不读取这两个系统的密码。
internal fun campusStudentIds(
    current: LocalAccount?,
    accounts: List<Account>,
    demo: Boolean = false,
): List<String> = buildList {
    if (current != null && current.isDemo == demo) add(current.userId)
    for (account in accounts) if (account.isDemo == demo) add(account.userId)
}.filter { it.isCampusAccountId() }.distinct()

internal fun CampusLoginResult.message() = when (this) {
    is CampusLoginResult.Success -> if (alreadyOnline) Res.string.campus_network_online else Res.string.campus_network_connected
    CampusLoginResult.Rejected -> Res.string.campus_network_rejected
    CampusLoginResult.Unreachable -> Res.string.campus_network_unreachable
    CampusLoginResult.UnexpectedResponse -> Res.string.campus_network_unexpected
}

@Composable
internal fun CampusNetworkSheet(
    store: CampusAccountStore,
    studentIds: List<String>,
    route: CampusAccountRoute,
) {
    Box(Modifier.fillMaxWidth()) {
        CampusAccountForm(store, studentIds, route)
        // 底部弹窗使用独立窗口，接管根布局的提示，避免被弹窗遮住。
        if (LocalBackStack.current.lastOrNull() == route) {
            AppSnackbarHost(LocalSnackbarHostState.current, Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun CampusAccountForm(
    store: CampusAccountStore,
    studentIds: List<String>,
    route: CampusAccountRoute,
) {
    val stack = LocalBackStack.current
    val results = LocalResultEventBus.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val username = remember { TextFieldState() }
    val password = remember { TextFieldState() }
    var visible by remember { mutableStateOf(false) }
    var book by remember { mutableStateOf(CampusAccounts()) }
    var storing by remember { mutableStateOf(true) }
    val enabled = !storing
    val id = username.text.toString()
    val editing = route.user != null
    val matches = id == route.user
    val duplicate = !matches && book.find(id) != null
    val notify = campusNotifier()
    val snackbar = LocalSnackbarHostState.current
    val duplicateMessage = stringResource(Res.string.campus_network_duplicate)
    LaunchedEffect(duplicate, duplicateMessage) {
        if (duplicate) snackbar.showSnackbar(duplicateMessage)
    }

    suspend fun updateStore(changed: Boolean = false, action: suspend () -> CampusAccounts): Boolean {
        try {
            book = withContext(Dispatchers.IO) { action() }
            password.clearText()
            if (changed) {
                if (stack.lastOrNull() == route) {
                    results.sendResult(CampusAccountsChanged)
                    stack.popDestination()
                }
            } else {
                username.setTextAndPlaceCursorAtEnd(route.user.orEmpty())
            }
            return true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            notify(Res.string.campus_network_store_error)
            return false
        } finally {
            storing = false
        }
    }

    LaunchedEffect(store) {
        updateStore { store.read() }
    }
    ResultEffect<ForgetConfirmed> { confirmed ->
        if (!storing && confirmed.user == route.user) {
            storing = true
            updateStore(changed = true) { store.forget(confirmed.user) }
        }
    }

    val canSave = enabled && !duplicate && id.isCampusAccountId() && password.text.isNotEmpty()
    fun save() {
        if (!canSave || storing) return
        val account = CampusAccount(id, password.text.toString())
        visible = false
        focus.clearFocus()
        storing = true
        scope.launch {
            if (updateStore(changed = true) { store.save(account, route.user) }) {
                notify(Res.string.campus_network_saved)
            }
        }
    }

    fun delete() {
        val user = route.user ?: return
        focus.clearFocus()
        visible = false
        if (stack.lastOrNull() == route) stack.add(ForgetCampusAccountRoute(user))
    }

    CampusSheetLayout(header = { actionsOnly ->
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            if (!actionsOnly || !editing) Text(
                stringResource(if (editing) Res.string.vpn_edit_account else Res.string.add_account),
                style = MaterialTheme.typography.titleLarge,
            )
            if (editing) IconButton(enabled = enabled, onClick = ::delete) {
                Icon(Icons.Rounded.DeleteOutline, stringResource(Res.string.delete_account), tint = MaterialTheme.colorScheme.error)
            }
        }
    }) { size, accountField, passwordField ->
        AccountSuggestions(
            input = id,
            ids = studentIds.filter { it.startsWith(id) && book.find(it) == null },
            enabled = enabled,
            useDefaultMenuShape = true,
            onChoose = { selected ->
                if (selected != id) password.clearText()
                visible = false
                username.setTextAndPlaceCursorAtEnd(selected)
            },
        ) { anchor, arrow ->
            LoginField(
                username, accountField.then(anchor), size,
                label = stringResource(Res.string.campus_network_account),
                placeholder = stringResource(Res.string.campus_network_account_hint),
                enabled = enabled,
                inputTransformation = InputTransformation.byValue { previous, proposed ->
                    if (proposed.isEmpty() || proposed.isCampusAccountId()) proposed else previous
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                trailingIcon = arrow,
            )
        }
        LoginField(
            password, passwordField, size,
            label = stringResource(Res.string.campus_network_password),
            placeholder = stringResource(if (matches) Res.string.campus_network_new_password else Res.string.vpn_enter_password),
            alwaysShowHint = matches,
            secure = true, visible = visible, enabled = enabled,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            onKeyboardAction = { save() },
            trailingIcon = { VisibilityIconButton(visible, { visible = it }) },
        )
        Button(onClick = ::save, enabled = canSave, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(Res.string.save))
        }
    }
}

@Composable
internal fun campusNotifier(): (StringResource) -> Unit {
    val snackbar = LocalSnackbarHostState.current
    val language = LocalAppLanguage.current
    val scope = LocalAppCoroutineScope.current ?: rememberCoroutineScope()
    return { message -> scope.launch { snackbar.showSnackbar(language.text(message)) } }
}

@Composable
internal fun CampusSheetLayout(
    header: @Composable (actionsOnly: Boolean) -> Unit,
    ime: WindowInsets = WindowInsets.ime,
    fields: @Composable ColumnScope.(LoginFieldSize, Modifier, Modifier) -> Unit,
) {
    val window = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val short = with(density) { window.height.toDp() < 480.dp }
    val size = if (short) LoginFieldSize.Short else LoginFieldSize.Compact
    val gap = if (short) 6.dp else 12.dp
    val spacing = Arrangement.spacedBy(gap)
    val bottom = WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues().calculateBottomPadding()
    val bottomPadding = bottom + if (short) 12.dp else 16.dp
    val aboveKeyboard by remember(ime, density) { derivedStateOf { ime.getBottom(density) > 0 } }
    var contentHeight by remember(window, density) { mutableStateOf(0.dp) }
    val scrollState = rememberScrollState()
    var passwordFocused by remember { mutableStateOf(false) }
    var accountHeight by remember { mutableIntStateOf(0) }
    var passwordHeight by remember { mutableIntStateOf(0) }
    val accountField = Modifier.fillMaxWidth().onSizeChanged { accountHeight = it.height }
        .onFocusChanged { if (it.isFocused) passwordFocused = false }
    val passwordField = Modifier.fillMaxWidth().onSizeChanged { passwordHeight = it.height }
        .onFocusChanged { if (it.isFocused) passwordFocused = true }
    val fieldHeight = with(density) { maxOf(accountHeight, passwordHeight).toDp().coerceAtLeast(size.height) }
    // 系统默认只保证光标可见。按输入框的完整边界滚动，保留标签和底部间距。
    val viewport = scrollState.viewportSize
    LaunchedEffect(aboveKeyboard, passwordFocused, viewport, accountHeight, passwordHeight) {
        if (!aboveKeyboard || viewport == 0) return@LaunchedEffect
        val top = if (passwordFocused) accountHeight + with(density) { gap.roundToPx() } else 0
        val end = top + if (passwordFocused) passwordHeight else accountHeight
        withFrameNanos { }
        val offset = scrollState.value.coerceIn((end - viewport).coerceAtMost(top), top)
        if (offset != scrollState.value) scrollState.scrollTo(offset)
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // 先在原高度内滚动。只有余下空间不足一行输入框时才抬高弹窗。
        val viewportModifier = if (aboveKeyboard) {
            Modifier.heightIn(min = contentHeight + bottomPadding)
                .windowInsetsPadding(ime)
                .padding(bottom = 12.dp)
                .heightIn(max = fieldHeight)
                .keepSheetStill()
        } else Modifier
        val scroll = viewportModifier
            .verticalScroll(scrollState)
            // 键盘上方已有间距，滚到底时给保存按钮留出完整的可见区域。
            .padding(bottom = if (aboveKeyboard) 0.dp else bottomPadding)
            .onSizeChanged { contentHeight = with(density) { it.height.toDp() } }
        if (short && maxWidth >= 496.dp * density.fontScale.coerceAtLeast(1f)) {
            Row(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(20.dp)) {
                Column(Modifier.weight(.4f), verticalArrangement = spacing) { header(aboveKeyboard) }
                Column(Modifier.weight(.6f).then(scroll), verticalArrangement = spacing) {
                    fields(size, accountField, passwordField)
                }
            }
        } else {
            Column(Modifier.padding(horizontal = if (maxWidth < 360.dp) 16.dp else 20.dp), verticalArrangement = spacing) {
                header(false)
                Column(Modifier.weight(1f, fill = false).then(scroll), verticalArrangement = spacing) {
                    fields(size, accountField, passwordField)
                }
            }
        }
    }
}
