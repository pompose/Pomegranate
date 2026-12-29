package com.chow.pomegranate.ui.screen.login

import com.chow.pomegranate.*
import com.chow.pomegranate.session.SecureStore
import com.chow.pomegranate.ui.screen.main.modules.GuardedAccess
import com.chow.pomegranate.vpn.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Login uses the module's tunnel, without creating a separate saved VPN account. */
internal suspend fun connectForLogin(
    user: String,
    typed: String,
    demo: DemoVpnSession?,
    access: GuardedAccess?,
    store: SecureStore?,
    savedAcademic: Boolean,
    cancelled: () -> Boolean,
): Boolean {
    val connection = demo?.connection ?: VpnState
    val school = VpnSite()
    if (cancelled()) return false
    if (connection.status.value.busy) {
        if (connection.status.value != VpnStatus.Stopping && connection.activeSite?.address == school.address &&
            (connection.activeUser == null || connection.activeUser == user)
        ) return connection.awaitCampus(user) && !cancelled()
        connection.message(Res.string.vpn_login_conflict)
        return false
    }
    connection.message(null)
    if (demo != null) {
        val site = demo.profiles(user).accounts.firstOrNull { it.matches(school, user) }?.site ?: school
        demo.connect(site, user)
    } else {
        if (access == null || store == null) return false
        if (!access.inspect().available) {
            connection.report(VpnStatus.Offline)
            return false
        }
        // Only reuse routing rules for this account at the school's exact gateway.
        // A custom endpoint must never receive the password from the login form.
        val account = try {
            withContext(Dispatchers.IO) {
                val site = VpnProfiles.read(store).accounts.firstOrNull { it.matches(school, user) }?.site ?: school
                val secret = if (typed.isEmpty() && savedAcademic) store.get(user) else typed
                if (secret.isNullOrBlank()) null else VpnAccount(site, user, secret)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: IllegalArgumentException) {
            connection.report(VpnStatus.Invalid)
            return false
        } catch (_: Exception) {
            connection.message(Res.string.account_operation_failed)
            return false
        }
        if (account == null) {
            connection.message(Res.string.password_required)
            return false
        }
        val routes = resolveVpnRules(account.site.rules)
        if (routes.isEmpty()) {
            connection.report(VpnStatus.RouteError)
            return false
        }
        if (!access.connect(account.site, user, checkNotNull(account.password), routes, false, cancelled)) return false
    }
    return connection.awaitCampus(user) && !cancelled()
}

private suspend fun VpnConnectionState.awaitCampus(user: String): Boolean {
    val result = withTimeoutOrNull(60_000) { status.first { it != VpnStatus.Connecting } }
    if (result == null) {
        if (status.value == VpnStatus.Connecting && activeUser == user) stop()
        message(VpnStatus.Timeout.label)
    }
    return result == VpnStatus.Online && activeSite?.address == VpnSite().address &&
        (activeUser == null || activeUser == user)
}
