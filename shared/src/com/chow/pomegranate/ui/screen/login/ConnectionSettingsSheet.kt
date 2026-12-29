package com.chow.pomegranate.ui.screen.login

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation3.runtime.NavKey
import com.chow.pomegranate.Res
import com.chow.pomegranate.auto
import com.chow.pomegranate.connection_direct
import com.chow.pomegranate.connection_proxy
import com.chow.pomegranate.connection_setting_failed
import com.chow.pomegranate.i18n.LocalAppLanguage
import com.chow.pomegranate.i18n.text
import com.chow.pomegranate.connect_webvpn
import com.chow.pomegranate.automatic_connection_description
import com.chow.pomegranate.connected_as
import com.chow.pomegranate.connection_change_sign_in_again
import com.chow.pomegranate.connection_method
import com.chow.pomegranate.connection_required_suffix
import com.chow.pomegranate.direct_connection_description
import com.chow.pomegranate.direct_suffix
import com.chow.pomegranate.disconnect
import com.chow.pomegranate.done
import com.chow.pomegranate.network.*
import com.chow.pomegranate.proxy_suffix
import com.chow.pomegranate.repository.DemoModeRepository
import com.chow.pomegranate.ui.screen.main.modules.campusVpnAvailable
import com.chow.pomegranate.vpn_connection_description
import com.chow.pomegranate.campus_vpn
import com.chow.pomegranate.session.SessionManager
import com.chow.pomegranate.sign_in_through_webvpn
import com.chow.pomegranate.ui.component.*
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.webvpn_connection_description
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.annotation.KoinViewModel

@Serializable
data object ConnectionSettingsRoute : NavKey

@KoinViewModel
class ConnectionSettingsViewModel(
    private val vpn: WebVpnSession, private val session: SessionManager,
    private val demo: DemoModeRepository,
) : ViewModel() {
    val state = if (demo.enabled.value == true) demo.webVpn else vpn.state
    val busy: StateFlow<Boolean>
        field = MutableStateFlow(false)
    private val events = Channel<StringResource>(Channel.BUFFERED)
    val messages = events.receiveAsFlow()

    init {
        viewModelScope.launch { if (!demo.isEnabled()) vpn.initialize() }
    }

    private fun run(block: suspend () -> Unit) {
        if (busy.value) return
        busy.value = true
        viewModelScope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                events.send(Res.string.connection_setting_failed)
            } finally {
                busy.value = false
            }
        }
    }

    fun policy(value: ConnectionPolicy, done: () -> Unit) = run {
        if (state.value.policy != value) {
            if (demo.isEnabled()) {
                demo.webVpn.update { it.copy(policy = value, automaticProxyServices = emptySet(), revision = it.revision + 1) }
            } else {
                // Direct and the system tunnel share the same campus URLs and login cookies.
                if (NetworkService.entries.any { state.value.usesProxy(it) != (value == ConnectionPolicy.Proxy) }) {
                    session.logout()
                }
                vpn.setPolicy(value)
            }
        }
        done()
    }

    fun disconnect() = run {
        if (demo.isEnabled()) {
            demo.webVpn.update { WebVpnState(policy = it.policy, revision = it.revision + 1) }
            return@run
        }
        session.logout()
        vpn.disconnect()
    }
}

@Composable
internal fun connectionPolicyLabel(policy: ConnectionPolicy): String = stringResource(
    when (policy) {
        ConnectionPolicy.Automatic -> Res.string.auto
        ConnectionPolicy.Direct -> Res.string.connection_direct
        ConnectionPolicy.CampusVpn -> Res.string.campus_vpn
        ConnectionPolicy.Proxy -> Res.string.connection_proxy
    }
)

