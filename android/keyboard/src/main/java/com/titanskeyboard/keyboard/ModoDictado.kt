package com.titanskeyboard.keyboard

import android.content.Context

enum class ModoDictado {
    DIRECTO, REVISION;

    companion object {
        fun leer(contexto: Context): ModoDictado =
            if (preferencias(contexto).getString("modo_dictado", null) == REVISION.name) REVISION else DIRECTO

        private fun preferencias(contexto: Context) =
            contexto.getSharedPreferences("titans_keyboard", Context.MODE_PRIVATE)
    }

    fun guardar(contexto: Context) {
        preferencias(contexto).edit().putString("modo_dictado", name).apply()
    }
}
