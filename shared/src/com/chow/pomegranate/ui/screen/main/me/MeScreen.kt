package com.chow.pomegranate.ui.screen.main.me

import com.chow.pomegranate.ui.screen.main.LocalSideNavigation
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.ManageAccounts
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.twotone.ColorLens
import androidx.compose.material.icons.twotone.School
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.FloatingToolbarDefaults.floatingToolbarVerticalNestedScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import coil3.compose.AsyncImage
import com.chow.pomegranate.BuildConfig
import com.chow.pomegranate.Res
import com.chow.pomegranate.account_management
import com.chow.pomegranate.account_signed_in
import com.chow.pomegranate.i18n.LocalAppLanguage
import com.chow.pomegranate.i18n.loginMessageResource
import com.chow.pomegranate.i18n.text
import com.chow.pomegranate.login_account_not_saved
import com.chow.pomegranate.login_failed
import com.chow.pomegranate.logging_in
import com.chow.pomegranate.retry_sign_in
import com.chow.pomegranate.second_classroom_sign_in_partial
import com.chow.pomegranate.session.SignInResult
import com.chow.pomegranate.ui.component.InlineLoadingIndicatorSize
import com.chow.pomegranate.ui.component.LocalSnackbarHostState
import com.chow.pomegranate.ui.component.PomLoadingIndicator
import com.chow.pomegranate.last_signed_in_account
import com.chow.pomegranate.saved_account
import com.chow.pomegranate.app_name
import com.chow.pomegranate.avatar
import com.chow.pomegranate.campus
import com.chow.pomegranate.favorite_color
import com.chow.pomegranate.gender
import com.chow.pomegranate.ic_logo
import com.chow.pomegranate.login
import com.chow.pomegranate.settings
import com.chow.pomegranate.version_history
import com.chow.pomegranate.version_name
import com.chow.pomegranate.ui.component.AnimatedLazyColumn
import com.chow.pomegranate.ui.component.ExpressiveIconBadge
import com.chow.pomegranate.ui.component.scaleBetween
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.screen.account.AccountRoute
import com.chow.pomegranate.ui.screen.login.LoginRoute
import com.chow.pomegranate.ui.screen.login.ProfileLoginRoute
import com.chow.pomegranate.ui.screen.settings.SettingsRoute
import com.chow.pomegranate.ui.screen.settings.VersionHistoryRoute
import com.chow.pomegranate.ui.theme.PomegranateExpressiveTheme
import com.chow.pomegranate.wallpaper
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/**
 * 壁纸遮罩透明度。
 *
 * 越大壁纸越淡、文字越清楚，可按喜好微调。
 */
private const val WALLPAPER_SCRIM_ALPHA = 0.7f

/**
 * 我的页路由。
 */
@Serializable
data object MeRoute : NavKey

internal fun profileDestination(profile: MeAccountProfile?): NavKey = when {
    profile == null -> LoginRoute
    profile.signedIn -> AccountRoute
    else -> ProfileLoginRoute(profile.userId)
}

/**
 * 我的页。
 */
@Composable
fun MeScreen(
    toolbarExpanded: Boolean,
    onToolbarExpandedChange: (Boolean) -> Unit,
    viewModel: MeViewModel = koinViewModel(),
) {
    val signingIn by viewModel.signingIn.collectAsState()
    val language = LocalAppLanguage.current
    val snackbar = LocalSnackbarHostState.current
    val scope = rememberCoroutineScope()
    val stack = LocalBackStack.current
    MeContent(
        signingIn = signingIn,
        onRetry = { id ->
            snackbar.currentSnackbarData?.dismiss()
            viewModel.retryLogin(id) { result ->
                scope.launch {
                    val message = when (val login = result.getOrNull()) {
                        SignInResult.Complete -> language.text(Res.string.account_signed_in, id)
                        SignInResult.CompleteWithoutSaving -> language.text(Res.string.login_account_not_saved)
                        is SignInResult.SecondClassroomFailed -> {
                            val partial = language.text(Res.string.second_classroom_sign_in_partial)
                            if (login.saveFailed) partial + "\n" + language.text(Res.string.login_account_not_saved)
                            else partial
                        }
                        null -> language.text(result.exceptionOrNull()?.loginMessageResource ?: Res.string.login_failed)
                    }
                    val action = snackbar.showSnackbar(
                        message,
                        actionLabel = if (result.isFailure) language.text(Res.string.login) else null,
                        withDismissAction = true,
                    )
                    if (action == SnackbarResult.ActionPerformed && viewModel.profile.value?.userId == id) {
                        stack.add(ProfileLoginRoute(id))
                    }
                }
            }
        },
        toolbarExpanded = toolbarExpanded,
        onToolbarExpandedChange = onToolbarExpandedChange,
        viewModel = viewModel,
    )
}

