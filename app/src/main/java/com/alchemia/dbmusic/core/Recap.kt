package com.alchemia.dbmusic.core

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.alchemia.dbmusic.Env
import com.alchemia.dbmusic.L
import com.alchemia.dbmusic.MainActivity
import com.alchemia.dbmusic.R
import java.util.Calendar
import java.util.concurrent.TimeUnit

/** The monthly summary (first week of each month) and the year story (from December 30). */
object Recap {
    sealed interface Kind {
        data class Month(val key: String) : Kind
        data class Year(val key: String) : Kind
    }

    /** Open on screen right now. */
    var showing by mutableStateOf<Kind?>(null)
    /** Came out and not opened yet: Home shows "… is ready, tap to view". */
    var ready by mutableStateOf<Kind?>(null); private set

    private fun yearDue(c: Calendar = Calendar.getInstance()): String? {
        val y = c.get(Calendar.YEAR); val m = c.get(Calendar.MONTH) + 1; val d = c.get(Calendar.DAY_OF_MONTH)
        return if (m == 12 && d >= 30) "$y" else if (m == 1) "${y - 1}" else null
    }

    fun checkDue() {
        val items = Library.statItems()
        val yk = yearDue()
        if (yk != null && Env.prefs.getString("recap.year.seen", "") != yk && !Summary.make(items, yk).isEmpty) { ready = Kind.Year(yk); return }
        val lm = Period.lastMonthKey()
        val day = Calendar.getInstance().get(Calendar.DAY_OF_MONTH)
        if (day <= 7 && Env.prefs.getString("recap.month.seen", "") != lm && !Summary.make(items, lm).isEmpty) { ready = Kind.Month(lm); return }
        ready = null
    }

    fun open(k: Kind) {
        val (pref, key) = when (k) { is Kind.Month -> "recap.month.seen" to k.key; is Kind.Year -> "recap.year.seen" to k.key }
        if (key >= (Env.prefs.getString(pref, "") ?: "")) Env.prefs.edit().putString(pref, key).apply()
        if (ready == k) ready = null
        showing = k
    }

    /** Months and years that have something to show, newest first. A year shows once it's over, or from December 30. */
    fun available(items: List<StatItem>): Pair<List<String>, List<String>> {
        val months = mutableSetOf<String>()
        for (it in items) for ((k, v) in it.stat.m) if (v.getOrElse(0) { 0.0 } > 0 || v.getOrElse(1) { 0.0 } >= 60) months.add(k)
        val cur = Period.monthKey()
        val c = Calendar.getInstance()
        val y = c.get(Calendar.YEAR)
        val open = c.get(Calendar.MONTH) == 11 && c.get(Calendar.DAY_OF_MONTH) >= 30
        val years = months.map { it.take(4) }.toSet().filter { (it.toIntOrNull() ?: 0).let { n -> n < y || (open && n == y) } }
        return months.filter { it <= cur }.sortedDescending() to years.sortedDescending()
    }
}

/** Twice a day, even with the app closed: says when a monthly summary or the year story is ready. */
class RecapWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        val sp = applicationContext.getSharedPreferences("dbmusic", Context.MODE_PRIVATE)
        val c = Calendar.getInstance()
        val y = c.get(Calendar.YEAR); val m = c.get(Calendar.MONTH) + 1; val d = c.get(Calendar.DAY_OF_MONTH)
        if (m == 12 && d >= 30 && sp.getString("recap.year.told", "") != "$y") {
            notify(applicationContext, 7311, L("Your year in music is here"), L("See how much you listened this year. Some of it might surprise you."))
            sp.edit().putString("recap.year.told", "$y").apply()
        } else if (d <= 3) {
            val lm = Period.lastMonthKey()
            if (sp.getString("recap.month.told", "") != lm) {
                notify(applicationContext, 7312, L("Your month in music"), L("Your monthly summary is ready: top songs, artists and how long you listened."))
                sp.edit().putString("recap.month.told", lm).apply()
            }
        }
        return Result.success()
    }

    companion object {
        private const val CHANNEL = "recap"
        fun schedule(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<RecapWorker>(12, TimeUnit.HOURS).setInitialDelay(30, TimeUnit.MINUTES).build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("dbmusic-recap", ExistingPeriodicWorkPolicy.KEEP, req)
        }

        fun notify(ctx: Context, id: Int, title: String, text: String) {
            if (Build.VERSION.SDK_INT >= 26) {
                ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
                    NotificationChannel(CHANNEL, L("Summaries"), NotificationManager.IMPORTANCE_DEFAULT))
            }
            val open = PendingIntent.getActivity(ctx, id, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val n = NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_note)
                .setColor(0xFFFF5B37.toInt())
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(open).setAutoCancel(true).build()
            try { NotificationManagerCompat.from(ctx).notify(id, n) } catch (_: SecurityException) {}
        }
    }
}
