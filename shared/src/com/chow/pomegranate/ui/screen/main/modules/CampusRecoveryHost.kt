package com.chow.pomegranate.ui.screen.main.modules

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.chow.pomegranate.*
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.LocalAppLanguage
import com.chow.pomegranate.i18n.text
import com.chow.pomegranate.network.ConnectionPolicy
import com.chow.pomegranate.network.WebVpnSession
import com.chow.pomegranate.repository.AppPreferenceRepository
import com.chow.pomegranate.session.AcademicAction
import com.chow.pomegranate.session.SecureStore
import com.chow.pomegranate.session.SessionManager
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.vpn.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import org.koin.compose.koinInject
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource

@Composable
internal fun VpnFeedbackEffect(connection: VpnConnectionState, snackbar: SnackbarHostState) {
    val language = LocalAppLanguage.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val preferences = koinInject<AppPreferenceRepository>()
    LaunchedEffect(connection, preferences) {
        preferences.observe(vpnRecordPreferenceKey(connection !== VpnState)).collect {
            connection.records.enable(it == "true")
        }
    }
    LaunchedEffect(connection, snackbar, language, lifecycle) {
        connection.messages.collectLatest { resource ->
            if (resource == null) return@collectLatest
            // Android may deliver a VPN permission denial before the activity resumes.
            val _ = lifecycle.currentStateFlow.first { it == Lifecycle.State.RESUMED }
            snackbar.showSnackbar(language.text(resource), withDismissAction = true, duration = SnackbarDuration.Long)
        }
    }
}

internal suspend fun askCampusVpn(snackbar: SnackbarHostState, language: AppLanguage): Boolean =
    snackbar.showSnackbar(
        message = language.text(Res.string.vpn_recover),
        actionLabel = language.text(Res.string.vpn_connect),
        withDismissAction = true,
        duration = SnackbarDuration.Long,
    ) == SnackbarResult.ActionPerformed

@Composable
internal fun CampusRecoveryHost(session: SessionManager, snackbar: SnackbarHostState) {
    if (!campusVpnAvailable) return
    val vpn = koinInject<WebVpnSession>()
    val recovery = vpn.campusRecovery
    val preferences = koinInject<AppPreferenceRepository>()
    val store = koinInject<SecureStore>()
    val language = LocalAppLanguage.current
    val access = rememberGuardedAccess {}
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val stack = LocalBackStack.current
    val destination = stack.lastOrNull()
    var prompt by remember { mutableStateOf<CompletableDeferred<Boolean>?>(null) }
    var stoppedUntil by remember { mutableStateOf(TimeSource.Monotonic.markNow()) }
    val status = VpnState.status
    LaunchedEffect(status, access) {
        var previous = status.value
        var announced = false
        status.collect { next ->
            if (previous != next && next == VpnStatus.Online && !VpnState.automaticSession) {
                announced = true
                access.notifyStatus?.let { post -> launch { post(next) } }
            }
            if (previous.busy && !next.busy) {
                stoppedUntil = TimeSource.Monotonic.markNow() + 1.minutes
                recovery.muted = null
                if (announced) access.notifyStatus?.let { post -> launch { post(next) } }
                announced = false
            }
            previous = next
        }
    }
    if (destination == CampusVpnRoute || destination is CampusVpnAccountRoute ||
        destination == CampusVpnRecordsRoute || destination == CampusVpnRecordsHelpRoute
    ) return
    DisposableEffect(destination, lifecycle, access, recovery, language) {
        var disposed = false
        val handler: suspend (AcademicRequest) -> Boolean = { request ->
            withContext(Dispatchers.Main.immediate) {
                fun stale() = disposed || stack.lastOrNull() != destination || session.isDemoMode ||
                    vpn.state.value.policy != ConnectionPolicy.Automatic ||
                    (!request.login && session.userId.value != request.owner)
                fun foreground() = !stale() && lifecycle.currentState == Lifecycle.State.RESUMED
                if (!foreground() || status.value.busy || status.value == VpnStatus.Paused ||
                    !stoppedUntil.hasPassedNow()) return@withContext false
                val mode = VpnPreference.read(preferences.get(VPN_PREFERENCE))
                if (mode == VpnPreference.Manual) return@withContext false
                val network = access.inspect()
                val key = Triple(request.owner, network.key, mode)
                val action = network.recoveryAction(mode, currentCoroutineContext()[AcademicAction.Key] != null)
                if (action == RecoveryAction.Skip || key == recovery.muted) return@withContext false
                val automatic = action == RecoveryAction.Connect
                // Never send academic credentials to a custom endpoint or switch to a different VPN profile.
                val account = withContext(Dispatchers.IO) {
                    val profiles = VpnProfiles.read(store)
                    val school = VpnSite()
                    val saved = profiles.accounts.firstOrNull { it.matches(school, request.owner) }
                    val password = if (request.login) request.password()
                        else saved?.password ?: withTimeoutOrNull(1500) { request.password() }
                    if (password.isNullOrBlank()) null else VpnAccount(saved?.site ?: school, request.owner, password)
                } ?: return@withContext false
                if (!foreground() || status.value.busy || "jwxt.gdufe.edu.cn" !in account.site.rules) return@withContext false
                if (!supportsAutomaticVpn && withContext(Dispatchers.IO) { lookupVpnIpv4(account.site.host).isEmpty() }) {
                    return@withContext false
                }
                if (!automatic) {
                    recovery.muted = key
                    val reply = CompletableDeferred<Boolean>()
                    prompt = reply
                    try {
                        if (withTimeoutOrNull(15_000) { reply.await() } != true) return@withContext false
                    } finally {
                        prompt = null
                    }
                }
                if (!foreground() || status.value.busy) return@withContext false
                val routes = resolveVpnRules(account.site.rules)
                if (!foreground() || VpnPreference.read(preferences.get(VPN_PREFERENCE)) != mode) return@withContext false
                if (routes.isEmpty() || network.key != access.inspect().key) {
                    if (!automatic) VpnState.report(if (routes.isEmpty()) VpnStatus.RouteError else VpnStatus.NetworkChanged)
                    return@withContext false
                }
                if (!access.connect(account.site, account.user, checkNotNull(account.password), routes, automatic, ::stale)) {
                    return@withContext false
                }
                if (status.first { it != VpnStatus.Connecting } != VpnStatus.Online) return@withContext false
                !stale()
            }
        }
        recovery.handler.value = handler
        onDispose {
            disposed = true
            prompt?.complete(false)
            val _ = recovery.handler.compareAndSet(handler, null)
        }
    }
    val foreground by lifecycle.currentStateFlow.collectAsState()
    val answer = prompt
    LaunchedEffect(answer, foreground) {
        if (answer != null) {
            try {
                if (foreground == Lifecycle.State.RESUMED) answer.complete(askCampusVpn(snackbar, language))
            } finally {
                answer.complete(false)
            }
        }
    }
}
