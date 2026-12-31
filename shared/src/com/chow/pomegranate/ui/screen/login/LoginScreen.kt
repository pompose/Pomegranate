package com.chow.pomegranate.ui.screen.login

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.result.ResultEffect
import com.chow.pomegranate.*
import com.chow.pomegranate.Res
import com.chow.pomegranate.captcha
import com.chow.pomegranate.captcha_autofill_hint
import com.chow.pomegranate.captcha_display_failed
import com.chow.pomegranate.captcha_load_failed
import com.chow.pomegranate.captcha_refresh_hint
import com.chow.pomegranate.enter_student_id
import com.chow.pomegranate.extracurricular_password
import com.chow.pomegranate.forget_password
import com.chow.pomegranate.image_verification_code
import com.chow.pomegranate.i18n.LocalAppLanguage
import com.chow.pomegranate.i18n.text
import com.chow.pomegranate.logging_in
import com.chow.pomegranate.login
import com.chow.pomegranate.login_account_not_saved
import com.chow.pomegranate.network.NetworkService
import com.chow.pomegranate.network.ConnectionPolicy
import com.chow.pomegranate.ui.screen.main.modules.rememberGuardedAccess
import com.chow.pomegranate.session.SecureStore
import com.chow.pomegranate.vpn.*
import com.chow.pomegranate.network.WebVpnStage
import com.chow.pomegranate.network.needsSignInFor
import com.chow.pomegranate.optional_student_id_password
import com.chow.pomegranate.password_reset_open_failed
import com.chow.pomegranate.repository.AccountNicknameRepository
import com.chow.pomegranate.repository.DemoModeRepository
import com.chow.pomegranate.repository.accountNicknameKey
import com.chow.pomegranate.retry
import com.chow.pomegranate.save_account
import com.chow.pomegranate.session.LoginTarget
import com.chow.pomegranate.set_second_classroom_password
import com.chow.pomegranate.sign_in_all_services
import com.chow.pomegranate.sign_in_and_save
import com.chow.pomegranate.sign_in_second_classroom_only
import com.chow.pomegranate.ui.component.*
import com.chow.pomegranate.ui.navigation.BottomSheetSceneStrategy
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.navigation.popDestination
import com.chow.pomegranate.use_saved_password
import com.chow.pomegranate.username
import com.chow.pomegranate.view_details
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

@Serializable
data object LoginRoute : NavKey

@Serializable
data object SecondClassLoginRoute : NavKey

@Serializable
data object WebVpnLoginRoute : NavKey

@Serializable
data class LoginErrorRoute(val message: String, val detail: String) : NavKey

