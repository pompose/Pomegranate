package com.chow.pomegranate.ui.screen.electricity

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chow.pomegranate.repository.DemoModeRepository
import com.chow.pomegranate.repository.ElectricityRoomRepository
import com.chow.pomegranate.service.electricity.ElectricityRoom
import com.chow.pomegranate.utils.runSuspendCatching
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import org.koin.core.annotation.KoinViewModel

@KoinViewModel
internal class ElectricityRoomsViewModel(
    private val mode: DemoModeRepository,
    private val repository: ElectricityRoomRepository,
) : ViewModel() {
    var rooms by mutableStateOf<List<ElectricityRoom>?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    init {
        viewModelScope.launch {
            mode.isEnabled()
            mode.enabled.filterNotNull().collectLatest { demo ->
                rooms = null
                repository.observe(demo).collect { rooms = it }
            }
        }
    }

    fun add(room: ElectricityRoom, onResult: (Boolean) -> Unit) {
        update(onResult) { repository.save(it, room, select = false) }
    }

    fun select(room: ElectricityRoom, onResult: (Boolean) -> Unit) {
        update(onResult) { repository.save(it, room, select = true) }
    }

    fun remove(code: String, onResult: (Boolean) -> Unit) {
        update(onResult) { repository.remove(it, code) }
    }

    private fun update(onResult: (Boolean) -> Unit, action: suspend (Boolean) -> Unit) {
        val demo = mode.enabled.value ?: return
        if (busy) return
        busy = true
        viewModelScope.launch {
            val result = runSuspendCatching { action(demo) }
            busy = false
            onResult(result.isSuccess)
        }
    }
}
