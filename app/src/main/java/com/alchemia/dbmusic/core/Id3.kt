package com.alchemia.dbmusic.core

import java.io.InputStream
import java.nio.charset.Charset

/**
 * Reads the text of an MP3's ID3 tag (v2.2, v2.3, v2.4, then v1) the way the computer does.
 *
 * Android's MediaMetadataRetriever and MediaStore guess the charset of ISO-8859-1 tags, and
 * they often guess a Chinese or Japanese one: "Çok Mu Gördünüz" came out as "䵬k Mu G鍵d…".
 * Here the tag's own encoding byte decides. Text in encoding 0 is ISO-8859-1, unless it has
 * letters that only make sense as Turkish Windows-1254 (Ğ İ Ş ğ ı ş written as Ð Ý Þ ð ý þ).
 */
object Id3 {
    class Tags(
        val title: String? = null,
        val artist: String? = null,
        val album: String? = null,
        val albumArtist: String? = null,
        val genre: String? = null,
        val year: String? = null,
        val track: String? = null,
    ) {
        val isEmpty: Boolean get() = title == null && artist == null && album == null && albumArtist == null
    }

    /** Biggest ID3v2 tag read into memory (covers are inside it). */
    private const val MAX_TAG = 16 * 1024 * 1024

    private val v22 = mapOf("TT2" to "title", "TP1" to "artist", "TAL" to "album", "TP2" to "albumArtist",
        "TCO" to "genre", "TYE" to "year", "TRK" to "track")
    private val v23 = mapOf("TIT2" to "title", "TPE1" to "artist", "TALB" to "album", "TPE2" to "albumArtist",
        "TCON" to "genre", "TYER" to "year", "TDRC" to "year", "TRCK" to "track")

    /** [head] gives the start of the file, [tail] its last 128 bytes (for ID3v1), or null. */
    fun read(head: () -> InputStream?, tail: () -> ByteArray?): Tags? {
        val v2 = try { head()?.use { readV2(it) } } catch (_: Exception) { null }
        if (v2 != null && !v2.isEmpty) return v2
        val v1 = try { tail()?.let { readV1(it) } } catch (_: Exception) { null }
        return v1 ?: v2
    }

    fun readV2(input: InputStream): Tags? {
        val h = ByteArray(10)
        if (!readFully(input, h) || h[0] != 'I'.code.toByte() || h[1] != 'D'.code.toByte() || h[2] != '3'.code.toByte()) return null
        val major = h[3].toInt()
        if (major !in 2..4) return null
        val flags = h[5].toInt() and 0xff
        val size = syncsafe(h, 6)
        if (size <= 0 || size > MAX_TAG) return null
        var tag = ByteArray(size)
        if (!readFully(input, tag)) return null
        if (major < 4 && flags and 0x80 != 0) tag = unsync(tag)
        var pos = 0
        if (flags and 0x40 != 0 && major >= 3) {
            // Extended header: v2.3 counts its size without the 4 size bytes, v2.4 with them.
            pos = if (major == 3) 4 + be32(tag, 0) else syncsafe(tag, 0)
        }
        val names = if (major == 2) v22 else v23
        val idLen = if (major == 2) 3 else 4
        val headLen = if (major == 2) 6 else 10
        val found = HashMap<String, String>()
        while (pos + headLen <= tag.size) {
            if (tag[pos].toInt() == 0) break // padding
            val id = String(tag, pos, idLen, Charsets.ISO_8859_1)
            if (!id.all { it in 'A'..'Z' || it in '0'..'9' }) break
            val len = when (major) {
                2 -> ((tag[pos + 3].toInt() and 0xff) shl 16) or ((tag[pos + 4].toInt() and 0xff) shl 8) or (tag[pos + 5].toInt() and 0xff)
                3 -> be32(tag, pos + 4)
                else -> syncsafe(tag, pos + 4)
            }
            val start = pos + headLen
            if (len < 0 || start + len > tag.size) break
            val key = names[id]
            if (key != null && key !in found && len > 1) {
                var body = tag.copyOfRange(start, start + len)
                if (major == 4) {
                    val fflags = tag[pos + 9].toInt() and 0xff
                    if (fflags and 0x0c != 0) { pos = start + len; continue } // compressed or encrypted
                    if (fflags and 0x01 != 0) body = body.copyOfRange(minOf(4, body.size), body.size) // data length
                    if (fflags and 0x02 != 0) body = unsync(body)
                }
                text(body)?.let { found[key] = it }
            }
            pos = start + len
        }
        if (found.isEmpty()) return Tags()
        return Tags(found["title"], found["artist"], found["album"], found["albumArtist"], found["genre"], found["year"], found["track"])
    }

