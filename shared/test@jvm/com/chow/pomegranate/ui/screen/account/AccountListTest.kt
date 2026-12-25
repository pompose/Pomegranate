package com.chow.pomegranate.ui.screen.account

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.navigation3.runtime.NavKey
import com.chow.pomegranate.savedStateConfiguration
import com.chow.pomegranate.session.Account
import kotlinx.serialization.PolymorphicSerializer
import kotlinx.serialization.json.Json
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.assertNotSame
import kotlin.test.assertSame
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
    fun deleteConfirmationsRestoreTheirAccountIdsAndMode() {
        val json = Json { serializersModule = savedStateConfiguration.serializersModule }
        val serializer = PolymorphicSerializer(NavKey::class)
        val routes = listOf(AccountBatchDeleteRoute(listOf("001", "002"), true), AccountConfirmRoute("003", true))
        for (route in routes) {
            assertEquals(route, json.decodeFromString(serializer, json.encodeToString(serializer, route)))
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
    fun shortGridHasRoomToCollapseOnlyWhenItAlreadyScrolls() {
        assertEquals(0, profileBottomGap(-10, 100))
        assertEquals(0, profileBottomGap(0, 100))
        assertEquals(60, profileBottomGap(40, 100))
        assertEquals(0, profileBottomGap(100, 100))
        assertEquals(0, profileBottomGap(160, 100))
    }

    @Test
    fun profileStaysPinnedAfterItsSpacerLeavesTheGrid() {
        assertEquals(40, LazyGridState(0, 40).profileOffset(100))
        assertEquals(100, LazyGridState(0, 140).profileOffset(100))
        assertEquals(100, LazyGridState(3, 0).profileOffset(100))
        assertEquals(0, LazyGridState(3, 0).profileOffset(0))
    }

    @Test
    fun shadowMovesFromToolbarToProfileAsItPins() {
        assertEquals(0f, profileShadowFraction(0f))
        assertEquals(0.5f, profileShadowFraction(0.775f), 0.001f)
        assertEquals(1f, profileShadowFraction(1f))
    }

    @Test
    fun onlyPartlyCollapsedHeadersSnapToNearestBoundary() {
        assertEquals(0, profileSnapDistance(0, 100))
        assertEquals(-49, profileSnapDistance(49, 100))
        assertEquals(50, profileSnapDistance(50, 100))
        assertEquals(1, profileSnapDistance(99, 100))
        assertEquals(0, profileSnapDistance(100, 100))
        assertEquals(0, profileSnapDistance(140, 100))
    }
}
