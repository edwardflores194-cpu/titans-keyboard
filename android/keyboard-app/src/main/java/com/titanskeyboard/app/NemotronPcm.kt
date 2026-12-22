package com.titanskeyboard.app

import com.titanskeyboard.keyboard.ReconocedorPcm
import com.titanskeyboard.keyboard.ResultadoPcm
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Sherpa 2.0.4 comparte ORT con Canary. Cada sesión tiene su propio estado de streaming. */
internal class NemotronPcm(
    carpeta: File,
    private val alLiberar: () -> Unit,
) : ReconocedorPcm {
    private val reconocedor = OnlineRecognizer(
        assetManager = null,
        config = OnlineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = 16000, featureDim = 128, dither = 0f),
            modelConfig = OnlineModelConfig(
                transducer = OnlineTransducerModelConfig(
                    encoder = File(carpeta, "encoder.int8.onnx").absolutePath,
                    decoder = File(carpeta, "decoder.int8.onnx").absolutePath,
                    joiner = File(carpeta, "joiner.int8.onnx").absolutePath,
                ),
                tokens = File(carpeta, "tokens.txt").absolutePath,
                numThreads = 4,
                provider = "cpu",
                debug = false,
            ),
            decodingMethod = "greedy_search",
            enableEndpoint = true,
        ),
    )
    private val flujo: OnlineStream = try {
        val nuevo = reconocedor.createStream()
        try {
            nuevo.setOption("language", "auto")
            nuevo
        } catch (error: Throwable) {
            nuevo.release()
            throw error
        }
    } catch (error: Throwable) {
        reconocedor.release()
        throw error
    }
    private val worker = Executors.newSingleThreadExecutor()
    private val pendientes = ArrayDeque<Future<ResultadoPcm?>>()
    private val bloque = FloatArray(1600)
    private var ocupadas = 0
    @Volatile private var cerrado = false

    override fun aceptar(pcm: ShortArray, cantidad: Int): List<ResultadoPcm> {
        val salidas = mutableListOf<ResultadoPcm>()
        while (pendientes.firstOrNull()?.isDone == true) pendientes.removeFirst().get()?.let(salidas::add)
        for (indice in 0 until cantidad) {
            bloque[ocupadas++] = pcm[indice] / 32768f
            if (ocupadas == bloque.size) encolar()
        }
        return salidas
    }

    /** 1.4.0: con el audio atrasado, hasta la mitad de la cola (el tope de [encolar] es 20). */
    override fun listoParaMas(): Boolean = pendientes.count { !it.isDone } < 10

    private fun encolar() {
        // Dos segundos como máximo de retraso sin bloquear el hilo de AudioRecord.
        check(pendientes.size < 20)
        val datos = bloque.copyOf(ocupadas)
        ocupadas = 0
        pendientes.addLast(worker.submit<ResultadoPcm?> {
            try {
                if (cerrado) return@submit null
                flujo.acceptWaveform(datos, 16000)
                if (!reconocedor.isReady(flujo)) return@submit null
                val texto = decodificar()
                val final = reconocedor.isEndpoint(flujo)
                if (final && !cerrado) {
                    reconocedor.reset(flujo)
                    flujo.setOption("language", "auto")
                }
                ResultadoPcm(texto, final)
            } finally {
                datos.fill(0f)
            }
        })
    }

    private fun decodificar(): String {
        while (!cerrado && reconocedor.isReady(flujo)) reconocedor.decode(flujo)
        return if (cerrado) "" else reconocedor.getResult(flujo).text.trim()
    }

    override fun finalizar(vigente: () -> Boolean, entregar: (ResultadoPcm) -> Unit) {
        if (!vigente()) return
        if (ocupadas > 0) encolar()
        pendientes.addLast(worker.submit<ResultadoPcm?> {
            if (cerrado) return@submit null
            flujo.acceptWaveform(FloatArray(16000), 16000)
            flujo.inputFinished()
            ResultadoPcm(decodificar(), true)
        })
        val plazo = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (pendientes.isNotEmpty() && vigente()) {
            check(System.nanoTime() < plazo)
            try {
                val salida = pendientes.first().get(40, TimeUnit.MILLISECONDS)
                pendientes.removeFirst()
                if (salida != null && vigente()) entregar(salida)
            } catch (_: TimeoutException) {
                // Volver a consultar la vigencia del editor incluso si el motor sigue procesando.
            }
        }
    }

    override fun close() {
        if (cerrado) return
        cerrado = true
        bloque.fill(0f)
        pendientes.clear()
        worker.execute {
            try {
                try { flujo.release() } finally { reconocedor.release() }
            } finally {
                alLiberar()
            }
        }
        worker.shutdown()
    }
}