    fun readV1(last128: ByteArray): Tags? {
        if (last128.size < 128 || last128[0] != 'T'.code.toByte() || last128[1] != 'A'.code.toByte() || last128[2] != 'G'.code.toByte()) return null
        fun f(from: Int, len: Int): String? {
            var end = from
            while (end < from + len && last128[end].toInt() != 0) end++
            return clean(latin(last128.copyOfRange(from, end)))
        }
        val year = f(93, 4)?.takeIf { Regex("\\d{4}").matches(it) }
        val track = if (last128[125].toInt() == 0 && last128[126].toInt() != 0) (last128[126].toInt() and 0xff).toString() else null
        return Tags(f(3, 30), f(33, 30), f(63, 30), null, null, year, track)
    }

    /** One text frame: an encoding byte, then the text (several values split by NUL: the first is kept). */
    fun text(body: ByteArray): String? {
        if (body.isEmpty()) return null
        val data = body.copyOfRange(1, body.size)
        val s = when (body[0].toInt()) {
            0 -> latin(cutAt(data, 1))
            1 -> utf16(cutAt(data, 2), null)
            2 -> utf16(cutAt(data, 2), false)
            3 -> String(cutAt(data, 1), Charsets.UTF_8)
            else -> return null
        }
        return clean(s)
    }

    private val turkishOnly = setOf('Ð', 'Ý', 'Þ', 'ð', 'ý', 'þ')

    private fun latin(b: ByteArray): String {
        val s = String(b, Charsets.ISO_8859_1)
        if (s.none { it in turkishOnly }) return s
        return try { String(b, Charset.forName("windows-1254")) } catch (_: Exception) { s }
    }

    /** UTF-16 with a BOM (encoding 1), or big-endian without one (encoding 2). */
    private fun utf16(b: ByteArray, littleEndian: Boolean?): String {
        var data = b
        var le = littleEndian ?: true
        if (data.size >= 2) {
            val b0 = data[0].toInt() and 0xff
            val b1 = data[1].toInt() and 0xff
            if (b0 == 0xff && b1 == 0xfe) { le = true; data = data.copyOfRange(2, data.size) }
            else if (b0 == 0xfe && b1 == 0xff) { le = false; data = data.copyOfRange(2, data.size) }
        }
        if (data.size % 2 == 1) data = data.copyOfRange(0, data.size - 1) // a one-byte terminator
        return String(data, if (le) Charsets.UTF_16LE else Charsets.UTF_16BE)
    }

    /** Up to the first terminator (1 zero byte, or 2 aligned zero bytes for UTF-16). */
    private fun cutAt(b: ByteArray, width: Int): ByteArray {
        var i = 0
        while (i + width <= b.size) {
            if (width == 1 && b[i].toInt() == 0) return b.copyOfRange(0, i)
            if (width == 2 && b[i].toInt() == 0 && b[i + 1].toInt() == 0) return b.copyOfRange(0, i)
            i += width
        }
        return b
    }

    private fun clean(s: String): String? = s.replace("\uFEFF", "").replace("\u0000", "").trim().takeIf { it.isNotEmpty() }

    private fun syncsafe(b: ByteArray, at: Int): Int =
        ((b[at].toInt() and 0x7f) shl 21) or ((b[at + 1].toInt() and 0x7f) shl 14) or ((b[at + 2].toInt() and 0x7f) shl 7) or (b[at + 3].toInt() and 0x7f)

    private fun be32(b: ByteArray, at: Int): Int =
        ((b[at].toInt() and 0xff) shl 24) or ((b[at + 1].toInt() and 0xff) shl 16) or ((b[at + 2].toInt() and 0xff) shl 8) or (b[at + 3].toInt() and 0xff)

    /** Undoes unsynchronisation: every FF 00 becomes FF. */
    private fun unsync(b: ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream(b.size)
        var i = 0
        while (i < b.size) {
            out.write(b[i].toInt())
            if ((b[i].toInt() and 0xff) == 0xff && i + 1 < b.size && b[i + 1].toInt() == 0) i++
            i++
        }
        return out.toByteArray()
    }

    private fun readFully(input: InputStream, into: ByteArray): Boolean {
        var off = 0
        while (off < into.size) {
            val n = input.read(into, off, into.size - off)
            if (n <= 0) return false
            off += n
        }
        return true
    }
}
