package com.chow.pomegranate.mcp

import androidx.navigation3.runtime.NavKey
import com.chow.pomegranate.*
import com.chow.pomegranate.repository.AccountNicknameRepository
import com.chow.pomegranate.repository.accountNicknameKey
import com.chow.pomegranate.session.LocalAccount
import com.chow.pomegranate.session.SessionManager
import com.chow.pomegranate.ui.screen.account.AccountConfirmRoute
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import kotlin.uuid.Uuid

internal const val SWITCH_ACCOUNT = "switch_account"
internal const val LOGOUT = "logout"

internal suspend fun McpTools.openPage(route: NavKey): JsonObject {
    checkAccess()
    navigate(route)
    return buildJsonObject { put("opened", true) }
}

internal fun McpTools.registerAccountTools(session: SessionManager, owner: LocalAccount, names: AccountNicknameRepository) {
    val references = mutableMapOf<String, String>()
    fun savedAccounts() = session.accounts.value.filter { it.isDemo == owner.isDemo }

    tool(ToolGroup.Accounts, "get_saved_accounts",
        "List masked saved accounts and local nicknames. References expire on account change or the next list.",
        approval = Res.string.mcp_accounts) {
        references.clear()
        val nicknames = names.names.first()
        savedAccounts().rows { account ->
            val id = account.userId
            put("account", "••••" + id.takeLast(minOf(4, id.length / 2)))
            put("current", id == owner.userId)
            nicknames[accountNicknameKey(id, owner.isDemo)]?.takeUnless { it == id }?.let { put("nickname", it) }
            val reference = Uuid.random().toString()
            references[reference] = id
            put("reference", reference)
        }
    }

    val reference = "reference" to textField("From get_saved_accounts", 36)
    fun target(args: JsonObject): String {
        val id = references[args.text("reference")] ?: invalid()
        if (savedAccounts().none { it.userId == id }) invalid()
        return id
    }

    tool(ToolGroup.Accounts, SWITCH_ACCOUNT,
        "Switch to another saved account from get_saved_accounts. This changes the active account for all clients.",
        fieldsOf(reference), approval = Res.string.mcp_switch_account, write = true, changesAccount = true, detail = { args ->
            val id = target(args)
            if (id == owner.userId) invalid()
            listOf(buildJsonObject {
                put("fromAccount", owner.userId)
                put("toAccount", id)
            })
        }) { args ->
        val id = target(args)
        checkAccess()
        session.switchAccount(id)
        check(session.localAccount.first() == LocalAccount(id, owner.isDemo))
        saved
    }

    tool(ToolGroup.Accounts, "set_account_nickname", "Set the local nickname for a saved account. Omit nickname to clear.",
        fieldsOf(reference, "nickname" to textField("Local nickname", 24)), listOf("reference"),
        approval = Res.string.edit_nickname, write = true, detail = { args ->
            listOf(buildJsonObject {
                put("account", target(args))
                put("nickname", args["nickname"] ?: JsonNull)
            })
        }) { args ->
        names.save(target(args), owner.isDemo, args["nickname"]?.jsonPrimitive?.content.orEmpty())
        saved
    }

    tool(ToolGroup.Accounts, "delete_account",
        "Open the app's removal confirmation for a saved account. The user must confirm locally. Opened does not mean deleted.",
        fieldsOf(reference), approval = Res.string.delete_account, write = true,
        detail = { listOf(buildJsonObject { put("account", target(it)) }) }) { args ->
        openPage(AccountConfirmRoute(target(args), owner.isDemo))
    }

    tool(ToolGroup.Accounts, LOGOUT, "Sign out without deleting saved accounts. The server returns to guest mode.",
        approval = Res.string.logout, write = true, changesAccount = true,
        detail = { listOf(buildJsonObject { put("fromAccount", owner.userId) }) }) {
        session.logout()
        saved
    }
}
