package com.titanskeyboard.app

import android.content.res.AssetManager
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig

/**
 * Corta el audio en tramos de voz con Silero. 1.3.0 · Habla rápida (medido en un banco de pruebas de dictado
 * con voces sintéticas, no incluido en el repositorio):
 * - Tras un corte ya NO se llama reset(): reset() hacía que el detector «olvidara» la voz en curso y el tramo
 *   siguiente empezaba 0,3–0,5 s tarde (se perdía una o dos palabras en cada corte). flush() solo no pierde audio.
 * - Silencio para cerrar un tramo: 0,5 s (antes 0,65 s).
 * - Un segundo detector, más sensible (0,2 s de silencio), solo avisa de micropausas: a partir de 7,5 s de voz
 *   seguida el tramo se corta en la primera ([LimiteHabla]). Sus muestras se borran al momento. (Con 0,12 s y
 *   desde 6 s el banco salió peor a velocidad normal: corta dentro de las frases.)
 * - Si no hay micropausa en 11 s, corte forzado con solape de 0,75 s ([SolapeTramos]).
 */
internal class DetectorSilero(assets: AssetManager) : DetectorSegmentos {
    private val limite = LimiteHabla()
    private val solape = SolapeTramos()
    private val detector = Vad(assetManager = assets, config = configuracion(TiemposCorte.SILENCIO_TRAMO, 12f))
    private val pausas = try {
        Vad(assetManager = assets, config = configuracion(TiemposCorte.SILENCIO_MICROPAUSA, 30f))
    } catch (error: Throwable) {
        detector.release()
        throw error
    }

    override fun aceptar(pcm: ShortArray, cantidad: Int, entregar: (Tramo) -> Unit) {
        val muestras = FloatArray(cantidad) { pcm[it] / 32768f }
        try {
            detector.acceptWaveform(muestras)
            pausas.acceptWaveform(muestras)
        } finally {
            muestras.fill(0f)
        }
        val micropausa = descartarPausas()
        val hayVoz = detector.isSpeechDetected()
        solape.alAceptar(hayVoz, cantidad)
        // Sin reset(): el detector sigue la voz que continúa y el tramo siguiente empieza justo en el corte.
        val plan = PlanCorte.de(limite.cortar(hayVoz, micropausa, cantidad))
        if (plan.vaciar) detector.flush()
        val ultimo = recoger(entregar, copiarUltimo = plan.solapar)
        if (plan.reiniciar) detector.reset()
        if (plan.solapar) solape.alCortarForzado(ultimo)
        ultimo?.fill(0f)
    }

    override fun finalizar(entregar: (Tramo) -> Unit) {
        detector.flush()
        recoger(entregar)
        solape.soltar()
        // Revisión: el detector de micropausas también se vacía al terminar (no guarda audio entre dictados).
        descartarPausas()
        pausas.reset()
    }

    /** ¿Hubo una micropausa en este pedazo? Lo detectado se suelta y se llena de ceros. */
    private fun descartarPausas(): Boolean {
        var hubo = false
        while (!pausas.empty()) {
            pausas.front().samples.fill(0f)
            pausas.pop()
            hubo = true
        }
        return hubo
    }

    /** Entrega los tramos listos. Con [copiarUltimo], devuelve una copia del último (para el solape). */
    private fun recoger(entregar: (Tramo) -> Unit, copiarUltimo: Boolean = false): FloatArray? {
        var copia: FloatArray? = null
        while (!detector.empty()) {
            val muestras = detector.front().samples
            detector.pop()
            if (muestras.isEmpty()) continue
            if (copiarUltimo) {
                copia?.fill(0f)
                copia = muestras.copyOf()
            }
            entregar(solape.tramo(muestras))
        }
        return copia
    }

    override fun close() {
        solape.soltar()
        try { detector.release() } finally { pausas.release() }
    }

    companion object {
        private fun configuracion(silencio: Float, maximo: Float) = VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(
                model = "asr/silero_vad.onnx",
                threshold = 0.5f,
                minSpeechDuration = 0.15f,
                minSilenceDuration = silencio,
                maxSpeechDuration = maximo,
            ),
            sampleRate = 16000,
            numThreads = 1,
            debug = false,
        )
    }
}
