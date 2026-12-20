package com.chow.pomegranate.service.electricity

import com.chow.pomegranate.session.CookieStorage
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import io.ktor.http.parameters
import io.ktor.utils.io.charsets.Charsets
import io.ktor.utils.io.core.buildPacket
import io.ktor.utils.io.core.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDate
import kotlinx.io.write

internal const val ELECTRICITY_HOST = "172.31.140.90"
internal const val ELECTRICITY_PORT = 9090
internal const val ELECTRICITY_BASE_URL = "http://$ELECTRICITY_HOST:$ELECTRICITY_PORT/cgcSims"

private const val LOGIN_PATH = "/login.do"
private const val RECORDS_PATH = "/selectList.do"
private const val MAX_PAGES = 100

/**
 * 校园网内的 SIMS 电控查询客户端。
 *
 * 查询不需要账号密码：先提交楼栋/房间打开会话，再按日期读取抄表记录。
 * 页面为 GB2312，但解析所需的字段全部是 ASCII；这里按 ISO-8859-1 解码，
 * 避免依赖桌面、Android、iOS 各平台对 GBK 字集的实现。
 */
internal class ElectricityClient(engine: HttpClientEngine? = null) : ElectricityQueries {
    private val cookies = CookieStorage()
    private val mutex = Mutex()
    private var session: RoomSession? = null
    private val client: HttpClient

    init {
        val configure: HttpClientConfig<*>.() -> Unit = {
            expectSuccess = false
            install(HttpCookies) { storage = cookies }
            install(HttpTimeout) {
                requestTimeoutMillis = 20_000
                connectTimeoutMillis = 8_000
                socketTimeoutMillis = 20_000
            }
        }
        client = if (engine == null) HttpClient(configure) else HttpClient(engine, configure)
    }

    fun close() = client.close()

    override suspend fun readings(room: ElectricityRoom, from: LocalDate, to: LocalDate): List<ElectricityRecord> =
        mutex.withLock { query(room, from, to) }

    private suspend fun query(room: ElectricityRoom, from: LocalDate, to: LocalDate): List<ElectricityRecord> {
        var retried = false
        while (true) {
            try {
                val current = session?.takeIf { it.room == room } ?: open(room).also { session = it }
                return queryPages(current, from, to)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: ElectricityException) {
                if (error.failure == ElectricityFailure.BuildingNotFound ||
                    error.failure == ElectricityFailure.RoomNotFound ||
                    error.failure == ElectricityFailure.Unreachable ||
                    retried
                ) {
                    throw error
                }
                // 会话过期时重新打开房间一次；房间无效或网络不可达已在上面直接返回。
                retried = true
                session = null
            }
        }
    }

    private suspend fun open(room: ElectricityRoom): RoomSession {
        val loginPage = send { client.get("$ELECTRICITY_BASE_URL$LOGIN_PATH") { loginHeaders() } }
        if (!loginPage.status.isSuccess()) throw ElectricityException(ElectricityFailure.Response)
        val building = ElectricityParser.resolveBuilding(loginPage.html(), room.building)
            ?: throw ElectricityException(ElectricityFailure.BuildingNotFound)

        val response = postForm(
            "$ELECTRICITY_BASE_URL$LOGIN_PATH",
            listOf(
                "buildingName" to building.name,
                "buildingId" to building.id,
                "roomName" to room.code,
                "select" to " 查询 ",
            ),
        )
        if (!response.status.isSuccess()) throw ElectricityException(ElectricityFailure.Response)
        val details = ElectricityParser.roomDetails(response.html())
            ?: throw ElectricityException(ElectricityFailure.RoomNotFound)
        val returned = details.roomName.trim()
        if (returned.matches(Regex("[0-9]{5}")) && returned != room.code) {
            throw ElectricityException(ElectricityFailure.RoomNotFound)
        }
        return RoomSession(room, building, details)
    }

    private suspend fun queryPages(
        session: RoomSession,
        from: LocalDate,
        to: LocalDate,
    ): List<ElectricityRecord> {
        val records = mutableListOf<ElectricityRecord>()
        var page = 1
        var pageCount = 1
        while (page <= pageCount) {
            if (page > MAX_PAGES) throw ElectricityException(ElectricityFailure.Response)
            val url = if (page == 1) {
                "$ELECTRICITY_BASE_URL$RECORDS_PATH"
            } else {
                "$ELECTRICITY_BASE_URL$RECORDS_PATH?pageNo=$page"
            }
            val response = postForm(url, queryFields(session, from, to))
            if (!response.status.isSuccess()) {
                throw ElectricityException(
                    if (response.status.value >= 500) ElectricityFailure.SessionExpired
                    else ElectricityFailure.Response
                )
            }
            val html = response.html()
            val parsed = ElectricityParser.recordsPage(html) ?: run {
                if (ElectricityParser.hasLoginForm(html)) {
                    throw ElectricityException(ElectricityFailure.SessionExpired)
                }
                throw ElectricityException(ElectricityFailure.Response)
            }
            records += parsed.records
            pageCount = maxOf(pageCount, parsed.pageCount)
            page++
        }
        return records
    }

    private fun queryFields(
        session: RoomSession,
        from: LocalDate,
        to: LocalDate,
    ): List<Pair<String, String>> = listOf(
        "hiddenType" to "0",
        "isHost" to "",
        "beginTime" to from.toString(),
        "endTime" to to.toString(),
        "type" to "2",
        "client" to "",
        "roomId" to session.details.roomId,
        "roomName" to session.details.roomName,
        "building" to session.building.name,
    )

    private suspend fun postForm(url: String, fields: List<Pair<String, String>>): HttpResponse = send {
        client.submitForm(
            url = url,
            formParameters = parameters {
                fields.forEach { (key, value) -> append(key, value) }
            },
        ) {
            loginHeaders()
        }
    }

    private fun io.ktor.client.request.HttpRequestBuilder.loginHeaders() {
        header(HttpHeaders.Referrer, "$ELECTRICITY_BASE_URL$LOGIN_PATH")
    }

    private suspend fun send(block: suspend () -> HttpResponse): HttpResponse = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: ElectricityException) {
        throw error
    } catch (error: Exception) {
        throw ElectricityException(ElectricityFailure.Unreachable, error)
    }

    private suspend fun HttpResponse.html(): String = try {
        val bytes = readRawBytes()
        buildPacket { write(bytes) }.readText(Charsets.ISO_8859_1)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        throw ElectricityException(ElectricityFailure.Unreachable, error)
    }

    private data class RoomSession(
        val room: ElectricityRoom,
        val building: ElectricityBuilding,
        val details: ElectricityRoomDetails,
    )
}
