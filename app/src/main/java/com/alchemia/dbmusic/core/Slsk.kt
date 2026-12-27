package com.alchemia.dbmusic.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.alchemia.dbmusic.Env
import com.alchemia.dbmusic.L
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.zip.Inflater
import kotlin.math.abs
import kotlin.math.min
import kotlin.random.Random

/**
 * A small Soulseek client inside the app, so the phone finds and downloads songs by itself,
 * without the computer. Same rules as DotBase's hidden Nicotine+ (bridge.py): lossless first,
 * whole albums, the next person when one can't send. It answers the same requests
 * ("state", "search", "results", "download", "retry", "remove") so SongFinder works with both.
 *
 * The phone shares nothing and usually can't be reached from outside, so it only gets answers
 * and songs from people whose port is open (most Soulseek users).
 */
object Slsk {
    private const val SERVER = "server.slsknet.org"
    private const val SERVER_PORT = 2242
    private const val VERSION = 177      // reserved for experimental clients
    private const val MINOR = 1

    private val LOSSLESS = setOf("flac", "wav", "aiff", "aif")
    private val LOSSY = setOf("mp3", "m4a", "ogg", "opus", "wma", "aac")
    private val VARIANTS = setOf("live", "remix", "cover", "karaoke", "instrumental", "acoustic", "demo", "slowed", "reverb", "sped",
        "nightcore", "edit", "mashup", "acapella", "tribute", "8d", "canlı", "akustik")
    private val WAITING = setOf("Queued", "Getting status")
    private val NO_CONNECTION = setOf("Connection timeout", "Connection closed")
    private const val SEARCH_TIME = 15_000L
    private const val TRY_NEXT = 60_000L
    private const val FOLDER_TIME = 20_000L
    private const val MAX_FOUND = 4000
    private val ALBUM_SONGS = 3..80
    const val HOME = "Soulseek"
    private val COVERS = setOf("cover", "folder", "front")
    private val IMAGES = setOf("jpg", "jpeg", "png")
    private val DISC = Regex("^(cd|dis[ck])[\\s._-]*\\d+\\b", RegexOption.IGNORE_CASE)
    private val PLAIN = setOf("music", "muzik", "müzik", "flac", "lossless", "albums", "album", "shared", "share", "downloads", "complete",
        "soulseek", "audio", "various", "discography", "studio")

    // MARK: Public state

    /** signed_out, connecting, online, offline, elsewhere, refused */
    var state by mutableStateOf("signed_out"); private set
    var user by mutableStateOf(Env.prefs.getString("slsk.user", "") ?: ""); private set
    var problem by mutableStateOf(""); private set
    private var password = Env.prefs.getString("slsk.pass", "") ?: ""

    /** The phone downloads by itself when a Soulseek account is saved here. */
    val enabled: Boolean get() = user.isNotEmpty() && password.isNotEmpty()

