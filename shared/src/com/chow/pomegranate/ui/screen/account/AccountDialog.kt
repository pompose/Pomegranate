package com.chow.pomegranate.ui.screen.account

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.window.DialogProperties
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.result.LocalResultEventBus
import androidx.navigation3.runtime.result.ResultEffect
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.chow.pomegranate.*
import com.chow.pomegranate.Res
import com.chow.pomegranate.academic_affairs_system
import com.chow.pomegranate.academic_and_second_classroom
import com.chow.pomegranate.account_management
import com.chow.pomegranate.account_operation_failed
import com.chow.pomegranate.add_account
import com.chow.pomegranate.cancel
import com.chow.pomegranate.confirm_delete_account
import com.chow.pomegranate.confirm_logout
import com.chow.pomegranate.current_account
import com.chow.pomegranate.delete
import com.chow.pomegranate.delete_account
import com.chow.pomegranate.delete_failed
import com.chow.pomegranate.extracurricular
import com.chow.pomegranate.i18n.LocalAppLanguage
import com.chow.pomegranate.i18n.loginMessageResource
import com.chow.pomegranate.i18n.text
import com.chow.pomegranate.logout
import com.chow.pomegranate.logout_failed
import com.chow.pomegranate.please_retry
import com.chow.pomegranate.processing
import com.chow.pomegranate.repository.AccountNicknameRepository
import com.chow.pomegranate.repository.accountNicknameKey
import com.chow.pomegranate.switch_account
import com.chow.pomegranate.session.Account
import com.chow.pomegranate.session.AccountFallbackFailed
import com.chow.pomegranate.session.LoginTarget
import com.chow.pomegranate.session.SessionManager
import com.chow.pomegranate.ui.component.*
import com.chow.pomegranate.ui.navigation.AlertDialogSceneStrategy
import com.chow.pomegranate.ui.navigation.BottomSheetSceneStrategy
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.screen.login.LoginRoute
import com.chow.pomegranate.ui.screen.login.PasswordUpdated
import com.chow.pomegranate.saved_password_updated
import com.chow.pomegranate.ui.screen.main.me.AvatarEditButtons
import com.chow.pomegranate.ui.screen.main.me.AvatarPortrait
import com.chow.pomegranate.ui.screen.main.me.avatarClick
import com.chow.pomegranate.ui.screen.main.me.rememberAvatarEditor
import com.chow.pomegranate.ui.screen.main.me.rememberLocalAvatar
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

@Serializable
data object AccountRoute : NavKey

@Serializable
data class AccountConfirmRoute(val userId: String? = null, val isDemo: Boolean = false) : NavKey

fun EntryProviderScope<NavKey>.accountEntry() {
    entry<AccountRoute> { AccountScreen() }
    entry<AccountBatchDeleteRoute>(metadata = AlertDialogSceneStrategy.alertDialog()) {
        AccountBatchDeleteDialog(it)
    }
    entry<AccountConfirmRoute>(metadata = AlertDialogSceneStrategy.alertDialog()) {
        AccountConfirmDialog(
            it
        )
    }
    entry<AccountNicknameRoute>(
        metadata = BottomSheetSceneStrategy.bottomSheet(maxWidth = 560.dp, scrollBottomInset = true),
    ) { AccountNicknameSheet(it) }
}

