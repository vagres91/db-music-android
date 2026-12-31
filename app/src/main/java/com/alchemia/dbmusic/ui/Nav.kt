package com.alchemia.dbmusic.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue

enum class SmartKind(val raw: String) { MOST_PLAYED("Most Played"), RECENT("Recently Added"), NEVER("Never Played") }

/** A page pushed on top of a tab, like iOS NavigationStack. */
sealed interface Route {
    data object Albums : Route
    data object Artists : Route
    data class AlbumDetail(val id: String) : Route
    data class ArtistDetail(val name: String) : Route
    data class Smart(val kind: SmartKind) : Route
    data object Top : Route
    data object Summaries : Route
    data class PlaylistDetail(val id: String) : Route
    data object Computer : Route
    data object Downloads : Route
    data object WebSearch : Route
    data object Duplicates : Route
    data object Profile : Route
    data class MoodMix(val id: String) : Route
    data object Settings : Route
    data object Sound : Route
    data object Sleep : Route
}

object Nav {
    var tab by mutableIntStateOf(0)
    val stacks = List(5) { mutableStateListOf<Route>() }
    val stack get() = stacks[tab]

    fun push(r: Route) { stack.add(r) }

    fun pop(): Boolean {
        if (stack.isEmpty()) return false
        stack.removeAt(stack.size - 1)
        return true
    }

    fun select(i: Int) {
        if (i == tab) stack.clear() else tab = i
    }
}
