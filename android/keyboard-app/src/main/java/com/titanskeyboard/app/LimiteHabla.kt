package com.titanskeyboard.app

/**
 * 1.3.0 · Habla rápida. Quien habla rápido casi no hace pausas largas, y antes el audio se cortaba a ciegas a los
 * 11 s de voz seguida (a veces en medio de una palabra, que se perdía). Ahora:
 * 1. Desde [buscarDesde] (7,5 s) se corta en la primera micropausa (~0,2 s de silencio según el detector de voz).
 * 2. Si no llega ninguna hasta [limite] (11 s), se corta a la fuerza y el tramo siguiente lleva SOLAPE
 *    (ver [SolapeTramos]) para no perder lo que se dijo justo en el corte.
 * Todo en muestras de 16 kHz. Lógica pura, sin audio: se prueba sin teléfono.
 */
internal class LimiteHabla(
    private val limite: Int = 11 * 16000,
    private val buscarDesde: Int = 7 * 16000 + 8000,
) {
    enum class Corte { NINGUNO, EN_PAUSA, FORZADO }

    private var muestras = 0

    fun cortar(hayVoz: Boolean, micropausa: Boolean, nuevas: Int): Corte {
        muestras = if (hayVoz) muestras + nuevas else 0
        val corte = when {
            muestras >= limite -> Corte.FORZADO
            muestras >= buscarDesde && micropausa -> Corte.EN_PAUSA
            else -> Corte.NINGUNO
        }
        if (corte != Corte.NINGUNO) muestras = 0
        return corte
    }
}

/**
 * 1.3.0 · Qué hace el detector en cada corte (lógica pura, la usa [DetectorSilero]). Nunca se reinicia: reset()
 * hacía que el tramo siguiente empezara 0,3–0,5 s tarde y se perdía una o dos palabras. Solo el corte forzado
 * deja solape.
 */
internal data class PlanCorte(val vaciar: Boolean, val reiniciar: Boolean, val solapar: Boolean) {
    companion object {
        fun de(corte: LimiteHabla.Corte) = when (corte) {
            LimiteHabla.Corte.NINGUNO -> PlanCorte(vaciar = false, reiniciar = false, solapar = false)
            LimiteHabla.Corte.EN_PAUSA -> PlanCorte(vaciar = true, reiniciar = false, solapar = false)
            LimiteHabla.Corte.FORZADO -> PlanCorte(vaciar = true, reiniciar = false, solapar = true)
        }
    }
}

/** 1.3.0 · Los tiempos del detector de voz (s), medidos en el banco de dictado. */
internal object TiemposCorte {
    /** Silencio que cierra un tramo. Antes 0,65. */
    const val SILENCIO_TRAMO = 0.5f
    /** Silencio que cuenta como micropausa para cortar un tramo largo (0,12 salió peor: corta dentro de las frases). */
    const val SILENCIO_MICROPAUSA = 0.2f
    /** Solape tras un corte forzado. */
    const val SOLAPE_S = 0.75
}

/**
 * 1.3.0 · Solape tras un corte forzado. Guarda una COPIA de los últimos [solape] (0,75 s) del tramo cortado y la
 * pone delante del tramo siguiente si la voz sigue enseguida (dentro de [espera], 0,5 s); si no, la borra.
 * El tramo que la lleva sale marcado para que la unión quite las palabras repetidas (UnionTramos).
 * Solo en memoria; las copias se llenan de ceros al soltarlas.
 */
internal class SolapeTramos(
    private val solape: Int = (TiemposCorte.SOLAPE_S * 16000).toInt(),
    private val espera: Int = 8000,
) {
    private var cola: FloatArray? = null
    private var silencio = 0
    /** true desde el corte hasta que se entrega o se descarta el solape: la voz sigue en el mismo «hilo». */
    private var vigente = false

    /** Se llama con el último tramo entregado en un corte forzado. */
    fun alCortarForzado(ultimo: FloatArray?) {
        soltar()
        if (ultimo == null || ultimo.isEmpty()) return
        cola = ultimo.copyOfRange(maxOf(0, ultimo.size - solape), ultimo.size)
        silencio = 0
        vigente = true
    }

    /** Lleva la cuenta del silencio tras el corte: si la voz no vuelve pronto, el solape ya no corresponde. */
    fun alAceptar(hayVoz: Boolean, nuevas: Int) {
        if (!vigente || hayVoz) return
        silencio += nuevas
        if (silencio > espera) soltar()
    }

    /** El tramo a transcribir: con el solape delante si corresponde. */
    fun tramo(muestras: FloatArray): Tramo {
        val previa = cola
        if (previa == null) return Tramo(muestras, solapado = false)
        val unido = FloatArray(previa.size + muestras.size)
        previa.copyInto(unido)
        muestras.copyInto(unido, previa.size)
        muestras.fill(0f)
        soltar()
        return Tramo(unido, solapado = true, segundosSolape = previa.size / 16000.0)
    }

    fun soltar() {
        cola?.fill(0f)
        cola = null
        vigente = false
        silencio = 0
    }
}

/**
 * Un tramo de voz listo para el motor. [solapado]: empieza con las últimas [TiemposCorte.SOLAPE_S] s del tramo
 * anterior (si este duraba menos, con todo él: [segundosSolape]).
 */
internal class Tramo(val muestras: FloatArray, val solapado: Boolean = false, val segundosSolape: Double = 0.0)
