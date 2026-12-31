package com.chow.pomegranate.mcp

import com.chow.pomegranate.*
import com.chow.pomegranate.network.*
import com.chow.pomegranate.session.*
import com.chow.pomegranate.ui.screen.login.LoginVerification
import com.chow.pomegranate.vpn.VpnSite
import com.chow.pomegranate.vpn.VpnState
import com.chow.pomegranate.vpn.VpnStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.nonCancellable
import kotlinx.serialization.json.*

private fun passwordField(description: String) = buildJsonObject {
    put("type", "string")
    put("description", description)
    put("format", "password")
    put("writeOnly", true)
    put("minLength", 1)
    put("maxLength", 256)
}

private fun loginStatus(status: String, saved: Boolean? = null) = buildJsonObject {
    put("status", status)
    saved?.let { put("saved", it) }
}

internal fun McpTools.registerLoginTools(
    session: SessionManager,
    owner: LocalAccount?,
    vpn: () -> WebVpnSession,
    verify: suspend (LoginVerification) -> Unit,
) {
    for (add in listOf(true, false)) {
        val services = if (add) choices("academic", "second_classroom", "both")
            else choices("academic", "second_classroom", "both", "webvpn")
        val fields = buildJsonObject {
            if (add) put("userId", textField("Student ID, 1-11 digits", 11))
            put("service", services)
            put("password", passwordField("SSO or WebVPN password. Omit for a saved account. Use secure client input only."))
            put("secondClassroomPassword", passwordField("Optional second classroom password. Use secure client input only."))
        }

        fun request(args: JsonObject): LoginRequest {
            val accounts = session.accounts.value.filter { it.isDemo == session.isDemoMode }
            val last = accounts.singleOrNull { it.isLastUsed }
            val id = if (add) args.text("userId") else owner?.userId ?: last?.userId
                ?: throw QueryError("No current or last signed-out account.")
            if (add && !id.all { it in '0'..'9' }) invalid()
            val existing = accounts.firstOrNull { it.userId == id }
            if (add && (existing != null || owner?.userId == id)) throw QueryError("Account already exists. Use switch_account or open_login.")
            val target = when (args["service"]?.jsonPrimitive?.content) {
                "academic", "webvpn" -> LoginTarget.Academic
                "second_classroom" -> LoginTarget.SecondClassroom
                "both" -> LoginTarget.Both
                else -> existing?.target ?: LoginTarget.Both
            }
            val password = args["password"]?.jsonPrimitive?.content.orEmpty()
            val second = args["secondClassroomPassword"]?.jsonPrimitive?.content.orEmpty()
            if (second.isNotEmpty() && !target.secondClassroom) invalid()
            if (add && !session.isDemoMode && target.academic && password.isBlank()) {
                throw QueryError("An SSO password is required to add an academic account.")
            }
            return LoginRequest(id, password, second, target = target, saveAccount = add || existing != null)
        }

        tool(
            ToolGroup.Accounts, if (add) "add_account" else "open_login",
            (if (add) "Sign in and save a new student account. Default service: both."
            else "Sign in again for the active or last signed-out account. Reuses saved credentials by default.") +
                " Never put credentials in chat. If verification_required, finish locally. Never retry automatically.",
            fields, required = if (add) listOf("userId") else emptyList(),
            approval = if (add) Res.string.add_account else Res.string.mcp_relogin,
            write = true, online = true, changesAccount = true,
            detail = { args ->
                val login = request(args)
                // Whitelist only non-secret fields. Password arguments never enter prompts or navigation.
                listOf(buildJsonObject {
                    put("userId", login.userId)
                    put("service", args["service"]?.jsonPrimitive?.content ?: when (login.target) {
                        LoginTarget.Both -> "both"
                        LoginTarget.Academic -> "academic"
                        LoginTarget.SecondClassroom -> "second_classroom"
                    })
                    put("saveAccount", login.saveAccount)
                })
            },
        ) { args ->
            val login = request(args)
            val gatewayOnly = args["service"]?.jsonPrimitive?.content == "webvpn"
            checkAccess()
            try {
                val resolved = if (!login.saveAccount && login.target.academic && login.password.isEmpty()) {
                    login.copy(password = session.currentAcademicPassword(login.userId).orEmpty())
                } else login
                signIn(session, resolved, gatewayOnly, vpn, verify)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: QueryError) {
                throw error
            } catch (_: LoginInputException) {
                throw QueryError("Credentials unavailable. Check the saved account or provide the required credentials.")
            } catch (_: Exception) {
                // Network/auth errors may include sensitive service responses.
                throw QueryError("Sign-in failed. Check the account and connection in Pomegranate. Do not retry automatically.")
            }
        }
    }
}

private suspend fun signIn(
    session: SessionManager,
    request: LoginRequest,
    gatewayOnly: Boolean,
    vpn: () -> WebVpnSession,
    verify: suspend (LoginVerification) -> Unit,
): JsonObject {
    suspend fun submit(): JsonObject {
        val result = try {
            session.signIn(request)
        } catch (error: LoginException) {
            if (error.messageResource != Res.string.login_captcha_manual_entry_required &&
                error.messageResource != Res.string.login_captcha_invalid) throw error
            verify(LoginVerification(request))
            return loginStatus("verification_required")
        }
        return when (result) {
            SignInResult.Complete -> loginStatus("signed_in", request.saveAccount)
            SignInResult.CompleteWithoutSaving -> loginStatus("signed_in", false)
            is SignInResult.SecondClassroomFailed -> loginStatus("academic_only", request.saveAccount && !result.saveFailed)
        }
    }
    val gateway by lazy(vpn)
    if (!session.isDemoMode) {
        gateway.initialize()
        val state = gateway.state.value
        if (state.stage == WebVpnStage.Verification || state.stage == WebVpnStage.Captcha) {
            throw QueryError("Finish the pending WebVPN verification first.")
        }
        // A login grant does not authorize changing the device's VPN tunnel.
        if (!gatewayOnly && state.policy == ConnectionPolicy.CampusVpn &&
            (VpnState.status.value != VpnStatus.Online || VpnState.activeSite?.address != VpnSite().address ||
                VpnState.activeUser?.let { it != request.userId } == true)
        ) throw QueryError("Connect the campus VPN for this account in Pomegranate first.")
    }
    if (!gatewayOnly) {
        try {
            return submit()
        } catch (_: WebVpnLoginRequiredException) {
            // Continue with the gateway login below.
        } catch (_: WebVpnAccountMismatchException) {
            // The gateway must be bound to the same account.
        }
    }
    if (!session.beginWebVpnForLogin(request.userId, request.password, request.saveAccount, gatewayOnly)) {
        throw QueryError("WebVPN credentials unavailable.")
    }
    if (session.isDemoMode && gatewayOnly) return loginStatus("signed_in")
    val state = gateway.state.value
    if (state.account != request.userId) throw QueryError("Gateway account changed.")
    return when (state.stage) {
        WebVpnStage.Connected -> if (gatewayOnly) loginStatus("signed_in") else submit()
        WebVpnStage.Captcha, WebVpnStage.Verification -> {
            try {
                verify(LoginVerification(request, state.revision, gatewayOnly))
            } catch (failure: Exception) {
                nonCancellable { gateway.cancelChallenge(state.revision) }
                throw failure
            }
            loginStatus("verification_required")
        }
        else -> throw QueryError("Gateway sign-in failed.")
    }
}
