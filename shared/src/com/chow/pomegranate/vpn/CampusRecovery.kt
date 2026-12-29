package com.chow.pomegranate.vpn

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

internal const val VPN_PREFERENCE = "campus_vpn_preference"
internal enum class VpnPreference {
    Ask, Automatic, Manual;

    companion object {
        val default = Manual

        fun read(raw: String?) = entries.firstOrNull { it.name == raw } ?: default
    }
}

// A captcha preview has no submitted credentials. Never change the route before sign-in.
internal object CaptchaPreview : AbstractCoroutineContextElement(Key) {
    object Key : CoroutineContext.Key<CaptchaPreview>
}

// Credentials stay in the calling coroutine, never in HTTP request attributes.
internal class AcademicRequest(
    val owner: String,
    val login: Boolean = false,
    val password: suspend () -> String? = { null },
) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<AcademicRequest>
}

internal enum class VpnConflict { Clear, Other, Unknown }
internal enum class RecoveryAction { Skip, Ask, Connect }

internal data class VpnNetwork(
    val key: String,
    val online: Boolean,
    val conflict: VpnConflict,
    val prepared: Boolean = false,
    val available: Boolean = true,
) {
    fun mayAutoConnect(preference: VpnPreference) =
        preference == VpnPreference.Automatic && available && online && conflict == VpnConflict.Clear && prepared

    fun recoveryAction(preference: VpnPreference, interactive: Boolean) = when {
        !available || !online || preference == VpnPreference.Manual -> RecoveryAction.Skip
        mayAutoConnect(preference) -> RecoveryAction.Connect
        interactive -> RecoveryAction.Ask
        else -> RecoveryAction.Skip
    }
}

// The foreground UI owns permission prompts. All requests from the same account share one decision.
internal class CampusRecovery {
    // Survives navigation and recreation of the activity, but never persisted to disk.
    var muted: Triple<String, String, VpnPreference>? = null
    val handler = MutableStateFlow<(suspend (AcademicRequest) -> Boolean)?>(null)
    private class Pending(val owner: String, val result: CompletableDeferred<Boolean> = CompletableDeferred())
    private val pending = MutableStateFlow<Pending?>(null)

    suspend fun retry(request: AcademicRequest): Boolean {
        val recover = handler.value ?: return false
        val attempt = Pending(request.owner)
        if (!pending.compareAndSet(null, attempt)) {
            val other = pending.value ?: return false
            return other.owner == request.owner && other.result.await()
        }
        var success = false
        try {
            success = withTimeoutOrNull(55_000) { recover(request) } == true
            return success
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return false
        } finally {
            attempt.result.complete(success)
            pending.value = null
        }
    }
}
