package com.chow.pomegranate.ui.screen.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import com.chow.pomegranate.*
import com.chow.pomegranate.service.update.AppRelease
import com.chow.pomegranate.service.update.RELEASES_URL
import com.chow.pomegranate.service.update.UpdateInstaller
import com.chow.pomegranate.service.update.UpdatePackage
import com.chow.pomegranate.ui.component.*
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.navigation.popDestination
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.stringResource

internal val LocalAppUpdateViewModel = staticCompositionLocalOf<AppUpdateViewModel?> { null }

@Serializable
internal data object VersionHistoryRoute : NavKey

@Serializable
internal data class VersionDetailsRoute(val tag: String) : NavKey

@Composable
internal fun VersionHistoryScreen(installer: UpdateInstaller?) {
    val viewModel = LocalAppUpdateViewModel.current ?: return
    val state by viewModel.history.collectAsState()
    val action = versionUpdateAction(viewModel, installer)
    val stack = LocalBackStack.current
    val selected = stack.lastOrNull { it is VersionDetailsRoute || it == VersionHistoryRoute } as? VersionDetailsRoute
    val twoPane = isStudyTwoPane()
    val listState = rememberLazyListState()
    LaunchedEffect(viewModel) { viewModel.loadHistory() }

    VersionPage(
        title = stringResource(Res.string.version_history),
        onBack = {
            if (twoPane && stack.lastOrNull() is VersionDetailsRoute) stack.popDestination()
            if (stack.lastOrNull() == VersionHistoryRoute) stack.popDestination()
        },
        floatingActionButton = { Box(Modifier.navigationBarsPadding()) { BackToTopButton(listState) } },
    ) {
        when (val history = state) {
            ReleaseHistoryState.Loading -> LoadingContent()
            is ReleaseHistoryState.Failed -> HistoryError(stringResource(history.message)) { viewModel.loadHistory() }
            is ReleaseHistoryState.Loaded -> {
                if (history.releases.isEmpty()) {
                    EmptyContent(message = stringResource(Res.string.no_public_releases))
                } else {
                    val selectedTag = if (twoPane) selected?.tag ?: history.releases.first().tag else null
                    VersionTimeline(history.releases, listState, selectedTag, action) { tag ->
                        if (tag != selectedTag) {
                            val route = VersionDetailsRoute(tag)
                            when (stack.lastOrNull()) {
                                VersionHistoryRoute -> stack.add(route)
                                is VersionDetailsRoute -> stack[stack.lastIndex] = route
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 双栏尚未选择时直接阅读最近的发布说明，不为默认预览增加返回记录。 */
@Composable
internal fun VersionDetailsScreen(tag: String?, installer: UpdateInstaller?) {
    val viewModel = LocalAppUpdateViewModel.current ?: return
    val state by viewModel.history.collectAsState()
    if (tag != null) LaunchedEffect(viewModel) { viewModel.loadHistory() }
    val releases = (state as? ReleaseHistoryState.Loaded)?.releases
    val release = if (tag == null) {
        releases?.firstOrNull() ?: return
    } else releases?.firstOrNull { it.tag == tag }
    val sheet = tag != null && !isStudyTwoPane()
    val height = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    val compact = height < 500.dp * LocalDensity.current.fontScale
    val openRelease = rememberExternalLinkOpener()
    val action = versionUpdateAction(viewModel, installer)
    val releaseLink: @Composable () -> Unit = {
        if (release != null) IconButton(onClick = { openRelease(release.page) }) {
            Icon(Icons.Rounded.Language, stringResource(Res.string.open_in_browser))
        }
    }
    val content: @Composable () -> Unit = {
        when (val history = state) {
            ReleaseHistoryState.Loading -> LoadingContent()
            is ReleaseHistoryState.Failed -> HistoryError(stringResource(history.message)) { viewModel.loadHistory() }
            is ReleaseHistoryState.Loaded -> if (release == null) {
                EmptyContent(message = stringResource(Res.string.release_notes_unavailable))
            } else key(release.tag) {
                val date = release.publishedDate()?.let { stringResource(Res.string.published_date, it) }
                Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 20.dp)) {
                    Row(
                        Modifier.padding(top = if (sheet) 0.dp else if (compact) 8.dp else 20.dp,
                            bottom = if (compact) 6.dp else 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            VersionTitle(
                                release, featured = !compact, canUpdate = action?.tag == release.tag,
                                date = date.takeIf { compact }, inDetails = true,
                            )
                            if (!compact && date != null) {
                                Text(
                                    date,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                        if (sheet) releaseLink()
                    }
                    Column(
                        Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState())
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                            .padding(top = 4.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (action?.tag == release.tag) {
                            Button(onClick = action.onClick) { Text(action.label) }
                            action.onDownloadPortable?.let { download ->
                                TextButton(onClick = download) { Text(stringResource(Res.string.download_windows_portable)) }
                            }
                        }
                        ReleaseNotes(release.notes, openRelease)
                    }
                }
            }
        }
    }
    if (sheet) {
        Box(Modifier.fillMaxWidth().heightIn(max = height * .82f)) {
            content()
        }
    } else {
        VersionPage(
            title = stringResource(Res.string.version_details),
            onBack = null,
            actions = { releaseLink() },
            content = content,
        )
    }
}

internal data class VersionUpdateAction(
    val tag: String,
    val label: String,
    val onDownloadPortable: (() -> Unit)? = null,
    val onClick: () -> Unit,
)

@Composable
private fun versionUpdateAction(
    viewModel: AppUpdateViewModel,
    installer: UpdateInstaller?,
): VersionUpdateAction? {
    if (installer == null) return null
    val state by viewModel.state.collectAsState()
    val current = state ?: return null
    val tag = current.release.tag
    val stack = LocalBackStack.current
    val twoPane = isStudyTwoPane()
    // 单栏详情是底部弹窗。下载交给全局进度条，查看进度或安装时也只保留一个弹窗。
    fun closeDetails() {
        if (!twoPane && stack.lastOrNull() == VersionDetailsRoute(tag)) stack.popDestination()
    }
    return when (current) {
        is AppUpdateState.Available -> {
            val asset = current.update.packages.firstOrNull() ?: return null
            fun download(packageFile: UpdatePackage) {
                viewModel.download(packageFile, installer)
                closeDetails()
            }
            val portable = current.update.packages.drop(1).firstOrNull { it.portable }
            VersionUpdateAction(
                tag, stringResource(Res.string.download_update),
                onDownloadPortable = portable?.let { { download(it) } },
            ) { download(asset) }
        }
        is AppUpdateState.Paused -> {
            VersionUpdateAction(tag, stringResource(Res.string.resume_download)) {
                viewModel.resumeDownload(installer)
                closeDetails()
            }
        }
        is AppUpdateState.Downloading, is AppUpdateState.Ready -> {
            val label = if (current is AppUpdateState.Ready) Res.string.install_update else Res.string.view_download
            VersionUpdateAction(tag, stringResource(label)) {
                closeDetails()
                if (stack.lastOrNull() !is AppUpdateRoute) stack.add(AppUpdateRoute())
            }
        }
    }
}

@Composable
private fun VersionPage(
    title: String,
    onBack: (() -> Unit)?,
    actions: @Composable RowScope.() -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
        topBar = {
            PomTopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { if (onBack != null) BackIconButton(onClick = onBack) },
                actions = actions,
            )
        },
        floatingActionButton = floatingActionButton,
    ) { padding ->
        Box(
            modifier = Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize(),
            contentAlignment = Alignment.TopCenter,
        ) { content() }
    }
}

@Composable
private fun HistoryError(message: String, retry: () -> Unit) {
    val openRelease = rememberExternalLinkOpener()
    ErrorContent(message) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            FilledTonalButton(onClick = retry) { Text(stringResource(Res.string.retry)) }
            TextButton(onClick = { openRelease(RELEASES_URL) }) { Text(stringResource(Res.string.view_github_releases)) }
        }
    }
}
