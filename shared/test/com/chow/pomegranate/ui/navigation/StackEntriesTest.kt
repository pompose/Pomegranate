package com.chow.pomegranate.ui.navigation

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class StackEntriesTest {
    @Test
    fun reopeningWhileThePreviousDialogIsExitingDoesNotRegisterTheSameKeyTwice() {
        StackHost().use { host ->
            val initial = host.show("home", "dialog")
            val exiting = initial.last()
            host.show("home", exiting = exiting)
            val reopened = host.show("home", "dialog", exiting = exiting)

            assertNotEquals(exiting.contentKey, reopened.last().contentKey)
            assertEquals(initial.first().contentKey, reopened.first().contentKey)
            assertEquals(reopened.last().contentKey, host.show("home", "dialog").last().contentKey)
        }
    }

    @Test
    fun repeatedRoutesKeepDistinctKeysAcrossCoveringAndRestoration() {
        val registry = SaveableStateRegistry(restoredValues = null) { true }
        val (keys, saved) = StackHost(registry).use { host ->
            val keys = host.show("home", "detail", "detail").map { it.contentKey }
            assertEquals(3, keys.distinct().size)
            host.show("home", "detail", "detail", "dialog")
            assertEquals(keys, host.show("home", "detail", "detail").map { it.contentKey })
            keys to registry.performSave()
        }
        StackHost(SaveableStateRegistry(saved) { true }).use { restored ->
            assertEquals(keys, restored.show("home", "detail", "detail").map { it.contentKey })
        }
    }

    private class StackHost(private val registry: SaveableStateRegistry? = null) : AutoCloseable {
        private val recomposer = Recomposer(EmptyCoroutineContext)
        private val composition = Composition(object : AbstractApplier<Unit>(Unit) {
            override fun insertTopDown(index: Int, instance: Unit) {}
            override fun insertBottomUp(index: Int, instance: Unit) {}
            override fun remove(index: Int, count: Int) {}
            override fun move(from: Int, to: Int, count: Int) {}
            override fun onClear() {}
        }, recomposer)

        fun show(vararg routes: String, exiting: NavEntry<String>? = null): List<NavEntry<String>> {
            lateinit var entries: List<NavEntry<String>>
            composition.setContent {
                CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                    entries = rememberStackEntries(
                        routes.toList(),
                        listOf(rememberSaveableStateHolderNavEntryDecorator()),
                    ) { NavEntry(it) {} }
                    for (entry in listOfNotNull(exiting, entries.last())) {
                        key(entry.contentKey) { entry.Content() }
                    }
                }
            }
            return entries
        }

        override fun close() {
            composition.dispose()
            recomposer.cancel()
        }
    }
}
