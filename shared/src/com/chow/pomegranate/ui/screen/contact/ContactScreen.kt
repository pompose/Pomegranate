package com.chow.pomegranate.ui.screen.contact

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.chow.pomegranate.*
import com.chow.pomegranate.data.local.PreferenceKeys
import com.chow.pomegranate.repository.AppPreferenceRepository
import com.chow.pomegranate.service.foundation.Campus
import com.chow.pomegranate.tool.clipboard.writePlainText
import com.chow.pomegranate.ui.component.*
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.theme.DEFAULT_PRIMARY_COLOR
import com.materialkolor.DynamicMaterialExpressiveTheme
import com.materialkolor.rememberDynamicMaterialThemeState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

fun EntryProviderScope<NavKey>.contactEntry() {
    entry<ContactRoute> {
        val preferences = koinInject<AppPreferenceRepository>()
        val initialCampus by produceState<Campus?>(null, preferences) {
            value = try {
                preferences.get(PreferenceKeys.CAMPUS)?.toIntOrNull()?.let(Campus.entries::getOrNull) ?: Campus.Canton
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Campus.Canton
            }
        }
        val campus = initialCampus
        if (campus == null) LoadingContent() else ContactContent(campus)
    }
}

@Serializable
data object ContactRoute : NavKey

@Preview(name = "手机", widthDp = 411, heightDp = 800)
@Preview(name = "窄屏", widthDp = 320, heightDp = 640)
@Preview(name = "宽屏", widthDp = 840, heightDp = 700)
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ContactContentPreview() {
    DynamicMaterialExpressiveTheme(
        state = rememberDynamicMaterialThemeState(primary = DEFAULT_PRIMARY_COLOR, isDark = false),
    ) {
        CompositionLocalProvider(LocalSnackbarHostState provides remember { SnackbarHostState() }) {
            ContactContent(Campus.Canton)
        }
    }
}

@Composable
internal fun ContactContent(initialCampus: Campus, modifier: Modifier = Modifier) {
    val backStack = LocalBackStack.current
    val scope = rememberCoroutineScope()
    var campusIndex by rememberSaveable { mutableIntStateOf(initialCampus.ordinal) }
    val directory = campusDirectory(Campus.entries[campusIndex])
    val labels = listOf(stringResource(Res.string.notice_filter_all)) + directory.map { it.title }
    val browsingPager = rememberPagerState { labels.size }
    val actions = contactActions()
    val focusManager = LocalFocusManager.current
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    // 有关键词时收起输入框仍保留搜索页，清空并收起后恢复浏览位置。
    val showResults = searching || query.isNotBlank()
    val pager = if (showResults) rememberPagerState { labels.size } else browsingPager
    val browsingGrids = key(campusIndex) { labels.map { rememberLazyGridState() } }
    val grids = if (!showResults) browsingGrids else key(campusIndex, query) {
        labels.map { rememberLazyGridState() }
    }
    var selectedId by rememberSaveable(campusIndex) { mutableStateOf<String?>(null) }
    selectedId?.let { id ->
        val selected = directory.firstNotNullOfOrNull { group -> group.contacts.find { it.id == id } }
        if (selected != null) ContactDetailsSheet(selected, query) { selectedId = null }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            PomTopAppBar(
                title = {
                    Text(
                        stringResource(Res.string.emergency_contact),
                        maxLines = 1,
                        autoSize = TextAutoSize.StepBased(11.sp, 22.sp),
                    )
                },
                navigationIcon = {
                    BackIconButton(onClick = { backStack.removeLastOrNull() })
                },
                actions = {
                    StudySearchButton(searching, query) { searching = !searching }
                },
                footer = {
                    StudyTabs(
                        labels = listOf(
                            stringResource(Res.string.campus_canton_short),
                            stringResource(Res.string.campus_foshan_short),
                        ),
                        selected = campusIndex,
                    ) { index ->
                        if (campusIndex != index) {
                            focusManager.clearFocus()
                            campusIndex = index
                        }
                    }
                    AnimatedSearchField(searching, Modifier.padding(toolbarSearchPadding(hasFilters = true))) {
                        PomSearchBar(
                            query = query,
                            onQueryChange = { query = it },
                            placeholder = stringResource(Res.string.contact_search),
                            onSearch = { focusManager.clearFocus() },
                        )
                    }
                    CategoryChips(labels, pager.currentPage) { index ->
                        scope.launch { pager.scrollToPage(index) }
                    }
                },
            )
        },
        floatingActionButton = { BackToTopButton(grids[pager.currentPage]) },
    ) { insets ->
        // 在测量时读取工具栏的实时高度，避免搜索动画中列表落后一帧。
        val viewport = remember(insets) {
            object : PaddingValues by insets {
                override fun calculateBottomPadding() = 0.dp
            }
        }
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxSize().padding(viewport),
            verticalAlignment = Alignment.Top,
        ) { page ->
            val contacts = remember(directory, query, page) {
                directory.contactsForPage(page, query)
            }
            if (contacts.isEmpty()) {
                EmptyContent(message = stringResource(Res.string.contact_empty), icon = Icons.Rounded.SearchOff)
                return@HorizontalPager
            }
            ContactGrid(contacts, query, grids[page], insets.calculateBottomPadding(), actions) {
                focusManager.clearFocus()
                selectedId = it.id
            }
        }
    }
}