@Composable
private fun AccountScreen(viewModel: AccountViewModel = koinViewModel()) {
    val backStack = LocalBackStack.current
    val session = koinInject<SessionManager>()
    val accounts by session.accounts.collectAsState()
    val nicknameRepository = koinInject<AccountNicknameRepository>()
    val nicknames = nicknameRepository.names.collectAsState(initial = null).value
    val currentId by session.userId.collectAsState()
    val switchingId by viewModel.switchingUserId.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val language = LocalAppLanguage.current
    val operating = switchingId != null
    val profileId = profileAccountId(accounts, currentId)
    val signedOutWithoutAccounts = profileId == null
    val isDemo = session.isDemoMode
    val eligible = remember(accounts, currentId, isDemo) { selectableAccountIds(accounts, currentId, isDemo) }
    // null 表示普通浏览，空列表表示已进入多选但尚未勾选。
    var selection by rememberSaveable(currentId, isDemo) { mutableStateOf<List<String>?>(null) }
    val selecting = selection != null && eligible.isNotEmpty()
    val selected = selection.orEmpty().intersect(eligible)
    val allSelected = eligible.isNotEmpty() && selected.size == eligible.size
    val listState = rememberAccountGridState(currentId)
    val motion = MaterialTheme.motionScheme
    val addAccount: () -> Unit = { backStack.add(LoginRoute) }
    // 本地切换通常一帧内完成，慢操作才显示进度，点击保护仍即时生效。
    val pendingId by produceState<String?>(null, switchingId) {
        value = null
        if (switchingId != null) {
            delay(180)
            value = switchingId
        }
    }
    val scope = rememberCoroutineScope()
    val accountsById = remember(accounts) { accounts.associateBy { it.userId } }
    val profile = accountsById[profileId]
    var previousSlots by rememberSaveable(stateSaver = AccountSlotsSaver) {
        mutableStateOf(emptyList<AccountSlot>())
    }
    val slots = remember(accounts, profileId, previousSlots) {
        accountSlots(accounts, profileId, previousSlots)
    }
    SideEffect { previousSlots = slots }
    val others = remember(slots, profileId) { slots.filterNot { it.userId == profileId } }

    val single = profileId != null && others.isEmpty() && !selecting

    fun toggle(id: String) {
        if (id in eligible) selection = if (id in selected) (selected - id).toList() else (selected + id).toList()
    }

    fun goBack() {
        if (selecting) selection = null else backStack.removeLastOrNull()
    }

    NavigationBackHandler(
        state = rememberNavigationEventState(currentInfo = NavigationEventInfo.None),
        isBackEnabled = selecting && backStack.lastOrNull() == AccountRoute,
        onBackCompleted = ::goBack,
    )
    var actionsId by rememberSaveable(currentId, isDemo, selecting, operating) { mutableStateOf<String?>(null) }
    ResultEffect<PasswordUpdated> {
        snackbar.currentSnackbarData?.dismiss()
        scope.launch { snackbar.showSnackbar(language.text(Res.string.saved_password_updated)) }
    }
    ResultEffect<AccountDeleteResult> { result ->
        if (result.count > 0) actionsId = null
        selection = result.failed.takeIf { it.isNotEmpty() }
        snackbar.currentSnackbarData?.dismiss()
        scope.launch {
            val message = if (result.failed.isEmpty()) language.text(Res.string.deleted_account_count, result.count)
            else language.text(Res.string.account_delete_partial, result.count, result.failed.size)
            snackbar.showSnackbar(message)
        }
    }

    fun switchAccount(account: Account) {
        val userId = account.userId
        val signingIn = currentId == null
        val nickname = nicknames?.get(accountNicknameKey(userId, account.isDemo))
        snackbar.currentSnackbarData?.dismiss()
        viewModel.switchAccount(userId) { failure ->
            scope.launch {
                if (failure != null) {
                    val message = failure.loginMessageResource?.let { language.text(it) }
                        ?: failure.message ?: language.text(Res.string.account_operation_failed)
                    snackbar.showSnackbar(message)
                    return@launch
                }
                val message = if (signingIn) {
                    language.text(Res.string.account_signed_in, userId)
                } else if (nickname.isNullOrBlank() || nickname == userId) {
                    language.text(Res.string.account_switched, userId)
                } else {
                    language.text(Res.string.named_account_switched, nickname, userId)
                }
                snackbar.showSnackbar(message)
            }
        }
    }

    actionsId?.let { id ->
        val account = accountsById[id]
        if (id == currentId || account != null) {
            AccountActionsSheet(
                userId = id,
                account = account,
                nickname = nicknames?.get(accountNicknameKey(id, isDemo)).orEmpty(),
                currentId = currentId,
                snackbar = snackbar,
                onDismiss = { actionsId = null },
                onSwitch = {
                    actionsId = null
                    if (account != null) switchAccount(account)
                },
                // 编辑和确认弹窗覆盖在账号弹窗上，取消时保留选中的账号和滚动位置。
                onNavigate = { route ->
                    if (backStack.lastOrNull() == AccountRoute) backStack.add(route)
                },
            )
        }
    }

    Scaffold(
        snackbarHost = { if (actionsId == null) SnackbarHost(snackbar) },
        topBar = {
            PomTopAppBar(
                title = {
                    Text(
                        if (selecting) stringResource(Res.string.selected_count, selected.size.toString())
                        else stringResource(Res.string.account_management),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = { BackIconButton(onClick = ::goBack) },
                actions = {
                    if (selecting) {
                        TextButton(onClick = { selection = if (allSelected) emptyList() else eligible.toList() }) {
                            Text(stringResource(if (allSelected) Res.string.audit_batch_deselect_all else Res.string.audit_batch_select_all))
                        }
                    } else if (single && profile != null) {
                        IconButton(
                            enabled = !operating,
                            onClick = { backStack.add(AccountConfirmRoute(profile.userId, profile.isDemo)) },
                        ) {
                            Icon(Icons.Outlined.DeleteOutline, stringResource(Res.string.delete_account))
                        }
                    } else if (eligible.isNotEmpty()) {
                        IconButton(
                            enabled = !operating,
                            onClick = { selection = emptyList() },
                            colors = IconButtonDefaults.iconButtonColors(disabledContentColor = LocalContentColor.current),
                        ) {
                            Icon(Icons.Rounded.Checklist, contentDescription = stringResource(Res.string.account_select))
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            if (!signedOutWithoutAccounts) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.End,
                ) {
                    if (!single) BackToTopButton(listState)
                    if (!selecting) SmallFloatingActionButton(onClick = { if (!operating) addAccount() }) {
                        Icon(Icons.Rounded.Add, contentDescription = stringResource(Res.string.add_account))
                    }
                }
            }
        },
        bottomBar = {
            if (selecting) {
                Surface(shadowElevation = 3.dp) {
                    Box(
                        modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp, 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        FilledTonalButton(
                            onClick = { backStack.add(AccountBatchDeleteRoute(selected.toList(), isDemo)) },
                            enabled = !operating && selected.isNotEmpty(),
                            modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth().heightIn(min = 50.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                disabledContainerColor = if (operating) MaterialTheme.colorScheme.errorContainer else Color.Unspecified,
                                disabledContentColor = if (operating) MaterialTheme.colorScheme.onErrorContainer else Color.Unspecified,
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            ),
                        ) {
                            Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(Res.string.delete))
                        }
                    }
                }
            }
        },
    ) { padding ->
        val viewport = if (selecting) padding else padding.withoutBottom()
        val scrollBottomInset = if (selecting) 0.dp else padding.calculateBottomPadding()
        BoxWithConstraints(
            Modifier.fillMaxSize().padding(viewport).consumeWindowInsets(padding).clipToBounds(),
            contentAlignment = Alignment.TopCenter,
        ) {
            if (signedOutWithoutAccounts) {
                SignedOutContent(bottomInset = scrollBottomInset, onLogin = addAccount)
                return@BoxWithConstraints
            }
            // 等首份昵称数据就绪再排版，避免先显示学号再把整列卡片推下去。
            if (nicknames == null) return@BoxWithConstraints
            val gutter = maxWidth.scaleBetween(320.dp, 400.dp, 12.dp, 20.dp)
            val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            val available = maxWidth.coerceAtMost(1000.dp) - gutter * 2
            val twoColumns = others.size > 1 && available >= 320.dp * fontScale * 2 + 12.dp
            val expansion by rememberProfileExpansion(single)
            // 先淡出编辑项再移动退出按钮，避免两者交叠。列表跟随资料区收起，不再做第二次位移动画。
            val fraction = (expansion / .78f).coerceIn(0f, 1f)
            val editorAlpha = ((expansion - .78f) / .22f).coerceIn(0f, 1f)
            val viewportHeight = maxHeight - scrollBottomInset
            val split = splitAccountProfile(maxWidth - gutter * 2, viewportHeight, fontScale)
            val room = accountProfileRoom(maxWidth, viewportHeight)
            val wide = split && viewportHeight >= 480.dp && currentId != null && profile?.isActive == true
            val contentWidth = when {
                twoColumns -> 1000.dp
                split -> lerp(640.dp, if (wide) 1160.dp else 880.dp, fraction)
                else -> 640.dp
            }
            val sidePadding = gutter + (maxWidth - contentWidth).coerceAtLeast(0.dp) / 2
            val cardWidth = if (twoColumns) (available - 12.dp) / 2 else maxWidth.coerceAtMost(contentWidth) - gutter * 2
            // 单栏给加号留出底部区域，双栏给它留出侧边区域，滚动时也不会遮住操作。
            val bottomReserve = if (split) 0.dp else (scrollBottomInset + 72.dp) * fraction
            val endPadding = if (split) lerp(sidePadding, sidePadding.coerceAtLeast(76.dp), fraction) else sidePadding
            AccountGrid(
                state = listState,
                modifier = Modifier.padding(bottom = bottomReserve),
                twoColumns = twoColumns,
                padding = PaddingValues(
                    start = sidePadding,
                    end = endPadding,
                    bottom = if (selecting) 16.dp else lerp(scrollBottomInset + 88.dp, if (split) scrollBottomInset + 8.dp else 8.dp, fraction),
                ),
                profile = {
                    AccountProfile(
                        single = single,
                        expansion = fraction,
                        editorAlpha = editorAlpha,
                        split = split,
                        wide = wide,
                        room = room,
                        viewportHeight = viewportHeight,
                        snackbar = snackbar,
                        onNavigate = { route ->
                            if (single && !operating && backStack.lastOrNull() == AccountRoute) backStack.add(route)
                        },
                        onActions = { actionsId = profileId },
                        userId = profileId,
                        selecting = selecting,
                        selected = profileId in selected,
                        onToggle = if (profileId in eligible) ({ toggle(profileId) }) else null,
                        account = profile,
                        signedIn = currentId != null,
                        onSessionAction = {
                            if (currentId != null) backStack.add(AccountConfirmRoute())
                            else if (profile != null) switchAccount(profile)
                        },
                        nickname = nicknames[accountNicknameKey(profileId, profile?.isDemo == true)],
                        operating = operating,
                    )
                },
            ) {
                items(others, key = { it.key }, contentType = { "account" }) { slot ->
                    val account = accountsById.getValue(slot.userId)
                    SavedAccountRow(
                        compact = cardWidth < 280.dp * fontScale,
                        account = account,
                        nickname = nicknames[accountNicknameKey(account.userId, account.isDemo)],
                        switching = pendingId == account.userId && switchingId == account.userId,
                        operating = operating,
                        selected = if (selecting) account.userId in selected else null,
                        onToggle = if (account.userId in eligible) ({ toggle(account.userId) }) else null,
                        onSwitch = { switchAccount(account) },
                        onActions = { actionsId = account.userId },
                        signedIn = currentId != null,
                        modifier = Modifier.animateItem(
                            fadeInSpec = motion.fastEffectsSpec(),
                            placementSpec = if (fraction > 0f) null else motion.defaultSpatialSpec(),
                            fadeOutSpec = motion.fastEffectsSpec(),
                        ).graphicsLayer { alpha = (1f - expansion * 1.8f).coerceIn(0f, 1f) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SignedOutContent(bottomInset: Dp, onLogin: () -> Unit) {
    EmptyContent(
        contentPadding = PaddingValues(bottom = bottomInset),
        message = stringResource(Res.string.account_signed_out),
        description = stringResource(Res.string.account_sign_in_hint),
    ) {
        Button(onClick = onLogin) { Text(stringResource(Res.string.login)) }
    }
}

private val AccountCardShape = RoundedCornerShape(20.dp)

@Composable
private fun AccountProfile(
    single: Boolean,
    expansion: Float,
    editorAlpha: Float,
    split: Boolean,
    wide: Boolean,
    room: Float,
    viewportHeight: Dp,
    snackbar: SnackbarHostState,
    onNavigate: (NavKey) -> Unit,
    onActions: () -> Unit,
    userId: String,
    account: Account?,
    selecting: Boolean,
    selected: Boolean,
    onToggle: (() -> Unit)?,
    signedIn: Boolean,
    onSessionAction: () -> Unit,
    nickname: String?,
    operating: Boolean,
) {
    val avatar by rememberLocalAvatar()
    val title = nickname?.takeIf(String::isNotBlank) ?: userId
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        if (pressed) .94f else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "Profile press",
    )
    val colors = MaterialTheme.colorScheme
    val status = stringResource(
        when {
            signedIn -> Res.string.current_account
            account?.isLastUsed == true -> Res.string.last_signed_in_account
            else -> Res.string.saved_account
        }
    )
    val editor = if (single || expansion > 0f) rememberAvatarEditor(snackbar, successHost = snackbar) else null
    val editNickname = account?.let {
        { onNavigate(AccountNicknameRoute(userId, it.isDemo, nickname.orEmpty())) }
    }
    val regularSize = viewportHeight.scaleBetween(320.dp, 700.dp, 100.dp, 132.dp)
    val portraitSize = lerp(92.dp, lerp(regularSize, if (wide) 208.dp else 192.dp, room), expansion)
    val personalActions: @Composable () -> Unit = {
        if (editor != null) AvatarEditButtons(editor, avatar != null, editNickname, minHeight = lerp(50.dp, 62.dp, room))
    }
    val profileModifier = if (single) Modifier else Modifier.clickable(
        interactionSource = interactions,
        indication = null,
        enabled = !operating && !selecting,
        role = Role.Button,
        onClickLabel = stringResource(Res.string.otp_account_actions, title),
        onClick = onActions,
    )
    AccountProfileLayout(
        expansion, split, viewportHeight,
        editorAlpha = editorAlpha,
        room = room,
        personalActions = if (wide) personalActions else null,
        identity = {
            Column(
                modifier = Modifier.fillMaxWidth().then(profileModifier).semantics { stateDescription = status },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(portraitSize).graphicsLayer { scaleX = pressScale; scaleY = pressScale }) {
                        val pick = if (single && editor != null) {
                            Modifier.avatarClick(!operating && !editor.saving, editor.pick)
                        } else Modifier
                        AvatarPortrait(avatar, Modifier.fillMaxSize().then(pick))
                        if (!single && !selecting) Icon(
                            Icons.Rounded.Edit, null,
                            Modifier.align(Alignment.BottomEnd).size(26.dp)
                                .graphicsLayer { alpha = 1f - expansion }
                                .background(colors.surface, CircleShape).padding(2.dp)
                                .background(colors.primary, CircleShape).padding(5.dp),
                            tint = colors.onPrimary,
                        )
                    }
                    if (selecting && onToggle != null) Checkbox(
                        checked = selected,
                        onCheckedChange = { onToggle() },
                        modifier = Modifier.align(Alignment.CenterEnd).size(48.dp).semantics { contentDescription = title },
                    )
                }
                Spacer(Modifier.height(lerp(10.dp, lerp(16.dp, 28.dp, room), expansion)))
                val edit = if (single && editNickname != null) Modifier.clickable(
                    enabled = !operating, role = Role.Button,
                    onClickLabel = stringResource(Res.string.edit_nickname), onClick = editNickname,
                ) else Modifier
                Column(edit, horizontalAlignment = Alignment.CenterHorizontally) {
                    AccountSwap(userId, title, up = true, modifier = Modifier.semantics { heading() }) { name ->
                        Text(
                            name, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center,
                            maxLines = if (name == userId) 2 else 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    AccountSwap(userId, userId.takeIf { title != it }, up = true) { id ->
                        if (id != null) Text(
                            id, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center, color = colors.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        editor = {
            if (!wide) personalActions()
            if (signedIn && account?.isActive == true) {
                if (!wide) {
                    val gap = if (viewportHeight < 400.dp) 12.dp else lerp(20.dp, 40.dp, room)
                    Spacer(Modifier.height(gap))
                }
                AccountPasswordActions(account, onNavigate, room)
            }
        },
        sessionAction = {
            val modifier = Modifier.fillMaxWidth().heightIn(min = lerp(40.dp, lerp(52.dp, 64.dp, room), expansion))
            if (signedIn) {
                AccountLogoutButton(onClick = onSessionAction, enabled = !operating && !selecting, modifier = modifier)
            } else if (account != null) {
                Button(onClick = onSessionAction, enabled = !operating && !selecting, modifier = modifier) {
                    Text(
                        stringResource(if (operating) Res.string.processing else Res.string.login),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        },
    )
}

@Composable
internal fun LoginTarget.serviceLabel(): String = stringResource(
    when (this) {
        LoginTarget.Both -> Res.string.academic_and_second_classroom
        LoginTarget.Academic -> Res.string.academic_affairs_system
        LoginTarget.SecondClassroom -> Res.string.extracurricular
    }
)

// 只滚动发生变化的内容，头像、卡片底色和切换按钮保持原位。两端使用相同的位移曲线。
@Composable
internal fun <T> AccountSwap(
    userId: String,
    value: T,
    up: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable (T) -> Unit,
) {
    val direction = if (up) AnimatedContentTransitionScope.SlideDirection.Up
        else AnimatedContentTransitionScope.SlideDirection.Down
    AnimatedContent(
        // 学号决定是否切换，同一账号的昵称和服务变化直接更新。
        targetState = userId to value,
        contentKey = { it.first },
        modifier = modifier.clipToBounds(),
        contentAlignment = if (up) Alignment.Center else Alignment.CenterStart,
        transitionSpec = {
            (slideIntoContainer(direction, tween(220)) togetherWith slideOutOfContainer(direction, tween(220)))
                .using(SizeTransform { _, _ -> tween(220) })
        },
        label = "Account swap",
    ) { content(it.second) }
}

private data class AccountRowText(val userId: String, val title: String, val target: LoginTarget)

@Composable
private fun SavedAccountRow(
    account: Account,
    compact: Boolean,
    nickname: String?,
    switching: Boolean,
    operating: Boolean,
    selected: Boolean?,
    onToggle: (() -> Unit)?,
    onSwitch: () -> Unit,
    onActions: () -> Unit,
    signedIn: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val title = nickname?.takeIf(String::isNotBlank) ?: account.userId
    val background by animateColorAsState(
        if (selected == true) colors.secondaryContainer else colors.surfaceContainer,
        MaterialTheme.motionScheme.defaultEffectsSpec(), label = "Account selection",
    )
    val interaction = if (selected != null) {
        Modifier.toggleable(
            value = selected, enabled = !operating && onToggle != null, role = Role.Checkbox,
            onValueChange = { onToggle?.invoke() },
        )
    } else {
        Modifier.combinedClickable(
            enabled = !operating,
            role = Role.Button,
            onClickLabel = stringResource(Res.string.otp_account_actions, title),
            onLongClickLabel = stringResource(Res.string.account_select),
            onLongClick = onToggle,
            onClick = onActions,
        )
    }
    Row(
        modifier = modifier.fillMaxWidth().clip(AccountCardShape).drawBehind { drawRect(background) }.then(interaction)
            .padding(
                start = if (selected == null) 14.dp else 6.dp,
                end = if (selected == null) 6.dp else 14.dp,
                top = 12.dp, bottom = 12.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 复选框复用切换按钮的宽度，避免多选时文字重新换行、卡片高度变化。
        if (selected != null) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Checkbox(checked = selected, onCheckedChange = null)
            }
        }
        AccountSwap(
            account.userId,
            AccountRowText(account.userId, title, account.target),
            up = false,
            modifier = Modifier.weight(1f),
        ) { item ->
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (!compact) Surface(shape = CircleShape, color = colors.surfaceContainerHigh) {
                    Icon(
                        when (item.target) {
                            LoginTarget.Both -> Icons.Rounded.PersonOutline
                            LoginTarget.Academic -> Icons.Rounded.School
                            LoginTarget.SecondClassroom -> Icons.Rounded.Groups
                        },
                        null,
                        Modifier.size(40.dp).padding(10.dp),
                        tint = colors.onSurfaceVariant,
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(item.title, style = MaterialTheme.typography.titleMedium)
                    if (item.title != item.userId) {
                        Text(item.userId, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    }
                    Text(item.target.serviceLabel(), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
        }
        if (switching) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                PomLoadingIndicator(size = InlineLoadingIndicatorSize)
            }
        } else if (selected == null) {
            IconButton(onClick = onSwitch, enabled = !operating) {
                Icon(
                    Icons.Rounded.SwapHoriz,
                    contentDescription = stringResource(if (signedIn) Res.string.switch_account else Res.string.login),
                )
            }
        }
    }
}

@Composable
private fun AccountConfirmDialog(
    route: AccountConfirmRoute,
    viewModel: AccountViewModel = koinViewModel()
) {
    val language = LocalAppLanguage.current
    val backStack = LocalBackStack.current
    val results = LocalResultEventBus.current
    var operating by remember { mutableStateOf(false) }
    val snackbar = LocalSnackbarHostState.current
    val scope = LocalAppCoroutineScope.current ?: rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!operating) backStack.removeLastOrNull() },
        properties = DialogProperties(
            dismissOnBackPress = !operating,
            dismissOnClickOutside = !operating
        ),
        title = {
            Text(
                if (route.userId == null) stringResource(Res.string.logout) else stringResource(
                    Res.string.delete_account
                )
            )
        },
        text = {
            Column {
                Text(
                    if (route.userId == null) stringResource(Res.string.confirm_logout)
                    else stringResource(Res.string.confirm_delete_account, route.userId)
                )
            }
        },
        confirmButton = {
            val confirmColors = if (route.userId == null) {
                ButtonDefaults.textButtonColors()
            } else {
                ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
            }
            TextButton(enabled = !operating, colors = confirmColors, onClick = {
                operating = true
                val onResult: (Throwable?) -> Unit = { failure ->
                    operating = false
                    if (failure == null && route.userId != null) {
                        results.sendResult(AccountDeleteResult(count = 1, failed = emptyList()))
                    }
                    backStack.removeLastOrNull()
                    if (failure != null) scope.launch {
                        if (failure is AccountFallbackFailed) {
                            snackbar.showSnackbar(language.text(Res.string.account_removed_switch_failed))
                            return@launch
                        }
                        val action =
                            if (route.userId == null) language.text(Res.string.logout_failed) else language.text(
                                Res.string.delete_failed
                            )
                        val detail = failure.loginMessageResource?.let { language.text(it) }
                            ?: failure.message ?: language.text(Res.string.please_retry)
                        snackbar.showSnackbar("$action：$detail")
                    }
                }
                if (route.userId == null) viewModel.logout(onResult) else viewModel.deleteAccount(
                    route.userId,
                    route.isDemo,
                    onResult
                )
            }) {
                Text(
                    if (operating) stringResource(Res.string.processing) else if (route.userId == null) stringResource(
                        Res.string.logout
                    ) else stringResource(Res.string.delete)
                )
            }
        },
        dismissButton = {
            TextButton(
                enabled = !operating,
                onClick = { backStack.removeLastOrNull() }) { Text(stringResource(Res.string.cancel)) }
        })
}
