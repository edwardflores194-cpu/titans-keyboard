package com.titanskeyboard.keyboard

import android.content.Context
import java.util.Locale

/**
 * v0.2.10 · Idioma de las pantallas y avisos (no el idioma de las teclas).
 *
 * Casi todo lo que se ve está en recursos (`values` en español y `values-en` en inglés) y Android escoge
 * solo según el idioma del teléfono. Los pocos avisos que nacen en código sin acceso a recursos usan [t]:
 * en inglés si el teléfono está en inglés y en español en cualquier otro caso (igual que los recursos,
 * cuyo idioma de fábrica es el español). [ingles] se actualiza al crear el teclado o la app y cuando
 * cambia la configuración del teléfono.
 */
object Interfaz {
    @Volatile
    var ingles: Boolean = false

    /** El texto en el idioma de las pantallas. */
    fun t(es: String, en: String): String = if (ingles) en else es

    /** Inglés solo si el código de idioma empieza por «en» (en, en-US, en-GB…). */
    fun esIngles(lengua: String?): Boolean = lengua?.lowercase(Locale.ROOT)?.startsWith("en") == true

    /** Lee el idioma con el que Android resuelve los recursos de esta app. */
    fun actualizar(contexto: Context) {
        ingles = esIngles(lenguaDe(contexto))
    }

    fun lenguaDe(contexto: Context): String? = try {
        contexto.resources.configuration.locales.get(0)?.language
    } catch (_: Throwable) {
        null
    }
}
