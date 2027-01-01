package com.chow.pomegranate.ui.screen.campusnetwork

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.result.LocalResultEventBus
import androidx.navigation3.runtime.result.rememberResultEventBus
import androidx.navigation3.scene.OverlayScene
import androidx.navigation3.scene.SceneStrategyScope
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.i18n.text
import com.chow.pomegranate.service.campusnetwork.CampusAccount
import com.chow.pomegranate.service.campusnetwork.CampusAccountStore
import com.chow.pomegranate.service.campusnetwork.CampusLoginResult
import com.chow.pomegranate.service.campusnetwork.CampusNetworkStatus
import com.chow.pomegranate.service.campusnetwork.DemoCampusNetworkSession
import com.chow.pomegranate.session.Account
import com.chow.pomegranate.session.LocalAccount
import com.chow.pomegranate.session.LoginTarget
import com.chow.pomegranate.session.SecureStore
import com.chow.pomegranate.ui.component.LocalSnackbarHostState
import com.chow.pomegranate.ui.navigation.AlertDialogSceneStrategy
import com.chow.pomegranate.ui.navigation.BottomSheetSceneStrategy
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.screen.login.LoginField
import com.chow.pomegranate.ui.screen.main.MainRoute
import com.chow.pomegranate.ui.theme.DEFAULT_PRIMARY_COLOR
import com.materialkolor.DynamicMaterialExpressiveTheme
import com.materialkolor.rememberDynamicMaterialThemeState
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking

class CampusNetworkSheetTest {
    private val provider = entryProvider<NavKey> { campusNetworkEntry(null) }

