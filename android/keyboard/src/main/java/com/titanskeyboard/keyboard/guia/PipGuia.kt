package com.titanskeyboard.keyboard.guia

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.sin

/** 1.3.0 · Las muestras de un pip (pura: se prueba sin teléfono). Seno con entrada y salida suaves, sin chasquido. */
object TonoPip {
    const val MUESTREO = 22_050
    /** Agudo al abrir el micrófono; grave al cerrarlo. */
    const val AGUDO_HZ = 880.0
    const val GRAVE_HZ = 520.0
    const val DURACION_MS = 110

    fun muestras(hz: Double, ms: Int = DURACION_MS, volumen: Double = 0.22): ShortArray {
        val n = MUESTREO * ms / 1000
        val rampa = (n / 6).coerceAtLeast(1)
        return ShortArray(n) { i ->
            val env = when {
                i < rampa -> i.toDouble() / rampa
                i > n - rampa -> (n - i).toDouble() / rampa
                else -> 1.0
            }
            (sin(2 * PI * hz * i / MUESTREO) * env * volumen * Short.MAX_VALUE).toInt().toShort()
        }
    }
}

/**
 * 1.3.0 · Los avisos sonoros de la guía: un pip agudo cuando el propio teclado empieza a escuchar y otro más grave cuando deja de escuchar. Se apagan en Ajustes («Avisos sonoros»).
 * El sonido se genera en memoria; no se graba ni se guarda nada.
 */
object PipGuia {
    private val hilo = Executors.newSingleThreadExecutor()

    fun agudo() = sonar(TonoPip.AGUDO_HZ)

    fun grave() = sonar(TonoPip.GRAVE_HZ)

    private fun sonar(hz: Double) {
        hilo.execute {
            try {
                val datos = TonoPip.muestras(hz)
                val pista = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build())
                    .setAudioFormat(AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(TonoPip.MUESTREO)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build())
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(datos.size * 2)
                    .build()
                try {
                    pista.write(datos, 0, datos.size)
                    pista.play()
                    Thread.sleep(TonoPip.DURACION_MS + 60L)
                } finally {
                    runCatching { pista.stop() }
                    pista.release()
                }
            } catch (_: Exception) {
                // Sin salida de audio: el pip es solo un aviso, no importa.
            }
        }
    }
}
