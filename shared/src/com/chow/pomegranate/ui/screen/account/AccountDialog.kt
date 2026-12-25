package com.chow.pomegranate.ui.screen.account

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.DialogProperties
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.result.LocalResultEventBus
import androidx.navigation3.runtime.result.ResultEffect
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import coil3.compose.AsyncImage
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
import com.chow.pomegranate.data.local.PreferenceKeys
import com.chow.pomegranate.repository.AccountNicknameRepository
import com.chow.pomegranate.repository.AppPreferenceRepository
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
import com.chow.pomegranate.ui.screen.main.me.AvatarActionsRoute
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import kotlin.math.sqrt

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
    entry<AccountNicknameRoute>(metadata = BottomSheetSceneStrategy.bottomSheet()) {
        AccountNicknameSheet(
            it
        )
    }
}

@Composable
private fun AccountScreen(viewModel: AccountViewModel = koinViewModel()) {
    val backStack = LocalBackStack.current
    val session = koinInject<SessionManager>()
    val accounts by session.accounts.collectAsState()
    val nicknameRepository = koinInject<AccountNicknameRepository>()
    val nicknames by nicknameRepository.names.collectAsState(initial = emptyMap())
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
    val hasBottomBar = selecting || currentId != null
    val listState = rememberAccountGridState(currentId)
    val motion = MaterialTheme.motionScheme
    val addAccount: () -> Unit = { backStack.add(LoginRoute) }
    val defaultPinnedHeight = with(LocalDensity.current) { MinProfileHeight.roundToPx() }
    var pinnedHeight by remember(profileId, defaultPinnedHeight) {
        mutableIntStateOf(if (profileId == null) 0 else defaultPinnedHeight)
    }
    var expandedHeight by remember(profileId != null) { mutableIntStateOf(0) }
    val collapseRange = (expandedHeight - pinnedHeight).coerceAtLeast(0)
    val flingBehavior = rememberAccountFlingBehavior(listState, collapseRange)
    val profileProgress = rememberProfileProgress(listState, collapseRange)
    val showAddAction by remember(listState, pinnedHeight) {
        derivedStateOf {
            val layout = listState.layoutInfo
            val row = layout.visibleItemsInfo.firstOrNull { it.key == "actions" }
            layout.totalItemsCount > 0 && (row == null || row.offset.y < pinnedHeight ||
                row.offset.y + row.size.height > layout.viewportEndOffset)
        }
    }
    val profilePosition = remember { Animatable(1f) }
    val profileAlpha = remember { Animatable(1f) }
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
    ResultEffect<AccountDeleteResult> { result ->
        selection = result.failed.takeIf { it.isNotEmpty() }
        snackbar.currentSnackbarData?.dismiss()
        scope.launch {
            val message = if (result.failed.isEmpty()) language.text(Res.string.deleted_account_count, result.count)
            else language.text(Res.string.account_delete_partial, result.count, result.failed.size)
            snackbar.showSnackbar(message)
        }
    }

    fun editNickname(account: Account) {
        val nickname = nicknames[accountNicknameKey(account.userId, account.isDemo)]
        backStack.add(AccountNicknameRoute(account.userId, account.isDemo, nickname.orEmpty()))
    }

    fun switchAccount(account: Account) {
        val userId = account.userId
        val signingIn = currentId == null
        val nickname = nicknames[accountNicknameKey(userId, account.isDemo)]
        snackbar.currentSnackbarData?.dismiss()
        viewModel.switchAccount(userId) { failure ->
            scope.launch {
                if (failure != null) {
                    val message = failure.loginMessageResource?.let { language.text(it) }
                        ?: failure.message ?: language.text(Res.string.account_operation_failed)
                    snackbar.showSnackbar(message)
                    return@launch
                }
                launch {
                    val message = if (signingIn) {
                        language.text(Res.string.account_signed_in, userId)
                    } else if (nickname.isNullOrBlank() || nickname == userId) {
                        language.text(Res.string.account_switched, userId)
                    } else {
                        language.text(Res.string.named_account_switched, nickname, userId)
                    }
                    snackbar.showSnackbar(message)
                }
                // 保持网格的滚动锚点，吸顶背景不参与淡入，避免露出下方卡片。
                profilePosition.snapTo(0f)
                profileAlpha.snapTo(0.2f)
                launch { profilePosition.animateTo(1f, motion.defaultSpatialSpec()) }
                launch { profileAlpha.animateTo(1f, motion.defaultEffectsSpec()) }
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            PomTopAppBar(
                shadowElevation = 0.dp,
                modifier = Modifier.graphicsLayer {
                    shadowElevation = ToolbarShadowElevation.toPx() * (1f - profileShadowFraction(profileProgress.value))
                },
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
                    } else if (eligible.isNotEmpty()) {
                        IconButton(enabled = !operating, onClick = { selection = emptyList() }) {
                            Icon(Icons.Rounded.Checklist, contentDescription = stringResource(Res.string.account_select))
                        }
                    }
                    AnimatedVisibility(
                        visible = !selecting && !signedOutWithoutAccounts && showAddAction,
                        enter = fadeIn(motion.fastEffectsSpec()),
                        exit = fadeOut(motion.fastEffectsSpec()),
                    ) {
                        AddAccountAction(enabled = !operating, onClick = addAccount)
                    }
                },
            )
        },
        floatingActionButton = { if (!signedOutWithoutAccounts) BackToTopButton(listState) },
        bottomBar = {
            if (hasBottomBar) {
                Surface(shadowElevation = 3.dp) {
                    Box(
                        modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp, 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        FilledTonalButton(
                            onClick = {
                                if (selecting) backStack.add(AccountBatchDeleteRoute(selected.toList(), isDemo))
                                else backStack.add(AccountConfirmRoute())
                            },
                            enabled = !operating && (!selecting || selected.isNotEmpty()),
                            modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth().heightIn(min = 50.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            ),
                        ) {
                            Icon(if (selecting) Icons.Outlined.DeleteOutline else Icons.AutoMirrored.Outlined.Logout, null, Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(if (selecting) Res.string.delete else Res.string.logout))
                        }
                    }
                }
            }
        },
    ) { padding ->
        val viewport = if (hasBottomBar) padding else padding.withoutBottom()
        val scrollBottomInset = if (hasBottomBar) 0.dp else padding.calculateBottomPadding()
        BoxWithConstraints(
            Modifier.fillMaxSize().padding(viewport).consumeWindowInsets(padding).clipToBounds(),
            contentAlignment = Alignment.TopCenter,
        ) {
            if (signedOutWithoutAccounts) {
                SignedOutContent(bottomInset = scrollBottomInset, onLogin = addAccount)
                return@BoxWithConstraints
            }
            val gutter = maxWidth.scaleBetween(320.dp, 400.dp, 12.dp, 20.dp)
            val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            val available = maxWidth.coerceAtMost(1000.dp) - gutter * 2
            val twoColumns = others.size > 1 && available >= 320.dp * fontScale * 2 + 12.dp
            val contentWidth = if (twoColumns) 1000.dp else 640.dp
            val sidePadding = gutter + (maxWidth - contentWidth).coerceAtLeast(0.dp) / 2
            val cardWidth = if (twoColumns) (available - 12.dp) / 2 else maxWidth.coerceAtMost(contentWidth) - gutter * 2
            AccountProfile(
                sidePadding = sidePadding,
                identityModifier = Modifier.graphicsLayer {
                    val remaining = 1f - profilePosition.value
                    alpha = profileAlpha.value
                    translationY = 6.dp.toPx() * remaining
                    scaleX = 1f - 0.04f * remaining
                    scaleY = scaleX
                },
                listState = listState,
                flingBehavior = flingBehavior,
                collapseRange = collapseRange,
                onMeasured = { expanded, collapsed ->
                    expandedHeight = expanded
                    pinnedHeight = collapsed
                },
                profileProgress = profileProgress,
                onEditAvatar = { backStack.add(AvatarActionsRoute) },
                userId = profileId,
                selecting = selecting,
                selected = profileId in selected,
                onToggle = if (profileId in eligible) ({ toggle(profileId) }) else null,
                account = profile,
                onLogin = if (currentId == null && profile != null) ({ switchAccount(profile) }) else null,
                nickname = nicknames[accountNicknameKey(profileId, profile?.isDemo == true)],
                operating = operating,
                onEditNickname = { profile?.let(::editNickname) },
                onDelete = { backStack.add(AccountConfirmRoute(profileId, profile?.isDemo == true)) },
            )
            LazyVerticalGrid(
                columns = GridCells.Fixed(if (twoColumns) 2 else 1),
                modifier = Modifier.fillMaxSize().clipToBounds(),
                state = listState,
                flingBehavior = flingBehavior,
                contentPadding = PaddingValues(
                    start = sidePadding,
                    end = sidePadding,
                    bottom = accountBottomPadding(listState, collapseRange) + scrollBottomInset,
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                // 网格只保留展开时的滚动距离，边界拉伸不会作用到资料区。
                item(key = "current", span = { GridItemSpan(maxLineSpan) }, contentType = "profileSpace") {
                    Spacer(Modifier.layout { _, constraints ->
                        layout(constraints.maxWidth, expandedHeight) {}
                    })
                }
                item(key = "actions", contentType = "add", span = { GridItemSpan(maxLineSpan) }) {
                    AddAccountRow(enabled = !operating && !selecting, onClick = addAccount)
                }
                items(others, key = { it.key }, contentType = { "account" }) { slot ->
                    AnimatedContent(
                        targetState = accountsById.getValue(slot.userId),
                        contentKey = { accountNicknameKey(it.userId, it.isDemo) },
                        modifier = Modifier.animateItem(
                            fadeInSpec = motion.fastEffectsSpec(),
                            placementSpec = motion.defaultSpatialSpec(),
                            fadeOutSpec = motion.fastEffectsSpec(),
                        ),
                        transitionSpec = {
                            val enter = slideInVertically(motion.defaultSpatialSpec()) { -it / 3 } +
                                fadeIn(motion.defaultEffectsSpec())
                            val exit = scaleOut(motion.fastSpatialSpec(), targetScale = 0.92f) +
                                fadeOut(motion.fastEffectsSpec())
                            (enter togetherWith exit).using(
                                SizeTransform { _, _ -> motion.defaultSpatialSpec() },
                            )
                        },
                        label = "Account swap",
                    ) { account ->
                        SavedAccountRow(
                            compact = cardWidth < 280.dp * fontScale,
                            account = account,
                            nickname = nicknames[accountNicknameKey(account.userId, account.isDemo)],
                            switching = switchingId == account.userId,
                            operating = operating || account.userId != slot.userId,
                            selected = if (selecting) account.userId in selected else null,
                            onToggle = if (account.userId in eligible) ({ toggle(account.userId) }) else null,
                            onSwitch = { switchAccount(account) },
                            onEditNickname = { editNickname(account) },
                            onDelete = { backStack.add(AccountConfirmRoute(account.userId, account.isDemo)) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SignedOutContent(bottomInset: Dp, onLogin: () -> Unit) {
    Column(
        modifier = Modifier.widthIn(max = 420.dp).fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = bottomInset).padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Image(
            painter = painterResource(Res.drawable.ic_logo),
            contentDescription = null,
            modifier = Modifier.size(96.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(Res.string.account_signed_out),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(Res.string.account_sign_in_hint),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onLogin,
            modifier = Modifier.widthIn(max = 280.dp).fillMaxWidth().heightIn(min = 50.dp),
        ) {
            Text(stringResource(Res.string.login))
        }
    }
}

private val AccountCardShape = RoundedCornerShape(20.dp)
private val MinProfileHeight = 64.dp
private val ProfileAvatarSize = 84.dp
private val CameraBadgeSize = 20.dp
// 徽标圆心落在头像右下方 45° 的圆弧上。
private val CameraBadgeInset = (ProfileAvatarSize * (1f - 1f / sqrt(2f)) - CameraBadgeSize) / 2

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddAccountAction(enabled: Boolean, onClick: () -> Unit) {
    val label = stringResource(Res.string.add_account)
    PomTooltipBox(tooltip = { PlainTooltip { Text(label) } }) {
        IconButton(onClick = onClick, enabled = enabled) {
            Icon(Icons.Rounded.PersonAdd, contentDescription = label)
        }
    }
}

@Composable
private fun AddAccountRow(enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().clip(AccountCardShape)
            .background(colors.primaryContainer.copy(alpha = 0.65f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 68.dp).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Surface(shape = CircleShape, color = colors.primaryContainer) {
            Icon(Icons.Rounded.Add, null, Modifier.size(40.dp).padding(8.dp))
        }
        Text(stringResource(Res.string.add_account), style = MaterialTheme.typography.titleMedium, color = colors.primary)
    }
}

@Composable
private fun AccountProfile(
    sidePadding: Dp,
    listState: LazyGridState,
    flingBehavior: FlingBehavior,
    collapseRange: Int,
    onMeasured: (Int, Int) -> Unit,
    profileProgress: State<Float>,
    onEditAvatar: () -> Unit,
    userId: String,
    account: Account?,
    selecting: Boolean,
    selected: Boolean,
    onToggle: (() -> Unit)?,
    onLogin: (() -> Unit)?,
    nickname: String?,
    operating: Boolean,
    onEditNickname: () -> Unit,
    onDelete: () -> Unit,
    identityModifier: Modifier,
) {
    val preferences = koinInject<AppPreferenceRepository>()
    val avatar by remember(preferences) {
        preferences.observe(PreferenceKeys.LOCAL_AVATAR_URI)
    }.collectAsState(initial = null)
    val logo = painterResource(Res.drawable.ic_logo)
    val title = nickname?.takeIf(String::isNotBlank) ?: userId
    val colors = MaterialTheme.colorScheme
    // 整个触摸区域随背景上移，内部内容抵消位移后再按收起进度排布。
    // 这样吸顶后下方的卡片仍能直接接收点击和滚动。
    fun scrollOffset() = listState.profileOffset(collapseRange)
    Layout(
        modifier = Modifier.fillMaxWidth().zIndex(1f)
            .wrapContentHeight(Alignment.Top, unbounded = true)
            .offset { IntOffset(0, -scrollOffset()) }
            .graphicsLayer {
                shadowElevation = ToolbarShadowElevation.toPx() * profileShadowFraction(profileProgress.value)
            }
            .background(colors.surface)
            .scrollable(listState, Orientation.Vertical, reverseDirection = true, flingBehavior = flingBehavior)
            .padding(horizontal = sidePadding)
            .offset { IntOffset(0, scrollOffset()) },
        content = {
            Box(
                modifier = identityModifier.size(ProfileAvatarSize)
                    .clickable(enabled = !operating && !selecting, role = Role.Button, onClick = onEditAvatar),
            ) {
                AsyncImage(
                    model = avatar,
                    contentDescription = stringResource(Res.string.change_avatar),
                    fallback = logo,
                    error = logo,
                    placeholder = logo,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().clip(CircleShape),
                )
                Surface(
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = CameraBadgeInset, bottom = CameraBadgeInset),
                    shape = CircleShape,
                    color = colors.primary,
                ) {
                    Icon(Icons.Rounded.PhotoCamera, null, Modifier.size(CameraBadgeSize).padding(3.dp))
                }
            }
            Row(
                modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val label = when {
                    onLogin == null -> Res.string.current_account
                    account?.isLastUsed == true -> Res.string.last_signed_in_account
                    else -> Res.string.saved_account
                }
                Icon(
                    if (onLogin == null) Icons.Rounded.CheckCircle else Icons.Rounded.PersonOutline,
                    null, Modifier.size(16.dp), tint = colors.primary,
                )
                Text(stringResource(label), style = MaterialTheme.typography.labelLarge, color = colors.primary)
            }
            Text(
                title,
                style = MaterialTheme.typography.headlineSmall,
                maxLines = if (title == userId) 2 else 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = identityModifier.semantics { heading() },
            )
            Box(identityModifier) {
                if (title != userId) {
                    Text(userId, style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
                }
            }
            Box(identityModifier) {
                if (onLogin != null) {
                    Button(
                        onClick = onLogin,
                        enabled = !operating && !selecting,
                        modifier = Modifier.padding(top = 10.dp).widthIn(min = 144.dp),
                    ) {
                        Text(stringResource(if (operating) Res.string.processing else Res.string.login))
                    }
                } else if (account != null) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (account.target.academic) ServiceLabel(stringResource(Res.string.academic_affairs_system))
                        if (account.target.secondClassroom) ServiceLabel(stringResource(Res.string.extracurricular))
                    }
                }
            }
            Box {
                if (selecting && onToggle != null) {
                    Checkbox(
                        checked = selected,
                        onCheckedChange = { onToggle() },
                        modifier = Modifier.size(48.dp).semantics { contentDescription = title },
                    )
                } else if (account != null) {
                    AccountActions(account, title, operating || selecting, onEditNickname, onDelete)
                }
            }
        },
    ) { children, constraints ->
        val width = constraints.maxWidth
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val avatarIcon = children[0].measure(loose)
        val label = children[1].measure(loose)
        val services = children[4].measure(loose)
        val actions = children[5].measure(loose)
        val smallSize = 48.dp.roundToPx()
        val titleStart = smallSize + 12.dp.roundToPx()
        val compactScale = 0.78f
        val textWidth = ((width - titleStart - actions.width) / compactScale).toInt().coerceIn(0, width)
        val name = children[2].measure(loose.copy(maxWidth = textWidth))
        val studentId = children[3].measure(loose.copy(maxWidth = textWidth))
        val textHeight = name.height + studentId.height
        val expandedTitleTop = 20.dp.roundToPx() + avatarIcon.height + label.height
        val expanded = expandedTitleTop + textHeight + services.height + 11.dp.roundToPx()
        val compactTextHeight = (textHeight * compactScale).toInt()
        val collapsed = maxOf(MinProfileHeight.roundToPx(), compactTextHeight + 16.dp.roundToPx())
        val range = (expanded - collapsed).coerceAtLeast(0)
        onMeasured(expanded, collapsed)
        layout(width, expanded) {
            val progress = profileProgress.value
            val visualOffset = (range * progress).toInt()
            // 头像先移向起始边，再让账号信息靠左，避免中途遮住学号。
            val avatarSize = lerp(avatarIcon.width, smallSize, progress)
            val avatarTop = lerp(20.dp.roundToPx(), (collapsed - smallSize) / 2, progress)
            val avatarLeft = lerp((width - avatarIcon.width) / 2, 0, profileTransition(progress, 0f, 0.78f))
            avatarIcon.placeRelativeWithLayer(
                avatarLeft + (avatarSize - avatarIcon.width) / 2,
                avatarTop + (avatarSize - avatarIcon.height) / 2,
            ) {
                scaleX = avatarSize.toFloat() / avatarIcon.width
                scaleY = scaleX
            }
            if (progress < 0.3f) {
                label.placeRelativeWithLayer((width - label.width) / 2, expandedTitleTop - label.height - visualOffset) {
                    alpha = 1f - profileTransition(progress, 0f, 0.3f)
                }
            }
            if (progress < 0.25f) {
                services.placeRelativeWithLayer((width - services.width) / 2, expanded - visualOffset - services.height - 11.dp.roundToPx()) {
                    alpha = 1f - profileTransition(progress, 0f, 0.25f)
                }
            }
            val scale = lerp(1f, compactScale, progress)
            val align = profileTransition(progress, 0.2f, 1f)
            val textTop = lerp(expandedTitleTop, (collapsed - compactTextHeight) / 2, progress)
            fun placeText(text: Placeable, top: Int) {
                val x = lerp((width - text.width) / 2, titleStart - (text.width * (1f - scale) / 2).toInt(), align)
                text.placeRelativeWithLayer(x, top) {
                    transformOrigin = TransformOrigin(0.5f, 0f)
                    scaleX = scale
                    scaleY = scale
                }
            }
            placeText(name, textTop)
            placeText(studentId, textTop + (name.height * scale).toInt())
            actions.placeRelative(width - actions.width, avatarTop)
        }
    }
}

@Composable
private fun ServiceLabel(label: String) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
        )
    }
}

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
    onEditNickname: () -> Unit,
    onDelete: () -> Unit,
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
            onClickLabel = stringResource(Res.string.switch_account),
            onLongClickLabel = stringResource(Res.string.account_select),
            onLongClick = onToggle,
            onClick = onSwitch,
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
        // 复选框复用尾部菜单的宽度，避免多选时文字重新换行、卡片高度变化。
        if (selected != null) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Checkbox(checked = selected, onCheckedChange = null)
            }
        }
        if (!compact) Surface(shape = CircleShape, color = colors.surfaceContainerHigh) {
            Icon(
                when (account.target) {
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
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (title != account.userId) {
                Text(account.userId, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            val services = when (account.target) {
                LoginTarget.Both -> Res.string.academic_and_second_classroom
                LoginTarget.Academic -> Res.string.academic_affairs_system
                LoginTarget.SecondClassroom -> Res.string.extracurricular
            }
            Text(stringResource(services), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (switching) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                PomLoadingIndicator(size = InlineLoadingIndicatorSize)
            }
        } else if (selected == null) {
            AccountActions(account, title, operating, onEditNickname, onDelete)
        }
    }
}

@Composable
private fun AccountActions(
    account: Account,
    title: String,
    operating: Boolean,
    onEditNickname: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var menu by remember(account.userId, operating) { mutableStateOf(false) }
    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        IconButton(onClick = { menu = true }, enabled = !operating) {
            Icon(Icons.Rounded.MoreVert, stringResource(Res.string.otp_account_actions, title))
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.edit_nickname)) },
                leadingIcon = { Icon(Icons.Outlined.Edit, null) },
                onClick = { menu = false; onEditNickname() },
            )
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.delete_account), color = colors.error) },
                leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null, tint = colors.error) },
                onClick = { menu = false; onDelete() },
            )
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
