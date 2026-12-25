package com.chow.pomegranate.ui.screen.main.me

import com.chow.pomegranate.repository.accountNicknameKey
import com.chow.pomegranate.session.Account
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MeAccountProfileTest {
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
