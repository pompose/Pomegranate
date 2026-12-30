package com.chow.pomegranate.ui.screen.main.modules

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.chow.pomegranate.*
import com.chow.pomegranate.vpn.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.stringResource

internal class VpnAccess(
    val inspect: () -> VpnNetwork = { VpnNetwork("unknown", true, VpnConflict.Unknown) },
    val authorize: suspend (automatic: Boolean, switchConfirmed: Boolean) -> Boolean = { automatic, _ -> !automatic },
    val enableNotifications: (() -> Unit)? = null,
    val notifyStatus: (suspend (VpnStatus) -> Unit)? = null,
    val launch: (VpnSite, String, String, Set<Ipv4Route>) -> Unit,
)

@Composable
internal expect fun rememberVpnAccess(settingsFailed: () -> Unit): VpnAccess

internal class GuardedAccess(
    private val platform: State<VpnAccess>,
    private val lifecycle: Lifecycle,
    private val connection: VpnConnectionState = VpnState,
    private val confirm: suspend (VpnConflict) -> Boolean,
) {
    private val access get() = platform.value
    val inspect get() = access.inspect
    val enableNotifications get() = access.enableNotifications
    val notifyStatus get() = access.notifyStatus
    var disposed = false

    suspend fun connect(
        site: VpnSite, user: String, password: String, routes: ResolvedVpnRoutes,
        automatic: Boolean, cancelled: () -> Boolean,
    ): Boolean {
        fun stale() = disposed || cancelled() || connection.status.value.busy
        fun fail(reason: VpnStatus): Boolean {
            if (!automatic && !stale()) connection.report(reason)
            return false
        }
        if (stale()) return false
        if (lifecycle.currentState != Lifecycle.State.RESUMED) return fail(VpnStatus.ServiceError)
        val network = inspect()
        if (!network.available) return fail(VpnStatus.Offline)
        if (automatic && !network.mayAutoConnect(VpnPreference.Automatic)) return false
        val switching = network.conflict != VpnConflict.Clear
        if (switching && !confirm(network.conflict)) return false
        if (stale()) return false
        val authorized = try {
            access.authorize(automatic, switching)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return fail(VpnStatus.Denied)
        }
        if (!authorized) {
            val changed = !switching && inspect().conflict != VpnConflict.Clear
            return fail(if (changed) VpnStatus.NetworkChanged else VpnStatus.Denied)
        }
        // Activity result delivery may precede ON_RESUME.
        if (withTimeoutOrNull(2000) { lifecycle.currentStateFlow.first { it == Lifecycle.State.RESUMED } } == null) {
            return fail(VpnStatus.ServiceError)
        }
        currentCoroutineContext().ensureActive()
        if (stale()) return false
        val latest = inspect()
        if (!latest.available) return fail(VpnStatus.Offline)
        if (!switching && latest.conflict != VpnConflict.Clear) return fail(VpnStatus.NetworkChanged)
        if (automatic && (network.key != latest.key || !latest.mayAutoConnect(VpnPreference.Automatic))) return false
        connection.begin(automatic)
        connection.activeUser = user
        try {
            connection.routeDomains = routes.domains
            access.launch(site, user, password, routes.routes)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            connection.transition(VpnStatus.ServiceError)
            return false
        }
        return true
    }
}

@Composable
internal fun rememberGuardedAccess(settingsFailed: () -> Unit): GuardedAccess {
    val platform = rememberUpdatedState(rememberVpnAccess(settingsFailed))
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var pending by remember { mutableStateOf<Pair<VpnConflict, CompletableDeferred<Boolean>>?>(null) }
    val guard = remember(lifecycle, platform) {
        GuardedAccess(platform, lifecycle) { conflict ->
            val answer = CompletableDeferred<Boolean>()
            pending = conflict to answer
            try {
                answer.await()
            } finally {
                if (pending?.second === answer) pending = null
            }
        }
    }
    DisposableEffect(guard) {
        onDispose {
            guard.disposed = true
            pending?.second?.complete(false)
        }
    }
    pending?.let { (conflict, answer) ->
        AlertDialog(
            onDismissRequest = { answer.complete(false) },
            title = { Text(stringResource(Res.string.vpn_switch_title)) },
            text = { Text(stringResource(if (conflict == VpnConflict.Other) Res.string.vpn_switch_other else Res.string.vpn_switch_unknown)) },
            confirmButton = {
                TextButton(onClick = { answer.complete(true) }) { Text(stringResource(Res.string.vpn_switch_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { answer.complete(false) }) { Text(stringResource(Res.string.cancel)) }
            },
        )
    }
    return guard
}