internal fun EntryProviderScope<NavKey>.loginEntry(demoVpn: DemoVpnSession?) {
    entry<LoginRoute> { LoginScreen(demoVpn = demoVpn) }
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
) {
    val language = LocalAppLanguage.current
    val backStack = LocalBackStack.current
    val uriHandler = LocalUriHandler.current
    val snackbar = LocalSnackbarHostState.current
    CasFeedbackEffect(viewModel.verificationFeedback)
    val scope = LocalAppCoroutineScope.current ?: rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var focusedField by remember { mutableIntStateOf(-1) }
    val fieldRequesters = remember { List(4) { BringIntoViewRequester() } }
    fun fieldModifier(index: Int) =
        Modifier.fillMaxWidth().bringIntoViewRequester(fieldRequesters[index]).onFocusChanged {
            if (it.isFocused) focusedField = index else if (focusedField == index) focusedField = -1
        }

    val username = if (verification == null) rememberTextFieldState()
        else remember(verification) { TextFieldState(verification.request.userId) }
    val currentUserId by viewModel.currentUserId.collectAsState()
    val gatewayOwner = currentUserId.takeIf { gatewayOnly && verification == null }
    LaunchedEffect(gatewayOwner) {
        if (gatewayOwner != null) username.setTextAndPlaceCursorAtEnd(gatewayOwner)
    }
    // 密码仅存在于当前页面内存，不写入导航参数或 SavedState。
    val password = remember { TextFieldState() }
    val secondPassword = remember { TextFieldState() }
    val captcha = if (verification == null) rememberTextFieldState() else remember(verification) { TextFieldState() }
    val secondClassroomRetry by viewModel.secondClassroomRetry.collectAsState()
    val retry = secondClassroomRetry
    var targetIndex by rememberSaveable { mutableIntStateOf(initialTarget.ordinal) }
    val verifying = verification != null && retry == null
    val target = when {
        verifying -> checkNotNull(verification).request.target
        gatewayOnly -> LoginTarget.Academic
        retry != null || targetIndex == LoginTarget.SecondClassroom.ordinal -> LoginTarget.SecondClassroom
        else -> LoginTarget.Both
    }
    val targetListState = rememberLazyListState()
    LaunchedEffect(target, retry?.userId) {
        if (!gatewayOnly && retry == null) targetListState.animateScrollToItem(if (target == LoginTarget.SecondClassroom) 1 else 0)
    }
    LaunchedEffect(retry?.userId) {
        if (retry != null) {
            username.setTextAndPlaceCursorAtEnd(retry.userId)
            password.edit { replace(0, length, "") }
            secondPassword.edit { replace(0, length, "") }
        }
    }
    var saveAccount by rememberSaveable { mutableStateOf(verification?.request?.saveAccount ?: true) }
    var passwordVisible by remember { mutableStateOf(false) }
    var secondVisible by remember { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val accounts by viewModel.accounts.collectAsState()
    val nicknames by koinInject<AccountNicknameRepository>().names.collectAsState(initial = emptyMap())
    val demoLogin = !gatewayOnly && viewModel.isDemoMode
    val selectedAccount = accounts.firstOrNull { it.userId == username.text.toString().trim() }
    val loggingIn by viewModel.isLoggingIn.collectAsState()
    val verifyingWebVpn by viewModel.isVerifyingWebVpn.collectAsState()
    val formLocked = loggingIn || verifyingWebVpn
    val loadingCaptcha by viewModel.isLoadingCaptcha.collectAsState()
    val bytes by viewModel.captcha.collectAsState()
    val gateway = if (viewModel.isDemoMode) koinInject<DemoModeRepository>().webVpn
        else viewModel.connectionState
    val connectionState by gateway.collectAsState()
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
    LaunchedEffect(target, connectionState.policy, connectionState.stage == WebVpnStage.Connected, needsCampus) {
        viewModel.connectionChanged(target, gatewayOnly, needsCampus)
    }
    LaunchedEffect(bytes, connectionState.revision) {
        captcha.edit { replace(0, length, "") }
    }
    LaunchedEffect(viewModel, language) {
        viewModel.errors.collectLatest { error ->
            val message =
                if (error.message == Res.string.captcha) language.text(Res.string.captcha_load_failed) else language.text(
                    error.message
                )
            val detail = error.detailResource?.let { language.text(it) }
                ?: error.detail?.takeIf { it.isNotBlank() }
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(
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
    val bitmap =
        remember(bytes) { bytes?.let { runCatching { it.decodeToImageBitmap() }.getOrNull() } }
    val completeLogin: (Boolean) -> Unit = { saveFailed ->
        if (saveFailed) scope.launch {
            snackbar.showSnackbar(language.text(Res.string.login_account_not_saved), withDismissAction = true)
        }
        backStack.popDestination()
    }
    val submit = {
        focus.clearFocus()
        if (verification != null && retry == null) {
            viewModel.submitCaptcha(verification, captcha.text.toString(), completeLogin)
        } else viewModel.login(
            username.text.toString(), password.text.toString(), secondPassword.text.toString(),
            captcha.text.toString(), target, saveAccount,
            connectCampus = if (!campus) null else { id, typed ->
                connectForLogin(id, typed, demoVpn, access, store,
                    savedAcademic = accounts.any { it.userId == id && it.target.academic && !it.isDemo },
                    cancelled = { viewModel.isDemoMode != demoLogin || gateway.value.policy != ConnectionPolicy.CampusVpn })
            },
            onSuccess = completeLogin,
        )
    }
    Scaffold(contentWindowInsets = WindowInsets.safeDrawing, topBar = {
        PomTopAppBar(
            title = {
                Text(stringResource(if (gatewayOnly || verifying && verifyingWebVpn) Res.string.connect_webvpn else Res.string.login))
            },
            navigationIcon = { BackIconButton(onClick = { backStack.popDestination() }) },
            actions = {
                if (!verifying && target.academic && !verifyingWebVpn) TextButton(onClick = {
                    runCatching { uriHandler.openUri("https://imy.gdufe.edu.cn") }
                        .onFailure { scope.launch { snackbar.showSnackbar(language.text(Res.string.password_reset_open_failed)) } }
                }) {
                    Text(
                        stringResource(Res.string.forget_password),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            })
    }) { padding ->
        LaunchedEffect(focusedField, padding.calculateBottomPadding()) {
            val requester = fieldRequesters.getOrNull(focusedField) ?: return@LaunchedEffect
            withFrameNanos { }
            requester.bringIntoView()
        }
        Box(
            Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            AnimatedLazyColumn(
                Modifier.widthIn(max = 520.dp).fillMaxSize(),
                contentPadding = PaddingValues(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!verifying && !gatewayOnly && retry == null && !verifyingWebVpn) item(key = "loginTarget") {
                    AnimatedLazyRow(
                        state = targetListState,
                        contentPadding = PaddingValues.Zero,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(2) { index ->
                            val option = if (index == 0) LoginTarget.Both else LoginTarget.SecondClassroom
                            FilterChip(
                                target == option,
                                onClick = { targetIndex = option.ordinal },
                                enabled = !formLocked,
                                label = {
                                    Text(
                                        if (index == 0) stringResource(Res.string.sign_in_all_services) else stringResource(
                                            Res.string.sign_in_second_classroom_only
                                        )
                                    )
                                },
                            )
                        }
                    }
                }
                if (!verifying && !gatewayOnly && !verifyingWebVpn) item(key = "connection") { ConnectionModeCard(service, enabled = !formLocked) }
                if (verifyingWebVpn) {
                    if (verifying) item(key = "verificationAccount") {
                        Text(
                            "${stringResource(Res.string.username)}  ${username.text}",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    item(key = "webVpnVerification") {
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
                    return@AnimatedLazyColumn
                }
                if (retry != null) item(key = "retry") {
                    InlineErrorCard(
                        message = stringResource(retry.error.message),
                        detail = retry.error.detailResource?.let { stringResource(it) } ?: retry.error.detail,
                    )
                }
                if (!verifying) item(key = "connectionHint") {
                    if (!demoLogin && !needsWebVpn && connectionState.policy == ConnectionPolicy.Automatic) {
                        AutomaticRoute()
                    } else Text(
                        stringResource(
                            when {
                                needsCampus -> Res.string.vpn_login_hint
                                campus -> Res.string.vpn_login_online
                                demoLogin -> Res.string.demo_login_hint
                                needsWebVpn -> Res.string.sign_in_through_webvpn
                                else -> Res.string.direct_connection_description
                            }
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                item(key = "username") {
                    val input = username.text.toString().trim()
                    val editable = !verifying && retry == null && gatewayOwner == null
                    val matches = if (editable) accounts.filter { it.userId.startsWith(input) } else emptyList()
                    AccountSuggestions(
                        input = input,
                        ids = matches.map { it.userId },
                        enabled = editable && !formLocked,
                        nickname = { id ->
                            matches.firstOrNull { it.userId == id }?.let { nicknames[accountNicknameKey(id, it.isDemo)] }
                        },
                        onChoose = { id ->
                            if (id != selectedAccount?.userId) {
                                username.setTextAndPlaceCursorAtEnd(id)
                                password.clearText()
                                secondPassword.clearText()
                                passwordVisible = false
                                secondVisible = false
                            }
                        },
                    ) { anchor, arrow ->
                        PomStateTextField(
                            username,
                            fieldModifier(0).then(anchor),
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
                            leadingIcon = { Icon(Icons.Rounded.PersonOutline, null) },
                            trailingIcon = arrow,
                        )
                    }
                }
                if (target.academic || needsWebVpn || needsCampus) {
                    if (!verifying) item(key = "password") {
                        PomStateTextField(
                            password,
                            fieldModifier(1),
                            autofill = if (viewModel.isDemoMode) null else ContentType.Password,
                            label = stringResource(Res.string.sso_password),
                            placeholder = if (selectedAccount?.target?.academic == true) stringResource(Res.string.use_saved_password) else "",
                            secure = true,
                            visible = passwordVisible,
                            enabled = !formLocked,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Next
                            ),
                            leadingIcon = { Icon(Icons.Rounded.LockOpen, null) },
                            trailingIcon = {
                                VisibilityIconButton(
                                    passwordVisible,
                                    { passwordVisible = it })
                            })
                    }
                    if (target.academic && !needsWebVpn && !needsCampus) item(key = "captcha") {
                        PomStateTextField(
                            captcha,
                            fieldModifier(2),
                            label = stringResource(Res.string.captcha),
                            placeholder = stringResource(
                                if (verifying) Res.string.image_verification_code else Res.string.captcha_autofill_hint
                            ),
                            enabled = !formLocked,
                            inputTransformation = InputTransformation.maxLengthReject(4),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Ascii,
                                imeAction = if (target == LoginTarget.Both && expanded) ImeAction.Next else ImeAction.Done
                            ),
                            onKeyboardAction = if (target == LoginTarget.Both && expanded) null else KeyboardActionHandler { submit() },
                            leadingContent = {
                                Surface(
                                    onClick = viewModel::refreshCaptcha,
                                    enabled = !loadingCaptcha && !formLocked,
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    modifier = Modifier.padding(vertical = 4.dp).width(96.dp)
                                        .fillMaxHeight()
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        when {
                                            loadingCaptcha -> PomLoadingIndicator(size = InlineLoadingIndicatorSize)
                                            bitmap != null -> Image(
                                                bitmap,
                                                stringResource(Res.string.captcha_refresh_hint),
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier.fillMaxSize()
                                            )

                                            else -> Text(
                                                stringResource(Res.string.retry),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }
                            })
                        if (!loadingCaptcha && bytes != null && bitmap == null) Text(
                            stringResource(Res.string.captcha_display_failed),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                if (!verifying && target.secondClassroom) item(key = "classroom") {
                    if (target == LoginTarget.Both) TextButton(
                        onClick = { expanded = !expanded },
                        enabled = !formLocked,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(Res.string.set_second_classroom_password))
                        Spacer(Modifier.width(8.dp))
                        ExpansionArrow(expanded)
                    }
                    ExpandableContent(target == LoginTarget.SecondClassroom || expanded) {
                        PomStateTextField(
                            secondPassword,
                            fieldModifier(3),
                            autofill = if (!demoLogin && target == LoginTarget.SecondClassroom && !needsWebVpn && !needsCampus) ContentType.Password else null,
                            label = stringResource(Res.string.extracurricular_password),
                            placeholder = if (selectedAccount?.target?.secondClassroom == true) stringResource(Res.string.use_saved_password) else stringResource(
                                Res.string.optional_student_id_password
                            ),
                            secure = true,
                            visible = secondVisible,
                            enabled = !formLocked,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done
                            ),
                            onKeyboardAction = KeyboardActionHandler { submit() },
                            leadingIcon = { Icon(Icons.Rounded.LockOpen, null) },
                            trailingIcon = {
                                VisibilityIconButton(
                                    secondVisible,
                                    { secondVisible = it })
                            })
                    }
                }
                if (!verifying && retry == null) item(key = "options") {
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            Modifier.toggleable(
                                saveAccount,
                                enabled = !formLocked,
                                role = Role.Checkbox,
                                onValueChange = { saveAccount = it }),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(saveAccount, onCheckedChange = null, enabled = !formLocked)
                            Text(
                                stringResource(if (gatewayOnly) Res.string.remember_webvpn else Res.string.save_account),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
                item(key = "submit") {
                    Button(
                        onClick = submit,
                        enabled = !loggingIn && (!target.academic || !loadingCaptcha) && (!verifying || captcha.text.isNotBlank()),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        if (loggingIn) {
                            PomLoadingIndicator(size = InlineLoadingIndicatorSize); Spacer(
                                Modifier.width(
                                    8.dp
                                )
                            )
                        }
                        Text(
                            stringResource(
                                when {
                                    loggingIn && needsCampus -> Res.string.connecting
                                    loggingIn -> Res.string.logging_in
                                    needsCampus -> Res.string.vpn_login_action
                                    retry != null -> Res.string.retry_second_classroom_sign_in
                                    gatewayOnly -> Res.string.connect_webvpn
                                    saveAccount -> Res.string.sign_in_and_save
                                    else -> Res.string.login
                                }
                            )
                        )
                    }
                }
            }
        }
    }
}
