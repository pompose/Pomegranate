package com.chow.pomegranate.ui.screen.main.me

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.use
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.repository.accountNicknameKey
import com.chow.pomegranate.session.Account
import com.chow.pomegranate.session.LoginRequest
import com.chow.pomegranate.session.LoginTarget
import com.chow.pomegranate.ui.screen.account.AccountRoute
import com.chow.pomegranate.ui.screen.login.LoginRoute
import com.chow.pomegranate.ui.screen.login.ProfileLoginRoute
import org.jetbrains.skia.Bitmap
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MeAccountProfileTest {
    @Test
    fun accountManagementRemainsClickableWhileRetrying() {
        var managementClicks = 0
        var loginClicks = 0
        ImageComposeScene(360, 180) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                MaterialTheme {
                    UserCard(
                        onClick = { loginClicks++ },
                        onManage = { managementClicks++ },
                        signingIn = true,
                        onRetry = { loginClicks++ },
                        onVersionHistory = {},
                        onAvatarClick = {},
                        avatar = null,
                        background = null,
                        profile = MeAccountProfile("001", null, signedIn = false, lastUsed = true),
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }.use { scene ->
            scene.render(0L).close()
            fun tap(x: Float, y: Float) {
                for (type in listOf(PointerEventType.Press, PointerEventType.Release)) {
                    scene.sendPointerEvent(type, Offset(x, y), type = PointerType.Touch)
                }
            }
            tap(34f, 28f) // 账号管理
            assertEquals(1, managementClicks)
            tap(320f, 136f) // 重试
            tap(180f, 136f) // 登录卡片
            assertEquals(0, loginClicks)
        }
    }

    @Test
    fun retryIconAndProgressRemainVisibleOnTheProfileCard() {
        for (scheme in listOf(lightColorScheme(), darkColorScheme())) {
            for (wallpaper in listOf(false, true)) for (busy in listOf(false, true)) {
                ImageComposeScene(48, 48) {
                    ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                        MaterialTheme(colorScheme = scheme) {
                            CompositionLocalProvider(LocalContentColor provides scheme.primary) {
                                RetrySignInButton(busy, wallpaper) {}
                            }
                        }
                    }
                }.use { scene ->
                    scene.render(0L).close()
                    scene.render(160_000_000L).use { frame ->
                        Bitmap.makeFromImage(frame).use { bitmap ->
                            val pixels = (0 until 48 * 48).map { bitmap.getColor(it % 48, it / 48) }
                            val foreground = pixels.count { it == scheme.primary.toArgb() }
                            assertTrue(foreground > 8, "busy=$busy wallpaper=$wallpaper")
                            val background = if (wallpaper) {
                                val alpha = scheme.surface.copy(alpha = .82f).toArgb() ushr 24
                                pixels.count { (it ushr 24) == alpha }
                            } else {
                                pixels.count { it == scheme.primaryContainer.toArgb() }
                            }
                            assertTrue(background > 500, "busy=$busy wallpaper=$wallpaper")
                        }
                    }
                }
            }
        }
    }

    @Test
    fun retryUsesOnlyTheDisplayedSavedServicesAndMode() {
        for (target in LoginTarget.entries) {
            val saved = listOf(Account("001", false), Account("002", false, target, isDemo = true))
            assertEquals(LoginRequest("002", target = target), savedLoginRequest("002", saved, demo = true))
            assertNull(savedLoginRequest("002", saved, demo = false))
            assertNull(savedLoginRequest("removed", saved, demo = true))
        }
    }

    @Test
    fun profileCardOpensTheDisplayedAccountOnlyWhenSignedOut() {
        val saved = listOf(Account("001", false), Account("002", false, isLastUsed = true))
        assertEquals(LoginRoute, profileDestination(null))
        assertEquals(AccountRoute, profileDestination(meAccountProfile("001", saved, emptyMap())))
        assertEquals(ProfileLoginRoute("002"), profileDestination(meAccountProfile(null, saved, emptyMap())))
        assertEquals(ProfileLoginRoute("001"), profileDestination(meAccountProfile(null, saved.take(1), emptyMap())))
    }

    @Test
    fun signedOutUsesLastAccountAndModeSpecificNickname() {
        val names = mapOf(
            accountNicknameKey("002", true) to "Demo",
            accountNicknameKey("002", false) to "Real",
        )
        for (demo in listOf(true, false)) {
            val accounts = listOf(
                Account("001", false, isDemo = demo),
                Account("002", false, isDemo = demo, isLastUsed = true),
            )
            assertEquals(
                MeAccountProfile("002", if (demo) "Demo" else "Real", signedIn = false, lastUsed = true),
                meAccountProfile(null, accounts, names),
            )
        }
    }

    @Test
    fun currentAccountTakesPrecedence() {
        val accounts = listOf(Account("001", false, isLastUsed = true), Account("002", true))
        assertEquals(
            MeAccountProfile("002", null, signedIn = true, lastUsed = false),
            meAccountProfile("002", accounts, emptyMap()),
        )
    }

    @Test
    fun savedAccountWithoutHistoryIsNotMarkedAsLastUsed() {
        assertEquals(
            MeAccountProfile("001", null, signedIn = false, lastUsed = false),
            meAccountProfile(null, listOf(Account("001", false)), emptyMap()),
        )
        assertNull(meAccountProfile(null, emptyList(), emptyMap()))
    }
}
