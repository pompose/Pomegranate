package com.chow.pomegranate.ui.screen.feature

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.Description
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.chow.pomegranate.Res
import com.chow.pomegranate.details
import com.chow.pomegranate.no_details_available
import com.chow.pomegranate.retry
import com.chow.pomegranate.ui.component.*
import com.chow.pomegranate.ui.navigation.LocalBackStack
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun StudyDetailScreen(
    route: StudyDetailRoute,
    viewModel: StudyDetailViewModel = koinViewModel()
) {
    if (route.academicProgress != null) {
        AcademicProgressDetailScreen(route)
        return
    }
    val backStack = LocalBackStack.current
    val state by viewModel.state.collectAsState()
    val sections = remember(route, state) {
        val source = if (route.teacherId == null && route.eventId == null) route.sections
        else state.takeIf { it.route == route }?.sections
        source?.filter { it.fields.isNotEmpty() }
    }
    val error = state.takeIf { it.route == route }?.error
    LaunchedEffect(route) { viewModel.load(route) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val twoPane = isStudyTwoPane()
    Scaffold(topBar = {
        PomTopAppBar(title = { Text(stringResource(Res.string.details)) }, navigationIcon = {
            if (!twoPane) BackIconButton(onClick = { backStack.removeLastOrNull() })
        })
    }, floatingActionButton = { BackToTopButton(listState) }, bottomBar = {
        if (route.action != null) Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            StudyCourseActionButton(
                route,
                Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp)
            )
        }
    }) { padding ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            when {
                error != null -> Column(
                    Modifier.fillMaxSize().padding(padding),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    ErrorContent(error, modifier = Modifier.weight(1f))
                    TextButton(onClick = { viewModel.load(route, force = true) }) {
                        Text(
                            stringResource(Res.string.retry)
                        )
                    }
                }

                sections == null -> LoadingContent(contentPadding = padding)
                sections.isEmpty() -> EmptyContent(
                    contentPadding = padding,
                    icon = Icons.TwoTone.Description,
                    message = stringResource(Res.string.no_details_available)
                )

                else -> AnimatedLazyColumn(
                    Modifier.widthIn(max = 800.dp).fillMaxSize(),
                    state = listState,
                    contentPadding = padding + PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                studyTitleText(route),
                                style = MaterialTheme.typography.headlineSmall
                            )
                            if (route.summary.isNotBlank()) Text(
                                route.summary, style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    items(sections) { StudySectionContent(it) }
                }
            }
        }
    }
}