@Preview
@Composable
private fun MeContentPreview() {
    PomegranateExpressiveTheme {
        MeContent(
            toolbarExpanded = true,
            onToolbarExpandedChange = {},
        )
    }
}

/**
 * 我的页内容。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MeContent(
    toolbarExpanded: Boolean,
    onToolbarExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MeViewModel? = null,
    signingIn: Boolean = false,
    onRetry: (String) -> Unit = {},
) {
    val backStack = LocalBackStack.current
    val layoutDirection = LocalLayoutDirection.current

    val profile = viewModel?.profile?.collectAsState()?.value

    // 性别
    val gender = viewModel?.gender?.collectAsState()?.value ?: Gender.Default

    // 校区
    val campus = viewModel?.campus?.collectAsState()?.value ?: CampusOption.Default

    // 主题色，null 表示默认色
    val themeColor = viewModel?.themeColor?.collectAsState()?.value

    // 主题色选择弹窗


    // 每日壁纸
    val wallpaperUrl = viewModel?.wallpaperUrl?.collectAsState()?.value

    // 头像是应用私有文件的 URI，不是远端账户资料。
    val avatar = viewModel?.avatarUri?.collectAsState()?.value
    Scaffold(modifier = modifier) { innerPadding ->
        BoxWithConstraints(
            Modifier.fillMaxSize().padding(
                start = innerPadding.calculateStartPadding(layoutDirection),
                top = innerPadding.calculateTopPadding(),
                end = innerPadding.calculateEndPadding(layoutDirection)
            ), contentAlignment = Alignment.TopCenter
        ) {
            val profileHeight = maxHeight.scaleBetween(360.dp, 640.dp, 144.dp, 180.dp)
            AnimatedLazyColumn(
                modifier = Modifier.widthIn(max = 840.dp).fillMaxSize()
                    .floatingToolbarVerticalNestedScroll(
                        expanded = toolbarExpanded,
                        onExpand = { onToolbarExpandedChange(true) },
                        onCollapse = { onToolbarExpandedChange(false) },
                    ),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp, top = 16.dp,
                    bottom = 16.dp + innerPadding.calculateBottomPadding() + if (LocalSideNavigation.current != null) 0.dp else with(
                        FloatingToolbarDefaults
                    ) { ContainerSize + ScreenOffset }),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(key = "profile") {
                    UserCard(
                        onClick = { backStack.add(profileDestination(profile)) },
                        onManage = { backStack.add(AccountRoute) },
                        signingIn = signingIn,
                        onRetry = onRetry,
                        onVersionHistory = { backStack.add(VersionHistoryRoute) },
                        avatar = avatar, onAvatarClick = { backStack.add(AvatarActionsRoute) },
                        background = wallpaperUrl, profile = profile,
                        modifier = Modifier.fillMaxWidth().heightIn(min = profileHeight)
                    )
                }
                item(key = "palette") {
                    MeActionRow(
                        stringResource(Res.string.favorite_color),
                        Icons.TwoTone.ColorLens,
                        2
                    ) {
                        backStack.add(ThemeColorRoute(themeColor?.toHexString()))
                    }
                }
                item(key = "preferences") {
                    BoxWithConstraints(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)) {
                        val stacked = maxWidth < 320.dp || LocalDensity.current.fontScale > 1.3f
                        val tiles: @Composable (Modifier) -> Unit = { tileModifier ->
                            MeToggleTile(
                                stringResource(Res.string.campus),
                                stringResource(campus.label),
                                Icons.TwoTone.School,
                                0,
                                { viewModel?.toggleCampus() },
                                tileModifier
                            )
                            MeToggleTile(
                                stringResource(Res.string.gender),
                                stringResource(gender.label),
                                gender.icon,
                                1,
                                { viewModel?.toggleGender() },
                                tileModifier
                            )
                        }
                        if (stacked) Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            tiles(
                                Modifier.fillMaxWidth()
                            )
                        }
                        else Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            tiles(
                                Modifier.weight(1f)
                            )
                        }
                    }
                }
                item(key = "settings") {
                    MeActionRow(
                        stringResource(Res.string.settings),
                        Icons.Outlined.Settings,
                        1
                    ) { backStack.add(SettingsRoute) }
                }
            }
        }
    }
}

/**
 * 用户卡片。
 */
