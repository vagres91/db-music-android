package com.alchemia.dbmusic.core

import androidx.compose.ui.graphics.Color
import kotlin.random.Random

/**
 * Covers for songs that have none: each song gets its own picture of coloured shapes,
 * picked at random from its id, so the same song always looks the same.
 */
object CoverArt {
    /** Colour sets that look good together. A cover takes one and shuffles and shifts it a little. */
    private val sets: List<List<Long>> = listOf(
        listOf(0xFFFF5B37, 0xFFFFC145, 0xFF1B1F3B, 0xFFFF8FA3),
        listOf(0xFF2EC4B6, 0xFFFF9F1C, 0xFF011627, 0xFFE71D36),
        listOf(0xFF8B4AF0, 0xFF19C0E6, 0xFF14112B, 0xFFFF6FD8),
        listOf(0xFFF7D046, 0xFF2F93D6, 0xFF0E1A2B, 0xFFF25C54),
        listOf(0xFF06D6A0, 0xFF118AB2, 0xFF073B4C, 0xFFFFD166),
        listOf(0xFFEF476F, 0xFFFFD166, 0xFF26547C, 0xFF06D6A0),
        listOf(0xFFFF7A00, 0xFF7B2CBF, 0xFF10002B, 0xFFFFC300),
        listOf(0xFFB5E48C, 0xFF168AAD, 0xFF1E2A2F, 0xFFF9C74F),
        listOf(0xFFFF4D6D, 0xFF5D67EE, 0xFF0B0C1F, 0xFFFFB3C1),
        listOf(0xFFE9C46A, 0xFF2A9D8F, 0xFF264653, 0xFFE76F51),
        listOf(0xFF9EF01A, 0xFF7209B7, 0xFF120024, 0xFF4CC9F0),
        listOf(0xFFFFADAD, 0xFF9BF6FF, 0xFF2B2D42, 0xFFFFD6A5),
        listOf(0xFFF15BB5, 0xFFFEE440, 0xFF00BBF9, 0xFF1A1033),
        listOf(0xFFFF9500, 0xFF34C759, 0xFF102A43, 0xFFFF2D55),
    )

    fun random(seed: String): Random = Random(seed.hashCode() * 31L + seed.length)

    /** Background first, then the shape colours. */
    fun colors(seed: String): List<Color> {
        val r = random(seed)
        val set = sets[r.nextInt(sets.size)].map { Color(it) }.shuffled(r)
        // A small hue/brightness nudge so two songs with the same set still differ.
        return set.map { shift(it, r.nextFloat() * 0.16f - 0.08f) }
    }

    private fun shift(c: Color, k: Float): Color {
        fun ch(v: Float) = (v + k).coerceIn(0f, 1f)
        return Color(ch(c.red), ch(c.green), ch(c.blue), 1f)
    }
}
