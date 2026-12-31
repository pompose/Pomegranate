package com.chow.pomegranate.ui.screen.account

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import androidx.navigation3.runtime.NavKey
import com.chow.pomegranate.savedStateConfiguration
import com.chow.pomegranate.session.Account
import com.chow.pomegranate.session.LoginTarget
import com.chow.pomegranate.ui.screen.login.PasswordUpdateRoute
import com.chow.pomegranate.ui.screen.login.ProfileLoginRoute
import kotlinx.serialization.PolymorphicSerializer
import kotlinx.serialization.json.Json
import org.jetbrains.skia.Bitmap
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.Test
import kotlin.test.assertEquals

class AccountListTest {
    private fun order(active: String?, previous: String, saved: String) =
        accountSlots(
            saved.map { Account(it.toString(), it.toString() == active) },
            active,
            previous.mapIndexed { i, id -> AccountSlot(i + 1L, id.toString()) },
        ).joinToString("") { it.userId }

    @Test
    fun selectionExcludesSessionAndDatabaseOwnersButIncludesLastSignedOutAccount() {
        val accounts = listOf(
            Account("active", true), Account("switching", false), Account("recent", false, isLastUsed = true),
            Account("other", false), Account("demo", false, isDemo = true),
        )
        assertEquals(setOf("recent", "other"), selectableAccountIds(accounts, "switching", false))
        assertEquals(setOf("demo"), selectableAccountIds(accounts, null, true))
        assertEquals(emptySet(), selectableAccountIds(accounts.take(1), "active", false))
    }

    @Test
    fun logoutAndDeleteConfirmationsRestoreTheirAccountIdsAndMode() {
        val json = Json { serializersModule = savedStateConfiguration.serializersModule }
        val serializer = PolymorphicSerializer(NavKey::class)
        val routes = listOf(
            AccountConfirmRoute(),
            AccountBatchDeleteRoute(listOf("001", "002"), true),
            AccountConfirmRoute("003", true),
        )
        for (route in routes) {
            assertEquals(route, json.decodeFromString(serializer, json.encodeToString(serializer, route)))
        }
    }

    @Test
    fun passwordSheetsRestoreSeparatelyFromProfileSignIn() {
        val json = Json { serializersModule = savedStateConfiguration.serializersModule }
        val serializer = PolymorphicSerializer(NavKey::class)
        for (route in listOf(
            ProfileLoginRoute("001"),
            PasswordUpdateRoute("001", LoginTarget.Academic, isDemo = true),
            PasswordUpdateRoute("002", LoginTarget.SecondClassroom, isDemo = false),
        )) {
            assertEquals(route, json.decodeFromString(serializer, json.encodeToString(serializer, route)))
        }
    }

