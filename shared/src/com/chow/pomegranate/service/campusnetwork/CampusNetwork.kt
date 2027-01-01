package com.chow.pomegranate.service.campusnetwork

import com.chow.pomegranate.session.SecureStore
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import io.ktor.utils.io.readBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.io.readByteArray
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlin.random.Random

internal const val CAMPUS_PORTAL = "http://100.64.13.17"
private const val ACCOUNT_KEY = "campus_network.account"
private const val DEFAULT_AC = "100.64.13.18"

internal fun CharSequence.isCampusAccountId() = isNotEmpty() && all { it in '0'..'9' }

@Serializable
internal class CampusAccount(val username: String, val password: String) {
    init {
        require(username.isCampusAccountId() && password.isNotEmpty())
    }
}

@Serializable
internal class CampusAccounts(
    val accounts: List<CampusAccount> = emptyList(),
    private val selectedId: String? = null,
) {
    val selected get() = find(selectedId) ?: accounts.firstOrNull()
    fun find(id: String?) = accounts.firstOrNull { it.username == id }
}

internal class CampusAccountStore(private val store: SecureStore) {
    fun read(): CampusAccounts {
        val raw = store.get(ACCOUNT_KEY) ?: return CampusAccounts()
        val json = Json.parseToJsonElement(raw) as JsonObject
        // 兼容之前只保存一个校园网账号的版本，下次修改时一并升级。
        if ("username" in json) return CampusAccounts(listOf(Json.decodeFromJsonElement<CampusAccount>(json)))
        return Json.decodeFromJsonElement(json)
    }

    suspend fun save(account: CampusAccount, original: String? = null) = update { book ->
        require(original == null || book.find(original) != null)
        require(account.username == original || book.find(account.username) == null)
        val accounts = if (original == null) listOf(account) + book.accounts
        else book.accounts.map { if (it.username == original) account else it }
        val select = if (original == null || original == book.selected?.username) account.username
            else book.selected?.username
        CampusAccounts(accounts, select)
    }

    suspend fun select(id: String) = update { book ->
        require(book.find(id) != null)
        CampusAccounts(book.accounts, id)
    }

    suspend fun forget(id: String) = update { book ->
        CampusAccounts(book.accounts.filterNot { it.username == id }, book.selected?.username?.takeUnless { it == id })
    }

    private suspend fun update(change: (CampusAccounts) -> CampusAccounts): CampusAccounts = lock.withLock {
        val next = change(read())
        if (next.accounts.isEmpty()) store.remove(ACCOUNT_KEY)
        else store.put(ACCOUNT_KEY, Json.encodeToString(next))
        next
    }

    private companion object {
        val lock = Mutex()
    }
}

internal sealed interface CampusNetworkStatus {
    data class Online(val username: String? = null) : CampusNetworkStatus
    data object Offline : CampusNetworkStatus
    data object Unknown : CampusNetworkStatus
}

internal sealed interface CampusLoginResult {
    data class Success(val online: CampusNetworkStatus.Online, val alreadyOnline: Boolean = false) : CampusLoginResult
    data object Rejected : CampusLoginResult
    data object Unreachable : CampusLoginResult
    data object UnexpectedResponse : CampusLoginResult
}

internal expect fun campusHttpClient(): HttpClient?

internal fun HttpClientConfig<*>.configureCampusClient() {
    followRedirects = false
    expectSuccess = false
    install(HttpTimeout) {
        connectTimeoutMillis = 4_000
        requestTimeoutMillis = 8_000
    }
}

// 查询只携带随机数和回调名，结果表示本机认证状态，与所选账号无关。
internal suspend fun checkCampusNetwork(
    clientFactory: () -> HttpClient? = ::campusHttpClient,
): CampusNetworkStatus = withCampusClient(clientFactory, CampusNetworkStatus.Unknown) {
    checkStatus()?.networkStatus() ?: CampusNetworkStatus.Unknown
}

// 只响应用户点击。每次登录使用同一条网络路径查询本机地址和认证，不复用页面的状态。
internal suspend fun loginCampusNetwork(
    account: CampusAccount,
    clientFactory: () -> HttpClient? = ::campusHttpClient,
): CampusLoginResult = withCampusClient(clientFactory, CampusLoginResult.Unreachable) { login(account) }

