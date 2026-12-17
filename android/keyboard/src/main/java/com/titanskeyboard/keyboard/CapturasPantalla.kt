package com.titanskeyboard.keyboard

import android.content.Context
import android.content.SharedPreferences
import android.view.Window
import android.view.WindowManager

/**
 * v0.2.2 · Punto 5: «Permitir capturas de pantalla» (activado de fábrica).
 *
 * Activado: las pantallas propias (Memoria, Laboratorio, Probar teclado) y el teclado mientras dicta
 * o revisa dejan tomar capturas. Desactivado: vuelven a protegerse como en la v0.2.1.
 *
 * Nunca cambia con este ajuste: en campos de contraseña o sensibles y en el modo privado manual, el
 * teclado sigue bloqueando las capturas mientras está abierto. Android no bloquea capturas en campos
 * de contraseña por su cuenta (solo muestra puntos); con el teclado cerrado, esa pantalla se puede capturar.
 */
object CapturasPantalla {
    const val CLAVE = "capturas"
    private const val ARCHIVO = "titans_keyboard"

    fun permitidas(preferencias: SharedPreferences): Boolean = preferencias.getBoolean(CLAVE, true)

    fun permitidas(contexto: Context): Boolean =
        permitidas(contexto.getSharedPreferences(ARCHIVO, Context.MODE_PRIVATE))

    fun guardar(preferencias: SharedPreferences, permitir: Boolean) {
        preferencias.edit().putBoolean(CLAVE, permitir).apply()
    }

    /** Para las pantallas propias: se llama al crearlas y al volver a ellas. */
    fun aplicar(ventana: Window?, contexto: Context) {
        if (permitidas(contexto)) ventana?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else ventana?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    /** Decide si la ventana del teclado debe impedir capturas. */
    internal fun tecladoProtegido(
        visible: Boolean,
        permitidas: Boolean,
        campoSensible: Boolean,
        privadoManual: Boolean,
        enRevision: Boolean,
        dictando: Boolean,
    ): Boolean = visible && (campoSensible || privadoManual || (!permitidas && (enRevision || dictando)))
}