    @Test
    fun nicknameUpdatesDoNotSlideTheSameAccount() {
        for (up in listOf(true, false)) {
            val name = mutableStateOf("001")
            ImageComposeScene(80, 40) {
                AccountSwap("001", name.value, up) { title ->
                    Box(Modifier.size(80.dp, 40.dp).background(if (title == "001") Color.Red else Color.Blue))
                }
            }.use { scene ->
                scene.render(0L).close()
                name.value = "Mika"
                for (frame in 1..12) {
                    scene.render(frame * 16_000_000L).use { image ->
                        Bitmap.makeFromImage(image).use { bitmap ->
                            for (y in 0 until 40) {
                                assertEquals(0xff0000ff.toInt(), bitmap.getColor(40, y), "up=$up frame=$frame y=$y")
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun switchingContentNeverFadesOrExposesABlankFrame() {
        for (up in listOf(true, false)) {
            val current = mutableStateOf(false)
            ImageComposeScene(80, 40) {
                AccountSwap(current.value.toString(), current.value, up) { active ->
                    Box(Modifier.size(80.dp, 40.dp).background(if (active) Color.Blue else Color.Red))
                }
            }.use { scene ->
                for (frame in 0..40) {
                    if (frame == 2 || frame == 22) current.value = !current.value
                    scene.render(frame * 16_000_000L).use { image ->
                        Bitmap.makeFromImage(image).use { bitmap ->
                            for (y in 0 until 40) {
                                val pixel = bitmap.getColor(40, y)
                                assertEquals(255, pixel ushr 24, "up=$up frame=$frame y=$y")
                                if (frame == 20) assertEquals(0xff0000ff.toInt(), pixel)
                                if (frame == 40) assertEquals(0xffff0000.toInt(), pixel)
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun singleAccountReflowsForAvailableWidthHeightAndFontSize() {
        assertEquals(0f, accountProfileRoom(410.dp, 820.dp))
        assertEquals(0f, accountProfileRoom(920.dp, 340.dp))
        assertEquals(1f, accountProfileRoom(1365.dp, 830.dp))
        assertEquals(1f, accountProfileRoom(960.dp, 1200.dp))
        assertEquals(false, splitAccountProfile(360.dp, 800.dp, 1f))
        assertEquals(true, splitAccountProfile(760.dp, 312.dp, 1f))
        assertEquals(false, splitAccountProfile(580.dp, 312.dp, 1.5f))
        assertEquals(false, splitAccountProfile(860.dp, 900.dp, 1f))
        assertEquals(true, splitAccountProfile(1200.dp, 840.dp, 1f))
        assertEquals(false, splitAccountProfile(560.dp, 900.dp, 1f))
    }

    @Test
    fun tabletActionsAlignWhenTheTwoColumnsHaveDifferentHeights() {
        for (rowsHeight in listOf(84, 184, 340)) {
            var personal = Rect.Zero
            var passwords = Rect.Zero
            var logout = Rect.Zero
            ImageComposeScene(1120, 820) {
                AccountProfileLayout(
                    expansion = 1f, split = true, viewportHeight = 820.dp, room = 1f,
                    identity = { Box(Modifier.fillMaxWidth().height(290.dp)) },
                    personalActions = {
                        Box(Modifier.fillMaxWidth().height(62.dp).onGloballyPositioned { personal = it.boundsInRoot() })
                    },
                    editor = {
                        Box(Modifier.fillMaxWidth().height(rowsHeight.dp).onGloballyPositioned { passwords = it.boundsInRoot() })
                    },
                    sessionAction = {
                        Box(Modifier.fillMaxWidth().height(64.dp).onGloballyPositioned { logout = it.boundsInRoot() })
                    },
                )
            }.use { scene ->
                scene.render(0L).close()
                assertEquals(personal.bottom, logout.bottom)
                assertTrue(personal.right < logout.left)
                assertTrue(passwords.bottom + 88f <= logout.top)
            }
        }
    }

    @Test
    fun profileMovesToTheCenterAndTheSessionButtonFollowsTheCollapsingEditor() {
        for (width in listOf(298, 400, 800)) {
            val split = width == 800
            val progress = mutableStateOf(1f)
            var identity = Rect.Zero
            var editor = Rect.Zero
            var button = Rect.Zero
            ImageComposeScene(width, 900) {
                AccountProfileLayout(
                    expansion = progress.value, split = split, viewportHeight = 700.dp,
                    identity = { Box(Modifier.fillMaxWidth().height(164.dp).onGloballyPositioned { identity = it.boundsInRoot() }) },
                    editor = { Box(Modifier.fillMaxWidth().height(220.dp).onGloballyPositioned { editor = it.boundsInRoot() }) },
                    sessionAction = { Box(Modifier.fillMaxWidth().height(52.dp).onGloballyPositioned { button = it.boundsInRoot() }) },
                )
            }.use { scene ->
                scene.render(0L).close()
                assertTrue(if (split) identity.right <= editor.left else identity.bottom <= editor.top)
                assertTrue(editor.bottom < button.top)
                assertEquals(editor.width, button.width)
                val start = button.top
                var previous = start
                for (frame in 1..20) {
                    progress.value = 1f - frame / 20f
                    scene.render(frame * 16_000_000L).close()
                    assertTrue(button.top <= previous, "width=$width frame=$frame")
                    assertTrue(button.right <= width && button.left >= 0f)
                    previous = button.top
                }
                assertTrue(button.top < start)
                assertEquals(width / 2f, identity.center.x)
                assertEquals(width / 2f, button.center.x)
                assertEquals(144f, button.width)
            }
        }
    }

    @Test
    fun profilePrefersCurrentThenLastUsedThenFirstSaved() {
        val saved = listOf(Account("newer", false), Account("recent", false, isLastUsed = true))
        assertEquals("temporary", profileAccountId(saved, "temporary"))
        assertEquals("recent", profileAccountId(saved, null))
        assertEquals("newer", profileAccountId(saved.take(1), null))
        assertEquals(null, profileAccountId(emptyList(), null))
    }

    @Test
    fun loginResetsTheGridAnchorButSwitchingUsersPreservesIt() {
        val recomposer = Recomposer(EmptyCoroutineContext)
        val composition = Composition(object : AbstractApplier<Unit>(Unit) {
            override fun insertTopDown(index: Int, instance: Unit) {}
            override fun insertBottomUp(index: Int, instance: Unit) {}
            override fun remove(index: Int, count: Int) {}
            override fun move(from: Int, to: Int, count: Int) {}
            override fun onClear() {}
        }, recomposer)
        lateinit var grid: LazyGridState
        fun show(id: String?): LazyGridState {
            composition.setContent { grid = rememberAccountGridState(id) }
            return grid
        }
        try {
            val signedOut = show(null)
            signedOut.requestScrollToItem(4, 20)
            val signedIn = show("a")
            assertNotSame(signedOut, signedIn)
            assertEquals(0, signedIn.firstVisibleItemIndex)
            assertEquals(0, signedIn.firstVisibleItemScrollOffset)
            assertSame(signedIn, show("b"))
            assertNotSame(signedIn, show(null))
        } finally {
            composition.dispose()
            recomposer.cancel()
        }
    }

    @Test
    fun switchingReusesTheSelectedSlotAndRemovalPreservesOtherKeys() {
        val accounts = listOf(Account("a", true), Account("b", false), Account("c", false))
        val initial = accountSlots(accounts, "a", emptyList())
        val swapped = accountSlots(accounts.reversed(), "c", initial)
        assertEquals(initial.map { it.key }, swapped.map { it.key })
        assertEquals("a", swapped.last().userId)
        val remaining = accountSlots(accounts.filterNot { it.userId == "b" }, "c", swapped)
        assertEquals(listOf(swapped.first(), swapped.last()), remaining)
        val restored = accountSlots(accounts, "c", remaining)
        assertEquals(remaining, restored.take(2))
        assertEquals(3, restored.map { it.key }.distinct().size)
    }

    @Test
    fun onlySelectedCardSwapsWithProfileAcrossSuccessiveSwitches() {
        assertEquals("dbca", order("d", "abcd", "dabc"))
        assertEquals("dbca", order("d", "dbca", "dcba"))
        assertEquals("dcba", order("d", "dcba", "abcd"))
        assertEquals("cbda", order("c", "dbca", "cabd"))
    }

    @Test
    fun savedAccountsCanBeAddedRemovedAndSignedOut() {
        assertEquals("abc", order("a", "", "abc"))
        assertEquals("abc", order(null, "abc", "cba"))
        assertEquals("acd", order("a", "abc", "dac"))
        assertEquals("dbca", order("d", "abc", "dabc"))
    }

    @Test
    fun profileScrollsAwayAtFullSizeInBothGridLayouts() {
        for (twoColumns in listOf(false, true)) {
            val grid = LazyGridState()
            ImageComposeScene(400, 260) {
                AccountGrid(
                    state = grid,
                    twoColumns = twoColumns,
                    padding = PaddingValues(0.dp),
                    profile = { Box(Modifier.fillMaxWidth().height(180.dp)) },
                ) {
                    items(20) { Box(Modifier.fillMaxWidth().height(72.dp)) }
                }
            }.use { scene ->
                fun scrollTo(index: Int, offset: Int) {
                    grid.requestScrollToItem(index, offset)
                    repeat(3) { scene.render().close() }
                }
                scrollTo(0, 60)
                val profile = grid.layoutInfo.visibleItemsInfo.first()
                assertEquals("current", profile.key)
                assertEquals(400, profile.size.width)
                assertEquals(180, profile.size.height)
                assertEquals(-60, profile.offset.y)
                scrollTo(1, 0)
                assertEquals(1, grid.layoutInfo.visibleItemsInfo.first().index)
                assertEquals(0, grid.layoutInfo.visibleItemsInfo.first().offset.y)
                scrollTo(0, 0)
                assertEquals("current", grid.layoutInfo.visibleItemsInfo.first().key)
            }
        }
    }
}
