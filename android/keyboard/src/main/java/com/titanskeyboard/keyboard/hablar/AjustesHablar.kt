package com.titanskeyboard.keyboard.hablar

import android.content.SharedPreferences

/** 1.5.0 · «Micrófono abierto» de «Hablar con la IA»: APAGADO de fábrica; encenderlo pide «¿Seguro?» en Ajustes. */
object AjustesHablar {
    const val MICROFONO_ABIERTO = "hablar_microfono_abierto"

    fun microfonoAbierto(preferencias: SharedPreferences): Boolean = preferencias.getBoolean(MICROFONO_ABIERTO, false)

    fun guardar(preferencias: SharedPreferences, valor: Boolean) {
        preferencias.edit().putBoolean(MICROFONO_ABIERTO, valor).apply()
    }
}
