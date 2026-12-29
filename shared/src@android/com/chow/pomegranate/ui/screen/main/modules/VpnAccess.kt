package com.chow.pomegranate.ui.screen.main.modules

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.chow.pomegranate.*
import com.chow.pomegranate.vpn.*
import kotlinx.coroutines.CompletableDeferred
import org.jetbrains.compose.resources.stringResource

internal actual val campusVpnAvailable = "arm64-v8a" in Build.SUPPORTED_ABIS
internal actual val supportsAutomaticVpn = true
internal actual val supportsVpnRecords = true
internal actual val vpnNotificationControl = true

@Composable
internal actual fun rememberVpnAccess(settingsFailed: () -> Unit): VpnAccess {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(NotificationManager::class.java) }
    val prefs = remember(context) { context.getSharedPreferences("campus_vpn", Context.MODE_PRIVATE) }
    val labels = VpnLabels(
        stringResource(Res.string.campus_vpn), stringResource(Res.string.connecting),
        stringResource(Res.string.vpn_online), stringResource(Res.string.cancel), stringResource(Res.string.disconnect),
        stringResource(Res.string.vpn_pause),
    )
    LaunchedEffect(labels) { CampusVpnService.updateLabels(labels) }
    fun blocked() = manager.getNotificationChannel(VPN_CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE
    fun enabled() = manager.areNotificationsEnabled() && !blocked()
    var notifications by remember { mutableStateOf(enabled()) }
    LifecycleResumeEffect(context) {
        notifications = enabled()
        onPauseOrDispose {}
    }
    var approval by remember { mutableStateOf<CompletableDeferred<Boolean>?>(null) }
    var notificationResult by remember { mutableStateOf<CompletableDeferred<Unit>?>(null) }
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        approval?.complete(it.resultCode == Activity.RESULT_OK)
        approval = null
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notifications = enabled()
        notificationResult?.complete(Unit)
        notificationResult = null
    }
    fun requestOnce(): Boolean {
        if (Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED ||
            prefs.getBoolean("requested_notifications", false)
        ) return false
        return try {
            prefs.edit { putBoolean("requested_notifications", true) }
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            true
        } catch (_: RuntimeException) {
            false
        }
    }
    fun openSettings() {
        if (requestOnce()) return
        val intent = if (manager.areNotificationsEnabled() && blocked()) {
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_CHANNEL_ID, VPN_CHANNEL)
        } else Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        try {
            context.startActivity(intent.putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        } catch (_: RuntimeException) {
            settingsFailed()
        }
    }
    return VpnAccess(
        inspect = { context.vpnNetwork() },
        authorize = authorize@{ automatic, confirmed ->
            if (approval != null || notificationResult != null) return@authorize false
            if (!automatic) {
                val result = CompletableDeferred<Unit>()
                if (requestOnce()) {
                    notificationResult = result
                    result.await()
                }
            }
            val network = context.vpnNetwork()
            if (!confirmed && network.conflict != VpnConflict.Clear) return@authorize false
            val intent = VpnService.prepare(context) ?: return@authorize true
            if (automatic) return@authorize false
            val result = CompletableDeferred<Boolean>()
            approval = result
            try {
                consent.launch(intent)
            } catch (error: RuntimeException) {
                approval = null
                throw error
            }
            result.await()
        },
        enableNotifications = if (notifications) null else ::openSettings,
    ) { site, user, password, routes ->
        CampusVpnService.connect(context.applicationContext, site, user, password, labels, routes)
    }
}

// Also check visible non-default VPNs. Network visibility alone never grants permission to auto-connect.
@Suppress("DEPRECATION")
private fun Context.vpnNetwork(): VpnNetwork {
    val unknown = VpnNetwork("unknown", false, VpnConflict.Unknown)
    return try {
        val manager = getSystemService(ConnectivityManager::class.java)
        val active = manager.activeNetwork ?: return unknown.copy(available = false)
        val caps = manager.getNetworkCapabilities(active) ?: return unknown
        val vpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) || manager.allNetworks.any {
            manager.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        }
        val conflict = when {
            vpn -> VpnConflict.Other
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) -> VpnConflict.Clear
            else -> VpnConflict.Unknown
        }
        VpnNetwork(
            active.networkHandle.toString(),
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
            conflict,
            prepared = conflict == VpnConflict.Clear && VpnService.prepare(this) == null,
        )
    } catch (_: RuntimeException) {
        unknown
    }
}
