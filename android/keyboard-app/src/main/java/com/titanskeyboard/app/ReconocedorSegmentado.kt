package com.titanskeyboard.app

import com.titanskeyboard.keyboard.ReconocedorPcm
import com.titanskeyboard.keyboard.ResultadoPcm
import java.util.ArrayDeque
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

internal interface DetectorSegmentos : AutoCloseable {
    fun aceptar(pcm: ShortArray, cantidad: Int, entregar: (FloatArray) -> Unit)
    fun finalizar(entregar: (FloatArray) -> Unit)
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

    companion object {
        const val EN_CURSO = "…"
    }

    override fun finalizar(vigente: () -> Boolean, entregar: (ResultadoPcm) -> Unit) {
        if (!vigente()) return
        listos { if (vigente()) entregar(it) }
        if (!vigente()) return
        detector.finalizar { if (vigente()) encolar(it) else it.fill(0f) }
        val inicio = System.nanoTime()
        while (cola.isNotEmpty() && vigente()) {
            check(System.nanoTime() - inicio < TimeUnit.SECONDS.toNanos(20)) {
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

    private fun encolar(muestras: FloatArray) {
        try {
            check(cola.size < 3) { "El motor local no mantiene el ritmo de captura" }
            check(muestras.size in 1..(16 * 16000))
            val salida = worker.submit<String> {
                try { motor.transcribir(muestras) } finally { muestras.fill(0f) }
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
                try { motor.close() } finally { alLiberar() }
            }
            worker.shutdown()
            detector.close()
        }
    }
}
