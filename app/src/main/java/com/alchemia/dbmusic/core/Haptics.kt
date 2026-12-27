package com.alchemia.dbmusic.core

import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.content.Context
import com.alchemia.dbmusic.Env

/** Small taps like the iPhone's haptics. */
object Haptics {
    private val vib: Vibrator? by lazy {
        if (Build.VERSION.SDK_INT >= 31) (Env.ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        else @Suppress("DEPRECATION") (Env.ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)
    }

    private fun play(predefined: Int, ms: Long, amp: Int) {
        val v = vib ?: return
        try {
            if (Build.VERSION.SDK_INT >= 29) v.vibrate(VibrationEffect.createPredefined(predefined))
            else v.vibrate(VibrationEffect.createOneShot(ms, amp))
        } catch (_: Exception) {}
    }

    fun tap() = play(VibrationEffect.EFFECT_TICK, 8, 60)
    fun medium() = play(VibrationEffect.EFFECT_CLICK, 12, 120)
    fun tick() = play(VibrationEffect.EFFECT_TICK, 5, 40)
    fun success() = play(VibrationEffect.EFFECT_DOUBLE_CLICK, 20, 120)
}
