package com.chow.pomegranate.mcp

import androidx.navigation3.runtime.NavKey
import com.chow.pomegranate.*
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import io.modelcontextprotocol.kotlin.sdk.types.ToolAnnotations
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.StringResource
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

internal class QueryError(val reason: String) : Exception()
internal fun invalid(): Nothing = throw QueryError("Invalid arguments. Check the tool schema.")
internal fun missing(): Nothing = throw QueryError("No saved data. Open this feature in Pomegranate and sync it first.")

internal fun integer(min: Int, max: Int) = buildJsonObject {
    put("type", "integer")
    put("minimum", min)
    put("maximum", max)
}

internal fun textField(description: String, limit: Int = 80) = buildJsonObject {
    put("type", "string")
    put("description", description)
    put("minLength", 1)
    put("maxLength", limit)
}

internal fun choices(vararg options: String) = buildJsonObject {
    put("type", "string")
    put("enum", Json.encodeToJsonElement(options.toList()))
}

internal val booleanField = buildJsonObject { put("type", "boolean") }
internal fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content
internal fun JsonObject.number(key: String) = getValue(key).jsonPrimitive.int
internal fun JsonObject.flag(key: String) = getValue(key).jsonPrimitive.boolean

private val unsafeCategories = setOf(CharCategory.FORMAT, CharCategory.LINE_SEPARATOR, CharCategory.PARAGRAPH_SEPARATOR)

internal fun arrayField(items: JsonObject, max: Int) = buildJsonObject {
    put("type", "array")
    put("items", items)
    put("minItems", 1)
    put("maxItems", max)
}

internal fun recordField(fields: JsonObject, required: List<String> = fields.keys.toList()) = buildJsonObject {
    put("type", "object")
    put("properties", fields)
    put("required", Json.encodeToJsonElement(required))
    put("additionalProperties", false)
}

private fun validateValue(field: JsonObject, value: JsonElement) {
    when (field.text("type")) {
        "array" -> {
            if (value !is JsonArray || value.size !in 1..field.number("maxItems")) invalid()
            value.forEach { validateValue(field.getValue("items").jsonObject, it) }
        }
        "object" -> {
            if (value !is JsonObject) invalid()
            if (field.getValue("required").jsonArray.any { it.jsonPrimitive.content !in value }) invalid()
            val properties = field.getValue("properties").jsonObject
            value.forEach { (key, item) -> validateValue(properties[key]?.jsonObject ?: invalid(), item) }
        }
        "string" -> {
            if (value !is JsonPrimitive || !value.isString || value.content.isBlank() ||
                value.content.length > (field["maxLength"]?.jsonPrimitive?.int ?: 80)) invalid()
            if (value.content.any { it.isISOControl() || it.category in unsafeCategories }) invalid()
            if (field["enum"]?.jsonArray?.contains(value) == false) invalid()
        }
        "integer" -> if (value !is JsonPrimitive || value.isString ||
            value.intOrNull !in field.number("minimum")..field.number("maximum")) invalid()
        "boolean" -> if (value !is JsonPrimitive || value.isString || value.booleanOrNull == null) invalid()
        else -> invalid()
    }
}

private fun ToolSchema.validate(args: JsonObject) {
    if (!args.keys.containsAll(required.orEmpty())) invalid()
    for ((name, value) in args) validateValue(properties?.get(name)?.jsonObject ?: invalid(), value)
}

internal enum class Access { Ask, Allow, Always, Block }
internal enum class Decision { Once, Session, Always, Deny }

internal enum class ToolGroup(val title: StringResource) {
    Selection(Res.string.course_selection),
    Timetable(Res.string.timetable),
    Exams(Res.string.exam_schedule),
    Study(Res.string.modules_academic_management),
    Activities(Res.string.extracurricular),
    Electricity(Res.string.electricity_query),
    Campus(Res.string.modules_tools),
    Settings(Res.string.settings),
    Sync(Res.string.mcp_refresh),
    Accounts(Res.string.account_management),
}

