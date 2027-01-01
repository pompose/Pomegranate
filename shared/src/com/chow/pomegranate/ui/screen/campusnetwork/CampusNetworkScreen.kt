package com.chow.pomegranate.ui.screen.campusnetwork

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation3.runtime.result.ResultEffect
import com.chow.pomegranate.*
import com.chow.pomegranate.service.campusnetwork.*
import com.chow.pomegranate.ui.component.BackIconButton
import com.chow.pomegranate.ui.component.FitLabelSize
import com.chow.pomegranate.ui.component.InlineLoadingIndicatorSize
import com.chow.pomegranate.ui.component.PomLoadingIndicator
import com.chow.pomegranate.ui.component.PomTopAppBar
import com.chow.pomegranate.ui.component.scaleBetween
import com.chow.pomegranate.ui.component.withoutBottom
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.navigation.popDestination
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource

internal data object CampusAccountsChanged

@Composable
internal fun CampusNetworkScreen(
    store: CampusAccountStore,
    checkStatus: suspend () -> CampusNetworkStatus,
    login: suspend (CampusAccount) -> CampusLoginResult,
) {
    val stack = LocalBackStack.current
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val notify = campusNotifier()
    var book by remember { mutableStateOf(CampusAccounts()) }
    val users = remember(book.accounts) { book.accounts.map { it.username } }
    val selected = book.selected?.username
    val listState = rememberLazyListState()
    val accountAccess = remember { Mutex() }
    var loading by remember { mutableStateOf(true) }
    var loggingIn by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<CampusNetworkStatus?>(null) }
    var refreshJob by remember { mutableStateOf<Job?>(null) }
    var refreshing by remember { mutableStateOf(false) }

    fun refresh(manual: Boolean = false, confirmLogin: Boolean = false) {
        if (loggingIn || refreshJob?.isActive == true) return
        refreshJob = scope.launch {
            refreshing = manual
            try {
                val current = checkStatus()
                ensureActive()
                if (!confirmLogin || current is CampusNetworkStatus.Online) status = current
            } finally {
                refreshing = false
            }
        }
    }

    LifecycleResumeEffect(store) {
        refresh()
        onPauseOrDispose { refreshJob?.cancel() }
    }

    suspend fun load() {
        try {
            accountAccess.withLock {
                val updated = withContext(Dispatchers.IO) { store.read() }
                val index = updated.accounts.indexOf(updated.selected)
                if (index >= 0 && (loading || book.selected?.username != updated.selected?.username)) {
                    listState.requestScrollToItem(index)
                }
                book = updated
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            notify(Res.string.campus_network_store_error)
        } finally {
            loading = false
        }
    }

    fun select(id: String) {
        if (book.selected?.username == id) return
        // 先更新本次登录目标，再串行保存偏好。切换不重载页面，也不改变本机在线状态。
        book = CampusAccounts(book.accounts, id)
        scope.launch {
            try {
                accountAccess.withLock {
                    if (book.selected?.username == id) withContext(Dispatchers.IO) { store.select(id) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                notify(Res.string.campus_network_store_error)
            }
        }
    }

    LaunchedEffect(store) { load() }
    ResultEffect<CampusAccountsChanged> {
        load()
    }
    fun onSuccess(result: CampusLoginResult.Success) {
        refreshJob?.cancel()
        status = result.online
        // 登录响应可能只有成功标记，补查一次 uid。查询失败不覆盖刚确认的登录成功。
        if (!result.alreadyOnline && result.online.username == null) refresh(confirmLogin = true)
    }

    fun editor(id: String? = null) {
        if (stack.lastOrNull() == CampusNetworkRoute) stack.add(CampusAccountRoute(id))
    }

    fun submit() {
        if (loggingIn || loading || status == null) return
        if (status is CampusNetworkStatus.Online) return refresh(manual = true)
        val account = book.selected ?: return editor()
        refreshJob?.cancel()
        loggingIn = true
        scope.launch {
            val result = try {
                login(account)
            } finally {
                loggingIn = false
            }
            when (result) {
                is CampusLoginResult.Success -> onSuccess(result)
                CampusLoginResult.Rejected -> status = CampusNetworkStatus.Offline
                else -> status = CampusNetworkStatus.Unknown
            }
            notify(result.message())
        }
    }

    Scaffold(
        // 输入框只在导航弹窗里，底页不跟随弹窗的软键盘重新布局。
        contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
        topBar = {
            PomTopAppBar(
                title = {
                    BoxWithConstraints {
                        val title = stringResource(Res.string.campus_network)
                        val minStyle = LocalTextStyle.current.copy(fontSize = 13.sp)
                        val fits = rememberTextMeasurer().measure(title, minStyle, maxLines = 1).size.width <= constraints.maxWidth
                        Text(
                            if (fits) title else stringResource(Res.string.module_short_campus_network),
                            maxLines = 1, autoSize = FitLabelSize(13.sp, 22.sp),
                        )
                    }
                },
                navigationIcon = { BackIconButton({ stack.popDestination() }) },
                actions = {
                    IconButton(onClick = {
                        runCatching { uri.openUri(CAMPUS_PORTAL) }.onFailure { notify(Res.string.browser_open_failed) }
                    }) { Icon(Icons.Rounded.Language, stringResource(Res.string.open_in_browser)) }
                    IconButton(onClick = {
                        if (stack.lastOrNull() == CampusNetworkRoute) stack.add(CampusNetworkInfoRoute)
                    }) { Icon(Icons.Outlined.Info, stringResource(Res.string.description)) }
                },
            )
        },
        floatingActionButton = {
            SmallFloatingActionButton(onClick = { editor() }) {
                Icon(Icons.Rounded.Add, stringResource(Res.string.add_account))
            }
        },
    ) { insets ->
        val viewport = insets.withoutBottom()
        val bottomInset = insets.calculateBottomPadding()
        BoxWithConstraints(
            Modifier.fillMaxSize().padding(viewport).consumeWindowInsets(viewport).padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            val height = maxHeight - bottomInset
            val compact = height < 520.dp
            val cramped = height < 340.dp
            // 矮屏优先保留登录按钮的高度，字号放大时也能并排显示账号列表。
            val splitWidth = if (cramped) 512.dp else 560.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.4f)
            val split = users.isNotEmpty() && maxWidth > height && maxWidth >= splitWidth
            val connection: @Composable (Modifier) -> Unit = { modifier ->
                CampusConnection(
                    modifier = modifier, compact = compact, hasAccounts = users.isNotEmpty(),
                    loggingIn = loggingIn, refreshing = refreshing, status = status, onLogin = ::submit,
                )
            }
            val accounts: @Composable (Modifier, Dp) -> Unit = { modifier, bottom ->
                CampusAccountPicker(
                    users = users, selected = selected, listState = listState, modifier = modifier,
                    bottomPadding = bottomInset + bottom,
                    onSelect = ::select,
                    onEdit = { editor(it) },
                )
            }
            when {
                loading -> PomLoadingIndicator()
                users.isEmpty() -> connection(Modifier.widthIn(max = 440.dp).fillMaxWidth().padding(bottom = bottomInset))
                split -> {
                    // 横屏给右下角的添加按钮留出空间，避免遮挡编辑入口。
                    val end = (60.dp - (maxWidth - 864.dp) / 2).coerceIn(0.dp, 60.dp)
                    Row(
                        Modifier.widthIn(max = 864.dp).fillMaxWidth().padding(end = end, top = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                    ) {
                        connection(Modifier.weight(1f).padding(bottom = bottomInset + 12.dp))
                        accounts(Modifier.weight(1.3f), 12.dp)
                    }
                }
                else -> {
                    val gap = height.scaleBetween(360.dp, 780.dp, 12.dp, 40.dp)
                    val reserve = if (cramped) 0.dp else 72.dp
                    val top = if (compact) gap else gap * 1.5f
                    val spacing = when {
                        cramped -> gap
                        compact -> 32.dp
                        else -> 40.dp
                    }
                    val maxLoginHeight = (height - top - reserve - spacing - 60.dp).coerceAtLeast(104.dp)
                    Column(
                        Modifier.widthIn(max = 440.dp).fillMaxSize().padding(top = top),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        connection(Modifier.fillMaxWidth().heightIn(max = maxLoginHeight))
                        Spacer(Modifier.height(spacing))
                        accounts(
                            Modifier.fillMaxWidth().weight(1f, fill = false).padding(end = if (cramped) 60.dp else 0.dp),
                            reserve,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CampusConnection(
    modifier: Modifier,
    compact: Boolean,
    hasAccounts: Boolean,
    loggingIn: Boolean,
    refreshing: Boolean,
    status: CampusNetworkStatus?,
    onLogin: () -> Unit,
) {
    Column(
        modifier.verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val online = status is CampusNetworkStatus.Online
        CampusSignal(
            loggingIn = loggingIn,
            success = online,
            modifier = if (compact) Modifier.size(60.dp, 42.dp) else Modifier.size(92.dp, 64.dp),
        )
        val statusHeight = if (compact) 36.dp else 48.dp
        if (status == null) {
            val checking = stringResource(Res.string.campus_network_checking)
            // 在状态和按钮的合计高度内居中，查询结束时保持账号列表原位。
            Box(Modifier.height(statusHeight + 48.dp), contentAlignment = Alignment.Center) {
                PomLoadingIndicator(
                    modifier = Modifier.semantics { contentDescription = checking },
                    size = InlineLoadingIndicatorSize,
                )
            }
            return@Column
        }
        Box(Modifier.heightIn(min = statusHeight), contentAlignment = Alignment.Center) {
            val username = (status as? CampusNetworkStatus.Online)?.username
            if (username != null) {
                val description = stringResource(Res.string.campus_network_online_account, username)
                Text(
                    username, Modifier.clearAndSetSemantics { contentDescription = description },
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary,
                    autoSize = FitLabelSize(14.sp, if (compact) 20.sp else 24.sp),
                    maxLines = 1, overflow = TextOverflow.MiddleEllipsis,
                )
            } else {
                Text(
                    stringResource(when (status) {
                        is CampusNetworkStatus.Online -> Res.string.campus_network_device_online
                        CampusNetworkStatus.Offline -> Res.string.campus_network_device_offline
                        CampusNetworkStatus.Unknown -> Res.string.campus_network_device_unknown
                    }),
                    color = if (online) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        val button = Modifier.widthIn(min = 120.dp)
        if (online) {
            FilledTonalButton(onClick = onLogin, modifier = button) {
                if (refreshing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(Res.string.refresh))
            }
        } else {
            Button(onClick = onLogin, enabled = !loggingIn, modifier = button) {
                Text(stringResource(when {
                    loggingIn -> Res.string.logging_in
                    !hasAccounts -> Res.string.campus_network_login
                    else -> Res.string.login
                }))
            }
        }
    }
}

@Composable
private fun CampusSignal(loggingIn: Boolean, success: Boolean, modifier: Modifier) {
    val color = MaterialTheme.colorScheme.primary
    val wave = if (loggingIn) {
        rememberInfiniteTransition(label = "Campus login").animateFloat(
            initialValue = 0f, targetValue = 4f,
            animationSpec = infiniteRepeatable(tween(1200, easing = LinearEasing)),
            label = "Signal",
        )
    } else null
    Canvas(modifier) {
        val unit = size.width / 92
        val origin = Offset(center.x, size.height - 7 * unit)
        drawCircle(color, radius = 6 * unit, center = origin)
        for (i in 1..3) {
            val radius = (i * 17 + 2) * unit
            val alpha = when {
                wave != null -> 0.25f + 0.75f * (1f - abs(wave.value - i)).coerceAtLeast(0f)
                success -> 1f
                else -> 1f - (i - 1) * 0.27f
            }
            drawArc(
                color, startAngle = 220f, sweepAngle = 100f, useCenter = false,
                topLeft = origin - Offset(radius, radius), size = Size(radius * 2, radius * 2),
                style = Stroke(width = 9 * unit, cap = StrokeCap.Round), alpha = alpha,
            )
        }
    }
}

@Composable
private fun CampusAccountPicker(
    users: List<String>,
    selected: String?,
    listState: LazyListState,
    modifier: Modifier,
    bottomPadding: Dp,
    onSelect: (String) -> Unit,
    onEdit: (String) -> Unit,
) {
    LazyColumn(
        modifier.selectableGroup(), state = listState,
        contentPadding = PaddingValues(bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        itemsIndexed(users, key = { _, user -> user }) { index, user ->
            CampusAccountRow(
                user = user, selected = user == selected,
                first = index == 0, last = index == users.lastIndex,
                onSelect = { onSelect(user) }, onEdit = { onEdit(user) },
            )
        }
    }
}

@Composable
private fun CampusAccountRow(
    user: String,
    selected: Boolean,
    first: Boolean,
    last: Boolean,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val inner = MaterialTheme.shapes.extraSmall
    val outer = MaterialTheme.shapes.extraLarge
    val single = first && last
    val shape = when {
        single -> outer
        first -> inner.copy(topStart = outer.topStart, topEnd = outer.topEnd)
        last -> inner.copy(bottomStart = outer.bottomStart, bottomEnd = outer.bottomEnd)
        else -> inner
    }
    val highlight = selected && !single
    val background by animateColorAsState(
        if (highlight) colors.primaryContainer else colors.surfaceContainer,
        label = "Campus account selection",
    )
    val choice = if (single) Modifier else Modifier.selectable(selected, role = Role.RadioButton, onClick = onSelect)
    val largeText = LocalDensity.current.fontScale > 1.3f
    Row(
        Modifier.fillMaxWidth().clip(shape).background(background).padding(end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).then(choice).heightIn(min = 60.dp)
                .padding(start = if (largeText) 10.dp else 18.dp, end = if (largeText) 2.dp else 18.dp),
            horizontalArrangement = Arrangement.spacedBy(if (largeText) 8.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (single) Icon(Icons.Outlined.VpnKey, null, Modifier.size(21.dp), tint = colors.primary)
            else RadioButton(selected = selected, onClick = null)
            Text(
                user, color = if (highlight) colors.onPrimaryContainer else colors.onSurface,
                style = MaterialTheme.typography.titleMedium, autoSize = FitLabelSize(13.sp, 16.sp),
                maxLines = 1, overflow = TextOverflow.MiddleEllipsis,
            )
        }
        IconButton(onClick = onEdit) {
            Icon(
                Icons.Outlined.Edit, stringResource(Res.string.vpn_edit_named, user), Modifier.size(20.dp),
                tint = if (highlight) colors.onPrimaryContainer else colors.onSurfaceVariant,
            )
        }
    }
}
