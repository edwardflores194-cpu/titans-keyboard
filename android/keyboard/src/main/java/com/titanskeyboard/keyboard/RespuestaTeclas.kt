package com.titanskeyboard.keyboard

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.VibrationEffect

internal enum class NivelHaptico(val duracionMs: Long) {
    DESACTIVADA(0L),
    SUAVE(35L),
    MEDIA(42L),
    FIRME(49L);

    fun duracionActiva(ajusteTactil: Boolean?): Long? =
        duracionMs.takeIf { ajusteTactil == true && it > 0 }

    companion object {
        fun leer(valor: String?) = entries.find { it.name == valor } ?: SUAVE
    }
}

internal class PreferenciasTeclas(context: Context) {
    private val prefs = context.getSharedPreferences("titans_keyboard", Context.MODE_PRIVATE)

    var nivel: NivelHaptico
        get() = NivelHaptico.leer(prefs.getString("nivel_haptico", null))
        set(value) { prefs.edit().putString("nivel_haptico", value.name).apply() }
}

internal class RespuestaTeclas(context: Context) {
    private val app = context.applicationContext
    private val preferencias = PreferenciasTeclas(app)
    private val pulso = PulsoTactil(app)
    private var efecto: VibrationEffect? = null

    fun refrescar() {
        val duracion = preferencias.nivel.duracionActiva(ajusteHapticoAndroid(app))
        efecto = if (duracion != null && pulso.vibrador.hasVibrator() &&
            app.checkSelfPermission(Manifest.permission.VIBRATE) == PackageManager.PERMISSION_GRANTED
        ) pulso.crear(duracion) else null
    }

    fun pulsar() {
        val activo = efecto ?: return
        try {
            pulso.enviar(activo)
        } catch (_: SecurityException) {
            efecto = null
        }
    }
}