    @Test
    fun keyboardUsesScrollableSpaceBeforeLiftingTheHeader() {
        val ime = mutableIntStateOf(0)
        val requesters = List(2) { FocusRequester() }
        val positions = MutableList(3) { -1f }
        val heights = MutableList(2) { 0 }
        var saveBottom = 0f
        var saved = false
        ImageComposeScene(390, 844) {
            MaterialTheme {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    val insets = WindowInsets(bottom = ime.intValue)
                    CampusSheetLayout(
                        header = { Spacer(Modifier.height(32.dp).onGloballyPositioned { positions[0] = it.positionInRoot().y }) },
                        ime = insets,
                    ) { size, accountField, passwordField ->
                        requesters.forEachIndexed { index, requester ->
                            val field = if (index == 0) accountField else passwordField
                            LoginField(
                                rememberTextFieldState(),
                                field.focusRequester(requester).onGloballyPositioned {
                                    positions[index + 1] = it.positionInRoot().y
                                    heights[index] = it.size.height
                                },
                                size, "Label", "Hint", true, KeyboardOptions.Default, {}, secure = index == 1,
                            )
                        }
                        Button(
                            onClick = { saved = true },
                            modifier = Modifier.fillMaxWidth().height(48.dp).onGloballyPositioned {
                                saveBottom = it.positionInRoot().y + it.size.height
                            },
                        ) {}
                    }
                }
            }
        }.use { scene ->
            var time = 0L
            fun frame() {
                scene.render(time).close()
                time += 40_000_000L
            }
            repeat(4) { frame() }
            val initial = positions.toList()
            assertTrue(initial.all { it > 0 })
            assertTrue(requesters[0].requestFocus())
            for (height in listOf(24, 64, 100, 160, 220, 288)) {
                ime.intValue = height
                repeat(10) { frame() }
                val overlap = (initial[1] + heights[0] + 12 + height - 844).coerceAtLeast(0f)
                assertEquals(initial[0] - overlap, positions[0], "keyboard height = $height")
                assertEquals(initial[1] - overlap, positions[1])
            }
            val header = positions[0]
            assertTrue(requesters[1].requestFocus())
            repeat(40) { frame() }
            assertEquals(header, positions[0])
            assertEquals(844f - 288 - 12, positions[2] + heights[1], "positions=$positions heights=$heights")
            ime.intValue = 356
            repeat(40) { frame() }
            assertEquals(844f - 356 - 12, positions[2] + heights[1])
            fun touch(type: PointerEventType, y: Float) {
                scene.sendPointerEvent(type, Offset(180f, y), type = PointerType.Touch)
                frame()
            }
            touch(PointerEventType.Press, 460f)
            for (step in 1..8) touch(PointerEventType.Move, 460f - step * 16f)
            touch(PointerEventType.Release, 332f)
            repeat(16) { frame() }
            assertEquals(844f - 356 - 12, saveBottom)
            touch(PointerEventType.Press, saveBottom - 24)
            touch(PointerEventType.Release, saveBottom - 24)
            assertTrue(saved)
            assertTrue(requesters[0].requestFocus())
            ime.intValue = 256
            repeat(40) { frame() }
            assertEquals(844f - 256 - 12, positions[1] + heights[0])
            assertEquals(initial[1] - initial[0], positions[1] - positions[0])
            for (height in listOf(200, 100, 0)) {
                ime.intValue = height
                repeat(10) { frame() }
                assertTrue(positions[0] in header..initial[0])
            }
            assertEquals(initial, positions)
        }
    }

    @Test
    fun suggestsCurrentAndSavedIdsFromBothServicesWithoutDemoAccounts() {
        val accounts = listOf(
            Account("00123", false, LoginTarget.Academic),
            Account("00678", true, LoginTarget.SecondClassroom),
            Account("00987", false, LoginTarget.Both),
            Account("00111", false, isDemo = true),
            Account("invalid", false),
        )
        assertEquals(listOf("00678", "00123", "00987"), campusStudentIds(LocalAccount("00678"), accounts))
        assertEquals(listOf("00123", "00678", "00987"), campusStudentIds(LocalAccount("000", true), accounts))
        assertEquals(listOf("000", "00111"), campusStudentIds(LocalAccount("000", true), accounts, demo = true))
        assertEquals(listOf("00111"), campusStudentIds(LocalAccount("00123"), accounts, demo = true))
    }

    @Test
    fun accountSheetAndDeleteConfirmationKeepTheirParent() {
        val parent = NavEntry<NavKey>(MainRoute) {}
        val manager = provider(CampusNetworkRoute)
        assertNull(with(BottomSheetSceneStrategy<NavKey>()) {
            SceneStrategyScope<NavKey>().calculateScene(listOf(parent, manager))
        })
        val info = provider(CampusNetworkInfoRoute)
        val help = with(AlertDialogSceneStrategy<NavKey>()) {
            SceneStrategyScope<NavKey>().calculateScene(listOf(manager, info))
        }
        assertEquals(listOf(manager), assertIs<OverlayScene<NavKey>>(help).overlaidEntries)
        val editor = provider(CampusAccountRoute("00123"))
        val forget = provider(ForgetCampusAccountRoute("00123"))
        val sheet = with(BottomSheetSceneStrategy<NavKey>()) {
            SceneStrategyScope<NavKey>().calculateScene(listOf(manager, editor))
        }
        assertEquals(listOf(manager), assertIs<OverlayScene<NavKey>>(sheet).overlaidEntries)
        val dialog = with(AlertDialogSceneStrategy<NavKey>()) {
            SceneStrategyScope<NavKey>().calculateScene(listOf(manager, editor, forget))
        }
        assertEquals(listOf(manager, editor), assertIs<OverlayScene<NavKey>>(dialog).overlaidEntries)
    }

    private fun newStore(beforePut: () -> Unit = {}) = CampusAccountStore(object : SecureStore {
        @Volatile private var saved: String? = null
        override fun put(key: String, value: String) {
            beforePut()
            saved = value
        }
        override fun get(key: String) = saved
        override fun remove(key: String) { saved = null }
    })

    @Test
    fun managerSelectsBeforeManualLoginAndOpensEditors() = checkManager(emptyDemo = false)

    @Test
    fun emptyDemoKeepsLoginCenteredAndOffersTheSameAddButton() = checkManager(emptyDemo = true)

    @OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
    private fun checkManager(emptyDemo: Boolean) {
        for (language in AppLanguage.entries) {
            for ((width, height) in listOf(320 to 640, 390 to 844, 568 to 320, 740 to 320, 1024 to 768)) {
                val demo = if (emptyDemo) DemoCampusNetworkSession("00123") else null
                val writing = CountDownLatch(1)
                val resumeWrite = CountDownLatch(1)
                var delaySelection = false
                val store = demo?.store ?: newStore {
                    if (delaySelection) {
                        writing.countDown()
                        check(resumeWrite.await(5, TimeUnit.SECONDS))
                    }
                }
                val manager = entryProvider<NavKey> { campusNetworkEntry(demo) }(CampusNetworkRoute)
                val stack = NavBackStack<NavKey>(MainRoute, CampusNetworkRoute)
                val submitted = mutableListOf<String>()
                val owner = object : LifecycleOwner {
                    override val lifecycle = LifecycleRegistry.createUnsafe(this)
                }
                owner.lifecycle.currentState = Lifecycle.State.RESUMED
                var checks = 0
                val snackbar = SnackbarHostState()
                val single = width == 390 && language == AppLanguage.English
                val longList = width == 390 && language == AppLanguage.TraditionalChinese
                val initialStatus = if (!emptyDemo && width == 740 && language == AppLanguage.SimplifiedChinese) {
                    CompletableDeferred<CampusNetworkStatus>()
                } else null
                runBlocking {
                    if (emptyDemo) {
                        for (account in store.read().accounts) store.forget(account.username)
                    } else {
                        if (longList) for (i in 1..18) store.save(CampusAccount("5$i", "test"))
                        if (!single) store.save(CampusAccount("00123", "first"))
                        store.save(CampusAccount("20250000001", "second"))
                    }
                }
                ImageComposeScene(width, height) {
                    ProvideAppLanguage(language) {
                        CompositionLocalProvider(
                            LocalDensity provides Density(1f, if (width == 320 || width == 568) 1.5f else 1f),
                            LocalLifecycleOwner provides owner,
                            LocalResultEventBus provides rememberResultEventBus(),
                            LocalSnackbarHostState provides snackbar,
                            LocalBackStack provides stack,
                        ) {
                            DynamicMaterialExpressiveTheme(
                                state = rememberDynamicMaterialThemeState(DEFAULT_PRIMARY_COLOR, isDark = width == 740),
                            ) {
                                if (emptyDemo) manager.Content() else CampusNetworkScreen(store, checkStatus = {
                                    checks++
                                    initialStatus?.await() ?: if (submitted.isEmpty()) {
                                        CampusNetworkStatus.Offline
                                    } else CampusNetworkStatus.Online(submitted.last())
                                }) {
                                    submitted.add(it.username)
                                    CampusLoginResult.Success(CampusNetworkStatus.Online())
                                }
                                if (stack.last() == CampusNetworkInfoRoute) provider(CampusNetworkInfoRoute).Content()
                            }
                        }
                    }
                }.use { scene ->
                    var time = 0L
                    fun settle() = repeat(14) {
                        scene.render(time).close()
                        time += 80_000_000L
                    }
                    fun tap(x: Int, y: Int) {
                        for (type in listOf(PointerEventType.Press, PointerEventType.Release)) {
                            scene.sendPointerEvent(type, Offset(x.toFloat(), y.toFloat()), type = PointerType.Touch)
                        }
                        settle()
                    }
                    settle()
                    assertTrue(submitted.isEmpty())
                    assertEquals(CampusNetworkRoute, stack.last())
                    tap(width - 28, 32)
                    assertEquals(CampusNetworkInfoRoute, stack.last())
                    tap(12, 24)
                    assertEquals(CampusNetworkRoute, stack.last())
                    assertTrue(submitted.isEmpty())
                    if (emptyDemo) {
                        val offset = if (height - 64 < 520) 71 else 88
                        tap(width / 2, height / 2 + offset)
                        assertEquals(CampusAccountRoute(), stack.last())
                        stack.removeAt(stack.lastIndex)
                        settle()
                        tap(width - 40, height - 40)
                        assertEquals(CampusAccountRoute(), stack.last())
                    } else if (width == 568) {
                        // 矮屏横向分栏，大字号下登录按钮仍能直接点击。
                        tap(114, 232)
                        assertEquals(listOf("20250000001"), submitted)
                    } else if (initialStatus != null) {
                        tap(151, 232)
                        assertTrue(submitted.isEmpty())
                        assertEquals(CampusNetworkRoute, stack.last())
                        initialStatus.complete(CampusNetworkStatus.Online("00123"))
                        settle()
                        tap(151, 232)
                        assertEquals(2, checks)
                        assertTrue(submitted.isEmpty())
                    } else if (single) {
                        tap(195, 442)
                        assertEquals(listOf("20250000001"), submitted)
                        tap(344, 536)
                        assertEquals(CampusAccountRoute("20250000001"), stack.last())
                    } else if (width == 390 && language == AppLanguage.SimplifiedChinese) {
                        tap(195, 330) // 信号图标只表示登录状态。
                        assertEquals(CampusNetworkRoute, stack.last())
                        assertTrue(submitted.isEmpty())
                        tap(344, 568)
                        assertEquals(CampusAccountRoute("00123"), stack.last())
                        assertEquals("20250000001", store.read().selected?.username)
                        stack.removeAt(stack.lastIndex)
                        settle()
                        // 偏好写入尚未完成时，加号和登录仍可用，账号行也不会换位。
                        delaySelection = true
                        try {
                            tap(120, 568)
                            assertTrue(writing.await(2, TimeUnit.SECONDS))
                            assertEquals("20250000001", store.read().selected?.username)
                            assertTrue(submitted.isEmpty())
                            tap(350, 804)
                            assertEquals(CampusAccountRoute(), stack.last())
                            stack.removeAt(stack.lastIndex)
                            settle()
                            tap(344, 568)
                            assertEquals(CampusAccountRoute("00123"), stack.last())
                            stack.removeAt(stack.lastIndex)
                            settle()
                            tap(195, 419)
                            assertEquals(listOf("00123"), submitted)
                        } finally {
                            resumeWrite.countDown()
                        }
                        tap(120, 505)
                        tap(195, 411)
                        assertEquals(listOf("00123"), submitted)
                        assertEquals(3, checks)
                        owner.lifecycle.currentState = Lifecycle.State.STARTED
                        owner.lifecycle.currentState = Lifecycle.State.RESUMED
                        settle()
                        assertEquals(4, checks)
                        tap(344, 505)
                        assertEquals(CampusAccountRoute("20250000001"), stack.last())
                    } else if (longList) {
                        fun touch(type: PointerEventType, y: Float) {
                            scene.sendPointerEvent(type, Offset(120f, y), type = PointerType.Touch)
                            scene.render(time).close()
                            time += 80_000_000L
                        }
                        fun scrollFromBottom() {
                            touch(PointerEventType.Press, 824f)
                            for (step in 1..12) touch(PointerEventType.Move, 824f - step * 34f)
                            touch(PointerEventType.Release, 416f)
                            settle()
                        }
                        scrollFromBottom()
                        tap(120, 393)
                        val selected = assertNotNull(store.read().selected).username
                        assertTrue(selected.startsWith("5"))
                        assertTrue(submitted.isEmpty())
                        tap(195, 260)
                        assertEquals(listOf(selected), submitted)
                        repeat(3) { scrollFromBottom() }
                        tap(344, 742)
                        assertEquals(CampusAccountRoute("51"), stack.last())
                        stack.removeAt(stack.lastIndex)
                        settle()
                        tap(width - 40, height - 40)
                        assertEquals(CampusAccountRoute(), stack.last())
                    } else {
                        if (width == 320 && language == AppLanguage.English) {
                            tap(274, 458)
                            assertEquals(CampusAccountRoute("00123"), stack.last())
                            stack.removeAt(stack.lastIndex)
                            settle()
                        }
                        tap(width - 40, height - 40)
                        assertEquals(CampusAccountRoute(), stack.last())
                    }
                    if (submitted.isNotEmpty()) {
                        assertEquals(
                            runBlocking { language.text(CampusLoginResult.Success(CampusNetworkStatus.Online()).message()) },
                            snackbar.currentSnackbarData?.visuals?.message,
                        )
                    }
                }
            }
        }
    }

    @Test
    fun editAccountInEveryLanguageAndWindowSize() {
        val route = CampusAccountRoute("20250000001")
        for (language in AppLanguage.entries) {
            for ((width, height) in listOf(320 to 640, 390 to 844, 740 to 320, 1024 to 768)) {
                val store = newStore()
                runBlocking { store.save(CampusAccount("20250000001", "test-only")) }
                val stack = NavBackStack<NavKey>(CampusNetworkRoute, route)
                val snackbar = SnackbarHostState()
                val entry = NavEntry<NavKey>(route, metadata = provider(route).metadata) {
                    CampusNetworkSheet(store, listOf("20250000002"), route)
                }
                val sheet = with(BottomSheetSceneStrategy<NavKey>()) {
                    SceneStrategyScope<NavKey>().calculateScene(listOf(NavEntry<NavKey>(CampusNetworkRoute) {}, entry))
                }!!
                ImageComposeScene(width, height) {
                    ProvideAppLanguage(language) {
                        CompositionLocalProvider(
                            LocalDensity provides Density(1f, if (width == 320) 1.5f else 1f),
                            LocalResultEventBus provides rememberResultEventBus(),
                            LocalSnackbarHostState provides snackbar,
                            LocalBackStack provides stack,
                        ) {
                            MaterialTheme {
                                Surface { Box(Modifier.fillMaxSize()) }
                                sheet.content()
                                if (stack.last() is ForgetCampusAccountRoute) provider(stack.last()).Content()
                            }
                        }
                    }
                }.use { scene ->
                    var time = 0L
                    fun settle() = repeat(14) {
                        scene.render(time).close()
                        time += 80_000_000L
                    }
                    fun tap(x: Int, y: Int) {
                        for (type in listOf(PointerEventType.Press, PointerEventType.Release)) {
                            scene.sendPointerEvent(type, Offset(x.toFloat(), y.toFloat()), type = PointerType.Touch)
                        }
                        settle()
                    }
                    settle()
                    assertEquals(route, stack.last())
                    assertNull(snackbar.currentSnackbarData)
                    // 未输入新密码时不能覆盖原来的凭据。
                    tap(if (width == 740) 480 else width / 2, height - 40)
                    assertEquals(route, stack.last())
                    assertEquals("test-only", store.read().selected?.password)
                    if (width == 390) {
                        tap(346, height - 250)
                        assertEquals(ForgetCampusAccountRoute("20250000001"), stack.last())
                        tap(12, 24)
                        assertEquals(route, stack.last())
                        assertNotNull(store.read().selected)
                        tap(346, height - 250)
                        assertEquals(ForgetCampusAccountRoute("20250000001"), stack.last())
                        tap(290, if (language == AppLanguage.English) 496 else 470)
                        assertEquals(CampusNetworkRoute, stack.last())
                        assertNull(store.read().selected)
                    }
                }
            }
        }
    }
}
