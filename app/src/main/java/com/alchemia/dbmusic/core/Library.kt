package com.alchemia.dbmusic.core

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import com.alchemia.dbmusic.Env
import com.alchemia.dbmusic.L
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/** A delete Android has to confirm (songs that other apps put on the phone). */
class DeleteRequest(val sender: IntentSender, val tracks: List<Track>, val onDone: (Boolean) -> Unit)

object Library {
    val audioExts = setOf("mp3", "m4a", "m4b", "aac", "flac", "wav", "aif", "aiff", "caf", "alac", "ogg", "opus")
    const val unknownArtist = "Unknown Artist"
    const val unknownAlbum = "Unknown Album"

    var tracks by mutableStateOf<List<Track>>(emptyList()); private set
    var albums by mutableStateOf<List<Album>>(emptyList()); private set
    var artists by mutableStateOf<List<Artist>>(emptyList()); private set
    var playlists by mutableStateOf<List<Playlist>>(emptyList()); private set
    /** Plays per song as every screen shows them: this phone's own plus the computer's (see Stats.kt). */
    var plays by mutableStateOf<Map<String, Int>>(emptyMap()); private set
    /** This phone's own numbers per song (stats.json). Sent to the computer, never mixed with its numbers. */
    var own: Map<String, SongStat> = emptyMap(); private set
    /** The computer's numbers as it last sent them: computer id → numbers. */
    var pcStats by mutableStateOf<Map<String, PCStat>>(emptyMap()); private set
    /** Bumped whenever any number changes, so summaries redraw. */
    var statsRev by mutableStateOf(0); private set
    private var pcToPhone: Map<String, String> = emptyMap()
    private var statsDirty = false
    private var statsSavedAt = 0L
    var favorites by mutableStateOf<Set<String>>(emptySet()); private set
    var scanning by mutableStateOf(false); private set
    /** The same song stored more than once, best copy first. */
    var dupes by mutableStateOf<List<DupeGroup>>(emptyList()); private set
    var toast by mutableStateOf<String?>(null)
    /** Waiting for the user to allow a delete in Android's own dialog. */
    var deleteRequest by mutableStateOf<DeleteRequest?>(null)

    private var dupeIgnore = mutableSetOf<String>()
    private var byID: Map<String, Track> = emptyMap()
    private var scannedOnce = false

    lateinit var musicDir: File; private set
    private lateinit var dataDir: File
    lateinit var artDir: File; private set
    private lateinit var coverDir: File

