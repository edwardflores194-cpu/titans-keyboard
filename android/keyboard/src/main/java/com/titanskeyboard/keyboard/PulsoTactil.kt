package com.titanskeyboard.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import android.provider.Settings

@Suppress("DEPRECATION")
internal fun ajusteHapticoAndroid(contexto: Context): Boolean? =
    when (Settings.System.getInt(contexto.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, -1)) {
        0 -> false
        1 -> true
        else -> null
    }

internal class PulsoTactil(contexto: Context) {
    val vibrador = contexto.getSystemService(VibratorManager::class.java).defaultVibrator
    private val tactil = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)
    } else null
    private val audio = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build()

    fun crear(duracionMs: Long): VibrationEffect =
        VibrationEffect.createOneShot(duracionMs, VibrationEffect.DEFAULT_AMPLITUDE)

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission") // Las rutas de Ajustes y del IME comprueban VIBRATE.
    fun enviar(efecto: VibrationEffect) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && tactil != null) {
            vibrador.vibrate(efecto, tactil)
        } else vibrador.vibrate(efecto, audio)
    }
}
