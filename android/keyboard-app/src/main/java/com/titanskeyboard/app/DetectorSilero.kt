package com.titanskeyboard.app

import android.content.res.AssetManager
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig

internal class DetectorSilero(assets: AssetManager) : DetectorSegmentos {
    private val limite = LimiteHabla()
    private val detector = Vad(
        assetManager = assets,
        config = VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(
                model = "asr/silero_vad.onnx",
                threshold = 0.5f,
                minSpeechDuration = 0.15f,
                minSilenceDuration = 0.65f,
                maxSpeechDuration = 12f,
            ),
            sampleRate = 16000,
            numThreads = 1,
            debug = false,
        ),
    )

    override fun aceptar(pcm: ShortArray, cantidad: Int, entregar: (FloatArray) -> Unit) {
        val muestras = FloatArray(cantidad) { pcm[it] / 32768f }
        try { detector.acceptWaveform(muestras) } finally { muestras.fill(0f) }
        val corte = limite.cortar(detector.isSpeechDetected(), cantidad)
        if (corte) detector.flush()
        recoger(entregar)
        if (corte) detector.reset()
    }

    override fun finalizar(entregar: (FloatArray) -> Unit) {
        detector.flush()
        recoger(entregar)
    }

    private fun recoger(entregar: (FloatArray) -> Unit) {
        while (!detector.empty()) {
            val muestras = detector.front().samples
            detector.pop()
            if (muestras.isNotEmpty()) entregar(muestras)
        }
    }

    override fun close() = detector.release()
}