internal data class ToolPermission(
    val group: ToolGroup,
    val label: StringResource, val write: Boolean, val default: Access, val access: Access = default,
)

// Presets apply to the currently registered tools. The per-tool rules remain the source of truth.
internal enum class PermissionMode(val label: StringResource, val hint: StringResource) {
    Default(Res.string.mcp_default, Res.string.mcp_default_hint),
    ReadOnly(Res.string.mcp_read_only, Res.string.mcp_read_only_hint),
    AskBeforeChanges(Res.string.mcp_ask_changes, Res.string.mcp_ask_changes_hint),
    Full(Res.string.mcp_full_access, Res.string.mcp_full_access_hint);

    fun access(rule: ToolPermission): Access = when (this) {
        Default -> rule.default
        ReadOnly -> if (rule.write) Access.Block else Access.Always
        AskBeforeChanges -> if (rule.write) Access.Ask else Access.Always
        Full -> Access.Always
    }
}

internal fun Map<String, ToolPermission>.permissionMode(
    draft: Map<String, Access>? = null,
): PermissionMode? = PermissionMode.entries.firstOrNull { mode ->
    all { (name, rule) -> (draft?.get(name) ?: rule.access) == mode.access(rule) }
}

// Permissions follow the device. Account-specific tool registrations never survive a switch.
// Only the desktop UI can change it. New tools always require approval by default.
internal class McpPermissions(
    private val startup: McpStartup? = null,
    private val onSaveFailure: () -> Unit = {},
) {
    private val changesLock = Mutex()
    private var retired = false

    suspend fun retire() = changesLock.withLock {
        retired = true
        entries.value.mapValues { it.value.access }
    }

    private val entries = MutableStateFlow<Map<String, ToolPermission>>(emptyMap())
    val rules = entries.asStateFlow()

    fun register(name: String, label: StringResource, write: Boolean, online: Boolean, group: ToolGroup) {
        val public = !write && !online && name in setOf(
            "get_academic_week", "get_campus_calendar", "find_empty_rooms",
            "get_useful_websites", "search_campus_map", "get_cet_schedule",
        )
        entries.update {
            require(name !in it)
            it + (name to ToolPermission(group, label, write, if (public) Access.Always else Access.Ask))
        }
    }

    private fun updated(changes: Map<String, Access>) = entries.value.mapValues { (name, rule) ->
        val access = changes[name] ?: rule.access
        if (access == rule.access) rule else rule.copy(access = access)
    }

    fun set(changes: Map<String, Access>) {
        entries.value = updated(changes)
    }

    private suspend fun persist(changes: Map<String, Access>) {
        if (retired) throw QueryError("Account changed.")
        val next = updated(changes)
        try {
            startup?.saveRules(next)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            onSaveFailure()
            throw QueryError("Could not save permissions. Request cancelled.")
        }
        entries.value = next
    }

    suspend fun save(changes: Map<String, Access>) = changesLock.withLock { persist(changes) }

    suspend fun approve(name: String, expected: ToolPermission, decision: Decision): ToolPermission = changesLock.withLock {
        if (retired || entries.value[name] !== expected) throw QueryError("Permission changed.")
        when (decision) {
            Decision.Always -> persist(mapOf(name to Access.Always))
            Decision.Session -> set(mapOf(name to Access.Allow))
            Decision.Once -> Unit
            Decision.Deny -> throw QueryError("Request not approved.")
        }
        entries.value.getValue(name)
    }

    operator fun get(name: String) = entries.value[name]?.access ?: Access.Block
}

internal class McpPrompt(
    val group: ToolGroup, val action: StringResource, val detail: List<JsonObject>, val write: Boolean, val online: Boolean,
) {
    val id = java.util.UUID.randomUUID().toString()
    val decision = CompletableDeferred<Decision>()
}

// Keep the grant attached to each request so batch submissions can recheck it between items.
private class Grant(val name: String, val rule: ToolPermission) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<Grant>
}

