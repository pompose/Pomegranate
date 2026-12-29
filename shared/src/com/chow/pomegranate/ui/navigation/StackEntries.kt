package com.chow.pomegranate.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import kotlin.uuid.Uuid

@Composable
internal fun <T : Any> rememberStackEntries(
    backStack: List<T>,
    entryDecorators: List<NavEntryDecorator<T>>,
    entryProvider: (T) -> NavEntry<T>,
): List<NavEntry<T>> {
    val routes = backStack.toList()
    val destinations by remember(routes) { derivedStateOf { routes.map(entryProvider) } }
    val entries = destinations.mapIndexed { index, destination ->
        key(destination.contentKey) {
            val id = rememberSaveable { Uuid.random().toString() }
            remember(destination, id) {
                NavEntry(routes[index], contentKey = id, metadata = destination.metadata) {
                    destination.Content()
                }
            }
        }
    }
    return rememberDecoratedNavEntries(entries, entryDecorators)
}