@Composable
internal fun UserCard(
    onClick: () -> Unit,
    onManage: () -> Unit,
    signingIn: Boolean,
    onRetry: (String) -> Unit,
    onVersionHistory: () -> Unit,
    onAvatarClick: () -> Unit,
    avatar: Any?,
    background: Any?,
    profile: MeAccountProfile?,
    modifier: Modifier = Modifier,
) {
    val action = stringResource(if (profile?.signedIn == true) Res.string.account_management else Res.string.login)
    var wallpaperReady by remember(background) { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        enabled = !signingIn,
        modifier = modifier.semantics { onClick(label = action, action = null) },
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.primaryContainer,
        // 文字用 primary，与 onPrimary 遮罩互相对比，换任何主题色都能看清
        contentColor = MaterialTheme.colorScheme.primary,
        shadowElevation = 1.dp,
    ) {
        Box {
            AsyncImage(
                model = background,
                modifier = Modifier.matchParentSize(),
                contentDescription = stringResource(Res.string.wallpaper),
                contentScale = ContentScale.Crop,
                onSuccess = { wallpaperReady = true },
                onError = { wallpaperReady = false },
            )
            Box(
                Modifier.matchParentSize()
                    .background(MaterialTheme.colorScheme.onPrimary.copy(alpha = WALLPAPER_SCRIM_ALPHA)),
            )

            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 16.dp, end = 16.dp, top = 52.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 旋转头像
                RotatingAvatar(
                    modifier = Modifier.size(56.dp),
                    onAvatarClick = onAvatarClick,
                ) {
                    if (avatar == null) {
                        // 默认头像（Image 不做主题染色，保留 logo 的渐变）
                        Image(
                            painter = painterResource(Res.drawable.ic_logo),
                            contentDescription = stringResource(Res.string.avatar),
                            contentScale = ContentScale.Crop,
                        )
                    } else {
                        AsyncImage(
                            model = avatar,
                            contentDescription = stringResource(Res.string.avatar),
                            contentScale = ContentScale.Crop,
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val nickname = profile?.nickname?.takeIf(String::isNotBlank)
                    Text(
                        nickname ?: if (profile != null && !profile.signedIn) {
                            profile.userId
                        } else {
                            stringResource(Res.string.app_name)
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.titleMedium,
                    )

                    Text(
                        when {
                            profile == null -> action
                            profile.signedIn -> profile.userId
                            else -> {
                                val label = if (profile.lastUsed) Res.string.last_signed_in_account else Res.string.saved_account
                                if (nickname == null) stringResource(label)
                                else profile.userId + " · " + stringResource(label)
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                    )
                }

                if (profile?.signedIn == false) {
                    RetrySignInButton(signingIn, wallpaperReady) { onRetry(profile.userId) }
                }
            }

            if (profile?.signedIn == false) {
                IconButton(
                    onClick = onManage,
                    modifier = Modifier.align(Alignment.TopStart).padding(start = 10.dp, top = 4.dp),
                    colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                ) {
                    Icon(Icons.Rounded.ManageAccounts, stringResource(Res.string.account_management))
                }
            }
            VersionBadge(
                onClick = onVersionHistory,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 14.dp),
            )
        }
    }
}

@Composable
internal fun RetrySignInButton(signingIn: Boolean, wallpaperReady: Boolean, onClick: () -> Unit) {
    val label = stringResource(if (signingIn) Res.string.logging_in else Res.string.retry_sign_in)
    val colors = MaterialTheme.colorScheme
    val container = if (wallpaperReady) colors.surface.copy(alpha = .82f) else colors.primaryContainer
    OutlinedIconButton(
        onClick = onClick,
        enabled = !signingIn,
        modifier = Modifier.semantics { contentDescription = label },
        border = if (wallpaperReady) null else BorderStroke(.7.dp, colors.primary.copy(alpha = .22f)),
        colors = IconButtonDefaults.outlinedIconButtonColors(
            containerColor = container,
            contentColor = colors.primary,
            disabledContainerColor = container,
            disabledContentColor = colors.primary,
        ),
    ) {
        if (signingIn) {
            PomLoadingIndicator(size = InlineLoadingIndicatorSize, color = colors.primary)
        } else {
            Icon(Icons.Rounded.Refresh, null)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun VersionBadge(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < 0.5f
    val version = BuildConfig.versionName.removePrefix("v")
    val description = stringResource(Res.string.version_name, version)
    val action = stringResource(Res.string.version_history)
    Surface(
        onClick = onClick,
        modifier = modifier.semantics { onClick(label = action, action = null) },
        shape = CircleShape,
        color = if (dark) colors.primaryContainer else Color.White.copy(alpha = .68f),
        contentColor = colors.onPrimaryContainer,
        border = BorderStroke(.7.dp, colors.primary.copy(alpha = if (dark) .22f else .12f)),
    ) {
        Row(
            modifier = Modifier.clearAndSetSemantics { contentDescription = description }
                .padding(start = 3.dp, top = 3.dp, end = 8.dp, bottom = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.background(colors.primary, MaterialShapes.Cookie9Sided.toShape())
                    .sizeIn(minWidth = 16.dp, minHeight = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("V", color = colors.onPrimary, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            }
            Text(version, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        }
    }
}

/**
 * 旋转头像。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RotatingAvatar(
    onAvatarClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val infiniteTransition = rememberInfiniteTransition()

    val animationSpec = infiniteRepeatable<Float>(tween(4000, easing = LinearEasing))

    // 内旋转
    val innerRotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = animationSpec,
    )
    // 外旋转
    val outerRotation by infiniteTransition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = animationSpec,
    )

    Box(modifier.avatarClick(onClick = onAvatarClick)) {
        ElevatedCard(
            modifier = Modifier.fillMaxSize().rotate(outerRotation),
            shape = MaterialShapes.Cookie7Sided.toShape(),
        ) {
            Box(
                modifier = Modifier.fillMaxSize().rotate(innerRotation),
                propagateMinConstraints = true,
            ) {
                content()
            }
        }
    }
}

@Composable
private fun MeActionRow(title: String, icon: ImageVector, variant: Int, onClick: () -> Unit) {
    com.chow.pomegranate.ui.component.PomSettingRow(title, icon, variant, onClick = onClick)
}

@Composable
private fun MeToggleTile(
    title: String,
    value: String,
    icon: ImageVector,
    variant: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    Surface(
        onClick, modifier, interactionSource = interactions, shape = RectangleShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ExpressiveIconBadge(icon, variant, pressed, Modifier.size(28.dp), iconSize = 18.dp)
                Text(
                    title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(value, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Icon(
                    Icons.Rounded.SwapHoriz,
                    null,
                    Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
