package com.titanskeyboard.app.nube

import com.google.mlkit.genai.common.DownloadCallback
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.prompt.GenerateContentRequest
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.java.GenerativeModelFutures
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 1.4.0 · El motor real de la IA del teléfono: ML Kit GenAI Prompt API (`com.google.mlkit:genai-prompt:1.0.0`),
 * que habla con Gemini Nano dentro de AICore. Se usa la versión «Futures» (Java) para poder esperar con plazo
 * y cancelar desde el hilo de la cadena, sin corrutinas.
 *
 * Nada de esto usa la red de la app: el modelo lo baja AICore (Google). Si el teléfono no tiene AICore,
 * cualquier llamada falla y se trata como «no disponible»: el teclado sigue con el siguiente proveedor.
 */
class MotorGeminiNano : MotorTelefono {
    private val modelo: GenerativeModelFutures by lazy { GenerativeModelFutures.from(Generation.getClient()) }

    override fun estado(): EstadoTelefono = leer().estado

    /**
     * 1.4.0 · El estado con el valor crudo de `FeatureStatus` y el código de error de Android, para el detalle
     * plegado de la tarjeta. El nombre del modelo base se pide solo si AICore la da por lista (no bloquea de más).
     */
    override fun leer(): LecturaTelefono = try {
        val crudo = modelo.checkStatus().get(PLAZO_ESTADO_S, TimeUnit.SECONDS)
        val estado = when (crudo) {
            FeatureStatus.AVAILABLE -> EstadoTelefono.DISPONIBLE
            FeatureStatus.DOWNLOADABLE -> EstadoTelefono.DESCARGABLE
            FeatureStatus.DOWNLOADING -> EstadoTelefono.DESCARGANDO
            FeatureStatus.UNAVAILABLE -> EstadoTelefono.NO_DISPONIBLE
            else -> EstadoTelefono.DESCONOCIDO
        }
        val nombre = if (estado == EstadoTelefono.DISPONIBLE) {
            try { modelo.getBaseModelName().get(1, TimeUnit.SECONDS) } catch (_: Exception) { null }
        } else null
        LecturaTelefono(estado, crudo, null, nombre)
    } catch (_: TimeoutException) {
        LecturaTelefono(EstadoTelefono.DESCONOCIDO)
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
        LecturaTelefono(EstadoTelefono.DESCONOCIDO)
    } catch (e: Exception) {
        // 1.4.0: solo los códigos de «no la tiene» quedan NO_DISPONIBLE; otro error (AICore aún sin
        // enlazar al encender, servicio ocupado…) queda DESCONOCIDO y se vuelve a preguntar más tarde.
        val causa = if (e is ExecutionException) e.cause ?: e else e
        val codigo = (causa as? GenAiException)?.errorCode
        LecturaTelefono(EstadoTelefono.trasError(codigo), null, codigo)
    } catch (_: LinkageError) {
        LecturaTelefono(EstadoTelefono.NO_DISPONIBLE)
    }

    override fun generar(prompt: String, maxTokens: Int, plazoMs: Long, corte: Corte): String {
        val pedido = GenerateContentRequest.Builder(TextPart(prompt)).apply {
            temperature = 0.2f
            topK = 16
            candidateCount = 1
            maxOutputTokens = maxTokens
        }.build()
        val futuro = try {
            modelo.generateContent(pedido)
        } catch (e: Exception) {
            throw fallo(e)
        }
        corte.alCortar { futuro.cancel(true) }
        try {
            val respuesta = futuro.get(plazoMs, TimeUnit.MILLISECONDS)
            return respuesta.candidates.firstOrNull()?.text.orEmpty()
        } catch (_: TimeoutException) {
            futuro.cancel(true)
            throw FalloTelefono(Motivo.TELEFONO_TIEMPO)
        } catch (_: CancellationException) {
            throw FalloTelefono(Motivo.CANCELADO)
        } catch (_: InterruptedException) {
            futuro.cancel(true)
            Thread.currentThread().interrupt()
            throw FalloTelefono(Motivo.CANCELADO)
        } catch (e: ExecutionException) {
            throw fallo(e.cause ?: e)
        } finally {
            corte.alCortar(null)
        }
    }

    override fun descargar(oyente: OyenteDescarga): () -> Unit {
        val avisado = AtomicBoolean(false)
        val futuro = modelo.download(object : DownloadCallback {
            override fun onDownloadStarted(bytesToDownload: Long) = oyente.empezo(bytesToDownload)
            override fun onDownloadProgress(totalBytesDownloaded: Long) = oyente.avanzo(totalBytesDownloaded)
            override fun onDownloadCompleted() {
                if (avisado.compareAndSet(false, true)) oyente.termino()
            }
            override fun onDownloadFailed(e: GenAiException) {
                if (avisado.compareAndSet(false, true)) oyente.fallo(Motivo.deTelefono(e.errorCode), e.errorCode)
            }
        })
        // 1.4.0: si el futuro de la descarga termina o falla sin pasar por los avisos de arriba, también se avisa
        // (con el código de Android si lo hay). Así la pantalla no se queda en «Descargando…» para siempre.
        futuro.addListener({
            if (futuro.isCancelled || avisado.get()) return@addListener
            try {
                // Éxito del futuro: NO se avisa «terminó» (puede resolverse al aceptar el pedido, no al bajar los bytes);
                // eso lo avisa onDownloadCompleted. Aquí solo se avisan los fallos.
                futuro.get()
            } catch (e: ExecutionException) {
                val causa = e.cause ?: e
                val codigo = (causa as? GenAiException)?.errorCode
                if (avisado.compareAndSet(false, true)) {
                    oyente.fallo(codigo?.let { Motivo.deTelefono(it) } ?: Motivo.TELEFONO_FALLO, codigo)
                }
            } catch (_: Exception) {
                if (avisado.compareAndSet(false, true)) oyente.fallo(Motivo.TELEFONO_FALLO, null)
            }
        }, java.util.concurrent.Executor { it.run() })
        return { futuro.cancel(false) }
    }

    private fun fallo(error: Throwable): FalloTelefono =
        if (error is GenAiException) FalloTelefono(Motivo.deTelefono(error.errorCode), error.errorCode)
        else FalloTelefono(Motivo.TELEFONO_FALLO)

    private companion object {
        const val PLAZO_ESTADO_S = 5L
    }
}
