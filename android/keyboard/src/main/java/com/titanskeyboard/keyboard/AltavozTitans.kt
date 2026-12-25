package com.titanskeyboard.keyboard

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import java.util.concurrent.FutureTask

/** El respiro que se deja al final de cada trozo. */
internal const val RESPIRO_MS = 140

/**
 * 1.6.0 · Hace sonar un trozo desde memoria (nunca a archivo). Cada trozo tiene su hilo y su pista, y solo ese hilo la toca;
 * [parar] lo calla en unos milisegundos. El foco de audio lo lleva [LectorLocal]. No escribe nada en registros.
 */
internal class AltavozTitans(
    private val acelerar: (AudioVoz, Float) -> AudioVoz,
    private val sonido: OyenteSonido? = null,
    /** 1.6.0 · Empezó a sonar un trozo. En el hilo principal. */
    private val alSonar: () -> Unit = {},
) : Altavoz {
    private class Preparado(val audio: AudioVoz, val velocidad: Float, val tarea: FutureTask<AudioVoz>)

    /** 1.6.0 · Los que ya se están acelerando mientras suena otro: hacerlo al tocarlos dejaría un silencio. Hilo principal. */
    private val preparados = ArrayDeque<Preparado>()
    private val principal = Handler(Looper.getMainLooper())
    @Volatile private var turno = 0L

    override fun tocar(audio: AudioVoz, velocidad: Float, alFin: (Boolean) -> Unit) {
        val este = ++turno
        val listo = preparados.find { it.audio === audio && it.velocidad == velocidad }
        preparados.removeAll { it.audio === audio }
        Thread({
            val bien = try { sonar(if (velocidad == 1f) audio else listo?.tarea?.get() ?: acelerar(audio, velocidad), este) } catch (_: Exception) { false } catch (_: OutOfMemoryError) { false }
            principal.post { if (este == turno) alFin(bien) }
        }, "titans-altavoz").apply { isDaemon = true }.start()
    }

    override fun parar() { turno++ }

    override fun preparar(audio: AudioVoz, velocidad: Float) {
        if (velocidad == 1f || preparados.any { it.audio === audio && it.velocidad == velocidad }) return
        val nuevo = Preparado(audio, velocidad, FutureTask { acelerar(audio, velocidad) })
        preparados.addLast(nuevo)
        while (preparados.size > PREPARADOS) preparados.removeFirst()
        Thread(nuevo.tarea, "titans-ritmo").apply { isDaemon = true }.start()
    }

    private fun sonar(datos: AudioVoz, este: Long): Boolean {
        if (este != turno) return false
        val minimo = AudioTrack.getMinBufferSize(datos.frecuencia, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minimo <= 0 || datos.canales != 1 || datos.pcm.size < 2) return false
        val pista = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            .setAudioFormat(
                AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(datos.frecuencia).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(maxOf(minimo * 2, datos.frecuencia)) // medio segundo
            .build()
        try {
            if (pista.state != AudioTrack.STATE_INITIALIZED) return false
            sonido?.empieza(datos.frecuencia, AudioFormat.ENCODING_PCM_16BIT, 1)
            sonido?.audio(datos.pcm)
            pista.play()
            if (este != turno) return false
            sonido?.suena()
            principal.post { if (este == turno) alSonar() }
            // Un respiro al final, para que un trozo no se pegue con el siguiente.
            val respiro = ByteArray(datos.frecuencia * 2 * RESPIRO_MS / 1000)
            if (!escribir(pista, datos.pcm, este) || !escribir(pista, respiro, este)) return false
            // Sin stop(): con la pista detenida, Android contesta posición 0 y se esperaría el tope entero tras cada trozo.
            // Se sigue metiendo silencio hasta que suene todo (así también arranca un trozo más corto que el búfer).
            val cola = ByteArray(4096)
            esperarFinal(
                (datos.pcm.size + respiro.size) / 2L, { pista.playbackHeadPosition.toLong() and 0xffffffffL },
                { pista.write(cola, 0, cola.size, AudioTrack.WRITE_NON_BLOCKING) }, { este == turno },
            )
            return este == turno
        } finally {
            try { pista.pause(); pista.flush() } catch (_: IllegalStateException) { }
            pista.release()
        }
    }

    private fun escribir(pista: AudioTrack, datos: ByteArray, este: Long): Boolean {
        val largo = datos.size and 1.inv()
        var i = 0
        var avance = System.nanoTime()
        while (i < largo) {
            if (este != turno) return false
            val n = pista.write(datos, i, minOf(4096, largo - i), AudioTrack.WRITE_NON_BLOCKING)
            if (n < 0) return false
            if (n > 0) avance = System.nanoTime()
            else if (System.nanoTime() - avance > TRABADO_NS) return false // la salida de audio no se mueve
            else Thread.sleep(5)
            i += n
        }
        return true
    }

    private companion object {
        const val PREPARADOS = 3
        const val TRABADO_NS = 5_000_000_000L
    }
}

/** Espera a que suenen [cuadros] metiendo silencio con [empujar]; como mucho [topeMs], por si la salida se traba. */
internal fun esperarFinal(
    cuadros: Long, posicion: () -> Long, empujar: () -> Unit, sigue: () -> Boolean, topeMs: Long = 3_000,
    ahoraMs: () -> Long = { System.nanoTime() / 1_000_000 }, dormir: (Long) -> Unit = { Thread.sleep(it) },
) {
    val hasta = ahoraMs() + topeMs
    while (sigue() && posicion() < cuadros && ahoraMs() < hasta) {
        empujar()
        dormir(8)
    }
}
