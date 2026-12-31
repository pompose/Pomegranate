package com.chow.pomegranate.ui.screen.login

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.result.ResultEffect
import com.chow.pomegranate.*
import com.chow.pomegranate.i18n.LocalAppLanguage
import com.chow.pomegranate.i18n.text
import com.chow.pomegranate.network.ConnectionPolicy
import com.chow.pomegranate.network.NetworkService
import com.chow.pomegranate.network.WebVpnStage
import com.chow.pomegranate.network.needsSignInFor
import com.chow.pomegranate.repository.AccountNicknameRepository
import com.chow.pomegranate.repository.accountNicknameKey
import com.chow.pomegranate.session.LoginTarget
import com.chow.pomegranate.session.SecureStore
import com.chow.pomegranate.ui.component.*
import com.chow.pomegranate.ui.navigation.BottomSheetSceneStrategy
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.navigation.popDestination
import com.chow.pomegranate.ui.screen.account.AccountNicknameRoute
import com.chow.pomegranate.ui.screen.account.LoginNicknameDraft
import com.chow.pomegranate.ui.screen.main.me.AvatarActionsRoute
import com.chow.pomegranate.ui.screen.main.me.rememberLocalAvatar
import com.chow.pomegranate.ui.screen.main.modules.rememberGuardedAccess
import com.chow.pomegranate.utils.runSuspendCatching
import com.chow.pomegranate.vpn.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

@Serializable
data object LoginRoute : NavKey

@Serializable
internal data class ProfileLoginRoute(val userId: String) : NavKey

@Serializable
internal data class PasswordUpdateRoute(
    val userId: String,
    val target: LoginTarget,
    val isDemo: Boolean,
) : NavKey {
    init { require(target != LoginTarget.Both) }
}

internal data object PasswordUpdated

@Serializable
data object SecondClassLoginRoute : NavKey

@Serializable
data object WebVpnLoginRoute : NavKey

@Serializable
data class LoginErrorRoute(val message: String, val detail: String) : NavKey

internal fun EntryProviderScope<NavKey>.loginEntry(demoVpn: DemoVpnSession?) {
    entry<LoginRoute> { LoginScreen(demoVpn = demoVpn) }
    entry<ProfileLoginRoute> { LoginScreen(demoVpn = demoVpn, profileLogin = it) }
    entry<PasswordUpdateRoute>(
        metadata = BottomSheetSceneStrategy.bottomSheet(maxWidth = 560.dp, scrollBottomInset = true),
    ) { PasswordUpdateSheet(it) }
    entry<WebVpnLoginRoute> { LoginScreen(gatewayOnly = true) }
    entry<SecondClassLoginRoute> { LoginScreen(initialTarget = LoginTarget.SecondClassroom, demoVpn = demoVpn) }
    entry<ConnectionSettingsRoute>(metadata = BottomSheetSceneStrategy.bottomSheet(maxWidth = 560.dp)) { ConnectionSettingsSheet() }
    entry<WebVpnOtpPickerRoute>(metadata = BottomSheetSceneStrategy.bottomSheet()) { WebVpnOtpPickerSheet(it) }
    entry<LoginErrorRoute>(metadata = BottomSheetSceneStrategy.bottomSheet()) { route ->
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(route.message, style = MaterialTheme.typography.titleLarge)
            SelectionContainer { Text(route.detail, style = MaterialTheme.typography.bodyLarge) }
        }
    }
}

