package com.alchemia.dbmusic.core

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.FileProvider
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.alchemia.dbmusic.BuildConfig
import com.alchemia.dbmusic.Env
import com.alchemia.dbmusic.L
import com.alchemia.dbmusic.MainActivity
import com.alchemia.dbmusic.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

data class Release(val build: Int, val name: String, val apk: String, val notes: String)

/** New versions come from this repo's GitHub releases, like db İslam. */
object Updater {
    const val REPO = "vagres91/db-music-android"
    var latest by mutableStateOf<Release?>(null); private set
    /** 0…100 while the new APK downloads. */
    var progress by mutableStateOf<Int?>(null); private set
    var checking by mutableStateOf(false); private set

    val available: Boolean get() = (latest?.build ?: 0) > BuildConfig.BUILD

    suspend fun fetchLatest(): Release? = withContext(Dispatchers.IO) {
        try {
            val c = URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("User-Agent", "DB Music Android")
            c.connectTimeout = 15000; c.readTimeout = 15000
            if (c.responseCode != 200) return@withContext null
            val j = JSONObject(c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) })
            val n = Regex("(\\d+)\\D*$").find(j.optString("tag_name"))?.groupValues?.get(1)?.toIntOrNull() ?: return@withContext null
            val assets = j.optJSONArray("assets")?.objects() ?: emptyList()
            val apk = assets.firstOrNull { it.optString("name").endsWith(".apk") }?.optString("browser_download_url") ?: return@withContext null
            Release(n, j.optString("name").removePrefix("DB Music ").ifEmpty { "build $n" }, apk, j.optString("body"))
        } catch (_: Exception) { null }
    }

    suspend fun check(quiet: Boolean = true) {
        if (checking) return
        checking = true
        val r = fetchLatest()
        checking = false
        if (r != null) latest = r
        if (!quiet) Library.say(if (r == null) L("Couldn't reach GitHub") else if (available) L("DB Music %s is ready").format(r.name) else L("You have the latest version"))
    }

    /** Downloads the new APK and opens Android's install screen. */
    suspend fun install(ctx: Context) {
        val r = latest ?: return
        if (progress != null) return
        if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
            Library.say(L("Allow DB Music to install updates, then tap Update again"))
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        progress = 0
        val file = withContext(Dispatchers.IO) {
            try {
                val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
                val out = File(dir, "DBMusic-${r.build}.apk")
                if (out.length() > 0) return@withContext out
                dir.listFiles()?.forEach { it.delete() }
                var u = r.apk
                var c: HttpURLConnection
                var hops = 0
                while (true) {
                    c = URL(u).openConnection() as HttpURLConnection
                    c.instanceFollowRedirects = false
                    c.connectTimeout = 15000; c.readTimeout = 30000
                    val code = c.responseCode
                    if (code in 300..399 && c.getHeaderField("Location") != null && hops++ < 8) {
                        u = URL(URL(u), c.getHeaderField("Location")).toString(); c.disconnect(); continue
                    }
                    if (code != 200) { c.disconnect(); return@withContext null }
                    break
                }
                val total = c.contentLength.toLong()
                var done = 0L
                val part = File(dir, "update.part")
                c.inputStream.use { i ->
                    FileOutputStream(part).use { o ->
                        val buf = ByteArray(65536)
                        while (true) {
                            val n = i.read(buf); if (n <= 0) break
                            o.write(buf, 0, n); done += n
                            if (total > 0) { val p = (done * 100 / total).toInt().coerceAtMost(99); withContext(Dispatchers.Main) { progress = p } }
                        }
                    }
                }
                c.disconnect()
                if (total > 0 && done != total) { part.delete(); return@withContext null }
                part.renameTo(out)
                out
            } catch (_: Exception) { null }
        }
        progress = null
        if (file == null) { Library.say(L("The download didn't finish. Try again.")); return }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", file)
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** Every few hours, even with the app closed: tells you when a new version is on GitHub. */
class UpdateWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        val r = Updater.fetchLatest() ?: return Result.success()
        val sp = applicationContext.getSharedPreferences("dbmusic", Context.MODE_PRIVATE)
        if (r.build > BuildConfig.BUILD && sp.getInt("update.notified", 0) < r.build) {
            notify(applicationContext, r.name)
            sp.edit().putInt("update.notified", r.build).apply()
        }
        return Result.success()
    }

    companion object {
        private const val CHANNEL = "updates"
        fun schedule(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<UpdateWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(1, TimeUnit.HOURS).build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("dbmusic-update", ExistingPeriodicWorkPolicy.KEEP, req)
        }

        fun notify(ctx: Context, name: String) {
            if (Build.VERSION.SDK_INT >= 26) {
                ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
                    NotificationChannel(CHANNEL, L("Updates"), NotificationManager.IMPORTANCE_DEFAULT))
            }
            val open = PendingIntent.getActivity(ctx, 7301, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val n = NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_note)
                .setColor(0xFFFF5B37.toInt())
                .setContentTitle(L("Update available"))
                .setContentText(L("DB Music %s is ready. Tap to update.").format(name))
                .setContentIntent(open).setAutoCancel(true).build()
            try { NotificationManagerCompat.from(ctx).notify(7301, n) } catch (_: SecurityException) {}
        }
    }
}
