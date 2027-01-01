package com.chow.pomegranate.service.campusnetwork

import androidx.lifecycle.ViewModel
import com.chow.pomegranate.repository.DEFAULT_DEMO_ID
import com.chow.pomegranate.repository.presetDemoIds
import com.chow.pomegranate.session.SecureStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json

/** 校园网演示账号仅保存在内存中，退出演示时清除。 */
internal class DemoCampusNetworkSession(currentId: String) : ViewModel() {
    private val saved = MutableStateFlow<String?>(null)
    var status: CampusNetworkStatus = CampusNetworkStatus.Offline
        private set

    init {
        val first = currentId.takeIf { it.isCampusAccountId() } ?: DEFAULT_DEMO_ID
        val ids = listOf(first, presetDemoIds.first { it != first })
        saved.value = Json.encodeToString(CampusAccounts(ids.map { CampusAccount(it, "demo") }))
    }

    val store = CampusAccountStore(object : SecureStore {
        override fun get(key: String) = saved.value
        override fun put(key: String, value: String) {
            saved.value = value
        }
        override fun remove(key: String) {
            saved.value = null
        }
    })

    suspend fun login(username: String): CampusLoginResult {
        val current = status
        if (current is CampusNetworkStatus.Online) return CampusLoginResult.Success(current, alreadyOnline = true)
        delay(900)
        val online = CampusNetworkStatus.Online(username)
        status = online
        return CampusLoginResult.Success(online)
    }

    override fun onCleared() {
        saved.value = null
    }
}