@Composable
internal fun LoginScreen(
    viewModel: LoginViewModel = koinViewModel(),
    initialTarget: LoginTarget = LoginTarget.Both,
    gatewayOnly: Boolean = false,
    demoVpn: DemoVpnSession? = null,
    verification: LoginVerification? = null,
    profileLogin: ProfileLoginRoute? = null,
) {
    val language = LocalAppLanguage.current
    val backStack = LocalBackStack.current
    val uriHandler = LocalUriHandler.current
    val snackbar = LocalSnackbarHostState.current
    val scope = LocalAppCoroutineScope.current ?: rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val fieldModifier = Modifier.fillMaxWidth().onFocusChanged {
        if (it.isFocused) snackbar.currentSnackbarData?.dismiss()
    }

    // 仅在打开卡片时预填，账号刷新或旋转屏幕都不覆盖用户的编辑。
    val username = if (verification == null) {
        rememberTextFieldState(initialText = profileLogin?.userId.orEmpty())
    } else remember(verification) { TextFieldState(verification.request.userId) }
    val currentUserId by viewModel.currentUserId.collectAsState()
    val gatewayOwner = currentUserId.takeIf { gatewayOnly && verification == null }
    LaunchedEffect(gatewayOwner) {
        if (gatewayOwner != null) username.setTextAndPlaceCursorAtEnd(gatewayOwner)
    }
    val password = viewModel.passwordInput
    val secondPassword = viewModel.secondPasswordInput
    val captcha = viewModel.captchaInput
    val retry by viewModel.retryUserId.collectAsState()
    val verifying = verification != null && retry == null
    val target = when {
        verifying -> checkNotNull(verification).request.target
        gatewayOnly -> LoginTarget.Academic
        retry != null -> LoginTarget.SecondClassroom
        else -> initialTarget
    }
    LaunchedEffect(retry) {
        retry?.let { username.setTextAndPlaceCursorAtEnd(it) }
    }
    var saveAccount by rememberSaveable { mutableStateOf(verification?.request?.saveAccount ?: true) }
    var passwordVisible by remember { mutableStateOf(false) }
    var secondVisible by remember { mutableStateOf(false) }
    var optionsOpen by rememberSaveable { mutableStateOf(false) }
    val accounts by viewModel.accounts.collectAsState()
    val nicknameRepository = koinInject<AccountNicknameRepository>()
    val nicknames by nicknameRepository.names.collectAsState(initial = emptyMap())
    val demoLogin = !gatewayOnly && viewModel.isDemoMode
    val inputId = username.text.toString().trim()
    val selectedAccount = accounts.firstOrNull { it.userId == inputId && it.isDemo == demoLogin }
    var draftId by rememberSaveable(demoLogin) { mutableStateOf("") }
    var draftName by rememberSaveable(demoLogin) { mutableStateOf("") }
    ResultEffect<LoginNicknameDraft> {
        draftId = it.userId
        draftName = it.nickname
    }
    val pendingName = draftName.takeIf { it.isNotBlank() && (draftId.isEmpty() || draftId == inputId) }
    val nickname = if (selectedAccount == null) pendingName
        else nicknames[accountNicknameKey(selectedAccount.userId, selectedAccount.isDemo)]
    val loggingIn by viewModel.isLoggingIn.collectAsState()
    val verifyingWebVpn by viewModel.isVerifyingWebVpn.collectAsState()
    val useVerificationSheet = verification == null
    val verificationSnackbar = remember { SnackbarHostState() }
    val feedbackHost = if (useVerificationSheet && verifyingWebVpn) verificationSnackbar else snackbar
    CompositionLocalProvider(LocalSnackbarHostState provides feedbackHost) {
        CasFeedbackEffect(viewModel.verificationFeedback)
    }
    var signedIn by rememberSaveable { mutableStateOf(false) }
    val success = remember { Animatable(0f) }
    val formLocked = loggingIn || verifyingWebVpn || signedIn
    val preview by viewModel.captcha.collectAsState()
    val connectionSettings = koinViewModel<ConnectionSettingsViewModel>()
    val gateway = connectionSettings.state
    val activeConnection by gateway.collectAsState()
    var choosingConnection by rememberSaveable { mutableStateOf(false) }
    var proxyRequested by rememberSaveable { mutableStateOf(false) }
    val pendingProxy = proxyRequested && activeConnection.policy != ConnectionPolicy.Proxy
    val connectionState = if (pendingProxy) activeConnection.copy(policy = ConnectionPolicy.Proxy) else activeConnection
    if (choosingConnection) LoginConnectionPicker(
        viewModel = connectionSettings,
        selected = connectionState.policy,
        onDismiss = { choosingConnection = false },
        onSelect = {
            proxyRequested = it == ConnectionPolicy.Proxy
            choosingConnection = false
        },
    )
    val service = if (target.academic) NetworkService.Academic else NetworkService.SecondClassroom
    val needsWebVpn = gatewayOnly || connectionState.needsSignInFor(username.text.toString().trim(), service)
    val campus = !gatewayOnly && connectionState.policy == ConnectionPolicy.CampusVpn
    val tunnel = demoVpn?.connection ?: VpnState
    val tunnelStatus by tunnel.status.collectAsState()
    val needsCampus = campus && (tunnelStatus != VpnStatus.Online || tunnel.activeSite?.address != VpnSite().address)
    val access = if (campus && !demoLogin) rememberGuardedAccess {} else null
    val store = if (campus && !demoLogin) koinInject<SecureStore>() else null
    LaunchedEffect(viewModel, verification) {
        if (verification != null && !viewModel.resumeVerification(verification)) backStack.popDestination()
    }
    val connection = LoginConnection(
        target, gatewayOnly, needsCampus, connectionState.policy,
        connectionState.stage == WebVpnStage.Connected, connectionState.revision,
    )
    LaunchedEffect(viewModel, connection) { viewModel.updateConnection(connection) }
    LaunchedEffect(viewModel, snackbar, language) {
        viewModel.errors.collectLatest { error ->
            val message = if (error.accountNotSaved) {
                language.text(error.message) + "\n" + language.text(Res.string.login_account_not_saved)
            } else language.text(error.message)
            val detail = error.detailResource?.let { language.text(it) }
                ?: error.detail?.takeIf { it.isNotBlank() }
            // 失败事件可能早于弹窗重组，直接按当前验证状态选择消息宿主。
            val host = if (useVerificationSheet && viewModel.isVerifyingWebVpn.value) verificationSnackbar else snackbar
            host.currentSnackbarData?.dismiss()
            val result = host.showSnackbar(
                message,
                actionLabel = if (detail != null) language.text(Res.string.view_details) else null,
                withDismissAction = true,
                duration = if (detail != null) SnackbarDuration.Long else SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed && detail != null) backStack.add(
                LoginErrorRoute(message, detail)
            )
        }
    }
    val completeLogin: (Boolean) -> Unit = { saveFailed ->
        val submittedName = draftName
        if (submittedName.isNotBlank() && saveAccount && !saveFailed && inputId.isNotBlank() &&
            draftId == inputId && demoLogin == viewModel.isDemoMode
        ) scope.launch {
            runSuspendCatching { nicknameRepository.save(inputId, demoLogin, submittedName) }.onFailure {
                snackbar.showSnackbar(language.text(Res.string.nickname_save_failed), withDismissAction = true)
            }
        }
        if (saveFailed) scope.launch {
            snackbar.showSnackbar(language.text(Res.string.login_account_not_saved), withDismissAction = true)
        }
        if (verification != null || gatewayOnly) backStack.popDestination() else signedIn = true
    }
    LaunchedEffect(signedIn) {
        if (!signedIn) return@LaunchedEffect
        val route = profileLogin ?: if (initialTarget == LoginTarget.SecondClassroom) SecondClassLoginRoute else LoginRoute
        success.animateTo(1f, tween(480, easing = LinearEasing))
        // 返回手势可能已先行关闭登录页，不能再次弹出上一层。
        if (backStack.lastOrNull() == route) backStack.popDestination()
    }
    val manualCaptcha by viewModel.manualCaptcha.collectAsState()
    val captchaAvailable = target.academic && !needsWebVpn && !needsCampus
    val optionalFields = !verifying && target == LoginTarget.Both
    // 自动识别失败时，同样展开这一组输入框。网关接通后再请求验证码。
    val optionsExpanded = optionalFields && (optionsOpen || manualCaptcha)
    // 收起时保留两行内容直到退出动画结束，提交和键盘导航只使用当前展开的字段。
    val includeCaptcha = captchaAvailable && (verifying || manualCaptcha || optionalFields)
    val includeSecondPassword = !verifying && (target == LoginTarget.SecondClassroom || optionalFields)
    val extrasExpanded = if (optionalFields) optionsExpanded else includeCaptcha || includeSecondPassword
    val showCaptcha = extrasExpanded && includeCaptcha
    val showSecondPassword = extrasExpanded && includeSecondPassword
    LaunchedEffect(optionsExpanded, captchaAvailable) {
        if (optionsExpanded && captchaAvailable && !viewModel.manualCaptcha.value) {
            viewModel.setManualCaptcha(true)
        }
    }
    val submit = {
        snackbar.currentSnackbarData?.dismiss()
        focus.clearFocus()
        if (verification != null && retry == null) {
            viewModel.submitCaptcha(verification, captcha.text.toString(), completeLogin)
        } else {
            // 未登录时输入的昵称仅绑定到这次实际提交的新账号。
            if (selectedAccount != null) draftName = ""
            else if (draftId.isEmpty() && draftName.isNotBlank()) draftId = inputId
            viewModel.login(
                username.text.toString(), password.text.toString(),
                if (showSecondPassword) secondPassword.text.toString() else "",
                if (showCaptcha) captcha.text.toString() else "", target, saveAccount,
                connectCampus = if (!campus) null else { id, typed ->
                    connectForLogin(id, typed, demoVpn, access, store,
                        savedAcademic = accounts.any { it.userId == id && it.target.academic && !it.isDemo },
                        cancelled = { viewModel.isDemoMode != demoLogin || gateway.value.policy != ConnectionPolicy.CampusVpn })
                },
                prepareWebVpn = if (pendingProxy) suspend {
                    connectionSettings.applyPolicy(ConnectionPolicy.Proxy)
                    proxyRequested = false
                } else null,
                onSuccess = completeLogin,
            )
        }
    }
    val showHeader = !verifying && !gatewayOnly && retry == null
    // 普通登录可留空自动识别，只有强制验证才需要等图片和手填内容。
    val canSubmit = !formLocked && (!verifying || (preview is LoginCaptcha.Image && captcha.text.isNotBlank()))
    val hint = when {
        verifying || verifyingWebVpn || retry != null -> null
        needsCampus -> Res.string.vpn_login_hint
        campus -> Res.string.vpn_login_online
        else -> null
    }
    LaunchedEffect(hint, snackbar) {
        if (hint != null && !formLocked && snackbar.currentSnackbarData == null) {
            snackbar.showSnackbar(language.text(hint), withDismissAction = true, duration = SnackbarDuration.Long)
        }
    }
    val keyboardSubmit = KeyboardActionHandler { if (canSubmit) submit() }
    val connectionButton: @Composable RowScope.() -> Unit = {
        ConnectionModeButton(
            connectionState, service, enabled = !formLocked,
            onClick = {
                focus.clearFocus()
                choosingConnection = true
            },
            modifier = Modifier.weight(1f, fill = false),
        )
    }
    val verificationContent: @Composable () -> Unit = {
        if (connectionState.stage == WebVpnStage.Verification || connectionState.stage == WebVpnStage.Captcha) {
            key(connectionState.revision, connectionState.stage) {
                CasVerificationForm(
                    method = connectionState.verificationMethod,
                    methods = connectionState.verificationMethods,
                    image = connectionState.captcha,
                    enabled = !loggingIn,
                    canResend = connectionState.codeDelivery != null,
                    onMethod = viewModel::selectWebVpnVerification,
                    onRefresh = viewModel::refreshWebVpnCaptcha,
                    onSendCode = viewModel::sendWebVpnVerificationCode,
                    onVerify = { viewModel.submitWebVpnVerification(it, onSuccess = completeLogin) },
                    onCancel = {
                        viewModel.cancelWebVpnVerification()
                        if (verifying && !loggingIn) backStack.popDestination()
                    },
                    otpPicker = { enabled, select ->
                        val revision = connectionState.revision
                        ResultEffect<WebVpnOtpSelection> { selection ->
                            if (selection.challengeRevision == revision) select(selection.id)
                        }
                        ChooseSavedOtpButton(
                            onClick = {
                                val route = WebVpnOtpPickerRoute(revision)
                                if (backStack.lastOrNull() != route) backStack.add(route)
                            },
                            enabled = enabled,
                        )
                    },
                )
            }
        }
    }
    if (useVerificationSheet && verifyingWebVpn) {
        WebVpnVerificationSheet(
            busy = loggingIn,
            snackbar = verificationSnackbar,
            onCancel = viewModel::cancelWebVpnVerification,
            content = verificationContent,
        )
    }
    val form: LazyListScope.(LoginFormSize) -> Unit = form@{ size ->
        if (verifyingWebVpn && !useVerificationSheet) {
            if (verifying) item(key = "verificationAccount") {
                Text(
                    "${stringResource(Res.string.username)}  ${username.text}",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            item(key = "webVpnVerification") {
                verificationContent()
            }
            return@form
        }
        // 短横屏将三个操作排在同一行，展开两个输入框后也能看到登录按钮。
        val compactOptions = optionalFields && size.field == LoginFieldSize.Short
        val moreOptions: @Composable () -> Unit = {
            LoginOptionsButton(expanded = optionsExpanded, enabled = !formLocked) {
                focus.clearFocus()
                secondVisible = false
                optionsOpen = !optionsExpanded
                if (!optionsOpen) viewModel.setManualCaptcha(false)
            }
        }
        val accountOptions: @Composable () -> Unit = {
            FlowRow(
                Modifier.fillMaxWidth().padding(bottom = size.spaceBelowOptions),
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                if (compactOptions) moreOptions()
                Row(
                    Modifier.padding(start = 6.dp).heightIn(min = 48.dp).toggleable(
                        saveAccount,
                        enabled = !formLocked,
                        role = Role.Checkbox,
                        onValueChange = { saveAccount = it }),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(saveAccount, onCheckedChange = null, enabled = !formLocked)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(if (gatewayOnly) Res.string.remember_webvpn else Res.string.save_account),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                if (target.academic) TextButton(
                    enabled = !formLocked,
                    onClick = {
                        runCatching { uriHandler.openUri("https://imy.gdufe.edu.cn") }
                            .onFailure {
                                scope.launch {
                                    snackbar.currentSnackbarData?.dismiss()
                                    snackbar.showSnackbar(
                                        language.text(Res.string.password_reset_open_failed),
                                        withDismissAction = true,
                                    )
                                }
                            }
                    },
                ) {
                    Text(stringResource(Res.string.forget_password))
                }
            }
        }
        item(key = "credentials") {
            Column(Modifier.fillMaxWidth()) {
                val input = username.text.toString().trim()
                val showPassword = !verifying && (target.academic || needsWebVpn || needsCampus)
                val editable = !verifying && retry == null && gatewayOwner == null
                val matches = if (editable) accounts.filter { it.userId.startsWith(input) } else emptyList()
                AccountSuggestions(
                    input = input,
                    ids = matches.map { it.userId },
                    useDefaultMenuShape = true,
                    enabled = editable && !formLocked,
                    nickname = { id ->
                        matches.firstOrNull { it.userId == id }?.let { nicknames[accountNicknameKey(id, it.isDemo)] }
                    },
                    onChoose = { id ->
                        if (id != selectedAccount?.userId) {
                            draftName = ""
                            username.setTextAndPlaceCursorAtEnd(id)
                            password.clearText()
                            secondPassword.clearText()
                            passwordVisible = false
                            secondVisible = false
                        }
                    },
                ) { anchor, arrow ->
                    LoginField(
                        username,
                        fieldModifier.then(anchor),
                        size = size.field,
                        autofill = if (viewModel.isDemoMode) null else ContentType.Username,
                        label = stringResource(Res.string.username),
                        placeholder = stringResource(Res.string.enter_student_id),
                        inputTransformation = InputTransformation.maxLengthReject(11)
                            .byValue { _, proposed -> proposed.filter(Char::isDigit) },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Next
                        ),
                        enabled = editable && !formLocked,
                        trailingIcon = arrow,
                    )
                }
                if (showPassword) {
                    Spacer(Modifier.height(size.field.gap))
                    LoginField(
                        password,
                        fieldModifier,
                        size = size.field,
                        autofill = if (viewModel.isDemoMode) null else ContentType.Password,
                        label = stringResource(Res.string.sso_password),
                        placeholder = stringResource(
                            if (selectedAccount?.target?.academic == true) Res.string.use_saved_password
                            else Res.string.vpn_enter_password
                        ),
                        secure = true,
                        visible = passwordVisible,
                        alwaysShowHint = selectedAccount?.target?.academic == true,
                        enabled = !formLocked,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = if (showCaptcha || showSecondPassword) ImeAction.Next else ImeAction.Done,
                        ),
                        onKeyboardAction = if (showCaptcha || showSecondPassword) null else keyboardSubmit,
                        trailingIcon = { VisibilityIconButton(passwordVisible, { passwordVisible = it }) },
                    )
                }
                LoginExtraFields(extrasExpanded, size.field.gap) { transition ->
                    if (includeCaptcha) {
                        val displayed = transition.displayedCaptcha(preview)
                        LoginField(
                            captcha,
                            fieldModifier,
                            size = size.optionalField,
                            alwaysShowHint = optionalFields,
                            label = stringResource(Res.string.captcha),
                            placeholder = stringResource(
                                if (verifying) Res.string.image_verification_code else Res.string.captcha_entry_hint
                            ),
                            enabled = !formLocked,
                            inputTransformation = InputTransformation.maxLengthReject(4),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Ascii,
                                imeAction = if (showSecondPassword) ImeAction.Next else ImeAction.Done,
                            ),
                            onKeyboardAction = if (showSecondPassword) null else keyboardSubmit,
                            trailingIcon = {
                                CaptchaButton(
                                    preview = displayed,
                                    width = size.maxCaptchaWidth,
                                    enabled = !formLocked && showCaptcha && displayed == preview,
                                    onRefresh = {
                                        snackbar.currentSnackbarData?.dismiss()
                                        viewModel.refreshCaptcha()
                                    },
                                )
                            },
                        )
                    }
                    if (includeSecondPassword) {
                        LoginField(
                            secondPassword,
                            fieldModifier,
                            size = if (optionalFields) size.optionalField else size.field,
                            autofill = if (!demoLogin && target == LoginTarget.SecondClassroom && !needsWebVpn && !needsCampus) ContentType.Password else null,
                            label = stringResource(Res.string.extracurricular_password),
                            placeholder = stringResource(
                                if (selectedAccount?.target?.secondClassroom == true) Res.string.use_saved_password
                                else Res.string.optional_student_id_password
                            ),
                            secure = true,
                            visible = secondVisible,
                            alwaysShowHint = true,
                            enabled = !formLocked,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done,
                            ),
                            onKeyboardAction = keyboardSubmit,
                            trailingIcon = { VisibilityIconButton(secondVisible, { secondVisible = it }) },
                        )
                    }
                }
                // 更多选项始终紧跟最后一个输入框，短横屏下与保存账号共用一行。
                if (optionalFields) {
                    if (!compactOptions) moreOptions()
                    accountOptions()
                }
            }
        }
        if (!optionalFields && !verifying && retry == null) item(key = "options") {
            accountOptions()
        }
        item(key = "submit") {
            LoginButton(
                text = stringResource(
                    when {
                        loggingIn && needsCampus -> Res.string.connecting
                        loggingIn -> Res.string.logging_in
                        needsCampus -> Res.string.vpn_login_action
                        retry != null -> Res.string.retry_second_classroom_sign_in
                        gatewayOnly -> Res.string.connect_webvpn
                        else -> Res.string.login
                    }
                ),
                busy = loggingIn,
                signedIn = signedIn,
                success = success.asState(),
                enabled = canSubmit,
                onClick = submit,
            )
        }
    }
    val window = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val windowHeight = with(density) { window.height.toDp() }
    val safe = WindowInsets.safeDrawing.asPaddingValues()
    val usableWidth = with(density) { window.width.toDp() } -
        safe.calculateLeftPadding(LayoutDirection.Ltr) - safe.calculateRightPadding(LayoutDirection.Ltr)
    val split = showHeader && window.width > window.height && usableWidth >= 520.dp
    val systemTitle = stringResource(
        if (target.academic) Res.string.academic_affairs_system else Res.string.extracurricular
    )
    val back: @Composable () -> Unit = { BackIconButton(onClick = { backStack.popDestination() }) }
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
        topBar = {
            if (!split) PomTopAppBar(
                title = {
                    if (showHeader) Text(
                        systemTitle, style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    ) else Text(
                        stringResource(if (gatewayOnly || verifying && verifyingWebVpn) Res.string.connect_webvpn else Res.string.login)
                    )
                },
                navigationIcon = back,
                shadowElevation = 0.dp,
                actions = {
                    if (retry != null) connectionButton()
                },
            )
        },
    ) { padding ->
        LoginLayout(
            windowHeight = windowHeight,
            split = split,
            back = back,
            showHeader = showHeader,
            modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(),
            header = { compact ->
                val avatar by rememberLocalAvatar()
                LoginAvatar(compact, success.asState(), avatar, enabled = !formLocked) {
                    focus.clearFocus()
                    backStack.add(AvatarActionsRoute)
                }
                LoginIdentity(
                    name = nickname?.takeIf(String::isNotBlank) ?: stringResource(Res.string.app_name),
                    system = systemTitle,
                    compact = compact,
                    split = split,
                    enabled = !formLocked,
                    onEdit = {
                        focus.clearFocus()
                        backStack.add(AccountNicknameRoute(
                            inputId, demoLogin, nickname.orEmpty(), draftForLogin = selectedAccount == null,
                        ))
                    },
                    connectionButton = connectionButton,
                )
            },
            content = form,
        )
    }
}

