package com.titanskeyboard.keyboard.hablar

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.titanskeyboard.keyboard.FinLectura
import com.titanskeyboard.keyboard.Idioma
import com.titanskeyboard.keyboard.LectorLocal

/** 1.5.0 · La voz de «Escuchar», leyendo las partes en orden. */
internal class VozHablar(contexto: Context, sobre: SobreVoz) : VozCharla {
    private val principal = Handler(Looper.getMainLooper())
    private var turno = 0L
    private var hablando = false
    private var alConcluir: (String) -> Unit = {}
    private val lector = LectorLocal(contexto, { hablando }, { alConcluir(it) }, seguirConAvisoCorto = true, sonido = sobre) { }

    override fun decir(partes: List<Pair<String, Idioma>>, alFin: (String?) -> Unit) {
        callar()
        hablando = true
        leer(partes, turno, alFin)
    }

    private fun leer(partes: List<Pair<String, Idioma>>, este: Long, alFin: (String?) -> Unit) {
        val (texto, idioma) = partes.firstOrNull() ?: run {
            hablando = false
            return alFin(null)
        }
        alConcluir = { ultimo ->
            // Fuera de la llamada del lector: la parte siguiente lo vuelve a abrir.
            principal.post {
                if (este == turno) {
                    if (FinLectura.de(ultimo) == FinLectura.TERMINADA) leer(partes.drop(1), este, alFin)
                    else {
                        hablando = false
                        alFin(ultimo)
                    }
                }
            }
        }
        lector.abrir(texto, idioma)
    }

    override fun callar() {
        turno++
        hablando = false
        alConcluir = {}
        lector.cerrar()
    }
}
