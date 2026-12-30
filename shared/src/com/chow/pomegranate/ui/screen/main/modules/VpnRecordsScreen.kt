package com.chow.pomegranate.ui.screen.main.modules

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.twotone.History
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.chow.pomegranate.*
import com.chow.pomegranate.ui.component.BackIconButton
import com.chow.pomegranate.ui.component.EmptyContent
import com.chow.pomegranate.ui.component.PomTopAppBar
import com.chow.pomegranate.ui.component.withoutBottom
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.navigation.popDestination
import com.chow.pomegranate.vpn.*
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.datetime.TimeZoneContext
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Instant

@Composable
internal fun VpnRecordsScreen(connection: VpnConnectionState) {
    val stack = LocalBackStack.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val log = connection.records
    val history by log.history.collectAsStateWithLifecycle()
    val records = history.entries
    val status by connection.status.collectAsStateWithLifecycle()
    LaunchedEffect(lifecycle, log, status, history.enabled) {
        if (!history.enabled || status != VpnStatus.Online) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            log.watch(true)
            try {
                val refresh = log.refresh ?: awaitCancellation()
                while (true) {
                    refresh()
                    delay(1000)
                }
            } finally {
                log.watch(false)
            }
        }
    }
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            PomTopAppBar(
                title = { Text(stringResource(Res.string.vpn_records)) },
                navigationIcon = { BackIconButton({ stack.popDestination() }) },
                actions = {
                    IconButton(onClick = {
                        if (stack.lastOrNull() == CampusVpnRecordsRoute) stack.add(CampusVpnRecordsHelpRoute)
                    }) {
                        Icon(Icons.AutoMirrored.Rounded.HelpOutline, stringResource(Res.string.vpn_records_help))
                    }
                },
            )
        },
    ) { padding ->
        val viewport = padding.withoutBottom()
        val bottom = PaddingValues(bottom = padding.calculateBottomPadding())
        Box(Modifier.fillMaxSize().padding(viewport).consumeWindowInsets(viewport), contentAlignment = Alignment.TopCenter) {
            if (records.isEmpty()) {
                EmptyContent(
                    contentPadding = bottom,
                    message = stringResource(Res.string.vpn_records_empty),
                    icon = Icons.TwoTone.History,
                )
            } else {
                LazyVerticalGrid(
                    GridCells.Adaptive(312.dp), Modifier.widthIn(max = 1040.dp).fillMaxWidth(),
                    contentPadding = PaddingValues(16.dp) + bottom,
                    verticalArrangement = Arrangement.spacedBy(10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(records, key = { it.transport + it.destination }) { record -> RecordItem(record) }
                }
            }
        }
    }
}

@Composable
internal fun VpnRecordsHelpDialog() {
    val stack = LocalBackStack.current
    val dismiss = {
        if (stack.lastOrNull() == CampusVpnRecordsHelpRoute) stack.popDestination()
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(Res.string.vpn_records_help)) },
        text = {
            Text(stringResource(Res.string.vpn_records_note), Modifier.verticalScroll(rememberScrollState()))
        },
        confirmButton = {
            TextButton(onClick = dismiss) { Text(stringResource(Res.string.got_it)) }
        },
    )
}

@Composable
private fun RecordItem(record: VpnRecord) {
    val time = Instant.fromEpochSeconds(record.lastActive).toLocalDateTime(TimeZoneContext.System.currentTimeZone()).time
    val colors = MaterialTheme.colorScheme
    val service = when (record.domains.singleOrNull()) {
        "jwxt.gdufe.edu.cn" -> stringResource(Res.string.academic_affairs_system)
        "2ketang.gdufe.edu.cn" -> stringResource(Res.string.extracurricular_activities)
        "lib.gdufe.edu.cn" -> stringResource(Res.string.library)
        "authserver.gdufe.edu.cn" -> stringResource(Res.string.vpn_auth_service)
        else -> null
    }
    val title = service ?: record.domains.singleOrNull()
        ?: if (record.domains.isEmpty()) record.destination
        else stringResource(Res.string.vpn_shared_destination, record.domains.size)
    Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceContainerLow) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.padding(end = 8.dp), style = MaterialTheme.typography.titleMedium)
                Text(record.transport, style = MaterialTheme.typography.labelLarge, color = colors.primary)
            }
            if (record.domains.isNotEmpty()) {
                val label = if (service == null && record.domains.size == 1) record.destination
                    else record.domains.joinToString(" · ", truncated = "…", limit = 2) + "  ·  " + record.destination
                Text(label, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("↑ ${vpnBytes(record.sent)}   ↓ ${vpnBytes(record.received)}", Modifier.padding(end = 8.dp),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                Text(listOf(time.hour, time.minute, time.second).joinToString(":") { it.toString().padStart(2, '0') },
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}
