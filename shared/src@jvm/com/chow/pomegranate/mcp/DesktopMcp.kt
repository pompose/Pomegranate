package com.chow.pomegranate.mcp

import androidx.navigation3.runtime.NavKey
import com.chow.pomegranate.BuildConfig
import com.chow.pomegranate.session.LocalAccount
import com.chow.pomegranate.ui.screen.login.LoginVerification
import com.chow.pomegranate.ui.screen.settings.McpVerificationRoute
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.SecureRandom
import java.util.Base64

internal sealed interface McpStatus {
    data object Off : McpStatus
    data object Starting : McpStatus
    data object Stopping : McpStatus
    data object Failed : McpStatus
    class Running(val url: String, val token: String, val permissions: McpPermissions = McpPermissions(), val guest: Boolean = false) : McpStatus
}

internal const val DEFAULT_PORT = 17686
internal val portRange = 1024..65535
internal enum class PortChange { Saved, Busy, Failed }

// The connection belongs to the desktop window. Only the tool handlers are account-scoped.
internal class DesktopMcp {
    private val prompt = MutableStateFlow<McpPrompt?>(null)
    val pending = prompt.asStateFlow()
    private val permissionErrors = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val saveErrors = permissionErrors.asSharedFlow()
    private val state = MutableStateFlow<McpStatus>(McpStatus.Off)
    val status = state.asStateFlow()
    private var job: Job? = null
    private var restored = false
    @Volatile private var revoke = false
    @Volatile var navigate: (suspend (NavKey) -> Unit)? = null
    @Volatile var verify: (suspend (LoginVerification) -> Unit)? = null
    @Volatile var challenge: Pair<McpVerificationRoute, LoginVerification>? = null
    suspend fun showVerification(verification: LoginVerification) {
        verify?.invoke(verification) ?: throw QueryError("Verification unavailable.")
    }

    private val changes = Mutex()
    private var connection: Connection? = null

    fun start(
        scope: CoroutineScope, accounts: Flow<LocalAccount?>,
        port: Int, startup: McpStartup? = null, restore: Boolean = false,
        register: McpTools.(LocalAccount?) -> Unit,
    ) {
        require(port == 0 || port in portRange)
        if (job?.isCompleted == false || restore && restored) return
        restored = true
        revoke = false
        state.value = McpStatus.Starting
        job = scope.launch(Dispatchers.IO) {
            try {
                val saved = if (restore) startup?.restore(port) ?: return@launch else null
                val token = saved ?: Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also(SecureRandom()::nextBytes))
                val current = Connection(coroutineContext.job, token, startup, port)
                changes.withLock {
                    connection = current
                    current.bind()
                    if (saved == null) startup?.save(port, token)
                }
                accounts.distinctUntilChanged().collect { owner ->
                    changes.withLock {
                        if (accounts.first() == owner) current.refresh(owner, accounts, register)
                    }
                }
                awaitCancellation()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                revoke = true
                state.value = McpStatus.Failed
            } finally {
                nonCancellable {
                    changes.withLock {
                        try {
                            connection?.close()
                        } finally {
                            connection = null
                            if (revoke && startup != null) {
                                try {
                                    startup.clear()
                                } catch (_: Exception) {
                                    state.value = McpStatus.Failed
                                }
                            }
                            if (state.value != McpStatus.Failed) state.value = McpStatus.Off
                        }
                    }
                }
            }
        }
    }

    fun stop() {
        if (job?.isActive != true) return
        denyPending()
        revoke = true
        state.value = McpStatus.Stopping
        job?.cancel()
    }

    private fun denyPending() {
        prompt.getAndUpdate { null }?.decision?.complete(Decision.Deny)
    }

    suspend fun changePort(expected: McpStatus.Running, port: Int): PortChange = withContext(Dispatchers.IO) {
        require(port in portRange)
        changes.withLock {
            val active = connection
            if (state.value !== expected || active == null) return@withLock PortChange.Failed
            nonCancellable { active.move(expected, port) }
        }
    }

    private inner class Connection(
        val lifetime: Job, val token: String, val startup: McpStartup?, var port: Int,
    ) {
        private var listener = McpListener(port, token, lifetime)
        private val access = startup?.restoredRules.orEmpty().toMutableMap()
        @Volatile private var server: Server? = null
        private val url get() = "http://127.0.0.1:$port/mcp"

        suspend fun bind() {
            port = listener.bind()
        }

        suspend fun move(previous: McpStatus.Running, next: Int): PortChange {
            if (next == port) return PortChange.Saved
            val current = server ?: return PortChange.Failed
            val candidate = McpListener(next, token, lifetime)
            val old = listener
            var paused = false
            try {
                candidate.bind()
                if (old.detach(onlyIfIdle = true) == null) return PortChange.Busy
                paused = true
                if (!lifetime.isActive) return PortChange.Failed
                startup?.changePort(next)
                listener = candidate
                port = next
                candidate.attach(current)
                state.update { if (it === previous) McpStatus.Running(url, token, previous.permissions, previous.guest) else it }
                return PortChange.Saved
            } catch (_: Exception) {
                return PortChange.Failed
            } finally {
                if (listener === old) {
                    if (paused) old.attach(current)
                    candidate.stop()
                } else old.stop()
            }
        }

        suspend fun refresh(owner: LocalAccount?, accounts: Flow<LocalAccount?>, register: McpTools.(LocalAccount?) -> Unit) {
            val previous = state.value as? McpStatus.Running
            val old = server
            val drained = listener.detach()
            server = null
            denyPending()
            try {
                previous?.permissions?.retire()?.let { access.putAll(it) }
                lifetime.ensureActive()
                val next = Server(
                    Implementation("pomegranate", BuildConfig.versionName),
                    ServerOptions(ServerCapabilities(tools = ServerCapabilities.Tools(listChanged = false))),
                )
                server = next
                val permissions = McpPermissions(startup) { permissionErrors.tryEmit(Unit) }
                McpTools(
                    next, { lifetime.isActive && accounts.first() == owner && server === next }, prompt, permissions,
                    accountLock = changes,
                    awaitingVerification = { challenge != null },
                    awaitAccountChange = {
                        if (accounts.first() != owner) {
                            val published = withTimeoutOrNull(5_000) {
                                state.first { (it as? McpStatus.Running)?.permissions !== permissions }
                            }
                            if (published !is McpStatus.Running) throw QueryError("Refresh the tool list before continuing.")
                        }
                    },
                    navigate = { route ->
                        navigate?.invoke(route) ?: throw QueryError("App window unavailable.")
                    },
                ).register(owner)
                permissions.set(access)
                lifetime.ensureActive()
                listener.attach(next)
                state.update {
                    if (it === (previous ?: McpStatus.Starting)) McpStatus.Running(url, token, permissions, guest = owner == null)
                    else it
                }
            } finally {
                if (old != null) nonCancellable {
                    // The switch response is still being sent through the previous server.
                    try {
                        withTimeout(2_000) { drained?.await() }
                    } catch (_: TimeoutCancellationException) {
                        // A stalled client cannot keep the old account's sessions alive.
                    } finally {
                        old.close()
                    }
                }
            }
        }

        suspend fun close() {
            denyPending()
            try {
                listener.stop()
            } finally {
                server?.close()
            }
        }
    }
}
