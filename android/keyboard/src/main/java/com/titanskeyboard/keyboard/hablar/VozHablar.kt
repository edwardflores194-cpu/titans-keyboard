package com.titanskeyboard.keyboard.hablar

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.titanskeyboard.keyboard.FinLectura
import com.titanskeyboard.keyboard.Idioma
import com.titanskeyboard.keyboard.LectorCopiado
import com.titanskeyboard.keyboard.LectorDeTexto
import com.titanskeyboard.keyboard.LectorLocal
import com.titanskeyboard.keyboard.ReglasVozMejorada
import com.titanskeyboard.keyboard.ReproductorPcm

/** 1.5.0 · La voz de «Escuchar» (la del teléfono o la «Voz mejorada» si está encendida), leyendo las partes en orden. */
internal class VozHablar(private val contexto: Context, private val sobre: SobreVoz) : VozCharla {
    private val principal = Handler(Looper.getMainLooper())
    private var turno = 0L
    private var hablando = false
    private var soloTelefono = false
    private var alConcluir: (String) -> Unit = {}
    private val telefono = LectorLocal(contexto, { hablando }, { alConcluir(it) }, seguirConAvisoCorto = true, sonido = sobre) { }
    private val lector = LectorCopiado(
        voz = { if (soloTelefono) null else ReglasVozMejorada.de(contexto) },
        telefono = object : LectorDeTexto {
            override fun abrir(texto: String, idioma: Idioma) = telefono.abrir(texto, idioma)
            override fun cerrar() = telefono.cerrar()
        },
        reproductor = ReproductorPcm(contexto, sobre),
        permitido = { hablando },
        alConcluir = { alConcluir(it) },
        alVoz = { },
    )

    override fun decir(partes: List<Pair<String, Idioma>>, soloTelefono: Boolean, alFin: (String?) -> Unit) {
        callar()
        this.soloTelefono = soloTelefono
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
