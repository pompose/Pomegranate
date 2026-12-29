package com.chow.pomegranate.vpn

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chow.pomegranate.Res
import com.chow.pomegranate.account_operation_failed
import com.chow.pomegranate.session.LocalAccount
import com.chow.pomegranate.session.SecureStore
import com.chow.pomegranate.session.SessionManager
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Keep failed attempts across configuration changes, never in a saved-state Bundle. */
internal class VpnForm(
    private val store: SecureStore?,
    private val session: SessionManager,
    val demo: DemoVpnSession? = null,
) : ViewModel() {
    val connection = demo?.connection ?: VpnState
    var profiles by mutableStateOf(VpnProfiles())
        private set
    private var current by mutableStateOf<LocalAccount?>(null)
    fun isAcademicAccount(site: VpnSite, id: String): Boolean =
        site.address == VpnSite().address && id.isNotBlank() && id.trim() == current?.userId

    private var academicIds by mutableStateOf(emptyList<String>())
    fun suggestions(input: String): List<String> {
        val prefix = input.trim()
        return academicIds.filter { it.startsWith(prefix) }
    }

    val canReuse get() = isAcademicAccount(profiles.site, user)
    private val academicAccount: VpnAccount?
        get() = current?.userId?.takeIf { it.isNotBlank() }?.let { VpnAccount(VpnSite(), it) }

    // A signed-in student can connect without creating a second saved credential.
    val accounts: List<VpnAccount>
        get() {
            val implicit = academicAccount ?: return profiles.accounts
            return if (profiles.accounts.any { it.matches(implicit.site, implicit.user) }) profiles.accounts
            else listOf(implicit) + profiles.accounts
        }

    val selectedAccount get() = accounts.firstOrNull { it.matches(profiles.site, user) }
    var connectRequested by mutableStateOf(false)
        private set
    var user by mutableStateOf("")
        private set
    var password by mutableStateOf(TextFieldState())
        private set
    var authorizing by mutableStateOf(false)
    var loading by mutableStateOf(true)
        private set
    var saving by mutableStateOf(false)
        private set

    // Unremembered input for an inactive account lives only until selection or leaving this page.
    private val pendingPasswords = mutableMapOf<VpnAccount, TextFieldState>()

    init {
        viewModelScope.launch {
            combine(session.localAccount, session.accounts) { account, accounts ->
                val saved = accounts.filter { it.isDemo == (demo != null) }
                val active = account?.takeIf { local ->
                    local.isDemo == (demo != null) &&
                        saved.none { it.userId == local.userId && !it.target.academic }
                }
                val ids = saved.filter { it.target.academic }.map { it.userId }
                active to (listOfNotNull(active?.userId) + ids).distinct()
            }.collect { (account, ids) ->
                academicIds = ids
                val follow = profiles.accounts.none { it.matches(profiles.site, user) } && profiles.site.address == VpnSite().address &&
                    !authorizing && !connection.status.value.busy && password.text.isEmpty() &&
                    user == current?.userId.orEmpty()
                current = account
                if (demo != null && loading) {
                    profiles = demo.profiles(current?.userId)
                    restoreSelection()
                    loading = false
                    return@collect
                }
                if (follow) user = current?.userId.orEmpty()
            }
        }
        if (demo == null) update({ VpnProfiles.read(checkNotNull(store)) }) {
            restoreSelection()
        }
    }

    // A connection started on the login screen overrides the last saved selection in memory.
    private fun restoreSelection() {
        val site = connection.activeSite
        val id = connection.activeUser
        if (site != null && id != null && connection.status.value.canStop) {
            val active = accounts.firstOrNull { it.matches(site, id) } ?: VpnAccount(site, id)
            profiles = profiles.select(active)
            fill(active)
        } else {
            val selected = profiles.selected ?: accounts.firstOrNull { it.site.address == profiles.site.address }
            if (selected != null) fill(selected)
        }
    }

    private fun update(load: () -> VpnProfiles, after: (VpnProfiles) -> Unit) {
        if (saving) return
        saving = true
        // Even an empty store can return immediately during ViewModel construction.
        viewModelScope.launch(Dispatchers.Main) {
            try {
                profiles = withContext(Dispatchers.IO) { load() }
                after(profiles)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                connection.message(Res.string.account_operation_failed)
            } finally {
                loading = false
                saving = false
            }
        }
    }

    private fun persist(next: VpnProfiles, after: (VpnProfiles) -> Unit = {}) {
        if (demo != null) {
            demo.save(next)
            profiles = next
            after(next)
        } else {
            update({ next.also { it.write(checkNotNull(store)) } }, after)
        }
    }

    fun passwordFor(account: VpnAccount): String =
        pendingPasswords[account]?.text?.toString() ?: account.password.orEmpty()

    private fun fill(account: VpnAccount?) {
        user = account?.user.orEmpty()
        password.clearText()
        password = pendingPasswords.remove(account) ?: TextFieldState(account?.password.orEmpty())
        if (!loading) connection.report(VpnStatus.Idle)
    }

    private var authorization: Job? = null

    private fun cancelAuthorization() {
        authorization?.cancel()
        authorization = null
        authorizing = false
    }

    // Show the last tap immediately. The screen starts the next attempt only after teardown.
    fun toggleConnection() {
        when {
            connectRequested -> connectRequested = false
            authorizing -> cancelAuthorization()
            connection.status.value.canStop -> connection.stop()
            selectedAccount != null -> connectRequested = true
        }
    }

    fun requestConnection(account: VpnAccount) {
        if (account.matches(profiles.site, user) && !connection.status.value.busy && !authorizing) {
            connectRequested = true
        }
    }

    fun consumeConnectionRequest() {
        connectRequested = false
    }

    fun supplyPassword(account: VpnAccount, secret: String, remember: Boolean, dismiss: () -> Unit) {
        if (!account.matches(profiles.site, user) || secret.isEmpty()) return
        fun ready() {
            dismiss()
            requestConnection(account)
        }
        if (remember) {
            save(VpnAccount(account.site, account.user, secret), secret, account, ::ready)
        } else {
            password.clearText()
            password = TextFieldState(secret)
            connection.report(VpnStatus.Idle)
            ready()
        }
    }

    fun simulateConnection() {
        if (demo == null || !session.isDemoMode || loading || user.isBlank()) return
        if (!validInput(user.trim(), password.text.toString())) return connection.report(VpnStatus.Invalid)
        demo.connect(profiles.site, user.trim())
    }

    private fun validInput(id: String, secret: String) =
        secret.encodeToByteArray().size <= 1024 && id.encodeToByteArray().size in 1..256 &&
            '\u0000' !in secret && id.none(Char::isISOControl)

    fun start(connect: suspend (VpnSite, String, String, ResolvedVpnRoutes) -> Unit) {
        if (demo != null || session.isDemoMode) {
            authorizing = false
            return
        }
        val site = profiles.site
        val id = user.trim()
        val typed = password.text.toString()
        authorizing = true
        authorization = viewModelScope.launch {
            try {
                val secret = withContext(Dispatchers.IO) {
                    site.resolvePassword(id, typed, session.localAccount.first(), session::currentAcademicPassword)
                }
                when {
                    secret == null -> connection.report(VpnStatus.PasswordRequired)
                    !validInput(id, secret) -> connection.report(VpnStatus.Invalid)
                    else -> {
                        val routes = resolveVpnRules(site.rules)
                        if (routes.isEmpty()) connection.report(VpnStatus.RouteError)
                        else if (!session.isDemoMode && profiles.site == site && user.trim() == id) {
                            connect(site, id, secret, routes)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                connection.report(VpnStatus.InitError)
            } finally {
                if (isActive) authorizing = false
            }
        }
    }

    fun save(
        account: VpnAccount,
        passwordForAttempt: String,
        original: VpnAccount? = null,
        onSaved: () -> Unit,
    ) {
        val saved = original?.takeIf { it in profiles.accounts }
        val selected = selectedAccount
        val editingCurrent = (original ?: account).matches(profiles.site, user)
        val preserve = (connection.status.value.busy || authorizing || connectRequested) && selected != null && !editingCurrent
        val changed = editingCurrent && (!account.matches(profiles.site, user) || account.site.rules != profiles.site.rules ||
            passwordForAttempt != password.text.toString())
        val updated = if (saved == null) profiles.save(account) else profiles.edit(saved, account)
        val next = updated.select(if (preserve) checkNotNull(selected) else account)
        persist(next) {
            pendingPasswords.remove(saved)?.clearText()
            if (account.password == null && passwordForAttempt.isNotEmpty()) {
                pendingPasswords[account] = TextFieldState(passwordForAttempt)
            }
            if (!preserve) {
                if (changed) {
                    cancelAuthorization()
                    connectRequested = false
                    if (connection.status.value.canStop) connection.stop()
                }
                fill(account)
            }
            onSaved()
        }
    }

    fun choose(account: VpnAccount) {
        if (account.matches(profiles.site, user) || saving) return
        val preparing = authorizing
        if (preparing) cancelAuthorization()
        val switching = connection.status.value.canStop
        persist(profiles.select(account)) {
            fill(account)
            if (preparing) connectRequested = true
            if (switching && connection.status.value.canStop) {
                connectRequested = true
                connection.stop()
            }
        }
    }

    fun connected() {
        // Only an explicitly remembered password should still be available after disconnect.
        val saved = profiles.accounts.firstOrNull { it.matches(profiles.site, user) }
        if (saved?.password != password.text.toString()) password.clearText()
    }

    fun delete(account: VpnAccount, onDeleted: () -> Unit = {}) {
        val selected = account.matches(profiles.site, user)
        persist(profiles.without(account)) {
            pendingPasswords.remove(account)?.clearText()
            if (selected) {
                cancelAuthorization()
                connectRequested = false
                if (connection.status.value.canStop) connection.stop()
                fill(it.selected ?: academicAccount)
            }
            onDeleted()
        }
    }

    override fun onCleared() {
        pendingPasswords.values.forEach { it.clearText() }
        pendingPasswords.clear()
        password.clearText()
    }
}
