package com.titanskeyboard.keyboard

import kotlin.math.abs
import kotlin.math.roundToInt

internal data class ProporcionesTeclado(
    val margen: Int,
    val separacion: Int,
    val altura: Int,
    val alturaNumeros: Int,
    val separacionVertical: Int,
    val altoBarra: Int,
) {
    companion object {
        fun para(anchoDp: Int, altoDp: Int): ProporcionesTeclado {
            if (altoDp in 1..430) return ProporcionesTeclado(7, 5, 34, 28, 5, 40)
            // v1.0.1: la tecla también se limita por el alto de la pantalla. Así un plegable abierto en
            // horizontal o una tableta acostada no quedan con el teclado tapando media pantalla. En un
            // teléfono vertical (360 a 412 de ancho) manda el ancho, como antes.
            val porAncho = .095 * anchoDp
            val porAlto = if (altoDp > 0) ALTO_TECLA_POR_ALTO * altoDp else porAncho
            val altura = minOf(porAncho, porAlto).roundToInt().coerceIn(34, 53)
            return ProporcionesTeclado(
                margen = (.020 * anchoDp).roundToInt().coerceIn(6, 14),
                separacion = (.016 * anchoDp).roundToInt().coerceIn(4, 8),
                altura = altura,
                alturaNumeros = (.82 * altura).roundToInt(),
                separacionVertical = (.026 * anchoDp).roundToInt().coerceIn(7, 11),
                altoBarra = if (anchoDp >= 600) 46 else 44,
            )
        }

        /** v1.0.1: la tecla no pasa del 6 % del alto de la pantalla (con el mínimo de 34 dp de siempre). */
        const val ALTO_TECLA_POR_ALTO = .06

        fun anchoFila(indice: Int, idioma: Idioma, simbolos: Boolean): Float = when {
            simbolos -> 1f
            indice == 2 && idioma == Idioma.ES -> .97f
            indice == 2 -> .91f
            else -> 1f
        }

        // v0.2.8 (diseño «Opción C»): [!#1] [globo] [,] [espacio] [.] [Intro]. El emoji subió a la fila de
        // arriba y «Cambiar teclado» pasó a Ajustes; el espacio gana ese lugar y sigue siendo la más ancha.
        val barraInferior = listOf(1.3f, 1.1f, 1f, 5f, 1f, 1.5f)
    }
}

/** Devuelve pasos enteros sin perder la distancia residual del arrastre anterior. */
internal class ArrastreEspacio(private val umbral: Float, private val paso: Float) {
    private var inicioX = 0f
    private var inicioY = 0f
    private var ultimaX = 0f
    var moviendo = false
        private set

    fun iniciar(x: Float, y: Float) {
        inicioX = x
        inicioY = y
        ultimaX = x
        moviendo = false
    }

    fun mover(x: Float, y: Float): Int {
        if (!moviendo) {
            val dx = abs(x - inicioX)
            if (dx < umbral || dx <= abs(y - inicioY)) return 0
            moviendo = true
        }
        val pasos = ((x - ultimaX) / paso).toInt()
        ultimaX += pasos * paso
        return pasos
    }
}
