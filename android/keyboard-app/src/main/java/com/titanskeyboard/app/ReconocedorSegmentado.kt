package com.titanskeyboard.app

import com.titanskeyboard.keyboard.ReconocedorPcm
import com.titanskeyboard.keyboard.ResultadoPcm
import com.titanskeyboard.keyboard.UnionTramos
import java.util.ArrayDeque
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

internal interface DetectorSegmentos : AutoCloseable {
    fun aceptar(pcm: ShortArray, cantidad: Int, entregar: (Tramo) -> Unit)
    fun finalizar(entregar: (Tramo) -> Unit)
}

internal class ReconocedorSegmentado(
    private val detector: DetectorSegmentos,
    private val motor: MotorSegmentos,
    private val alLiberar: () -> Unit = {},
) : ReconocedorPcm {
    private data class Trabajo(val muestras: FloatArray, val texto: Future<String>)

    private val worker = Executors.newSingleThreadExecutor()
    private val cola = ArrayDeque<Trabajo>()
    private var cerrado = false
    /** 1.3.0: lo último transcrito (solo las últimas palabras, en memoria y solo en el hilo del motor) para el solape. */
    private var ultimoTexto = ""
    /** 1.3.0 (revisión): ritmo del tramo anterior (palabras y segundos), para no quitar más de lo que cabe en el solape. */
    private var ritmoPalabras = 0
    private var ritmoSegundos = 0.0

    override fun aceptar(pcm: ShortArray, cantidad: Int): List<ResultadoPcm> {
        val resultados = mutableListOf<ResultadoPcm>()
        listos(resultados::add)
        detector.aceptar(pcm, cantidad, ::encolar)
        listos(resultados::add)
        // v0.2.2 · Punto 4: mientras un tramo se transcribe se muestra «…» como avance (parcial, nunca
        // confirmado: no entra al borrador ni se inserta). Desaparece al llegar el texto del tramo.
        if (cola.isNotEmpty()) resultados.add(ResultadoPcm(EN_CURSO, false))
        return resultados
    }

    /** 1.4.0: con el audio atrasado, no más de 2 tramos sin transcribir (la cola aguanta [COLA_MAXIMA]). */
    override fun listoParaMas(): Boolean = cola.count { !it.texto.isDone } < 2

    companion object {
        const val EN_CURSO = "…"
        /**
         * 1.3.0 · Habla rápida: tramos en espera antes de dar por perdido el ritmo (antes 3). Cada tramo dura como
         * mucho ~16 s (≈ 1 MB de audio en memoria), así que 6 son unos 6 MB como máximo; nunca crece más.
         */
        const val COLA_MAXIMA = 6
        /** Segundos para terminar lo que quedó en cola al pulsar Terminar (antes 20, con cola de 3). */
        const val PLAZO_FINAL_S = 30L
    }

    override fun finalizar(vigente: () -> Boolean, entregar: (ResultadoPcm) -> Unit) {
        if (!vigente()) return
        listos { if (vigente()) entregar(it) }
        if (!vigente()) return
        detector.finalizar { if (vigente()) encolar(it) else it.muestras.fill(0f) }
        val inicio = System.nanoTime()
        while (cola.isNotEmpty() && vigente()) {
            check(System.nanoTime() - inicio < TimeUnit.SECONDS.toNanos(PLAZO_FINAL_S)) {
                "El motor local no terminó dentro del plazo"
            }
            val siguiente = cola.first
            try {
                val texto = siguiente.texto.get(40, TimeUnit.MILLISECONDS)
                cola.removeFirst()
                if (vigente()) entregar(ResultadoPcm(texto, true))
            } catch (_: TimeoutException) {
                // Volver a comprobar el editor y el permiso mientras el motor finaliza.
            }
        }
    }

    private fun listos(entregar: (ResultadoPcm) -> Unit) {
        while (cola.peekFirst()?.texto?.isDone == true) {
            entregar(ResultadoPcm(cola.removeFirst().texto.get(), true))
        }
    }

    private fun encolar(tramo: Tramo) {
        val muestras = tramo.muestras
        try {
            check(cola.size < COLA_MAXIMA) { "El motor local no mantiene el ritmo de captura" }
            check(muestras.size in 1..(17 * 16000))
            val salida = worker.submit<String> {
                val texto = try { motor.transcribir(muestras) } finally { muestras.fill(0f) }
                // 1.3.0: un tramo con solape repite las últimas palabras del anterior; se quitan aquí, antes de
                // que lleguen al borrador o al campo (en modo directo se escriben al momento).
                val limpio = if (tramo.solapado) {
                    val maximo = UnionTramos.palabrasEnSolape(ritmoPalabras, ritmoSegundos, tramo.segundosSolape)
                    UnionTramos.quitarRepetido(ultimoTexto, texto, maximo)
                } else {
                    texto
                }
                ritmoPalabras = UnionTramos.contarPalabras(texto)
                ritmoSegundos = muestras.size / 16000.0
                ultimoTexto = (ultimoTexto + " " + limpio).trim().takeLast(160)
                limpio
            }
            cola.addLast(Trabajo(muestras, salida))
        } catch (error: Throwable) {
            muestras.fill(0f)
            throw error
        }
    }

    override fun close() {
        if (cerrado) return
        cerrado = true
        val pendientes = cola.toList()
        cola.clear()
        try {
            if (pendientes.isNotEmpty()) motor.cancelar()
        } finally {
            pendientes.forEach { it.texto.cancel(false) }
            // El dueño del reconocedor nativo lo libera una vez que sale de JNI.
            // La captura y la reserva del micrófono pueden terminar antes.
            worker.execute {
                pendientes.forEach { it.muestras.fill(0f) }
                ultimoTexto = ""
                ritmoPalabras = 0
                ritmoSegundos = 0.0
                try { motor.close() } finally { alLiberar() }
            }
            worker.shutdown()
            detector.close()
        }
    }
}
