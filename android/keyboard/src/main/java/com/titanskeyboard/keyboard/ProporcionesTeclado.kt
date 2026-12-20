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
    /** 1.3.0: esquinas de las teclas (5 dp en Clásico, 10 en Limpio, 8 en los divididos). */
    val radio: Int = 5,
) {
    companion object {
        fun para(anchoDp: Int, altoDp: Int): ProporcionesTeclado {
            // v1.0.1: medidas compactas hasta 520 dp de alto (antes 430). Así los teléfonos grandes acostados
            // (por ejemplo 853 x 480 o 997 x 448) no quedan con el teclado tapando más de la mitad.
            if (altoDp in 1..ALTO_COMPACTO_DP) return ProporcionesTeclado(7, 5, 34, 28, 5, 40)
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

        /** v1.0.1: hasta este alto (dp) se usan las medidas compactas (teléfono acostado). */
        const val ALTO_COMPACTO_DP = 520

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