    // Everything below is touched only on this one thread.
    private val logic = Executors.newSingleThreadExecutor { Thread(it, "Soulseek") }.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + logic)
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var st = "signed_out"
    private var server: Conn? = null
    private var serverJob: Job? = null
    private var leaving = false
    private var listenPort = 0
    private var listener: ServerSocket? = null
    private var tokenSeq = Random.nextInt(1000, 1_000_000)
    private fun token() = ++tokenSeq

    private val peers = HashMap<String, Conn>()
    private val addrWaiters = HashMap<String, CompletableDeferred<Pair<String, Int>>>()
    private val indirect = HashMap<Int, Pair<String, CompletableDeferred<Conn>>>()

    private class Search(val words: Set<String>, val at: Long) { val found = LinkedHashMap<String, Item>(); var lossy = 0 }
    private val searches = LinkedHashMap<Int, Search>()

    private class Transfer(val user: String, val path: String, var size: Long, val folder: String, val attrs: Map<Int, Int>) {
        val key = keyOf(user, path)
        var status = "Getting status"
        var done = 0L
        var speed = 0.0
        var queue = 0
        var token = -1
        var file: File? = null
        var job: Job? = null
        var askedPlace = 0L
    }
    private val transfers = LinkedHashMap<String, Transfer>()
    private class DJob(val others: List<Item>, val folder: String, var at: Long, var again: Boolean = false)
    private val jobs = HashMap<String, DJob>()
    private val origin = HashMap<String, String>()
    private class AlbumJob(val name: String, val root: String, val target: String, val others: List<List<Item>>, val kinds: Set<String>,
                           var at: Long, var asked: Int = 0, var extra: Boolean = false, var token: Int = 0)
    private val lists = HashMap<Pair<String, String>, AlbumJob>()
    private val partial = HashSet<String>()

    private class Item(
        val id: String, val user: String, val path: String, val size: Long, val ext: String, val attrs: Map<Int, Int>,
        val duration: Int?, val bitrate: Int?, val rate: Int?, val bits: Int?, val title: String, val lossless: Boolean,
    ) {
        var free = false; var queue = 0; var speed = 0
        var variants: Set<String> = emptySet(); var ready = 0.0; var score = 0.0
    }

    init {
        scope.launch { while (isActive) { delay(3000); tick() } }
        scope.launch { while (isActive) { delay(120_000); if (st == "online") server?.sendServer(32, ByteArray(0)) } }
    }

    // MARK: Account

    fun signIn(name: String, pass: String): String? {
        val u = name.trim()
        if (u.isEmpty() || u.length > 30 || !u.all { it.code in 33..126 }) return L("The name can have up to 30 English letters, numbers and signs, without spaces.")
        if (pass.isEmpty() || pass != pass.trim()) return L("Type a password, without spaces at its start or end.")
        user = u; password = pass
        Env.prefs.edit().putString("slsk.user", u).putString("slsk.pass", pass).apply()
        problem = ""
        scope.launch { reconnect() }
        return null
    }

    fun signOut() {
        user = ""; password = ""
        Env.prefs.edit().remove("slsk.user").remove("slsk.pass").apply()
        scope.launch { leaving = true; closeServer(); applyState("signed_out") }
    }

    /** Called when the app opens: signs in if an account is saved. */
    fun start() { scope.launch { if (enabled && st in setOf("signed_out", "offline")) connect() } }

    private fun applyState(s: String) {
        st = s
        Env.scope.launch { state = s }
    }

    private fun reconnect() { leaving = true; closeServer(); connect() }

    private fun connect() {
        if (!enabled) { applyState("signed_out"); return }
        leaving = false
        applyState("connecting")
        ensureListener()
        val u = user; val p = password
        serverJob = io.launch {
            var conn: Conn? = null
            try {
                val s = Socket()
                s.connect(InetSocketAddress(SERVER, SERVER_PORT), 15000)
                s.keepAlive = true
                conn = Conn(s)
                withContext(logic) { server = conn }
                conn.sendServer(1, Out().str(u).str(p).u32(VERSION).str(md5(u + p)).u32(MINOR).bytes())
                conn.sendServer(2, Out().u32(listenPort).bytes())
                while (true) {
                    val len = conn.u32()
                    if (len < 4 || len > 64 * 1024 * 1024) throw IllegalStateException("bad length")
                    val data = conn.read(len)
                    val code = In(data).u32()
                    withContext(logic) { onServer(code, In(data, 4)) }
                }
            } catch (_: Exception) {
            } finally {
                conn?.close()
                withContext(logic) {
                    if (server === conn) server = null
                    if (!leaving && st in setOf("online", "connecting")) {
                        applyState("offline")
                        scope.launch { delay(30_000); if (st == "offline" && !leaving) connect() }
                    }
                }
            }
        }
    }

    private fun closeServer() {
        server?.close(); server = null
        serverJob?.cancel()
        peers.values.forEach { it.close() }; peers.clear()
    }

    private fun ensureListener() {
        if (listener != null) return
        val want = Env.prefs.getInt("slsk.port", 2234 + Random.nextInt(0, 2000))
        val ss = try { ServerSocket(want) } catch (_: Exception) { try { ServerSocket(0) } catch (_: Exception) { null } } ?: return
        listener = ss
        listenPort = ss.localPort
        Env.prefs.edit().putInt("slsk.port", listenPort).apply()
        io.launch {
            while (true) {
                val s = try { ss.accept() } catch (_: Exception) { break }
                io.launch { incoming(s) }
            }
        }
    }

    /** Someone connected to us: either a direct connection (PeerInit) or the answer to our ConnectToPeer. */
    private suspend fun incoming(s: Socket) {
        val c = Conn(s)
        try {
            s.soTimeout = 30_000
            val len = c.u32()
            if (len < 1 || len > 4096) { c.close(); return }
            val d = In(c.read(len))
            when (d.u8()) {
                0 -> {
                    val t = d.u32()
                    val waiting = withContext(logic) { indirect.remove(t) }
                    if (waiting == null) c.close() else waiting.second.complete(c)
                }
                1 -> {
                    val from = d.str(); val type = d.str()
                    when (type) {
                        "P" -> { withContext(logic) { peers[from]?.takeIf { it !== c }; peers[from] = c }; peerLoop(from, c) }
                        "F" -> fileLoop(from, c)
                        else -> c.close()
                    }
                }
                else -> c.close()
            }
        } catch (_: Exception) { c.close() }
    }

    // MARK: Server messages

    private fun onServer(code: Int, m: In) {
        when (code) {
            1 -> {
                if (m.bool()) {
                    applyState("online")
                    Env.scope.launch { problem = "" }
                    server?.sendServer(28, Out().u32(2).bytes())          // SetStatus: online
                    server?.sendServer(35, Out().u32(0).u32(0).bytes())   // SharedFoldersFiles
                } else {
                    val reason = m.str()
                    leaving = true
                    Env.scope.launch {
                        problem = when {
                            reason.startsWith("INVALIDPASS") -> L("Wrong password for this Soulseek name. Each name has one password; if the name is someone else's, choose another.")
                            reason.startsWith("INVALIDUSERNAME") -> L("Soulseek doesn't accept this name. Choose another.")
                            reason.startsWith("SVRFULL") -> L("The Soulseek server is full. Try again later.")
                            else -> L("Soulseek said: ") + reason
                        }
                    }
                    applyState("refused")
                    closeServer()
                }
            }
            3 -> {
                val u = m.str(); val ip = m.ip(); val port = m.u32()
                addrWaiters.remove(u)?.complete(ip to port)
            }
            18 -> {
                val u = m.str(); val type = m.str(); val ip = m.ip(); val port = m.u32(); val t = m.u32()
                io.launch { pierce(u, type, ip, port, t) }
            }
            41 -> { leaving = true; applyState("elsewhere"); closeServer() }
            1001 -> {
                val t = m.u32()
                indirect.remove(t)?.second?.completeExceptionally(IllegalStateException("cant connect"))
            }
        }
    }

    /** The server tells us that someone wants to talk: we connect to them and say which request it answers. */
    private suspend fun pierce(u: String, type: String, ip: String, port: Int, t: Int) {
        val c = try {
            val s = Socket(); s.connect(InetSocketAddress(ip, port), 10_000); Conn(s)
        } catch (_: Exception) {
            withContext(logic) { server?.sendServer(1001, Out().u32(t).str(u).bytes()) }
            return
        }
        try {
            c.sendInit(0, Out().u32(t).bytes())
            when (type) {
                "P" -> { withContext(logic) { peers[u] = c }; peerLoop(u, c) }
                "F" -> fileLoop(u, c)
                else -> c.close()
            }
        } catch (_: Exception) { c.close() }
    }

    private suspend fun peerAddress(u: String): Pair<String, Int>? {
        val w = CompletableDeferred<Pair<String, Int>>()
        withContext(logic) { addrWaiters[u] = w; server?.sendServer(3, Out().str(u).bytes()) }
        return withTimeoutOrNull(10_000) { w.await() }
    }

    private class Offline : Exception()

    /** A message connection to someone: direct if their port is open, else they connect to us. */
    private suspend fun peer(u: String): Conn {
        withContext(logic) { peers[u]?.takeIf { it.alive } }?.let { return it }
        val addr = peerAddress(u) ?: throw IllegalStateException("no address")
        if (addr.first == "0.0.0.0" && addr.second == 0) throw Offline()
        try {
            val s = Socket(); s.connect(InetSocketAddress(addr.first, addr.second), 8_000)
            val c = Conn(s)
            c.sendInit(1, Out().str(withContext(logic) { user }).str("P").u32(0).bytes())
            withContext(logic) { peers[u] = c }
            io.launch { peerLoop(u, c) }
            return c
        } catch (_: Exception) {}
        val w = CompletableDeferred<Conn>()
        val t = withContext(logic) {
            val x = token()
            indirect[x] = u to w
            server?.sendServer(18, Out().u32(x).str(u).str("P").bytes())
            x
        }
        val c = withTimeoutOrNull(20_000) { try { w.await() } catch (_: Exception) { null } }
        withContext(logic) { indirect.remove(t) }
        c ?: throw IllegalStateException("timeout")
        withContext(logic) { peers[u] = c }
        io.launch { peerLoop(u, c) }
        return c
    }

    private suspend fun peerLoop(u: String, c: Conn) {
        try {
            c.socket.soTimeout = 180_000
            while (true) {
                val len = c.u32()
                if (len < 4 || len > 128 * 1024 * 1024) break
                val data = c.read(len)
                val code = In(data).u32()
                withContext(logic) { onPeer(u, c, code, In(data, 4)) }
            }
        } catch (_: Exception) {
        } finally {
            c.close()
            withContext(logic) { if (peers[u] === c) peers.remove(u) }
        }
    }

    private fun onPeer(u: String, c: Conn, code: Int, m: In) {
        try {
            when (code) {
                9 -> onResults(u, inflate(m.rest()))
                37 -> onFolder(u, inflate(m.rest()))
                40 -> {
                    val dir = m.u32(); val t = m.u32(); val path = m.str()
                    val size = if (dir == 1) m.u64() else 0L
                    val tr = transfers[keyOf(u, path)]
                    if (dir == 1 && tr != null && tr.status != "Finished" && tr.status != "Transferring") {
                        tr.token = t
                        if (size > 0) tr.size = size
                        tr.status = "Getting status"
                        c.sendPeer(41, Out().u32(t).bool(true).bytes())
                    } else {
                        c.sendPeer(41, Out().u32(t).bool(false).str("Cancelled").bytes())
                    }
                }
                43 -> c.sendPeer(50, Out().str(m.str()).str("File not shared.").bytes())   // we share nothing
                44 -> { val path = m.str(); val place = m.u32(); transfers[keyOf(u, path)]?.queue = place }
                46 -> { val path = m.str(); transfers[keyOf(u, path)]?.let { if (it.status != "Finished") it.status = "Cancelled" } }
                50 -> {
                    val path = m.str(); val reason = m.str()
                    transfers[keyOf(u, path)]?.let { if (it.status != "Finished" && it.status != "Transferring") it.status = reason }
                }
            }
        } catch (_: Exception) {}
    }

    // MARK: Files

    private suspend fun fileLoop(u: String, c: Conn) {
        val tr: Transfer
        try {
            c.socket.soTimeout = 60_000
            val t = In(c.read(4)).u32()
            tr = withContext(logic) { transfers.values.firstOrNull { it.user == u && it.token == t && it.status != "Finished" } } ?: run { c.close(); return }
        } catch (_: Exception) { c.close(); return }
        try {
            receive(tr, c)
        } catch (_: Exception) {
            withContext(logic) { if (tr.status == "Transferring") tr.status = "Connection closed" }
        } finally { c.close() }
    }

    private suspend fun receive(tr: Transfer, c: Conn) {
        val part = File(File(Library.musicDir.parentFile ?: Library.musicDir, "Incomplete").apply { mkdirs() }, tr.key + "." + extension(tr.path))
        val offset = if (part.exists() && part.length() < tr.size) part.length() else { part.delete(); 0L }
        c.write(Out().u64(offset).bytes())
        withContext(logic) { tr.status = "Transferring"; tr.done = offset }
        val buf = ByteArray(64 * 1024)
        var got = offset
        var mark = System.currentTimeMillis()
        var markBytes = got
        FileOutputStream(part, true).use { out ->
            while (got < tr.size) {
                val n = c.input.read(buf, 0, min(buf.size.toLong(), tr.size - got).toInt())
                if (n < 0) break
                out.write(buf, 0, n)
                got += n
                val now = System.currentTimeMillis()
                if (now - mark > 700) {
                    val sp = (got - markBytes) * 1000.0 / (now - mark)
                    val g = got
                    val gone = withContext(logic) { tr.done = g; tr.speed = sp; transfers[tr.key] !== tr }
                    if (gone) return       // removed by the user
                    mark = now; markBytes = got
                }
            }
        }
        if (got < tr.size) {
            withContext(logic) { if (tr.status == "Transferring") tr.status = "Connection closed" }
            return
        }
        val dir = File(tr.folder).apply { mkdirs() }
        var dest = File(dir, Library.safe(baseName(tr.path)))
        if (dest.exists()) dest = File(dir, dest.nameWithoutExtension + " (" + tr.key.take(4) + ")." + dest.extension)
        if (!part.renameTo(dest)) { part.copyTo(dest, true); part.delete() }
        withContext(logic) { tr.done = tr.size; tr.speed = 0.0; tr.status = "Finished"; tr.file = dest }
        if (extension(tr.path) !in IMAGES) Env.scope.launch { Library.refresh() }
    }

    private fun enqueueDownload(user: String, path: String, folder: String, size: Long, attrs: Map<Int, Int>) {
        val key = keyOf(user, path)
        transfers.remove(key)?.job?.cancel()
        val t = Transfer(user, path, size, folder, attrs)
        transfers[key] = t
        begin(t)
    }

    private fun begin(t: Transfer) {
        t.status = "Getting status"; t.token = -1; t.speed = 0.0
        t.job = scope.launch {
            try {
                val c = withContext(Dispatchers.IO) { peer(t.user) }
                c.sendPeer(43, Out().str(t.path).bytes())               // QueueUpload
                if (t.status == "Getting status" && t.token == -1) t.status = "Queued"
                c.sendPeer(51, Out().str(t.path).bytes())               // PlaceInQueueRequest
                t.askedPlace = System.currentTimeMillis()
            } catch (_: Offline) {
                if (transfers[t.key] === t) t.status = "User logged off"
            } catch (_: Exception) {
                if (transfers[t.key] === t && t.status == "Getting status") t.status = "Connection timeout"
            }
        }
    }

    private fun askFolder(u: String, path: String, job: AlbumJob) {
        job.at = System.currentTimeMillis()
        job.asked++
        val t = token()
        job.token = t
        scope.launch {
            try {
                val c = withContext(Dispatchers.IO) { peer(u) }
                c.sendPeer(36, Out().u32(t).str(path).bytes())
            } catch (_: Exception) {}
        }
    }

    // MARK: Requests (same as DotBase's bridge.py)

    suspend fun handle(request: JSONObject): Any? = withContext(logic) {
        when (request.optString("op")) {
            "state" -> opState()
            "search" -> opSearch(request)
            "results" -> opResults(request)
            "download" -> opDownload(request)
            "retry" -> { opRetry(request); null }
            "remove" -> { opRemove(request); null }
            "connect" -> { if (!enabled) throw IllegalStateException(L("Sign in to Soulseek first.")); reconnect(); null }
            else -> throw IllegalStateException("Unknown request")
        }
    }

    private fun needOnline() { if (st != "online") throw IllegalStateException(L("Not connected to Soulseek")) }

    private fun opState(): JSONObject = JSONObject()
        .put("state", st).put("user", user)
        .put("downloads", JSONArray(transfers.values.filter { extension(it.path) !in IMAGES }.map { describe(it) }))
        .put("listing", JSONArray(lists.values.map { it.name }.toSortedSet().toList()))
        .put("partial", JSONArray(partial.sorted()))

    private fun opSearch(r: JSONObject): Int {
        needOnline()
        val text = r.optString("text").split(Regex("\\s+")).filter { it.isNotEmpty() && it != "-" }.joinToString(" ").take(200)
        if (text.length < 2) throw IllegalStateException(L("Type a longer name"))
        while (searches.size >= 3) searches.remove(searches.keys.first())
        val t = token()
        searches[t] = Search(words(text).toSet(), System.currentTimeMillis())
        server?.sendServer(26, Out().u32(t).str(text).bytes())
        return t
    }

    private fun onResults(u: String, d: In) {
        val name = d.str()
        val t = d.u32()
        val search = searches[t] ?: return
        val files = fileList(d)
        val free = d.bool(); val speed = d.u32(); val queue = d.u32()
        if (search.found.size > MAX_FOUND) return
        for ((path, size, attrs) in files) {
            val ext = extension(path)
            if (ext !in LOSSLESS && ext !in LOSSY || size <= 0) continue
            if (ext in LOSSY) search.lossy++
            val item = makeItem(name.ifEmpty { u }, path, size, attrs)
            item.free = free; item.queue = queue; item.speed = speed
            val nameWords = words(baseName(path)).toSet()
            item.variants = (nameWords intersect VARIANTS) - search.words
            item.ready = (if (item.free) 40.0 else 0.0) - min(30.0, item.queue / 2.0) + min(20.0, item.speed / 200000.0)
            item.score = item.ready + 25.0 * (nameWords intersect search.words).size / maxOf(1, search.words.size) -
                (if (item.variants.isNotEmpty()) 50 else 0) + quality(item)
            search.found[item.id] = item
        }
    }

    private fun quality(i: Item): Double = if (i.lossless) (if (i.ext == "flac") 45.0 else 40.0) else min(320, i.bitrate ?: 128) / 16.0

    private fun bestFirst(s: Search, everything: Boolean) = s.found.values.filter { everything || it.lossless }.sortedByDescending { it.score }

    private class Album(val id: String, val lossless: Boolean, val user: String, val root: String, val items: List<Item>, val titles: Set<String>, var score: Double) {
        var copies: List<Album> = emptyList()
    }

    private fun albums(s: Search, everything: Boolean): List<Album> {
        val folders = LinkedHashMap<Triple<String, String, Boolean>, MutableList<Item>>()
        for (i in s.found.values) if (everything || i.lossless) folders.getOrPut(Triple(i.user, albumRoot(i.path), i.lossless)) { mutableListOf() }.add(i)
        val found = mutableListOf<Album>()
        for ((k, items) in folders) {
            val (u, root, lossless) = k
            val name = words(root.split("\\").takeLast(3).joinToString(" ")).toSet()
            val titles = items.map { it.title }.toSet()
            val missing = s.words - name
            if (titles.size !in ALBUM_SONGS || !items.all { missing.all { w -> w in words(baseName(it.path)) } }) continue
            val last = words(root.substringAfterLast('\\')).toSet()
            found.add(Album(keyOf(u, "$root\u0000$lossless"), lossless, u, root, items, titles,
                items[0].ready - (if (((last intersect VARIANTS) - s.words).isNotEmpty()) 50 else 0) + items.minOf { quality(it) } - min(15, (last - s.words).size)))
        }
        found.sortByDescending { it.score }
        val groups = mutableListOf<MutableList<Album>>()
        for (a in found) {
            val g = groups.firstOrNull { g -> g[0].lossless == a.lossless && (g[0].titles intersect a.titles).size >= 0.6 * (g[0].titles union a.titles).size }
            if (g != null) g.add(a) else groups.add(mutableListOf(a))
        }
        val out = groups.map { g ->
            val counts = g.map { it.titles.size }
            val usual = counts.toSet().maxWith(compareBy<Int>({ n -> counts.count { it == n } }, { it }))
            val sorted = g.sortedByDescending { it.score + 60 * min(1.0, it.titles.size.toDouble() / usual) }
            sorted[0].also { it.copies = sorted.drop(1) }
        }
        return out.sortedByDescending { it.score + 5 * min(6, it.copies.size) }
    }

    private fun <T> same(items: List<Item>, f: (Item) -> T): T? = items.map(f).toSet().singleOrNull()

    private fun showAlbum(a: Album): JSONObject {
        val items = a.items
        val lengths = items.map { it.duration }
        return JSONObject().put("id", a.id).put("name", a.root.substringAfterLast('\\')).put("user", a.user)
            .put("folder", a.root.split("\\").let { p -> p.subList(maxOf(0, p.size - 3), maxOf(0, p.size - 1)) }.joinToString(" / "))
            .put("songs", items.size).put("size", items.sumOf { it.size })
            .put("duration", if (lengths.all { it != null }) lengths.sumOf { it!! } else JSONObject.NULL)
            .put("ext", same(items) { it.ext } ?: if (items[0].lossless) "lossless" else "lossy")
            .put("bitrate", items.minOfOrNull { it.bitrate ?: 0 } ?: 0).put("lossless", a.lossless)
            .put("rate", same(items) { it.rate } ?: JSONObject.NULL).put("bits", same(items) { it.bits } ?: JSONObject.NULL)
            .put("free", items[0].free).put("queue", items[0].queue).put("copies", a.copies.size)
    }

    private fun opResults(r: JSONObject): JSONObject {
        val s = searches[r.optInt("search", -1)] ?: throw IllegalStateException(L("Search again"))
        val everything = r.optBoolean("everything")
        val found = JSONArray()
        val names = mutableListOf<String>()
        for (i in bestFirst(s, everything).take(40)) {
            val p = i.path.split("\\")
            val n = baseName(i.path).substringBeforeLast('.')
            names.add(n)
            found.put(JSONObject().put("id", i.id).put("user", i.user).put("size", i.size).put("ext", i.ext)
                .put("duration", i.duration ?: JSONObject.NULL).put("bitrate", i.bitrate ?: JSONObject.NULL).put("rate", i.rate ?: JSONObject.NULL)
                .put("bits", i.bits ?: JSONObject.NULL).put("lossless", i.lossless).put("free", i.free).put("queue", i.queue).put("speed", i.speed)
                .put("name", n).put("folder", p.subList(maxOf(0, p.size - 3), maxOf(0, p.size - 1)).joinToString(" / ")))
        }
        val al = albums(s, everything).take(12)
        val song = names.take(5).any { n -> s.words.all { it in words(n) } }
        return JSONObject().put("found", found).put("albums", JSONArray(al.map { showAlbum(it) }))
            .put("first", if (al.isNotEmpty() && !song) "album" else "song")
            .put("total", s.found.size - s.lossy).put("lossy", s.lossy)
            .put("done", System.currentTimeMillis() - s.at > SEARCH_TIME)
    }

    private fun home() = File(Library.musicDir, HOME).absolutePath

    private fun opDownload(r: JSONObject): String? {
        needOnline()
        val s = searches[r.optInt("search", -1)] ?: throw IllegalStateException(L("Search again"))
        val folder = home()
        if (r.has("album")) {
            for (best in albums(s, true)) {
                val copies = listOf(best) + best.copies
                for (a in copies) if (a.id == r.optString("album")) return getAlbum(a.user, a.root, a.items, copies, folder)
            }
            throw IllegalStateException(L("Search again"))
        }
        val item = s.found[r.optString("id")] ?: throw IllegalStateException(L("Search again"))
        if (r.optBoolean("whole")) {
            val root = albumRoot(item.path)
            val items = s.found.values.filter { it.user == item.user && albumRoot(it.path) == root && it.lossless == item.lossless }
            val name = getAlbum(item.user, root, items, emptyList(), folder)
            if (items.map { it.path.substringBeforeLast('\\') }.toSet().size == 1 && item.path.substringBeforeLast('\\') != root) partial.add(name)
            return name
        }
        val others = mutableListOf<Item>()
        val users = mutableSetOf(item.user)
        val itemWords = s.words intersect words(baseName(item.path)).toSet()
        for (o in bestFirst(s, true)) {
            val sameSong = words(baseName(o.path)).toSet().containsAll(itemWords)
            if (o.user !in users && o.lossless == item.lossless && o.variants == item.variants && sameSong && sameLength(item, o)) {
                users.add(o.user); others.add(o)
            }
        }
        enqueue(item, others.take(6), folder, item.id)
        return null
    }

    private fun sameLength(a: Item, b: Item) = a.duration == null || b.duration == null || abs(a.duration - b.duration) <= 4

    private fun getAlbum(u: String, root: String, items: List<Item>, copies: List<Album>, folder: String): String {
        val name = albumName(root)
        val target = File(folder, Library.safe(name)).absolutePath
        val others = copies.filter { it.user != u }.map { it.items }.take(6)
        val kinds = if (items[0].lossless) LOSSLESS else items.map { it.ext }.toSet()
        val job = AlbumJob(name, root, target, others, kinds, System.currentTimeMillis())
        for (i in items.sortedBy { it.path }) enqueueSong(i, job)
        partial.remove(name)
        for (p in (setOf(root) + items.map { it.path.substringBeforeLast('\\') })) {
            val here = AlbumJob(name, root, target, others, kinds, System.currentTimeMillis() - FOLDER_TIME + 3000,
                extra = p == root && items.all { it.path.substringBeforeLast('\\') != root })
            lists[u to p] = here
        }
        return name
    }

    private fun enqueueSong(i: Item, job: AlbumJob) {
        val others = job.others.mapNotNull { list -> list.firstOrNull { it.title == i.title && sameLength(i, it) } }
        val disc = i.path.substringBeforeLast('\\').removePrefix(job.root).trim('\\')
        enqueue(i, others, if (disc.isNotEmpty()) File(job.target, Library.safe(disc)).absolutePath else job.target, i.id)
    }

    private fun onFolder(u: String, d: In) {
        d.u32()   // token
        d.str()   // folder asked for
        val ndir = d.u32()
        repeat(ndir) {
            val path = d.str().replace('/', '\\')
            val files = fileList(d)
            val job = lists.remove(u to path) ?: return@repeat
            val sized = files.filter { it.second > 0 }
            val songs = sized.filter { extension(it.first) in job.kinds }
            if (songs.size > ALBUM_SONGS.last) { partial.add(job.name); return@repeat }
            for ((n, size, attrs) in songs) {
                val item = makeItem(u, "$path\\$n", size, attrs)
                if (!have(item, job)) enqueueSong(item, job)
            }
            sized.firstOrNull { (n, size, _) -> n.substringBeforeLast('.').lowercase() in COVERS && extension(n) in IMAGES && size < 20_000_000 }?.let { (n, size, _) ->
                enqueueDownload(u, "$path\\$n", job.target, size, emptyMap())
            }
        }
    }

    private fun have(item: Item, job: AlbumJob) = transfers.values.any { albumOf(it.folder) == job.name && origin[it.key] == item.id }

    private fun enqueue(item: Item, others: List<Item>, folder: String, from: String) {
        origin[item.id] = from
        jobs[item.id] = DJob(others, folder, System.currentTimeMillis())
        enqueueDownload(item.user, item.path, folder, item.size, item.attrs)
    }

    private fun tick() {
        val now = System.currentTimeMillis()
        if (st != "online") {
            jobs.values.forEach { it.at = now }; lists.values.forEach { it.at = now }
            return
        }
        for ((k, job) in lists.toList()) {
            if (now - job.at < FOLDER_TIME) continue
            if (job.asked < 3) askFolder(k.first, k.second, job)
            else { lists.remove(k); if (!job.extra) partial.add(job.name) }
        }
        // Where the line is: asked again every minute.
        for (t in transfers.values) if (t.status == "Queued" && now - t.askedPlace > 60_000) {
            t.askedPlace = now
            peers[t.user]?.let { c -> scope.launch { try { c.sendPeer(51, Out().str(t.path).bytes()) } catch (_: Exception) {} } }
        }
        val sending = transfers.values.filter { it.status == "Transferring" }.map { it.user }.toSet()
        for ((key, job) in jobs.toList()) {
            val t = transfers[key]
            when {
                t == null || t.status == "Finished" -> jobs.remove(key)
                job.others.isEmpty() -> {
                    if (t.status in NO_CONNECTION && !job.again && now - job.at > 8000) { job.again = true; begin(t) }
                    else if (t.status !in WAITING && t.status !in NO_CONNECTION) job.at = now
                }
                t.status == "Transferring" || (t.status in WAITING && t.user in sending) -> job.at = now
                t.status !in WAITING || now - job.at > TRY_NEXT || t.status == "User logged off" -> {
                    jobs.remove(key)
                    transfers.remove(key)?.job?.cancel()
                    enqueue(job.others[0], job.others.drop(1), job.folder, origin[key] ?: key)
                }
            }
        }
    }

    private fun describe(t: Transfer): JSONObject {
        val o = JSONObject().put("id", t.key).put("name", baseName(t.path)).put("user", t.user).put("size", t.size)
            .put("done", t.done).put("speed", t.speed).put("queue", t.queue).put("status", t.status)
            .put("origin", origin[t.key] ?: t.key).put("others", jobs[t.key]?.others?.size ?: 0)
            .put("album", albumOf(t.folder))
        if (t.status == "Finished") o.put("song", "phone").put("path", t.file?.absolutePath ?: "")
        return o
    }

    private fun picked(r: JSONObject): List<Transfer> =
        if (r.has("album")) transfers.values.filter { albumOf(it.folder) == r.optString("album") && r.optString("album").isNotEmpty() }
        else listOfNotNull(transfers[r.optString("id")])

    private fun opRetry(r: JSONObject) {
        needOnline()
        for (t in picked(r)) if (t.status !in WAITING && t.status != "Finished" && t.status != "Transferring") begin(t)
    }

    private fun opRemove(r: JSONObject) {
        val gone = picked(r)
        for (t in gone) { jobs.remove(t.key); transfers.remove(t.key); t.job?.cancel() }
        if (r.has("album")) {
            val n = r.optString("album")
            lists.entries.removeAll { it.value.name == n }
            partial.remove(n)
        }
    }

    // MARK: Names

    private fun words(s: String): List<String> = Regex("[\\p{L}\\p{N}_]+").findAll(s.lowercase()).map { it.value }.toList()

    private fun keyOf(u: String, p: String): String =
        MessageDigest.getInstance("SHA-256").digest("$u\u0000$p".toByteArray()).joinToString("") { "%02x".format(it) }.take(20)

    private fun md5(s: String) = MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun baseName(p: String) = p.substringAfterLast('\\')
    private fun extension(p: String) = baseName(p).substringAfterLast('.', "").lowercase()

    /** '01 - Artist - Song.flac' and '1. Song.flac' are the same song. */
    private fun titleOf(p: String): String {
        val stem = baseName(p).substringBeforeLast('.')
        val s = Regex("^\\s*(\\d{1,2}-)?\\d{1,3}(?=\\D)[\\s._)-]*").replace(stem, "").ifEmpty { stem }
        val tail = s.substringAfterLast(" - ").ifEmpty { s }
        return words(tail).joinToString(" ")
    }

    /** The album's folder: the one above for 'CD1' and 'Disc 2'. */
    private fun albumRoot(p: String): String {
        val folder = p.substringBeforeLast('\\', "")
        val above = folder.substringBeforeLast('\\', "")
        val last = folder.substringAfterLast('\\')
        return if (above.isNotEmpty() && DISC.containsMatchIn(last) && DISC.find(last)?.range?.first == 0) above else folder
    }

    private fun albumName(root: String): String {
        val above = root.substringBeforeLast('\\', "")
        val last = root.substringAfterLast('\\')
        val artist = above.substringAfterLast('\\')
        val plain = !above.contains('\\') || artist.length < 2 || artist.startsWith("@") || PLAIN.containsAll(words(artist))
        val name = if (plain || words(last).containsAll(words(artist))) last else "$artist - $last"
        return name.take(150).trim(' ', '.').ifEmpty { "Album" }
    }

    /** The album that a download's folder belongs to, or '' for a single song. */
    private fun albumOf(folder: String): String {
        val parts = folder.split('/', '\\')
        val at = parts.lastIndexOf(HOME)
        return if (at >= 0 && parts.size > at + 1) parts[at + 1] else ""
    }

    private fun makeItem(u: String, path: String, size: Long, attrs: Map<Int, Int>): Item {
        val ext = extension(path)
        return Item(keyOf(u, path), u, path, size, ext, attrs, attrs[1], attrs[0], attrs[4], attrs[5], titleOf(path), ext in LOSSLESS)
    }

    private fun fileList(d: In): List<Triple<String, Long, Map<Int, Int>>> {
        val n = d.u32()
        val out = ArrayList<Triple<String, Long, Map<Int, Int>>>(minOf(n, 10000))
        repeat(n) {
            d.u8()
            val name = d.str().replace('/', '\\')
            val size = d.fileSize()
            d.skip(d.u32())     // obsolete extension
            val na = d.u32()
            val attrs = HashMap<Int, Int>()
            repeat(na) { val k = d.u32(); val v = d.u32(); if (k in setOf(0, 1, 2, 4, 5)) attrs[k] = v }
            out.add(Triple(name, size, attrs))
        }
        return out
    }

    private fun inflate(data: ByteArray): In {
        val inf = Inflater()
        inf.setInput(data)
        val out = ByteArrayOutputStream(data.size * 4)
        val buf = ByteArray(64 * 1024)
        while (!inf.finished()) {
            val n = inf.inflate(buf)
            if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break
            out.write(buf, 0, n)
            if (out.size() > 128 * 1024 * 1024) break
        }
        inf.end()
        return In(out.toByteArray())
    }

    // MARK: Wire format (little endian)

    private class Out {
        private val b = ByteArrayOutputStream()
        fun u8(v: Int) = apply { b.write(v and 0xff) }
        fun u32(v: Int) = apply { for (i in 0 until 4) b.write((v ushr (8 * i)) and 0xff) }
        fun u64(v: Long) = apply { for (i in 0 until 8) b.write(((v ushr (8 * i)) and 0xff).toInt()) }
        fun bool(v: Boolean) = u8(if (v) 1 else 0)
        fun str(s: String) = apply { val e = s.toByteArray(Charsets.UTF_8); u32(e.size); b.write(e) }
        fun bytes(): ByteArray = b.toByteArray()
    }

    private class In(val a: ByteArray, var p: Int = 0) {
        fun u8(): Int = a[p++].toInt() and 0xff
        fun u32(): Int { var v = 0; for (i in 0 until 4) v = v or ((a[p + i].toInt() and 0xff) shl (8 * i)); p += 4; return v }
        fun u64(): Long { var v = 0L; for (i in 0 until 8) v = v or ((a[p + i].toLong() and 0xff) shl (8 * i)); p += 8; return v }
        fun fileSize(): Long = if ((a[p + 7].toInt() and 0xff) == 255) { val v = u32().toLong() and 0xffffffffL; p += 4; v } else u64()
        fun bool(): Boolean = u8() != 0
        fun skip(n: Int) { p += n }
        fun str(): String {
            val n = u32()
            val bytes = a.copyOfRange(p, p + n); p += n
            val dec = Charsets.UTF_8.newDecoder()
            return try { dec.decode(java.nio.ByteBuffer.wrap(bytes)).toString() } catch (_: Exception) { String(bytes, Charsets.ISO_8859_1) }
        }
        fun ip(): String { val b = a.copyOfRange(p, p + 4); p += 4; return "${b[3].toInt() and 0xff}.${b[2].toInt() and 0xff}.${b[1].toInt() and 0xff}.${b[0].toInt() and 0xff}" }
        fun rest(): ByteArray = a.copyOfRange(p, a.size)
    }

    private class Conn(val socket: Socket) {
        val input = DataInputStream(BufferedInputStream(socket.getInputStream(), 64 * 1024))
        private val out = BufferedOutputStream(socket.getOutputStream())
        @Volatile var alive = true

        fun read(n: Int): ByteArray { val b = ByteArray(n); input.readFully(b); return b }
        fun u32(): Int = In(read(4)).u32()

        @Synchronized fun write(b: ByteArray) {
            try { out.write(b); out.flush() } catch (e: Exception) { close(); throw e }
        }
        fun sendServer(code: Int, payload: ByteArray) {
            try { write(Out().u32(payload.size + 4).u32(code).bytes() + payload) } catch (_: Exception) {}
        }
        fun sendPeer(code: Int, payload: ByteArray) {
            try { write(Out().u32(payload.size + 4).u32(code).bytes() + payload) } catch (_: Exception) {}
        }
        fun sendInit(code: Int, payload: ByteArray) = write(Out().u32(payload.size + 1).u8(code).bytes() + payload)
        fun close() { alive = false; try { socket.close() } catch (_: Exception) {} }
    }
}
