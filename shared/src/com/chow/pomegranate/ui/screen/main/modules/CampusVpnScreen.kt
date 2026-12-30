package com.chow.pomegranate.ui.screen.main.modules

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.ViewModelStoreProvider
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.chow.pomegranate.*
import com.chow.pomegranate.session.SecureStore
import com.chow.pomegranate.session.SessionManager
import com.chow.pomegranate.ui.component.*
import com.chow.pomegranate.ui.navigation.AlertDialogSceneStrategy
import com.chow.pomegranate.ui.navigation.BottomSheetSceneStrategy
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.navigation.popDestination
import com.chow.pomegranate.vpn.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import kotlin.math.roundToInt

internal expect val supportsAutomaticVpn: Boolean
internal expect val supportsVpnRecords: Boolean
internal expect val vpnNotificationControl: Boolean

private const val VPN_FORM_KEY = "campus-vpn"

internal fun EntryProviderScope<NavKey>.campusVpnEntry(stores: ViewModelStoreProvider, demo: DemoVpnSession?) {
    if (!campusVpnAvailable) return
    entry<CampusVpnRoute>(clazzContentKey = { VPN_FORM_KEY }) { CampusVpnScreen(vpnForm(demo)) }
    entry<CampusVpnRecordsRoute> { VpnRecordsScreen(demo?.connection ?: VpnState) }
    entry<CampusVpnRecordsHelpRoute>(metadata = AlertDialogSceneStrategy.alertDialog()) {
        VpnRecordsHelpDialog()
    }
    entry<CampusVpnAccountRoute>(
        metadata = BottomSheetSceneStrategy.bottomSheet(maxWidth = 560.dp, scrollBottomInset = true),
    ) { route ->
        val stack = LocalBackStack.current
        val owner = rememberViewModelStoreOwner(VPN_FORM_KEY, stores, savedStateRegistryOwner = null)
        val form = vpnForm(demo, owner)
        // ModalBottomSheet owns a separate window. Render the global host above the sheet.
        Box {
            VpnAccountSheet(form, route) {
                if (stack.lastOrNull() == route) stack.popDestination()
            }
            SnackbarHost(LocalSnackbarHostState.current, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
        }
    }
}

@Composable
private fun vpnForm(
    demo: DemoVpnSession?,
    owner: ViewModelStoreOwner = checkNotNull(LocalViewModelStoreOwner.current),
): VpnForm {
    val session = koinInject<SessionManager>()
    val store = if (demo == null) koinInject<SecureStore>() else null
    return viewModel(viewModelStoreOwner = owner) {
        VpnForm(store, session, demo)
    }
}

@Composable
private fun CampusVpnScreen(form: VpnForm) {
    val stack = LocalBackStack.current
    val status by form.connection.status.collectAsStateWithLifecycle()
    val history by form.connection.records.history.collectAsStateWithLifecycle()
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbarHostState.current
    val failure = stringResource(Res.string.meter_notification_settings_failed)
    val access = if (form.demo == null) rememberGuardedAccess {
        scope.launch { snackbar.showSnackbar(failure) }
    } else null
    val enableNotifications = form.demo?.takeIf { !it.notificationsEnabled && vpnNotificationControl }?.let { demo ->
        { demo.notificationsEnabled = true }
    } ?: access?.enableNotifications
    var showHelp by remember { mutableStateOf(false) }
    val book = form.profiles
    val accounts = form.accounts
    val selected = form.selectedAccount
    val editable = !form.loading && !form.saving
    fun accountDialog(account: VpnAccount? = null, forConnection: Boolean = false) {
        if (!editable || stack.lastOrNull() != CampusVpnRoute) return
        stack.add(CampusVpnAccountRoute(account?.site?.address ?: book.site.address, account?.user, forConnection))
    }
    fun connect() {
        val account = form.selectedAccount ?: return
        if (form.loading || form.saving || form.authorizing || form.connection.status.value.busy) return
        form.connection.message(null)
        if (access != null && !access.inspect().available) {
            form.connection.report(VpnStatus.Offline)
        } else if (form.demo == null && form.password.text.isEmpty() && !form.canReuse) {
            accountDialog(account, forConnection = true)
        } else if (access == null) form.simulateConnection()
        else form.start { site, user, password, routes ->
            access.connect(site, user, password, routes, automatic = false) { !form.authorizing || form.user != user || form.profiles.site != site }
        }
    }
    LaunchedEffect(status, editable, form.authorizing, form.connectRequested, stack.lastOrNull()) {
        if (status == VpnStatus.Online) form.connected()
        if (!editable || status.busy || form.authorizing || stack.lastOrNull() != CampusVpnRoute) return@LaunchedEffect
        if (form.connectRequested) {
            form.consumeConnectionRequest()
            connect()
        } else if (status == VpnStatus.PasswordRequired && selected != null) {
            form.connection.report(VpnStatus.Idle)
            accountDialog(selected, forConnection = true)
        }
    }
    val listState = rememberLazyListState()
    val cardScroll = rememberVpnCardScrollBehavior(listState)
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    suspend fun scrollToTop() {
        if (listState.canScrollBackward) listState.animateScrollToItem(0)
        // Programmatic scrolling bypasses nested scroll.
        val state = cardScroll.state
        if (state.heightOffset != 0f) {
            animate(state.heightOffset, 0f, animationSpec = spatial) { value, _ -> state.heightOffset = value }
        }
    }
    val showBackToTop by remember(listState) {
        derivedStateOf { listState.canScrollBackward && listState.lastScrolledBackward }
    }
    var previousCount by remember { mutableIntStateOf(accounts.size) }
    LaunchedEffect(accounts.size, stack.lastOrNull()) {
        if (stack.lastOrNull() != CampusVpnRoute) return@LaunchedEffect
        val added = accounts.size > previousCount
        previousCount = accounts.size
        if (added || accounts.isEmpty()) scrollToTop()
    }
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            PomTopAppBar(
                title = {
                    Text(stringResource(Res.string.campus_vpn), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        autoSize = FitLabelSize(13.sp, 22.sp))
                },
                navigationIcon = { BackIconButton({ stack.popDestination() }) },
                actions = {
                    if (history.enabled && (supportsVpnRecords || form.demo != null)) {
                        IconButton(onClick = { if (stack.lastOrNull() == CampusVpnRoute) stack.add(CampusVpnRecordsRoute) }) {
                            Icon(Icons.Rounded.History, stringResource(Res.string.vpn_records))
                        }
                    }
                    enableNotifications?.let { enable ->
                        IconButton(onClick = enable, enabled = !form.authorizing) {
                            Icon(Icons.Rounded.NotificationsOff, stringResource(Res.string.vpn_notifications))
                        }
                    }
                    IconButton(onClick = { showHelp = true }) {
                        Icon(Icons.AutoMirrored.Rounded.HelpOutline, stringResource(Res.string.vpn_help))
                    }
                },
            )
        },
        floatingActionButton = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.End,
            ) {
                BackToTopButton(showBackToTop) { scope.launch { scrollToTop() } }
                if (editable) SmallFloatingActionButton(onClick = { accountDialog() }) {
                    Icon(Icons.Rounded.Add, contentDescription = stringResource(Res.string.add_account))
                }
            }
        },
    ) { insets ->
        val viewport = insets.withoutBottom()
        val bottomInset = insets.calculateBottomPadding()
        BoxWithConstraints(
            Modifier.fillMaxSize().padding(viewport).consumeWindowInsets(viewport),
            contentAlignment = Alignment.TopCenter,
        ) {
            val compactLandscape = maxHeight - bottomInset < 360.dp && maxWidth >= 560.dp
            val wide = maxWidth >= 840.dp || compactLandscape
            val card: @Composable () -> Unit = {
                val displayStatus = if (form.connectRequested || form.authorizing) VpnStatus.Connecting else status
                val addOnPlay = selected == null && !displayStatus.canStop
                SiteCard(
                    site = form.connection.activeSite?.takeIf { status.canStop } ?: book.site,
                    status = displayStatus,
                    connection = form.connection,
                    compact = compactLandscape,
                    splitPane = wide,
                    collapse = if (wide) 0f else cardScroll.state.collapsedFraction,
                    enabled = !addOnPlay || editable,
                    onToggle = { if (addOnPlay) accountDialog(forConnection = true) else form.toggleConnection() },
                )
            }
            val list: @Composable (Modifier) -> Unit = { modifier ->
                AnimatedLazyColumn(
                    modifier, state = listState,
                    contentPadding = PaddingValues(bottom = bottomInset + if (wide) 16.dp else 88.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(accounts, key = { "${it.site.address}/${it.user}" }) { account ->
                        AccountRow(
                            account = account,
                            selected = account.matches(book.site, form.user),
                            academic = form.isAcademicAccount(account.site, account.user),
                            compact = compactLandscape,
                            enabled = editable,
                            onSelect = { form.choose(account) },
                            onEdit = { accountDialog(account) },
                        )
                    }
                }
            }
            val margin = 16.dp
            val content = Modifier.widthIn(max = if (wide) 848.dp else 552.dp).fillMaxWidth()
                .padding(horizontal = margin)
            if (wide) {
                val topGap = if (compactLandscape) 6.dp else 12.dp
                val paneWidth = (minOf(maxWidth, 848.dp) - margin * 3) / 2
                // A cutout on one side shifts the safe area's center away from the screen center.
                val direction = LocalLayoutDirection.current
                val centerOffset = (viewport.calculateEndPadding(direction) - viewport.calculateStartPadding(direction)) / 2
                val split by animateFloatAsState(
                    if (accounts.isEmpty()) 0f else 1f,
                    animationSpec = tween(320, delayMillis = if (accounts.isEmpty()) 0 else 140),
                    label = "VPN account panes",
                )
                Box(content.fillMaxHeight().padding(top = topGap)) {
                    list(Modifier.width(paneWidth).fillMaxHeight().graphicsLayer {
                        alpha = ((split - .55f) / .45f).coerceIn(0f, 1f)
                    })
                    Box(
                        Modifier.align(BiasAlignment(split, -1f)).width(paneWidth)
                            .offset(x = centerOffset * (1f - split))
                            .padding(bottom = bottomInset),
                    ) { card() }
                }
            } else {
                Column(
                    content.padding(top = 12.dp).nestedScroll(cardScroll.nestedScrollConnection),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    card()
                    list(Modifier.fillMaxWidth().weight(1f))
                }
            }
        }
    }
    if (showHelp) {
        val dismiss = { showHelp = false }
        AlertDialog(
            onDismissRequest = dismiss, title = { Text(stringResource(Res.string.vpn_help)) },
            text = { Text(stringResource(Res.string.vpn_note)) },
            confirmButton = {
                TextButton(onClick = { uri.openUri("https://jwc.gdufe.edu.cn/2024/1227/c4130a215045/page.htm") }) {
                    Text(stringResource(Res.string.vpn_guide))
                }
            },
            dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}

@Composable
internal fun rememberVpnCardScrollBehavior(listState: LazyListState): TopAppBarScrollBehavior {
    // The switch shrinks by 32 dp and the vertical padding by up to 28 dp.
    val range = with(LocalDensity.current) { 60.dp.toPx() }
    val state = remember(listState, range) {
        val scrolled = listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0
        TopAppBarState(-range, if (scrolled) -range else 0f, 0f)
    }
    return TopAppBarDefaults.exitUntilCollapsedScrollBehavior(
        state = state,
        canScroll = { state.heightOffset < 0f || listState.canScrollForward || listState.canScrollBackward },
        snapAnimationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SiteCard(
    site: VpnSite,
    status: VpnStatus,
    connection: VpnConnectionState,
    compact: Boolean,
    splitPane: Boolean,
    collapse: Float,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val progress = animateFloatAsState(
        if (status.canStop) 1f else 0f,
        tween(320), label = "VPN switch",
    )
    val switchSize = when {
        compact -> 56.dp
        splitPane -> 72.dp
        else -> 88.dp - 32.dp * collapse
    }
    val rotation = remember { Animatable(0f) }
    LaunchedEffect(status.canStop) {
        if (status.canStop) {
            rotation.snapTo(rotation.value % 360f)
            rotation.animateTo(rotation.value + 360f, infiniteRepeatable(tween(18000, easing = LinearEasing)))
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge, color = lerp(colors.surfaceContainerLow, colors.primaryContainer, .65f),
    ) {
        BoxWithConstraints {
            val narrow = maxWidth < 150.dp + 218.dp * LocalDensity.current.fontScale
            // Keep the decoration out of measurement so the list never moves with the switch.
            Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
                Spacer(
                    Modifier.offset(x = 32.dp).requiredSize(if (compact) 150.dp else 190.dp - 40.dp * collapse).graphicsLayer {
                        rotationZ = -12f + rotation.value
                        alpha = .06f + .06f * progress.value
                    }.background(colors.primary, MaterialShapes.Cookie9Sided.toShape()),
                )
            }
            if (splitPane) {
                Column(
                    Modifier.fillMaxWidth().padding(
                        horizontal = if (maxWidth < 248.dp) 12.dp else 16.dp,
                        vertical = if (compact) 12.dp else 20.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SiteHeading(site, collapse = 0f, modifier = Modifier.weight(1f))
                        VpnSwitch(status, progress, switchSize, enabled, onToggle)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SiteStatus(status)
                        VpnTraffic(connection, status == VpnStatus.Online, Modifier.weight(1f))
                    }
                }
                return@BoxWithConstraints
            }
            Row(
                Modifier.fillMaxWidth().padding(
                    horizontal = when {
                        maxWidth < 320.dp -> 16.dp
                        narrow -> 20.dp
                        else -> 24.dp
                    },
                    vertical = when {
                        compact -> 12.dp
                        narrow -> 18.dp - 8.dp * collapse
                        else -> 24.dp - 14.dp * collapse
                    },
                ),
                horizontalArrangement = Arrangement.spacedBy(if (narrow) 8.dp else 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SiteHeading(site, collapse)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (!narrow) SiteStatus(status)
                        VpnTraffic(connection, status == VpnStatus.Online, Modifier.weight(1f))
                    }
                }
                Column(
                    Modifier.width(if (narrow) 88.dp else switchSize),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    VpnSwitch(status, progress, switchSize, enabled, onToggle)
                    if (narrow) SiteStatus(status)
                }
            }
        }
    }
}

@Composable
internal fun SiteHeading(site: VpnSite, collapse: Float, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(modifier) {
        Text(
            site.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, autoSize = FitLabelSize(16.sp, 22.sp),
        )
        if (collapse < 1f) {
            Text(
                site.address,
                modifier = Modifier.clipToBounds().layout { measurable, constraints ->
                    val address = measurable.measure(constraints)
                    layout(address.width, (address.height * (1f - collapse)).roundToInt()) {
                        address.placeRelativeWithLayer(0, 0) { alpha = 1f - collapse }
                    }
                }.padding(top = 4.dp, bottom = 2.dp),
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis, autoSize = FitLabelSize(10.sp, 14.sp),
            )
        }
    }
}

private fun vpnTextTransition(): ContentTransform =
    fadeIn(tween(160)).togetherWith(fadeOut(tween(120)))

@Composable
private fun VpnTraffic(connection: VpnConnectionState, online: Boolean, modifier: Modifier) {
    val speed by connection.traffic.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(connection, online, lifecycle) {
        val request = connection.refreshTraffic ?: return@LaunchedEffect
        if (online) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                request()
                delay(1000)
            }
        }
    }
    val style = MaterialTheme.typography.labelMedium
    // Keep the row's height and the two columns stable, even when the units change.
    AnimatedContent(
        targetState = online to speed,
        contentKey = { (active, sample) -> active to (active && sample != null) },
        modifier = modifier,
        transitionSpec = { vpnTextTransition() },
        label = "VPN traffic",
    ) { (active, current) ->
        if (!active || current == null) {
            Text(
                if (active) stringResource(Res.string.vpn_online_note) else "",
                style = style, color = MaterialTheme.colorScheme.onSurfaceVariant,
                autoSize = FitLabelSize(10.sp, 12.sp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        } else {
            Row(Modifier.widthIn(max = 188.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                VpnRate("↑", current.upload, Modifier.weight(1f))
                VpnRate("↓", current.download, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun VpnRate(arrow: String, bytes: Long, modifier: Modifier) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    val style = MaterialTheme.typography.labelMedium
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(arrow, style = style, color = color)
        AnimatedContent(
            targetState = vpnBytes(bytes, compact = true) + "/s",
            modifier = Modifier.weight(1f),
            transitionSpec = { vpnTextTransition() },
            label = "VPN rate",
        ) { rate ->
            Text(
                rate, style = style.copy(fontFeatureSettings = "tnum"), color = color,
                autoSize = FitLabelSize(10.sp, 12.sp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SiteStatus(status: VpnStatus) {
    val colors = MaterialTheme.colorScheme
    val state = if (status.busy || status == VpnStatus.Paused) status else VpnStatus.Idle
    val online = state == VpnStatus.Online
    val background by animateColorAsState(
        if (online) colors.primary else colors.surfaceBright, tween(260), label = "VPN status background",
    )
    val foreground by animateColorAsState(
        if (online) colors.onPrimary else colors.primary, tween(260), label = "VPN status text",
    )
    Surface(color = background, contentColor = foreground, shape = MaterialTheme.shapes.extraLarge) {
        AnimatedContent(
            targetState = state,
            transitionSpec = { vpnTextTransition().using(SizeTransform { _, _ -> tween(280) }) },
            contentAlignment = Alignment.Center,
            label = "VPN status",
        ) { current ->
            Text(
                stringResource(current.label), Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                autoSize = FitLabelSize(10.sp, 12.sp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun VpnSwitch(
    status: VpnStatus,
    progress: State<Float>,
    switchSize: Dp,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) .92f else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "VPN press",
    )
    val label = stringResource(when {
        status.canStop -> Res.string.vpn_stop
        status == VpnStatus.Paused -> Res.string.vpn_resume
        else -> Res.string.vpn_connect
    })
    val glyph = remember {
        Morph(
            RoundedPolygon(floatArrayOf(.22f, .04f, .96f, .50f, .22f, .96f), rounding = CornerRounding(.08f)),
            RoundedPolygon(floatArrayOf(.16f, .16f, .84f, .16f, .84f, .84f, .16f, .84f), rounding = CornerRounding(.12f)),
        )
    }
    Surface(
        onClick = onToggle,
        enabled = enabled,
        modifier = Modifier.size(switchSize).graphicsLayer {
            scaleX = scale
            scaleY = scale
        }.semantics {
            role = Role.Button
            contentDescription = label
        },
        shape = CircleShape,
        color = if (enabled) colors.primary else lerp(colors.surface, colors.primaryContainer, .2f),
        contentColor = if (enabled) colors.onPrimary else colors.primary,
        border = if (enabled) null else BorderStroke(2.dp, colors.primary.copy(alpha = .65f)),
        interactionSource = interactions,
    ) {
        Box(contentAlignment = Alignment.Center) {
            val ink = LocalContentColor.current
            Canvas(Modifier.size(switchSize / 3 + 7.dp)) {
                val path = glyph.toPath(progress.value.coerceIn(0f, 1f))
                path.transform(Matrix().apply { scale(size.width, size.height) })
                drawPath(path, ink)
            }
        }
    }
}

@Composable
private fun AccountRow(
    account: VpnAccount, selected: Boolean, academic: Boolean, compact: Boolean, enabled: Boolean,
    onSelect: () -> Unit, onEdit: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onSelect, enabled = enabled, shape = MaterialTheme.shapes.large,
        modifier = Modifier.semantics { this.selected = selected },
        color = colors.surfaceContainerLow,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp).padding(vertical = if (compact) 4.dp else 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.AccountCircle, null,
                tint = if (selected) colors.primary else colors.outline,
            )
            Column(Modifier.weight(1f)) {
                Text(account.user, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (academic) stringResource(Res.string.vpn_academic_account) else account.site.address,
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                )
            }
            IconButton(onClick = onEdit, enabled = enabled) {
                Icon(
                    Icons.Rounded.Edit, stringResource(Res.string.vpn_edit_named, account.user),
                    Modifier.size(20.dp), tint = colors.onSurfaceVariant,
                )
            }
        }
    }
}
