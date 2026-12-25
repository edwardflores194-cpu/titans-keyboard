package com.titanskeyboard.keyboard.hablar

import android.media.AudioFormat
import com.titanskeyboard.keyboard.OyenteSonido
import kotlin.math.sqrt

/**
 * 1.5.0 · El volumen de la voz que está sonando, para que el orbe se mueva con ella. Solo guarda un número cada 40 ms (nunca
 * el audio). Llega de los hilos del lector y se mira desde el dibujo.
 */
internal class SobreVoz(private val alSonar: () -> Unit = {}, private val reloj: () -> Long) : OyenteSonido {
    private var niveles = FloatArray(256)
    private var cuantos = 0
    private var porTramo = 0
    private var codificacion = 0
    private var suma = 0.0
    private var enTramo = 0
    private var resto = -1
    private var desde = -1L

    @Synchronized override fun empieza(frecuencia: Int, codificacion: Int, canales: Int) {
        cuantos = 0
        suma = 0.0
        enTramo = 0
        resto = -1
        desde = -1L
        this.codificacion = codificacion
        porTramo = (frecuencia * canales * TRAMO_MS / 1000).toInt().coerceAtLeast(1)
    }

    @Synchronized override fun audio(datos: ByteArray) {
        if (porTramo == 0 || codificacion != AudioFormat.ENCODING_PCM_16BIT) return
        var i = 0
        // Un bloque puede partir una muestra a la mitad.
        if (resto >= 0 && datos.isNotEmpty()) {
            muestra(resto or (datos[0].toInt() shl 8))
            resto = -1
            i = 1
        }
        while (i + 1 < datos.size) {
            muestra((datos[i].toInt() and 0xFF) or (datos[i + 1].toInt() shl 8))
            i += 2
        }
        if (i < datos.size) resto = datos[i].toInt() and 0xFF
    }

    private fun muestra(valor: Int) {
        val x = valor / 32768.0
        suma += x * x
        if (++enTramo < porTramo) return
        if (cuantos == niveles.size) {
            if (cuantos >= MAXIMO) return
            niveles = niveles.copyOf(cuantos * 2)
        }
        niveles[cuantos++] = (sqrt(suma / enTramo) * 5).toFloat().coerceIn(0f, 1f)
        suma = 0.0
        enTramo = 0
    }

    override fun suena() {
        synchronized(this) { desde = reloj() }
        alSonar()
    }

    @Synchronized override fun calla() {
        desde = -1L
        cuantos = 0
    }

    /** El volumen de ahora mismo (0 a 1), o null si el lector no lo cuenta (entonces el orbe se mueve solo). */
    @Synchronized fun nivel(): Float? {
        if (desde < 0 || cuantos == 0) return null
        val i = ((reloj() - desde) / TRAMO_MS).toInt()
        return if (i in 0 until cuantos) niveles[i] else 0f
    }

    private companion object {
        const val TRAMO_MS = 40L
        const val MAXIMO = 32_768 // unos 20 minutos por frase; de sobra
    }
}
