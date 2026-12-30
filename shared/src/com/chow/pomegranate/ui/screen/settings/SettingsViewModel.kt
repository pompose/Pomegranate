package com.chow.pomegranate.ui.screen.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chow.pomegranate.data.local.PreferenceKeys
import com.chow.pomegranate.repository.AppPreferenceRepository
import com.chow.pomegranate.repository.DemoModeRepository
import com.chow.pomegranate.repository.AcademicWeekRepository
import com.chow.pomegranate.repository.AcademicWeekSelection
import com.chow.pomegranate.repository.currentLocalDate
import com.chow.pomegranate.ui.screen.main.modules.ModuleStyle
import com.chow.pomegranate.ui.theme.ThemeMode
import kotlinx.coroutines.CancellationException
import com.chow.pomegranate.vpn.vpnRecordPreferenceKey
import com.chow.pomegranate.vpn.VPN_PREFERENCE
import com.chow.pomegranate.vpn.VpnPreference
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.LocalDate
import kotlinx.coroutines.launch
import org.koin.core.annotation.KoinViewModel

/** 设置页 ViewModel。 */
@KoinViewModel
class SettingsViewModel(
    private val repository: AppPreferenceRepository,
    private val demoModeRepository: DemoModeRepository,
    private val academicWeeks: AcademicWeekRepository,
) : ViewModel() {
    val demoMode = demoModeRepository.enabled

    val demoModeError: StateFlow<String?>
        field = MutableStateFlow<String?>(null)

    fun setDemoMode(enabled: Boolean) {
        viewModelScope.launch {
            demoModeError.value = null
            try {
                demoModeRepository.setEnabled(enabled)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                demoModeError.value = error.message ?: "演示模式保存失败，请重试。"
            }
        }
    }

    /** 主题模式。 */
    val themeMode: StateFlow<ThemeMode>
        field = MutableStateFlow(ThemeMode.Auto)

    /** 周次。 */
    private val date = MutableStateFlow(currentLocalDate())
    internal val week = academicWeeks.observeSelection(date)
        .stateIn(viewModelScope, SharingStarted.Eagerly, AcademicWeekSelection())
    private val mutableSaveErrors = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    internal val saveErrors = mutableSaveErrors.asSharedFlow()

    private fun preferenceKey(demo: Boolean) = if (demo) "demo_$VPN_PREFERENCE" else VPN_PREFERENCE

    internal fun vpnPreference(demo: Boolean) =
        repository.observe(preferenceKey(demo)).map { VpnPreference.read(it) }

    internal fun setVpnPreference(demo: Boolean, value: VpnPreference) =
        savePreference(preferenceKey(demo), value.name)

    internal fun vpnRecording(demo: Boolean) =
        repository.observe(vpnRecordPreferenceKey(demo)).map { it == "true" }

    internal fun setVpnRecording(demo: Boolean, enabled: Boolean) =
        savePreference(vpnRecordPreferenceKey(demo), enabled.toString())

    internal fun setModuleStyle(style: ModuleStyle) = savePreference(PreferenceKeys.MODULE_STYLE, style.id)

    private fun savePreference(key: String, value: String) {
        viewModelScope.launch {
            try {
                repository.set(key, value)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableSaveErrors.tryEmit(Unit)
            }
        }
    }

    fun updateDate(value: LocalDate) {
        date.value = value
    }

    init {
        viewModelScope.launch {
            themeMode.value = readThemeMode()
        }
    }

    /** 保存主题模式。 */
    fun setThemeMode(value: ThemeMode) {
        themeMode.value = value

        viewModelScope.launch {
            repository.set(PreferenceKeys.THEME_MODE, value.ordinal.toString())
        }
    }

    /** 保存周次。 */
    fun setWeek(value: Int?, calibrationDate: LocalDate? = null) {
        viewModelScope.launch {
            val targetDate = calibrationDate ?: date.value
            try {
                if (value == null) academicWeeks.reset(targetDate) else academicWeeks.set(
                    value,
                    targetDate
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableSaveErrors.tryEmit(Unit)
            }
        }
    }

    /** 读取已保存的主题模式。 */
    private suspend fun readThemeMode(): ThemeMode {
        val ordinal = repository.get(PreferenceKeys.THEME_MODE)?.toIntOrNull()

        return ThemeMode.entries.getOrNull(ordinal ?: -1) ?: ThemeMode.Auto
    }
}