internal class McpTools(
    private val server: Server,
    private val authorized: suspend () -> Boolean,
    private val pending: MutableStateFlow<McpPrompt?>,
    private val permissions: McpPermissions,
    private val accountLock: Mutex = Mutex(),
    private val awaitingVerification: () -> Boolean = { false },
    private val awaitAccountChange: suspend () -> Unit = {},
    val navigate: suspend (NavKey) -> Unit = { throw QueryError("App window unavailable.") },
) {
    private val exclusive = Mutex()

    private suspend fun confirm(prompt: McpPrompt): Decision {
        checkAccess()
        if (!pending.compareAndSet(null, prompt)) throw QueryError("Another request is awaiting approval.")
        try {
            checkAccess()
            val decision = withTimeoutOrNull(45_000) { prompt.decision.await() } ?: Decision.Deny
            if (decision == Decision.Deny) throw QueryError("Request not approved. Do not retry automatically.")
            checkAccess()
            return decision
        } finally {
            pending.update { if (it === prompt) null else it }
        }
    }

    suspend fun checkAccess() {
        currentCoroutineContext().ensureActive()
        if (!authorized()) throw QueryError("Access revoked.")
        val grant = currentCoroutineContext()[Grant]
        if (grant != null && permissions.rules.value[grant.name] !== grant.rule) throw QueryError("Permission changed.")
    }

    fun tool(
        group: ToolGroup,
        name: String,
        description: String,
        fields: JsonObject = buildJsonObject {},
        required: List<String> = fields.keys.toList(),
        approval: StringResource,
        write: Boolean = false,
        online: Boolean = false,
        changesAccount: Boolean = false,
        detail: suspend (JsonObject) -> List<JsonObject> = { listOf(it).filter(JsonObject::isNotEmpty) },
        execute: suspend (JsonObject) -> JsonObject,
    ) {
        val schema = ToolSchema(properties = fields, required = required)
        permissions.register(name, approval, write, online, group)
        server.addTool(
            name = name,
            description = description,
            inputSchema = schema,
            toolAnnotations = ToolAnnotations(readOnlyHint = !write, destructiveHint = write, openWorldHint = online),
        ) { request ->
            val args = request.arguments ?: JsonObject(emptyMap())
            var rule = permissions.rules.value.getValue(name)
            val policy = rule.access
            if (policy == Access.Block) return@addTool failure("Blocked by Pomegranate.")
            if (changesAccount && awaitingVerification()) return@addTool failure("Finish the pending login first.")
            val guarded = policy == Access.Ask || rule.default == Access.Ask
            if (guarded && !exclusive.tryLock()) return@addTool failure("Finish the pending request first.")
            try {
                schema.validate(args)
                checkAccess()
                val preview = detail(args)
                if (policy == Access.Ask) {
                    val decision = confirm(McpPrompt(group, approval, preview, write, online))
                    if (detail(args) != preview) throw QueryError("Request changed.")
                    rule = permissions.approve(name, rule, decision)
                }
                val result = withContext(Grant(name, rule)) {
                    checkAccess()
                    val value = withTimeoutOrNull(if (guarded) 90_000L else 10_000L) {
                        if (changesAccount) accountLock.withLock {
                            // Sign-in may emit a temporary signed-out state before the new account is ready.
                            checkAccess()
                            if (awaitingVerification()) throw QueryError("Finish the pending login first.")
                            execute(args)
                        } else execute(args)
                    } ?: throw QueryError(if (write) uncertain else "Query timed out.")
                    if (changesAccount) awaitAccountChange() else checkAccess()
                    value
                }
                CallToolResult(content = listOf(TextContent(result.toString())), structuredContent = result)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: QueryError) {
                failure(error.reason)
            } catch (_: Exception) {
                // Never forward raw server, database or authentication errors.
                failure(if (write) uncertain else "Query failed. Check the connection and account in Pomegranate.")
            } finally {
                if (guarded) exclusive.unlock()
            }
        }
    }
}

private const val uncertain = "Result unknown. Verify in Pomegranate before retrying."
private fun failure(reason: String) = CallToolResult(content = listOf(TextContent(reason)), isError = true)
