package com.alchemia.dbmusic.core

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Cover art from disk with an in-memory cache, and the cover colours for the moving backgrounds. */
object ArtLoader {
    val cache = LruCache<String, ImageBitmap>(400)
    private val palettes = HashMap<String, List<Color>>()

    val fallback = listOf(Color(0xFF3A3D4A), Color(0xFF2A2D38), Color(0xFF44342E), Color(0xFF30344A))

    private fun key(t: Track): String? = if (t.id.startsWith("pc:")) t.id else Library.artFile(t)?.path

    fun cached(t: Track?): ImageBitmap? = t?.let { key(it) }?.let { cache.get(it) }

    suspend fun load(t: Track?): ImageBitmap? {
        t ?: return null
        val k = key(t) ?: return null
        cache.get(k)?.let { return it }
        val img = if (t.id.startsWith("pc:")) ComputerLink.coverImage(t.id) else loadFile(File(k))
        if (img != null) cache.put(k, img)
        return img
    }

    suspend fun loadFile(f: File, key: String? = null): ImageBitmap? {
        key?.let { k -> cache.get(k)?.let { return it } }
        val img = withContext(Dispatchers.IO) {
            try { BitmapFactory.decodeFile(f.path)?.asImageBitmap() } catch (_: Throwable) { null }
        }
        if (img != null && key != null) cache.put(key, img)
        return img
    }

    suspend fun palette(t: Track?): List<Color> {
        t ?: return fallback
        palettes[t.id]?.let { return it }
        val img = load(t) ?: return CoverArt.colors(t.id).also { palettes[t.id] = it }
        val p = withContext(Dispatchers.Default) { palette(img) }
        palettes[t.id] = p
        return p
    }

    /** Four colours from the four corners of the cover, like desktop. */
    private fun palette(img: ImageBitmap): List<Color> = try {
        val small = Bitmap.createScaledBitmap(img.asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false), 2, 2, true)
        listOf(small.getPixel(0, 0), small.getPixel(1, 0), small.getPixel(0, 1), small.getPixel(1, 1)).map { px ->
            var r = ((px shr 16) and 0xff) / 255f
            var g = ((px shr 8) and 0xff) / 255f
            var b = (px and 0xff) / 255f
            val m = maxOf(r, g, b)
            if (m < 0.25f) { val k = 0.25f / maxOf(m, 0.01f); r = minOf(1f, r * k); g = minOf(1f, g * k); b = minOf(1f, b * k) }
            Color(r, g, b)
        }
    } catch (_: Throwable) { fallback }
}
