package com.alchemia.dbmusic

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/** Türkçe / English. "system" follows the phone's language. */
object Lang {
    var choice by mutableStateOf(Env.prefs.getString("lang", "system") ?: "system"); private set
    val tr: Boolean get() = when (choice) { "tr" -> true; "en" -> false; else -> Locale.getDefault().language == "tr" }
    fun set(v: String) { choice = v; Env.prefs.edit().putString("lang", v).apply() }
}

fun L(s: String): String = if (Lang.tr) (Turkish.map[s] ?: s) else s