private suspend fun <T> withCampusClient(
    clientFactory: () -> HttpClient?,
    unavailable: T,
    request: suspend HttpClient.() -> T,
): T {
    return try {
        val client = clientFactory() ?: return unavailable
        client.use { it.request() }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        // 认证接口将密码放在查询参数中，不能记录异常或把原始消息传给界面。
        currentCoroutineContext().ensureActive()
        unavailable
    }
}

private suspend fun HttpClient.checkStatus(): JsonObject? =
    get("$CAMPUS_PORTAL/drcom/chkstatus") {
        header(HttpHeaders.CacheControl, "no-store")
        parameter("callback", "dr1002")
        parameter("v", Random.nextInt(1000, 10000))
    }.jsonp("dr1002")

private fun JsonObject.networkStatus(): CampusNetworkStatus = when (field("result")) {
    "1" -> CampusNetworkStatus.Online(onlineUsername())
    "0" -> CampusNetworkStatus.Offline
    else -> CampusNetworkStatus.Unknown
}

// 只显示门户明确返回的数字账号，不用本地选项、IP 或上一次登录的账号推断。
private fun JsonObject.onlineUsername(): String? =
    field("uid")?.trim()?.removePrefix(",0,")?.takeIf { it.isCampusAccountId() }

private suspend fun HttpClient.login(account: CampusAccount): CampusLoginResult {
    val status = checkStatus() ?: return CampusLoginResult.UnexpectedResponse
    when (val current = status.networkStatus()) {
        is CampusNetworkStatus.Online -> return CampusLoginResult.Success(current, alreadyOnline = true)
        CampusNetworkStatus.Offline -> Unit
        CampusNetworkStatus.Unknown -> return CampusLoginResult.UnexpectedResponse
    }
    val ip = status.address("v46ip") ?: status.address("v4ip") ?: status.address("wlan_user_ip")
        ?: return CampusLoginResult.UnexpectedResponse
    val ac = status.address("wlan_ac_ip") ?: status.address("wlanacip") ?: DEFAULT_AC
    val response = get("$CAMPUS_PORTAL:801/eportal/portal/login") {
        header(HttpHeaders.CacheControl, "no-store")
        parameter("callback", "dr1003")
        parameter("login_method", "1")
        parameter("user_account", ",0," + account.username)
        parameter("user_password", account.password)
        parameter("wlan_user_ip", ip)
        parameter("wlan_user_ipv6", "")
        parameter("wlan_user_mac", "000000000000")
        parameter("wlan_ac_ip", ac)
        parameter("wlan_ac_name", "")
        parameter("jsVersion", "4.1.3")
        parameter("terminal_type", "1")
        parameter("lang", "zh-cn")
        parameter("v", Random.nextInt(1000, 10000))
    }.jsonp("dr1003")
    return when (response?.field("result")) {
        "1" -> CampusLoginResult.Success(CampusNetworkStatus.Online(response.onlineUsername()))
        "0" -> CampusLoginResult.Rejected
        else -> CampusLoginResult.UnexpectedResponse
    }
}

private fun JsonObject.field(key: String) = (get(key) as? JsonPrimitive)?.content

private fun JsonObject.address(key: String) = field(key)?.takeIf { address ->
    val parts = address.split('.')
    parts.size == 4 && parts.all { it.length in 1..3 && it.all(Char::isDigit) && it.toIntOrNull() in 0..255 } &&
        parts.first().toInt() in 1..223 && parts.first().toInt() != 127
}

private suspend fun HttpResponse.jsonp(callback: String): JsonObject? {
    if (!status.isSuccess()) return null
    val text = bodyAsChannel().readBuffer(32_768L).readByteArray().decodeToString()
        .trim().removeSuffix(";").trimEnd()
    if (!text.startsWith("$callback(") || !text.endsWith(')')) return null
    return try {
        Json.parseToJsonElement(text.substring(callback.length + 1, text.lastIndex)) as? JsonObject
    } catch (_: IllegalArgumentException) {
        null
    }
}
