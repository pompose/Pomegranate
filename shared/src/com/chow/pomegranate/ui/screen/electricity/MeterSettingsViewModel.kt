package com.chow.pomegranate.ui.screen.electricity

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chow.pomegranate.Res
import com.chow.pomegranate.meter_account_duplicate
import com.chow.pomegranate.meter_account_in_use
import com.chow.pomegranate.meter_confirm_failed
import com.chow.pomegranate.meter_login_failed
import com.chow.pomegranate.save_failed
import com.chow.pomegranate.repository.MeterAlertRepository
import com.chow.pomegranate.repository.DemoModeRepository
import com.chow.pomegranate.service.electricity.*
import com.chow.pomegranate.utils.runSuspendCatching
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.koin.core.annotation.KoinViewModel

@KoinViewModel
internal class MeterSettingsViewModel(
    private val alerts: MeterAlertRepository,
    private val mode: DemoModeRepository,
) : ViewModel() {
    var config by mutableStateOf<MeterConfig?>(null)
        private set

    fun status(room: String) = if (demo) flowOf(null) else alerts.status(room)

    var confirmation by mutableStateOf<MeterOptions?>(null)
    var settings by mutableStateOf<MeterOptions?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var feedback by mutableStateOf<StringResource?>(null)
        private set
    var demo by mutableStateOf(true)
        private set

    init {
        viewModelScope.launch {
            demo = mode.isEnabled()
            alerts.observe(demo).catch {
                feedback = Res.string.save_failed
                emit(MeterConfig())
            }.collect { config = it }
        }
    }

    fun load(room: String) {
        val current = config ?: return
        if (settings == null) settings = current.subscriptions[room] ?: MeterOptions(room = room)
    }

    fun saveAccount(account: MeterAccount, onSaved: () -> Unit) =
        editAccounts(onSaved) { alerts.saveAccount(account, demo) }

    fun removeAccount(id: String, onRemoved: () -> Unit) =
        editAccounts(onRemoved) { alerts.removeAccount(id, demo) }

    private fun editAccounts(onSuccess: () -> Unit, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        feedback = null
        viewModelScope.launch {
            runSuspendCatching { action() }
                .onSuccess { onSuccess() }
                .onFailure {
                    feedback = when (it) {
                        is MeterAccountDuplicate -> Res.string.meter_account_duplicate
                        is MeterAccountInUse -> Res.string.meter_account_in_use
                        is MeterLoginFailed -> Res.string.meter_login_failed
                        else -> Res.string.save_failed
                    }
                }
            busy = false
        }
    }

    suspend fun save(options: MeterOptions): Boolean {
        val previous = settings ?: return false
        if (busy || previous == options || !options.valid()) return false
        busy = true
        feedback = null
        settings = options
        return try {
            runSuspendCatching { alerts.save(options, demo) }
                .onFailure {
                    settings = previous
                    feedback = if (it is MeterConfirmationFailed) Res.string.meter_confirm_failed else Res.string.save_failed
                }
                .getOrDefault(false)
        } finally {
            busy = false
        }
    }
}
