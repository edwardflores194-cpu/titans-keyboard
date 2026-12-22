@file:Suppress("DEPRECATION") // MediaPipe LLM Inference está marcada «obsoleta» a favor de LiteRT-LM (que exige Kotlin 2.2); sigue funcionando.

package com.titanskeyboard.app.nube

import android.content.Context
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession
import java.io.File
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * 1.4.0 · El motor real del modelo propio: MediaPipe LLM Inference (`com.google.mediapipe:tasks-genai:0.10.35`,
 * Apache-2.0). Abre el `.task` descargado (Qwen2.5-1.5B-Instruct, contexto de 1.280 tokens) en el procesador (CPU),
 * que es lo más estable en todos los teléfonos. La plantilla de chat de Qwen viene dentro del `.task`.
 * Nada de esto usa la red.
 */
class CargadorMediaPipe(private val contexto: Context) : CargadorModeloLocal {
    override fun cargar(archivo: File): SesionModeloLocal {
        val opciones = LlmInference.LlmInferenceOptions.builder()
            .setModelPath(archivo.absolutePath)
            .setMaxTokens(MAX_TOKENS)
            .setMaxTopK(MAX_TOP_K)
            .setPreferredBackend(LlmInference.Backend.CPU)
            .build()
        return SesionMediaPipe(LlmInference.createFromOptions(contexto.applicationContext, opciones))
    }

    private companion object {
        /** El `.task` se convirtió con un caché de 1.280 tokens («ekv1280»): entrada y salida juntas. */
        const val MAX_TOKENS = 1_280
        const val MAX_TOP_K = 40
    }
}

private class SesionMediaPipe(private val motor: LlmInference) : SesionModeloLocal {
    override fun generar(prompt: String, corte: Corte): String {
        val opciones = LlmInferenceSession.LlmInferenceSessionOptions.builder()
            .setTemperature(0.2f)
            .setTopK(16)
            .setTopP(0.9f)
            .build()
        // Una sesión por pedido: no queda nada de un texto en el siguiente.
        val sesion = LlmInferenceSession.createFromOptions(motor, opciones)
        try {
            sesion.addQueryChunk(prompt)
            val futuro = sesion.generateResponseAsync()
            corte.alCortar { try { sesion.cancelGenerateResponseAsync() } catch (_: Throwable) {} }
            return try {
                // Tope propio por si «cancelar» no la detiene: el hilo del modelo nunca queda colgado para siempre.
                futuro.get(TOPE_S, TimeUnit.SECONDS).orEmpty()
            } catch (_: TimeoutException) {
                try { sesion.cancelGenerateResponseAsync() } catch (_: Throwable) {}
                throw FalloTelefono(Motivo.LOCAL_TIEMPO)
            } catch (_: CancellationException) {
                throw FalloTelefono(Motivo.CANCELADO)
            } catch (_: ExecutionException) {
                throw FalloTelefono(if (corte.activo) Motivo.CANCELADO else Motivo.LOCAL_FALLO)
            } finally {
                corte.alCortar(null)
            }
        } finally {
            try { sesion.close() } catch (_: Throwable) {}
        }
    }

    override fun close() = motor.close()

    private companion object {
        const val TOPE_S = 60L
    }
}
