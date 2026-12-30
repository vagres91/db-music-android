package com.alchemia.dbmusic

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import com.alchemia.dbmusic.core.ComputerLink
import com.alchemia.dbmusic.core.Library
import com.alchemia.dbmusic.core.Player
import com.alchemia.dbmusic.core.UpdateWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Shared things every part of the app needs: the context, settings and a main-thread scope. */
object Env {
    lateinit var ctx: Context
    lateinit var prefs: SharedPreferences
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
}

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Env.ctx = applicationContext
        Env.prefs = getSharedPreferences("dbmusic", Context.MODE_PRIVATE)
        Library.init(this)
        Player.init(this)
        com.alchemia.dbmusic.core.ProfileStore.init()
        ComputerLink.init()
        UpdateWorker.schedule(this)
        com.alchemia.dbmusic.core.RecapWorker.schedule(this)
        com.alchemia.dbmusic.core.Slsk.start()
    }
}
