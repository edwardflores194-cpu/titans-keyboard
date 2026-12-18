package com.titanskeyboard.keyboard

import android.content.SharedPreferences

/**
 * v1.0.3 · Ajuste «Corregir palabras mal escritas» (encendido de fábrica). Lo leen el teclado y la pantalla de
 * Ajustes del teclado. Apagado: ni se proponen correcciones en la barra ni se corrige al dar espacio.
 */
object AjustesCorrector {
    const val CLAVE = "corrector_palabras"

    fun encendido(preferencias: SharedPreferences): Boolean = preferencias.getBoolean(CLAVE, true)

    fun guardar(preferencias: SharedPreferences, valor: Boolean) {
        preferencias.edit().putBoolean(CLAVE, valor).apply()
    }
}
