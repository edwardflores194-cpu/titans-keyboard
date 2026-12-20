package com.titanskeyboard.keyboard

import java.text.Normalizer

/**
 * 1.3.0 · Habla rápida. Cuando alguien habla sin pausas, el audio se corta a la fuerza y el tramo nuevo empieza
 * con un SOLAPE (los últimos ~0,75 s del tramo anterior), para que ninguna palabra quede partida o perdida en el
 * corte. Ese solape hace que las mismas palabras salgan dos veces: aquí se quitan del principio del tramo nuevo.
 *
 * Regla: se busca el mayor k (hasta [MAX_PALABRAS]) tal que k palabras del final del texto anterior sean las k
 * primeras del nuevo, y solo esas se quitan. Así una repetición dicha de verdad sobrevive: «es muy» + «muy muy
 * bueno» → «es muy muy bueno»; «te dije que no,» + «no, no quiero» → «te dije que no, no quiero».
 * Se compara sin mayúsculas, tildes ni signos. Solo se aplica a un tramo que de verdad trae solape.
 * Casos del corte (vistos en el banco de dictado):
 * - La primera palabra del solape puede venir partida: «ande» de «grande» cuenta como «grande».
 * - La última palabra del tramo anterior puede haber quedado partida: «ten» + «tengo» quita lo de antes y deja
 *   «tengo» entera (lo ya escrito no se puede corregir).
 * - Hasta 2 palabras finales mal entendidas en el corte («balance es un» + «balance ya está…») se saltan, solo
 *   si coinciden al menos 2 palabras seguidas antes de ellas.
 * Revisión (no borrar repeticiones reales):
 * - Nunca se quitan más palabras de las que caben en el solape según el ritmo del tramo anterior
 *   ([palabrasEnSolape]).
 * - Si lo que coincide es la misma palabra repetida («cinco cinco», «muy muy», «no, no»), se quita solo una.
 */
object UnionTramos {
    /** 0,75 s de habla muy rápida caben en 5 o 6 palabras. */
    const val MAX_PALABRAS = 6
    private const val MAX_BASURA = 2

    /**
     * Cuántas palabras caben en [segundosSolape] al ritmo del tramo anterior ([palabras] en [segundos]); al menos 1
     * y como mucho [MAX_PALABRAS]. Sin ritmo conocido, [MAX_PALABRAS].
     */
    fun palabrasEnSolape(palabras: Int, segundos: Double, segundosSolape: Double): Int {
        if (palabras <= 0 || segundos <= 0.0 || segundosSolape <= 0.0) return MAX_PALABRAS
        return kotlin.math.ceil(palabras / segundos * segundosSolape).toInt().coerceIn(1, MAX_PALABRAS)
    }

    fun contarPalabras(texto: String): Int = texto.trim().split(ESPACIOS).count { normal(it).isNotEmpty() }

    fun quitarRepetido(anterior: String, nuevo: String, maxPalabras: Int = MAX_PALABRAS): String {
        val previas = anterior.trim().split(ESPACIOS).map(::normal).filter(String::isNotEmpty)
            .takeLast(maxPalabras + MAX_BASURA)
        val palabras = nuevo.trim().split(ESPACIOS).filter(String::isNotEmpty)
        if (previas.isEmpty() || palabras.isEmpty()) return nuevo.trim()
        // Índices de las palabras del tramo nuevo que tienen letras o números (los signos sueltos no cuentan).
        val utiles = palabras.indices.filter { normal(palabras[it]).isNotEmpty() }
        for (k in minOf(maxPalabras, previas.size, utiles.size) downTo 1) {
            for (basura in 0..minOf(MAX_BASURA, previas.size - k)) {
                if (basura > 0 && k < 2) break
                val fin = previas.size - basura
                val cola = previas.subList(fin - k, fin)
                var quitar = k
                val coincide = (0 until k).all { i ->
                    val nueva = normal(palabras[utiles[i]])
                    when {
                        nueva == cola[i] -> true
                        // La primera palabra del solape puede venir partida («ande» de «grande»).
                        i == 0 && nueva.length >= 3 && cola[i].endsWith(nueva) -> true
                        // La última palabra de antes quedó partida («ten» de «tengo»): se deja la entera.
                        i == k - 1 && basura == 0 && cola[i].length >= 2 && nueva.startsWith(cola[i]) -> {
                            quitar = k - 1
                            true
                        }
                        else -> false
                    }
                }
                // La misma palabra repetida: puede ser una repetición dicha de verdad; se quita solo una.
                if (coincide && quitar >= 2 && cola.subList(0, quitar).distinct().size == 1) quitar = 1
                if (coincide) return if (quitar == 0) nuevo.trim() else palabras.drop(utiles[quitar - 1] + 1).joinToString(" ")
            }
        }
        return nuevo.trim()
    }

    private val ESPACIOS = Regex("\\s+")
    private val MARCAS = Regex("\\p{M}+")
    private val NO_LETRAS = Regex("[^\\p{L}\\p{N}]+")

    internal fun normal(palabra: String): String =
        Normalizer.normalize(palabra.lowercase(), Normalizer.Form.NFD).replace(MARCAS, "").replace(NO_LETRAS, "")
}