// 取图与动画并行。展开完成后再显示结果，收起时保留最后一帧，避免出现“重试”或宽度跳变。
@Composable
internal fun Transition<Boolean>.displayedCaptcha(preview: LoginCaptcha): LoginCaptcha {
    val expanded = currentState && targetState && !isRunning
    val displayed by produceState<LoginCaptcha>(LoginCaptcha.Idle, expanded, preview) {
        if (!expanded) return@produceState
        if (preview == LoginCaptcha.Loading) {
            value = LoginCaptcha.Idle
            delay(250)
        }
        value = preview
    }
    return displayed
}

@Composable
private fun CaptchaButton(
    preview: LoginCaptcha,
    width: Dp,
    enabled: Boolean,
    onRefresh: () -> Unit,
) {
    val bitmap = rememberCaptchaBitmap((preview as? LoginCaptcha.Image)?.bytes)
    val retry = preview == LoginCaptcha.Failed || (preview is LoginCaptcha.Image && bitmap == null)
    Surface(
        onClick = onRefresh,
        enabled = enabled && (retry || bitmap != null),
        modifier = Modifier.padding(end = 8.dp).width(width).heightIn(min = 48.dp),
        shape = MaterialTheme.shapes.medium,
        color = if (retry) MaterialTheme.colorScheme.primary.copy(alpha = .09f) else Color.Transparent,
        contentColor = MaterialTheme.colorScheme.primary,
    ) {
        Box(contentAlignment = Alignment.Center) {
            when {
                preview == LoginCaptcha.Loading -> PomLoadingIndicator(size = InlineLoadingIndicatorSize)
                bitmap != null -> Image(
                    bitmap,
                    stringResource(Res.string.captcha_refresh_hint),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().height(44.dp).clip(MaterialTheme.shapes.small),
                )
                retry -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(Res.string.retry), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
