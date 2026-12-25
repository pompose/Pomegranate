package com.chow.pomegranate.ui.screen.main.modules

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chow.pomegranate.data.local.PreferenceKeys
import com.chow.pomegranate.repository.AppPreferenceRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import org.koin.core.annotation.KoinViewModel

@KoinViewModel
internal class ModuleStyleViewModel(preferences: AppPreferenceRepository) : ViewModel() {
    // null 仅表示首次读取尚未完成，数据库没有记录时才使用默认风格。
    val style: StateFlow<ModuleStyle?> = preferences.observe(PreferenceKeys.MODULE_STYLE)
        .map { ModuleStyle.fromId(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
}
