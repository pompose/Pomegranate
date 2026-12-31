package com.chow.pomegranate.mcp

import com.chow.pomegranate.repository.AppPreferenceRepository
import com.chow.pomegranate.session.SecureStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.util.UUID

internal const val PORT_KEY = "desktop_mcp_port"

// A database backup alone must never enable a listener, grant access or disclose its token.
internal class McpStartup(private val preferences: AppPreferenceRepository, private val secure: SecureStore) {
    private val enabled = "desktop_mcp_enabled"
    private val credential = "desktop_mcp_credential"
    private val legacyRestrictions = "desktop_mcp_restrictions"
    private val lock = Mutex()
    private var connectionId: String? = null
    var restoredRules: Map<String, Access> = emptyMap()
        private set

    private suspend fun readRules(entry: JsonObject): Map<String, Access> {
        // Older versions stored only restrictions in ordinary preferences. Never accept grants there.
        val protected = entry["rules"]?.jsonObject
        val rules = protected ?: run {
            val old = preferences.get(legacyRestrictions) ?: return emptyMap()
            val legacy = Json.parseToJsonElement(old).jsonObject
            if (legacy.text("id") != entry.text("id")) return emptyMap()
            legacy.getValue("rules").jsonObject
        }
        return rules.mapValues { (_, value) ->
            when (value.jsonPrimitive.content) {
                "always" -> if (protected != null) Access.Always else Access.Ask
                "ask" -> Access.Ask
                "block" -> Access.Block
                else -> Access.Block
            }
        }
    }

    private suspend fun currentEntry(): JsonObject {
        val id = checkNotNull(connectionId)
        val entry = Json.parseToJsonElement(checkNotNull(secure.get(credential))).jsonObject
        check(entry.text("id") == id && preferences.get(enabled) == id)
        return entry
    }

    suspend fun changePort(port: Int) = lock.withLock {
        val entry = currentEntry()
        secure.put(credential, JsonObject(entry + ("port" to JsonPrimitive(port))).toString())
        try {
            preferences.set(PORT_KEY, port.toString())
        } catch (failure: Exception) {
            secure.put(credential, entry.toString())
            throw failure
        }
    }

    suspend fun saveRules(rules: Map<String, ToolPermission>) = withContext(Dispatchers.IO) {
        lock.withLock {
            val entry = currentEntry()
            // A guest can edit public tools without resetting hidden account permissions.
            val hidden = readRules(entry) - rules.keys
            val stored = buildJsonObject {
                hidden.forEach { (name, access) -> put(name, access.name.lowercase()) }
                rules.forEach { (name, rule) ->
                    if (rule.access == rule.default) return@forEach
                    when (rule.access) {
                        Access.Always -> put(name, "always")
                        Access.Block -> put(name, "block")
                        Access.Ask -> put(name, "ask")
                        Access.Allow -> if (rule.default == Access.Always) put(name, "ask")
                    }
                }
            }
            secure.put(credential, JsonObject(entry + ("rules" to stored)).toString())
        }
    }

    suspend fun restore(port: Int): String? = withContext(Dispatchers.IO) {
        val id = preferences.get(enabled) ?: return@withContext null
        val entry = secure.get(credential)?.let { Json.parseToJsonElement(it).jsonObject }
        if (entry != null && entry.text("id") == id && entry["scope"] == JsonPrimitive("device") &&
            entry.number("port") == port &&
            entry.text("token").matches(Regex("[A-Za-z0-9_-]{43}"))) {
            restoredRules = readRules(entry)
            connectionId = id
            entry.text("token")
        } else {
            clear()
            null
        }
    }

    suspend fun save(port: Int, token: String) = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        secure.put(credential, buildJsonObject {
            put("id", id)
            put("scope", "device")
            put("port", port)
            put("token", token)
            putJsonObject("rules") {}
        }.toString())
        preferences.set(enabled, id)
        connectionId = id
        restoredRules = emptyMap()
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        lock.withLock {
            preferences.remove(enabled)
            secure.remove(credential)
            preferences.remove(legacyRestrictions)
            connectionId = null
            restoredRules = emptyMap()
        }
    }
}