@Composable
internal fun ContactGrid(
    contacts: List<CampusContact>,
    query: String,
    state: LazyGridState,
    bottomInset: Dp,
    actions: ContactActions,
    onSelect: (CampusContact) -> Unit,
) {
    val (emergency, services) = remember(contacts) { contacts.partition { it.emergency != null } }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        AnimatedCardGrid(
            minWidth = 320.dp * LocalDensity.current.fontScale.coerceAtLeast(1f),
            state = state,
            modifier = Modifier.widthIn(max = 1100.dp).fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = ToolbarContentSpacing, bottom = 16.dp + bottomInset,
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (emergency.isNotEmpty()) {
                item(key = "emergency", span = { GridItemSpan(maxLineSpan) }, contentType = "emergency") {
                    EmergencyRows(emergency, actions)
                }
            }
            items(services, key = { it.id }) { contact ->
                ServiceRow(contact, query) { onSelect(contact) }
            }
        }
    }
}

@Composable
private fun CategoryChips(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    ScrollableChipRow(labels.size, selected) { index, modifier ->
        FilterChip(
            selected = selected == index,
            onClick = { onSelect(index) },
            label = { Text(labels[index], maxLines = 1) },
            modifier = modifier,
        )
    }
}

internal class ContactActions(val open: (ContactMethod) -> Unit, val copy: (String) -> Unit)

@Composable
internal fun contactActions(snackbar: SnackbarHostState = LocalSnackbarHostState.current): ContactActions {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current
    val handler = LocalUriHandler.current
    val copied = stringResource(Res.string.contact_copied)
    val copyFailed = stringResource(Res.string.clipboard_copy_failed)
    val dialFailed = stringResource(Res.string.contact_dial_failed)
    val mailFailed = stringResource(Res.string.contact_mail_failed)
    val openFailed = stringResource(Res.string.open_link_failed)

    fun notify(message: String) {
        snackbar.currentSnackbarData?.dismiss()
        scope.launch { snackbar.showSnackbar(message) }
    }

    val copy: (String) -> Unit = { value ->
        scope.launch {
            try {
                clipboard.writePlainText(value)
                notify(copied)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                notify(copyFailed)
            }
        }
    }
    return ContactActions(
        open = { method ->
            val uri = method.uri
            if (uri == null) copy(method.value)
            else try {
                handler.openUri(uri)
            } catch (_: Exception) {
                notify(
                    when (method.type) {
                        ContactType.Phone -> dialFailed
                        ContactType.Email -> mailFailed
                        else -> openFailed
                    }
                )
            }
        },
        copy = copy,
    )
}