@Composable
internal fun ConnectionModeCard(service: NetworkService, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val vpn = koinInject<WebVpnSession>()
    val demo = koinInject<DemoModeRepository>()
    val state by (if (demo.enabled.value == true) demo.webVpn else vpn.state).collectAsState()
    val stack = LocalBackStack.current
    LaunchedEffect(vpn) { if (!demo.isEnabled()) vpn.initialize() }
    Surface(
        onClick = { stack.add(ConnectionSettingsRoute) }, enabled = enabled, modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(Icons.Outlined.Language, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(Res.string.connection_method),
                    Modifier.padding(end = 12.dp),
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    connectionPolicyLabel(state.policy) + when {
                        state.policy == ConnectionPolicy.Direct || state.policy == ConnectionPolicy.CampusVpn -> ""
                        state.usesProxy(service) && state.stage !in setOf(
                            WebVpnStage.Connected,
                            WebVpnStage.Restoring
                        ) -> stringResource(Res.string.connection_required_suffix)

                        state.policy == ConnectionPolicy.Proxy -> ""
                        state.usesProxy(service) -> stringResource(Res.string.proxy_suffix)
                        else -> stringResource(Res.string.direct_suffix)
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
internal fun AutomaticRoute() {
    val label = stringResource(Res.string.automatic_connection_description)
    val style = MaterialTheme.typography.bodyMedium
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    val arrow = with(LocalDensity.current) { 15.sp.toDp() }
    FlowRow(
        modifier = Modifier.clearAndSetSemantics { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(connectionPolicyLabel(ConnectionPolicy.Direct), style = style, color = color)
        for (step in listOf(ConnectionPolicy.CampusVpn, ConnectionPolicy.Proxy)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(arrow), tint = color)
                Text(connectionPolicyLabel(step), style = style, color = color)
            }
        }
    }
}

@Composable
internal fun ConnectionSettingsSheet(viewModel: ConnectionSettingsViewModel = koinViewModel()) {
    val state by viewModel.state.collectAsState()
    val busy by viewModel.busy.collectAsState()
    val stack = LocalBackStack.current
    // ModalBottomSheet 使用独立窗口，提示需在当前弹层中显示；沿用统一的安全间距。
    val snackbar = remember { SnackbarHostState() }
    val language = LocalAppLanguage.current
    LaunchedEffect(viewModel, language) {
        viewModel.messages.collect {
            snackbar.showSnackbar(
                language.text(it)
            )
        }
    }
    LaunchedEffect(state.message, language) {
        val text = when (val message = state.message) {
            is WebVpnMessage.Local -> language.text(message.resource)
            is WebVpnMessage.Remote -> message.text
            null -> return@LaunchedEffect
        }
        snackbar.showSnackbar(text)
    }
    val height =
        with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() * .85f }
    Box(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = height).verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(stringResource(Res.string.connection_method), style = MaterialTheme.typography.titleLarge)
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ConnectionPolicy.entries.forEach { policy ->
                    if (policy == ConnectionPolicy.CampusVpn && !campusVpnAvailable) return@forEach
                    val selected = state.policy == policy
                    val description = when (policy) {
                        ConnectionPolicy.Automatic -> Res.string.automatic_connection_description
                        ConnectionPolicy.Direct -> Res.string.direct_connection_description
                        ConnectionPolicy.CampusVpn -> Res.string.vpn_connection_description
                        ConnectionPolicy.Proxy -> Res.string.webvpn_connection_description
                    }
                    Surface(
                        selected = selected,
                        enabled = !busy,
                        onClick = {
                            viewModel.policy(policy) {
                                if (policy != ConnectionPolicy.Proxy && stack.lastOrNull() == ConnectionSettingsRoute) {
                                    stack.removeLastOrNull()
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().semantics { role = Role.RadioButton },
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else androidx.compose.ui.graphics.Color.Transparent,
                        shape = MaterialTheme.shapes.large,
                    ) {
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(when (policy) {
                                ConnectionPolicy.Automatic -> Icons.Outlined.SwapVert
                                ConnectionPolicy.Direct -> Icons.Outlined.Wifi
                                ConnectionPolicy.CampusVpn -> Icons.Outlined.VpnKey
                                ConnectionPolicy.Proxy -> Icons.Outlined.Language
                            }, null)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(connectionPolicyLabel(policy), style = MaterialTheme.typography.titleMedium)
                                if (policy == ConnectionPolicy.Automatic) AutomaticRoute()
                                else Text(stringResource(description), style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (selected) Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
            if (state.policy == ConnectionPolicy.Proxy || state.stage == WebVpnStage.Connected) {
                HorizontalDivider()
                Text(stringResource(Res.string.connection_change_sign_in_again),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                when (state.stage) {
                    WebVpnStage.Connected -> {
                        Text(
                            stringResource(Res.string.connected_as, state.account),
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            TextButton(onClick = viewModel::disconnect, enabled = !busy) {
                                Text(
                                    stringResource(Res.string.disconnect)
                                )
                            }
                            Button(onClick = { stack.removeLastOrNull() }) { Text(stringResource(Res.string.done)) }
                        }
                    }

                    else -> {
                        Text(
                            stringResource(Res.string.sign_in_through_webvpn),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Button(
                            onClick = {
                                stack.removeLastOrNull()
                                if (stack.lastOrNull() != WebVpnLoginRoute) stack.add(WebVpnLoginRoute)
                            },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(Res.string.connect_webvpn)) }
                    }
                }
            }
        }
        AppSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}
