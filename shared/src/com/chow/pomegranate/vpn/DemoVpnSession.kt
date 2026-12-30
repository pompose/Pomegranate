package com.chow.pomegranate.vpn

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chow.pomegranate.repository.presetDemoIds
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.time.Clock

/** Owned by the demo mode's store, so returning to the page preserves a simulated connection. */
internal class DemoVpnSession : ViewModel() {
    val connection = VpnConnectionState { stop() }
    var notificationsEnabled by mutableStateOf(false)
    private var saved: VpnProfiles? = null
    private var transition: Job? = null

    fun profiles(currentId: String?): VpnProfiles {
        saved?.let { return it }
        val site = VpnSite()
        val accounts = if (currentId == null) emptyList() else listOf(
            VpnAccount(site, currentId),
            VpnAccount(site, presetDemoIds.first { it != currentId }, "campus-demo"),
        )
        return VpnProfiles(site, accounts).also { saved = it }
    }

    fun save(profiles: VpnProfiles) {
        saved = profiles
    }

    fun connect(site: VpnSite, user: String? = null) {
        if (connection.status.value.busy) return
        notificationsEnabled = true
        connection.begin(automatic = false)
        connection.activeUser = user
        connection.activeSite = site
        connection.transition(VpnStatus.Connecting)
        transition = viewModelScope.launch {
            delay(1500)
            connection.traffic.value = VpnSpeed(12_800, 1_572_864)
            connection.records.refresh = refresh@{
                val history = connection.records.history.value
                if (!history.watching || history.entries.isNotEmpty()) return@refresh
                val now = Clock.System.now().epochSeconds
                connection.records.publish(history.epoch, listOf(
                    VpnRecord("192.0.2.10", 443, 6, 12_800, 1_572_864, now, listOf("jwxt.gdufe.edu.cn")),
                    VpnRecord("192.0.2.11", 80, 6, 960, 12_600, now - 1, listOf("lib.gdufe.edu.cn")),
                ))
            }
            connection.transition(VpnStatus.Online)
            val samples = listOf(
                VpnSpeed(8_192, 836_608), VpnSpeed(18_432, 2_621_440),
                VpnSpeed(768, 92_160), VpnSpeed(12_800, 1_572_864),
            )
            var index = 0
            while (isActive) {
                val _ = connection.traffic.subscriptionCount.first { it > 0 }
                delay(1500)
                val sample = samples[index]
                connection.traffic.value = sample
                index = (index + 1) % samples.size
            }
        }
    }

    fun stop(reason: VpnStatus = VpnStatus.Idle) {
        if (!connection.status.value.canStop) return
        transition?.cancel()
        connection.traffic.value = null
        connection.transition(VpnStatus.Stopping)
        transition = viewModelScope.launch {
            delay(200)
            connection.activeSite = null
            connection.transition(reason)
        }
    }
}
