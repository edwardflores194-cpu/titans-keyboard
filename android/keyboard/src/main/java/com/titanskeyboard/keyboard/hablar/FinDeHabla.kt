package com.titanskeyboard.keyboard.hablar

/**
 * 1.5.0 · Cuándo terminó de hablar la persona. Puro, con el tiempo inyectado.
 *
 * Los motores por tramos (Canary, Parakeet, Whisper) entregan texto solo al cerrar cada tramo: mirar solo el texto cortaría
 * a media frase. Por eso cuenta también el volumen, comparado con el ruido del lugar.
 */
internal class FinDeHabla(private val inicio: Long) {
    enum class Accion { SEGUIR, TERMINAR, SIN_VOZ }

    private var piso = -1f
    private var fuertes = 0
    private var ultimoTexto = ""
    private var ultimaVoz = inicio
    private var primeraVoz: Long? = null
    private var ultimoFuerte: Long? = null

    fun nivel(valor: Float, ahora: Long) {
        piso = when {
            piso < 0f -> minOf(valor, PISO_INICIAL)
            valor < piso -> piso + (valor - piso) * .3f
            else -> piso + (valor - piso) * .005f
        }
        if (valor <= maxOf(MINIMO, piso * 2.2f + .02f)) {
            if (primeraVoz == null) fuertes = (fuertes - 1).coerceAtLeast(0)
            return
        }
        // Un golpe suelto no es hablar: hacen falta varias medidas (unas 0,4 s) para empezar a contar.
        if (++fuertes < MEDIDAS && primeraVoz == null) return
        if (primeraVoz == null) primeraVoz = ahora
        ultimaVoz = ahora
        ultimoFuerte = ahora
    }

    /** 1.6.0 · Cuánto lleva callada la persona, por el volumen (el texto llega más tarde y también alarga la espera). */
    fun callada(ahora: Long): Long = ahora - (ultimoFuerte ?: ultimaVoz)

    fun texto(valor: String, ahora: Long) {
        if (valor.isBlank() || valor == ultimoTexto) return
        ultimoTexto = valor
        if (primeraVoz == null) primeraVoz = ahora
        ultimaVoz = ahora
    }

    fun revisar(ahora: Long): Accion {
        val desde = primeraVoz ?: return if (ahora - inicio >= SIN_VOZ_MS) Accion.SIN_VOZ else Accion.SEGUIR
        return if (ahora - ultimaVoz >= PAUSA_MS || ahora - desde >= MAXIMO_MS) Accion.TERMINAR else Accion.SEGUIR
    }

    companion object {
        /** Silencio con el micrófono abierto y sin haber dicho nada: se cierra. */
        const val SIN_VOZ_MS = 8_000L
        /** Pausa tras hablar que da por terminada la pregunta. 1.6.0: 1,5 s (antes 2). Solo la usa «Hablar con la IA». */
        const val PAUSA_MS = 1_500L
        const val MAXIMO_MS = 90_000L
        private const val MINIMO = .06f
        private const val PISO_INICIAL = .1f
        private const val MEDIDAS = 4
    }
}