    fun init(ctx: Context) {
        musicDir = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "Music").apply { mkdirs() }
        dataDir = File(ctx.filesDir, "DotBase").apply { mkdirs() }
        artDir = File(dataDir, "art").apply { mkdirs() }
        coverDir = File(dataDir, "covers").apply { mkdirs() }
        val list = readArray("library.json")?.objects()?.map { Track.fromJson(it) } ?: emptyList()
        dupeIgnore = readArray("dupe-ignore.json")?.strings()?.toMutableSet() ?: mutableSetOf()
        applyTracks(list)
        playlists = readArray("playlists.json")?.objects()?.map { Playlist.fromJson(it) } ?: emptyList()
        loadStats()
        favorites = readArray("favorites.json")?.strings()?.toSet() ?: emptySet()
        readObject("edits.json")?.let { o -> edits = o.keys().asSequence().associateWith { k -> o.getJSONObject(k).let { e -> e.optString("title") to e.optString("artist") } } }
        Env.scope.launch { refresh() }
    }

    fun say(text: String) { toast = text }

    // MARK: Lookup

    fun track(id: String): Track? = byID[id]
    fun uri(t: Track): Uri = t.uri?.let { Uri.parse(it) } ?: Uri.fromFile(File(t.id))
    fun artFile(t: Track?): File? =
        if (t != null && t.hasArt && !t.id.startsWith("pc:")) File(artDir, artName(t.id)) else null

    fun artName(id: String): String {
        var h = -3750763034362895579L   // FNV-1a, same as the iPhone app
        for (b in id.toByteArray()) { h = h xor (b.toLong() and 0xff); h *= 1099511628211L }
        return java.lang.Long.toUnsignedString(h, 16) + ".jpg"
    }

    private fun applyTracks(list: List<Track>) {
        tracks = list
        byID = list.associateBy { it.id }
        rebuildGroups()
    }

    private fun rebuildGroups() {
        albums = makeAlbums(tracks)
        artists = makeArtists(tracks)
        val before = dupes.map { it.id }.toSet()
        val found = Dupes.find(tracks, dupeIgnore)
        dupes = found
        val fresh = found.filter { it.id !in before }
        if ((before.isNotEmpty() || scannedOnce) && fresh.isNotEmpty()) {
            val n = fresh.sumOf { it.copies.size - 1 }
            say(if (n == 1) L("A song is in your library twice") else L("%d songs are in your library twice").format(n))
        }
    }

    val dupeExtra: Int get() = dupes.sumOf { it.copies.size - 1 }

    fun ignoreDupes(g: DupeGroup) {
        dupeIgnore.add(g.id)
        write("dupe-ignore.json", JSONArray(dupeIgnore.toList()))
        dupes = dupes.filter { it.id != g.id }
    }

    /** Deletes the copies in `remove` (song id → id of the copy that stays). */
    fun removeDuplicates(remove: Map<String, String>) {
        val list = remove.keys.mapNotNull { byID[it] }.filter { byID[remove[it.id]] != null && remove[it.id] != it.id }
        deleteFiles(list) { gone ->
            var fav = favorites.toMutableSet()
            val p = own.toMutableMap()
            var pls = playlists
            for (from in gone) {
                val to = remove[from] ?: continue
                if (fav.remove(from)) fav.add(to)
                p.remove(from)?.let { p[to] = (p[to] ?: SongStat()) + it }
                pls = pls.map { pl ->
                    val next = mutableListOf<String>()
                    for (id in pl.trackIDs) { val y = if (id == from) to else id; if (y !in next) next.add(y) }
                    pl.copy(trackIDs = next)
                }
            }
            favorites = fav; own = p; playlists = pls
            saveFavorites(); saveStats(); rebuildPlays(); savePlaylists()
            Haptics.success()
            say(if (gone.size == 1) L("1 duplicate removed") else L("%d duplicates removed").format(gone.size))
        }
    }

    private fun makeAlbums(list: List<Track>): List<Album> =
        list.groupBy { it.displayAlbumArtist + "\u0001" + it.album }.map { (key, l) ->
            val sorted = l.sortedWith(compareBy<Track> { it.trackNo ?: 999 }.thenBy(Natural) { it.title })
            Album(key, l[0].album, l[0].displayAlbumArtist, sorted)
        }.sortedWith(compareBy(Natural) { it.title })

    private fun makeArtists(list: List<Track>): List<Artist> =
        list.groupBy { it.artist }.map { (name, l) ->
            Artist(name, l.sortedWith(compareBy<Track>({ it.album }, { it.trackNo ?: 999 })))
        }.sortedWith(compareBy(Natural) { it.name })

    // MARK: Scan

    fun hasAudioPermission(): Boolean {
        val p = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        return ContextCompat.checkSelfPermission(Env.ctx, p) == PackageManager.PERMISSION_GRANTED
    }

    private const val META_VERSION = 2

    private class Found(val id: String, val size: Long, val mtime: Double, val uri: String?, val ms: MsMeta?)
    private class MsMeta(val title: String?, val artist: String?, val album: String?, val albumArtist: String?,
                         val year: Int, val track: Int, val duration: Long)

    suspend fun refresh() {
        while (scanning) delay(100)
        scanning = true
        try {
            val found = withContext(Dispatchers.IO) { listAudio() }
            val old = byID
            // Tags read by an older version are read again once (2: own ID3 reader, fixes garbled Turkish letters).
            val reread = Env.prefs.getInt("metaVersion", 1) < META_VERSION
            var changed = found.size != tracks.size || reread
            val next = withContext(Dispatchers.IO) {
                found.map { f ->
                    val o = old[f.id]
                    if (!reread && o != null && o.size == f.size && o.mtime == f.mtime && o.uri == f.uri) o
                    else {
                        changed = true
                        val t = edited(readMeta(f))
                        if (o != null) t.copy(added = o.added) else t
                    }
                }
            }
            if (changed || next.map { it.id }.toSet() != old.keys) {
                applyTracks(next.sortedWith(compareBy(Natural) { it.title }))
                write("library.json", JSONArray(tracks.map { it.toJson() }))
            }
            if (reread) Env.prefs.edit().putInt("metaVersion", META_VERSION).apply()
        } finally {
            scannedOnce = true
            scanning = false
        }
    }

    private fun listAudio(): List<Found> {
        val out = LinkedHashMap<String, Found>()
        musicDir.walkTopDown().filter { it.isFile && !it.name.startsWith(".") && it.extension.lowercase() in audioExts }.forEach {
            out[it.absolutePath] = Found(it.absolutePath, it.length(), it.lastModified() / 1000.0, null, null)
        }
        if (hasAudioPermission()) {
            val cols = arrayOf(
                MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DATA, MediaStore.Audio.Media.SIZE,
                MediaStore.Audio.Media.DATE_MODIFIED, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM, "album_artist", MediaStore.Audio.Media.YEAR, MediaStore.Audio.Media.TRACK,
                MediaStore.Audio.Media.DURATION,
            )
            val base = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            try {
                Env.ctx.contentResolver.query(base, cols, "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, null)?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        val path = c.getString(1) ?: continue
                        if (path.startsWith(musicDir.absolutePath)) continue
                        if (path.substringAfterLast('.', "").lowercase() !in audioExts) continue
                        val uri = ContentUris.withAppendedId(base, id).toString()
                        fun s(i: Int) = c.getString(i)?.trim()?.takeIf { it.isNotEmpty() && it != "<unknown>" }
                        val meta = MsMeta(s(4), s(5), s(6), s(7), c.getInt(8), c.getInt(9), c.getLong(10))
                        out[path] = Found(path, c.getLong(2), c.getLong(3).toDouble(), uri, meta)
                    }
                }
            } catch (_: Exception) {}
        }
        return out.values.toList()
    }

    private fun readMeta(f: Found): Track {
        val file = File(f.id)
        val base = file.nameWithoutExtension
        var title = base
        var artist = unknownArtist
        var album = unknownAlbum
        var albumArtist: String? = null
        var genre: String? = null
        var year: String? = null
        var trackNo: Int? = null
        var duration = 0.0
        var hasArt = false
        var gotTitle = false
        val art = File(artDir, artName(f.id))
        val r = MediaMetadataRetriever()
        try {
            if (f.uri != null) r.setDataSource(Env.ctx, Uri.parse(f.uri)) else r.setDataSource(f.id)
            fun m(k: Int) = r.extractMetadata(k)?.trim()?.takeIf { it.isNotEmpty() }
            m(MediaMetadataRetriever.METADATA_KEY_TITLE)?.let { title = it; gotTitle = true }
            m(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.let { artist = it }
            m(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.let { album = it }
            albumArtist = m(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
            genre = m(MediaMetadataRetriever.METADATA_KEY_GENRE)?.let { cleanGenre(it) }
            year = (m(MediaMetadataRetriever.METADATA_KEY_YEAR) ?: m(MediaMetadataRetriever.METADATA_KEY_DATE))
                ?.let { Regex("\\d{4}").find(it)?.value }
            trackNo = m(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)?.substringBefore('/')?.trim()?.toIntOrNull()?.takeIf { it > 0 }
            duration = (m(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toDoubleOrNull() ?: 0.0) / 1000
            r.embeddedPicture?.let { hasArt = saveArt(it, art) }
        } catch (_: Exception) {
        } finally {
            try { r.release() } catch (_: Exception) {}
        }
        // MediaMetadataRetriever (and MediaStore) guess the charset of ISO-8859-1 ID3 tags and often
        // pick a Chinese one, so the tag's own text wins: "Çok Mu Gördünüz" instead of "䵬k Mu G鍵d…".
        if (file.extension.lowercase() in id3Exts) readId3(f)?.let { t ->
            t.title?.let { title = it; gotTitle = true }
            t.artist?.let { artist = it }
            t.album?.let { album = it }
            t.albumArtist?.let { albumArtist = it }
            t.genre?.let { genre = cleanGenre(it) }
        }
        f.ms?.let { ms ->
            if (!gotTitle && ms.title != null && ms.title != base) { title = ms.title; gotTitle = true }
            if (artist == unknownArtist) ms.artist?.let { artist = it }
            if (album == unknownAlbum) ms.album?.let { if (it != file.parentFile?.name || albumArtist != null) album = it }
            if (albumArtist == null) albumArtist = ms.albumArtist
            if (year == null && ms.year > 0) year = ms.year.toString()
            if (trackNo == null && ms.track > 0) trackNo = (ms.track % 1000).takeIf { it > 0 }
            if (duration <= 0) duration = ms.duration / 1000.0
        }
        // No tags (common with FLAC): use "Artist - Title" from the file name.
        if (!gotTitle && artist == unknownArtist) {
            val parts = title.split(" - ")
            if (parts.size >= 2) {
                artist = parts[0].trim()
                title = parts.drop(1).joinToString(" - ").trim()
            }
        }
        // No embedded cover: look for cover.jpg / folder.jpg next to the song.
        if (!hasArt) {
            val dir = file.parentFile
            if (dir != null) for (n in listOf("cover.jpg", "cover.png", "folder.jpg", "folder.png", "front.jpg", "Cover.jpg", "Folder.jpg", "AlbumArt.jpg")) {
                val c = File(dir, n)
                if (c.canRead() && c.isFile) {
                    try { if (saveArt(c.readBytes(), art)) { hasArt = true; break } } catch (_: Exception) {}
                }
            }
        }
        return Track(f.id, title, artist, album, albumArtist, genre, year, trackNo, duration, hasArt, f.size, f.mtime,
            System.currentTimeMillis() / 1000.0, f.uri)
    }

    private val id3Exts = setOf("mp3", "mp2", "aac", "wav", "aif", "aiff")

    private fun readId3(f: Found): Id3.Tags? = Id3.read(
        head = {
            if (f.uri != null) Env.ctx.contentResolver.openInputStream(Uri.parse(f.uri)) else java.io.FileInputStream(f.id)
        },
        tail = {
            val last = java.nio.ByteBuffer.allocate(128)
            fun fill(ch: java.nio.channels.FileChannel) {
                val n = ch.size()
                if (n >= 128) ch.read(last, n - 128)
            }
            if (f.uri != null) {
                val pfd = Env.ctx.contentResolver.openFileDescriptor(Uri.parse(f.uri), "r")
                pfd?.use { fill(java.io.FileInputStream(it.fileDescriptor).channel) }
            } else {
                java.io.RandomAccessFile(f.id, "r").use { fill(it.channel) }
            }
            if (last.position() == 128) last.array() else null
        },
    )

    /** ID3 genres can come as "(17)" or "17". */
    private fun cleanGenre(g: String): String {
        val n = Regex("^\\(?(\\d{1,3})\\)?$").find(g)?.groupValues?.get(1)?.toIntOrNull() ?: return g
        val names = listOf("Blues", "Classic Rock", "Country", "Dance", "Disco", "Funk", "Grunge", "Hip-Hop", "Jazz", "Metal",
            "New Age", "Oldies", "Other", "Pop", "R&B", "Rap", "Reggae", "Rock", "Techno", "Industrial", "Alternative", "Ska",
            "Death Metal", "Pranks", "Soundtrack", "Euro-Techno", "Ambient", "Trip-Hop", "Vocal", "Jazz+Funk", "Fusion",
            "Trance", "Classical", "Instrumental", "Acid", "House", "Game", "Sound Clip", "Gospel", "Noise", "Alt. Rock",
            "Bass", "Soul", "Punk", "Space", "Meditative", "Instrumental Pop", "Instrumental Rock", "Ethnic", "Gothic",
            "Darkwave", "Techno-Industrial", "Electronic", "Pop-Folk", "Eurodance", "Dream", "Southern Rock", "Comedy",
            "Cult", "Gangsta", "Top 40", "Christian Rap", "Pop/Funk", "Jungle", "Native American", "Cabaret", "New Wave",
            "Psychedelic", "Rave", "Showtunes", "Trailer", "Lo-Fi", "Tribal", "Acid Punk", "Acid Jazz", "Polka", "Retro",
            "Musical", "Rock & Roll", "Hard Rock")
        return names.getOrNull(n) ?: g
    }

    fun saveArt(data: ByteArray, to: File): Boolean {
        return try {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(data, 0, data.size, o)
            if (o.outWidth <= 0) return false
            var sample = 1
            while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= 700) sample *= 2
            val bmp = BitmapFactory.decodeByteArray(data, 0, data.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return false
            val s = minOf(1f, 700f / maxOf(bmp.width, bmp.height))
            val out = if (s < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * s).toInt(), (bmp.height * s).toInt(), true) else bmp
            val tmp = File(to.path + ".tmp")
            FileOutputStream(tmp).use { out.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            tmp.renameTo(to)
        } catch (_: Throwable) { false }
    }

    // MARK: Import / delete

    /** Copies picked files (or whole folders) into the app's Music folder. */
    suspend fun importUris(uris: List<Uri>, tree: Boolean = false) {
        val n = withContext(Dispatchers.IO) {
            var count = 0
            val cr = Env.ctx.contentResolver
            val keep = audioExts + setOf("lrc", "txt", "jpg", "jpeg", "png")
            fun copy(src: Uri, dst: File) {
                if (dst.exists()) return
                dst.parentFile?.mkdirs()
                try {
                    cr.openInputStream(src)?.use { inp -> FileOutputStream(dst).use { inp.copyTo(it) } }
                    if (dst.extension.lowercase() in audioExts) count++
                } catch (_: Exception) { dst.delete() }
            }
            fun walk(d: DocumentFile, dir: File) {
                for (f in d.listFiles()) {
                    val name = f.name ?: continue
                    if (f.isDirectory) walk(f, File(dir, safe(name)))
                    else if (name.substringAfterLast('.', "").lowercase() in keep) copy(f.uri, File(dir, safe(name)))
                }
            }
            for (u in uris) {
                if (tree) {
                    val d = DocumentFile.fromTreeUri(Env.ctx, u) ?: continue
                    walk(d, File(musicDir, safe(d.name ?: "Folder")))
                } else {
                    var name: String? = null
                    try {
                        cr.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) name = c.getString(0) }
                    } catch (_: Exception) {}
                    val nm = name ?: u.lastPathSegment?.substringAfterLast('/') ?: continue
                    if (nm.substringAfterLast('.', "").lowercase() in keep) copy(u, File(musicDir, safe(nm)))
                }
            }
            count
        }
        refresh()
        Haptics.success()
        say(if (n > 0) (if (n == 1) L("1 song added") else L("%d songs added").format(n)) else L("No new songs"))
    }

    fun safe(s: String): String {
        val t = s.replace(Regex("[/\\\\:*?\"<>|\\p{Cntrl}]"), "_").trim().trim('.')
        return if (t.isEmpty()) "_" else t.take(120)
    }

    /** Deletes the files; songs other apps put on the phone go through Android's confirmation. */
    fun deleteFiles(list: List<Track>, onDone: (Set<String>) -> Unit) {
        if (list.isEmpty()) return
        val gone = mutableSetOf<String>()
        val ask = mutableListOf<Track>()
        for (t in list) {
            val f = File(t.id)
            if (t.uri == null || f.absolutePath.startsWith(musicDir.absolutePath)) {
                if (f.delete() || !f.exists()) gone.add(t.id)
            } else if (Build.VERSION.SDK_INT < 30 && f.delete()) {
                try { Env.ctx.contentResolver.delete(Uri.parse(t.uri), null, null) } catch (_: Exception) {}
                gone.add(t.id)
            } else ask.add(t)
        }
        fun finish(extra: Collection<String>) {
            gone.addAll(extra)
            for (id in gone) {
                val t = byID[id] ?: continue
                File(id).let { File(it.parentFile, it.nameWithoutExtension + ".lrc").delete() }
                artFile(t)?.delete()
            }
            forget(gone)
            onDone(gone)
        }
        if (ask.isEmpty()) { finish(emptyList()); return }
        if (Build.VERSION.SDK_INT >= 30) {
            val sender = MediaStore.createDeleteRequest(Env.ctx.contentResolver, ask.map { Uri.parse(it.uri) }).intentSender
            deleteRequest = DeleteRequest(sender, ask) { ok -> deleteRequest = null; finish(if (ok) ask.map { it.id } else emptyList()) }
        } else {
            val left = mutableListOf<Track>()
            for (t in ask) {
                try {
                    if (Env.ctx.contentResolver.delete(Uri.parse(t.uri), null, null) > 0) gone.add(t.id) else left.add(t)
                } catch (e: SecurityException) {
                    if (Build.VERSION.SDK_INT >= 29 && e is android.app.RecoverableSecurityException) {
                        deleteRequest = DeleteRequest(e.userAction.actionIntent.intentSender, listOf(t)) { ok ->
                            deleteRequest = null
                            if (ok) try { Env.ctx.contentResolver.delete(Uri.parse(t.uri), null, null) } catch (_: Exception) {}
                            finish(if (ok) listOf(t.id) else emptyList())
                        }
                        return
                    }
                    left.add(t)
                }
            }
            if (left.isNotEmpty()) say(L("Couldn't delete it"))
            finish(emptyList())
        }
    }

    // MARK: Song names (4.3.0)

    /** Names you changed in the app, by song id: title to artist ("" = the file's own). The file is not touched. */
    private var edits: Map<String, Pair<String, String>> = emptyMap()

    private fun edited(t: Track): Track {
        val (n, a) = edits[t.id] ?: return t
        return t.copy(title = n.ifEmpty { t.title }, artist = a.ifEmpty { t.artist })
    }

    /** Changes the song's name (and artist) as the app shows it everywhere. */
    fun rename(id: String, title: String, artist: String) {
        val t = byID[id] ?: return
        val n = title.trim(); val a = artist.trim()
        if (n.isEmpty()) return
        edits = edits + (id to (n to a))
        write("edits.json", JSONObject().apply { edits.forEach { (k, v) -> put(k, JSONObject().put("title", v.first).put("artist", v.second)) } })
        val nt = t.copy(title = n, artist = a.ifEmpty { t.artist })
        applyTracks(tracks.map { if (it.id == id) nt else it })
        write("library.json", JSONArray(tracks.map { it.toJson() }))
        Player.renamed(nt)
        say(L("Renamed"))
    }

    /** Listening numbers for one song, phone and computer together (for Made for today). */
    fun stat(id: String): SongStat {
        var st = own[id] ?: SongStat()
        for ((rid, pid) in pcToPhone) if (pid == id) pcStats[rid]?.stat?.let { st = st + it }
        return st
    }

    private fun forget(ids: Set<String>) {
        if (ids.isEmpty()) return
        applyTracks(tracks.filter { it.id !in ids })
        playlists = playlists.map { p -> p.copy(trackIDs = p.trackIDs.filter { it !in ids }) }
        if (favorites.any { it in ids }) { favorites = favorites - ids; saveFavorites() }
        write("library.json", JSONArray(tracks.map { it.toJson() }))
        savePlaylists()
        ids.forEach { Player.removeEverywhere(it) }
    }

    fun delete(t: Track) {
        deleteFiles(listOf(t)) { if (it.isNotEmpty()) say(L("Deleted")) }
    }

    // MARK: Favorites

    fun isFavorite(id: String) = id in favorites

    fun toggleFavorite(id: String) {
        favorites = if (id in favorites) favorites - id else favorites + id
        saveFavorites()
    }

    val favoriteTracks: List<Track> get() = tracks.filter { it.id in favorites }

    fun addFavorites(ids: List<String>) { favorites = favorites + ids; saveFavorites() }

    private fun saveFavorites() = write("favorites.json", JSONArray(favorites.toList()))

    // MARK: Playlist photos

    fun coverFile(p: Playlist) = File(coverDir, p.id + ".jpg")
    fun hasCover(p: Playlist) = p.coverRev != null && coverFile(p).exists()

    suspend fun setCover(uri: Uri, pid: String) {
        val p = playlists.firstOrNull { it.id == pid } ?: return
        val ok = withContext(Dispatchers.IO) {
            try { Env.ctx.contentResolver.openInputStream(uri)?.use { saveArt(it.readBytes(), coverFile(p)) } ?: false } catch (_: Exception) { false }
        }
        if (!ok) { say(L("Couldn't use that photo")); return }
        updatePlaylist(pid) { it.copy(coverRev = (it.coverRev ?: 0) + 1) }
        Haptics.success()
    }

    fun removeCover(pid: String) {
        playlists.firstOrNull { it.id == pid }?.let { coverFile(it).delete() }
        updatePlaylist(pid) { it.copy(coverRev = null) }
    }

    // MARK: Play counts

    private fun loadStats() {
        val st = readObject("stats.json")
        own = if (st != null) {
            st.keys().asSequence().associateWith { k -> st.optJSONObject(k)?.let { SongStat.fromJson(it) } ?: SongStat() }
        } else {
            // Before 4.2.2 only play counts were kept (plays.json). They carry over as all-time plays;
            // plays.json itself stays as a backup.
            val old = readObject("plays.json")?.let { o -> o.keys().asSequence().associateWith { o.optInt(it) } } ?: emptyMap()
            old.filter { it.value > 0 }.mapValues { SongStat(n = it.value) }.also { if (it.isNotEmpty()) { own = it; saveStats() } }
        }
        pcStats = readObject("pcstats.json")?.let { o -> o.keys().asSequence().associateWith { k -> PCStat.fromJson(o.getJSONObject(k)) } } ?: emptyMap()
        pcToPhone = readObject("pcmap.json")?.let { o -> o.keys().asSequence().associateWith { o.optString(it) } } ?: emptyMap()
        rebuildPlays()
    }

    private fun rebuildPlays() {
        val p = mutableMapOf<String, Int>()
        for ((id, st) in own) if (st.n > 0) p[id] = st.n
        for ((rid, pid) in pcToPhone) { val n = pcStats[rid]?.stat?.n ?: 0; if (n > 0) p[pid] = (p[pid] ?: 0) + n }
        if (p != plays) plays = p
        statsRev++
    }

    private fun saveStats() {
        statsDirty = false
        statsSavedAt = System.currentTimeMillis()
        write("stats.json", JSONObject().apply { for ((k, v) in own) put(k, v.toJson()) })
    }

    /** Writes listening time that is still only in memory (the app is going to the background). */
    fun flushStats() { if (statsDirty) saveStats() }

    private fun touch(id: String, f: (SongStat) -> SongStat) {
        own = own + (id to f(own[id] ?: SongStat()))
        statsDirty = true
        if (System.currentTimeMillis() - statsSavedAt > 10_000) saveStats()
    }

    private fun bump(st: SongStat, plays: Int, secs: Double): SongStat {
        val k = Period.monthKey()
        val mm = st.m.toMutableMap()
        val c = mm[k] ?: doubleArrayOf(0.0, 0.0)
        mm[k] = doubleArrayOf(c[0] + plays, c[1] + secs)
        return st.copy(n = st.n + plays, s = st.s + secs, l = if (plays > 0) System.currentTimeMillis().toDouble() else st.l, m = mm)
    }

    fun countPlay(id: String) {
        touch(id) { bump(it, 1, 0.0) }
        saveStats()
        rebuildPlays()
    }

    /** Seconds of actual listening, a quarter second at a time while a song plays here. */
    fun addListen(id: String, secs: Double) {
        if (secs <= 0 || secs >= 5) return
        touch(id) { bump(it, 0, secs) }
    }

    /** The computer's numbers just came in. They replace the last ones (never added twice). */
    fun setComputerStats(s: Map<String, PCStat>, map: Map<String, String>) {
        pcStats = s
        pcToPhone = map.filter { s[it.key] != null && byID[it.value] != null }
        write("pcstats.json", JSONObject().apply { for ((k, v) in s) put(k, v.toJson()) })
        write("pcmap.json", JSONObject(pcToPhone as Map<*, *>))
        rebuildPlays()
    }

    /** Every song with numbers, phone and computer together, for Top and the summaries. */
    fun statItems(): List<StatItem> {
        val out = mutableListOf<StatItem>()
        val fromPC = mutableMapOf<String, SongStat>()
        for ((rid, pid) in pcToPhone) pcStats[rid]?.stat?.let { fromPC[pid] = (fromPC[pid] ?: SongStat()) + it }
        val keys = mutableMapOf<String, Int>()
        for (id in own.keys + fromPC.keys) {
            val st = (own[id] ?: SongStat()) + fromPC[id]
            if (st.isEmpty) continue
            val t = byID[id] ?: continue
            keys[ComputerLink.matchKey(t.title, t.artist)] = out.size
            out.add(StatItem(id, t.title, t.artist, t.album, t, st))
        }
        for ((rid, p) in pcStats) {
            if (rid in pcToPhone || p.stat.isEmpty) continue
            // A song only the computer has (or this phone deleted): counted with its own name.
            val i = keys[ComputerLink.matchKey(p.title, p.artist)]
            if (i != null) { val o = out[i]; out[i] = o.copy(stat = o.stat + p.stat); continue }
            out.add(StatItem("pc:$rid", p.title, p.artist, p.album, null, p.stat))
        }
        return out
    }

    // MARK: Playlists

    private fun updatePlaylist(pid: String, f: (Playlist) -> Playlist) {
        playlists = playlists.map { if (it.id == pid) f(it) else it }
        savePlaylists()
    }

    fun createPlaylist(name: String): Playlist {
        val p = Playlist(name = name)
        playlists = playlists + p
        savePlaylists()
        return p
    }

    fun add(ids: List<String>, pid: String) = updatePlaylist(pid) { it.copy(trackIDs = it.trackIDs + ids) }

    fun removeFromPlaylist(pid: String, at: Int) = updatePlaylist(pid) {
        it.copy(trackIDs = it.trackIDs.toMutableList().apply { if (at in indices) removeAt(at) })
    }

    fun movePlaylist(pid: String, from: Int, to: Int) = updatePlaylist(pid) {
        val l = it.trackIDs.toMutableList()
        if (from in l.indices && to in l.indices) l.add(to, l.removeAt(from))
        it.copy(trackIDs = l)
    }

    fun renamePlaylist(pid: String, name: String) = updatePlaylist(pid) { it.copy(name = name) }

    fun deletePlaylist(pid: String) {
        playlists.firstOrNull { it.id == pid }?.let { coverFile(it).delete() }
        playlists = playlists.filter { it.id != pid }
        savePlaylists()
    }

    fun upsertPlaylist(name: String, ids: List<String>) {
        if (playlists.any { it.name == name }) playlists = playlists.map { if (it.name == name) it.copy(trackIDs = ids) else it }
        else playlists = playlists + Playlist(name = name, trackIDs = ids)
        savePlaylists()
    }

    private fun savePlaylists() = write("playlists.json", JSONArray(playlists.map { it.toJson() }))

    // MARK: Files

    private fun write(name: String, v: Any) {
        val text = v.toString()
        Env.scope.launch(Dispatchers.IO) {
            try {
                val tmp = File(dataDir, "$name.tmp")
                tmp.writeText(text)
                tmp.renameTo(File(dataDir, name))
            } catch (_: Exception) {}
        }
    }

    private fun readText(name: String): String? = try { File(dataDir, name).takeIf { it.exists() }?.readText() } catch (_: Exception) { null }
    private fun readArray(name: String): JSONArray? = readText(name)?.let { try { JSONArray(it) } catch (_: Exception) { null } }
    private fun readObject(name: String): JSONObject? = readText(name)?.let { try { JSONObject(it) } catch (_: Exception) { null } }
}
