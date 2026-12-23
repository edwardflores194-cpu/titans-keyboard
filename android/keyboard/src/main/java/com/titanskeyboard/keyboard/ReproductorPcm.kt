package com.titanskeyboard.keyboard

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper

/**
 * v0.2.6 · Reproduce el audio de la «Voz mejorada» desde memoria con [AudioTrack] (nunca a archivo ni
 * caché). Mismo foco de audio que [LectorLocal] en la lectura de lo copiado: un aviso corto de otra app
 * (que solo pide bajar el volumen) no corta; una llamada, la música u otra voz sí la detienen («Pausa…»).
 * No escribe nada en registros.
 */
internal class ReproductorPcm(contexto: Context, private val sonido: OyenteSonido? = null) : ReproductorAudio {
    private val principal = Handler(Looper.getMainLooper())
    private val gestor = contexto.getSystemService(AudioManager::class.java)
    private val atributos = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    @Volatile private var sesion = 0L
    private var actual: Pista? = null
    private var alFin: ((String) -> Unit)? = null
    private val foco = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(atributos)
        .setOnAudioFocusChangeListener { cambio ->
            if (cambio == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) return@setOnAudioFocusChangeListener
            if (cambio < 0) {
                val esta = sesion
                principal.post { terminar(esta, FinLectura.pausa) }
            }
        }.build()

    /** Una pista y su hilo de escritura; se suelta una sola vez, cuando ya nadie escribe en ella. */
    private class Pista(val pista: AudioTrack) {
        private val cerrojo = Any()
        private var escribiendo = true
        private var detenida = false

        fun detener() = synchronized(cerrojo) {
            if (detenida) return
            detenida = true
            try {
                pista.pause()
                pista.flush()
                pista.stop()
            } catch (_: IllegalStateException) {
            }
            if (!escribiendo) pista.release()
        }

        fun terminoDeEscribir() = synchronized(cerrojo) {
            escribiendo = false
            if (detenida) pista.release()
        }
    }

    override fun reproducir(audio: AudioVoz, alFin: (String) -> Unit): ReproductorAudio.Inicio {
        parar()
        if (gestor.mode != AudioManager.MODE_NORMAL) return ReproductorAudio.Inicio.OCUPADO
        val canal = when (audio.canales) {
            1 -> AudioFormat.CHANNEL_OUT_MONO
            2 -> AudioFormat.CHANNEL_OUT_STEREO
            else -> return ReproductorAudio.Inicio.NO_SOPORTADO
        }
        val bytesPorCuadro = 2 * audio.canales
        val cuadros = audio.pcm.size / bytesPorCuadro
        if (cuadros <= 0) return ReproductorAudio.Inicio.NO_SOPORTADO
        val minimo = AudioTrack.getMinBufferSize(audio.frecuencia, canal, AudioFormat.ENCODING_PCM_16BIT)
        if (minimo <= 0) return ReproductorAudio.Inicio.NO_SOPORTADO
        val pista = try {
            AudioTrack.Builder()
                .setAudioAttributes(atributos)
                .setAudioFormat(
                    AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(audio.frecuencia).setChannelMask(canal).build(),
                )
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(minimo * 4)
                .build()
        } catch (_: IllegalArgumentException) {
            return ReproductorAudio.Inicio.NO_SOPORTADO
        } catch (_: UnsupportedOperationException) {
            return ReproductorAudio.Inicio.NO_SOPORTADO
        }
        if (pista.state != AudioTrack.STATE_INITIALIZED) {
            pista.release()
            return ReproductorAudio.Inicio.NO_SOPORTADO
        }
        if (gestor.requestAudioFocus(foco) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            pista.release()
            return ReproductorAudio.Inicio.OCUPADO
        }
        val esta = ++sesion
        val envoltura = Pista(pista)
        actual = envoltura
        this.alFin = alFin
        pista.setNotificationMarkerPosition(cuadros)
        pista.setPlaybackPositionUpdateListener(object : AudioTrack.OnPlaybackPositionUpdateListener {
            override fun onMarkerReached(track: AudioTrack?) = terminar(esta, FinLectura.terminada)
            override fun onPeriodicNotification(track: AudioTrack?) = Unit
        }, principal)
        try {
            pista.play()
        } catch (_: IllegalStateException) {
            soltar()
            // v0.2.6: el hilo de escritura no llegó a empezar; se libera la pista aquí (si no, quedaría tomada).
            envoltura.terminoDeEscribir()
            return ReproductorAudio.Inicio.NO_SOPORTADO
        }
        // Por si el marcador no llega (algunos teléfonos): al pasar la duración y 2 s más, se termina igual.
        val duracionMs = cuadros * 1000L / audio.frecuencia
        principal.postDelayed({ terminar(esta, FinLectura.terminada) }, duracionMs + 2_000L)
        val datos = audio.pcm
        Thread({
            if (sonido != null && sesion == esta) {
                sonido.empieza(audio.frecuencia, AudioFormat.ENCODING_PCM_16BIT, audio.canales)
                sonido.suena()
                sonido.audio(datos)
            }
            var posicion = 0
            var fallo = false
            while (posicion < datos.size && sesion == esta) {
                val escrito = pista.write(datos, posicion, minOf(8 * 1024, datos.size - posicion))
                if (escrito < 0) {
                    fallo = sesion == esta
                    break
                }
                if (escrito == 0 && sesion != esta) break
                posicion += escrito
            }
            envoltura.terminoDeEscribir()
            if (fallo) principal.post { terminar(esta, Interfaz.t("Lectura interrumpida", "Reading interrupted")) }
        }, "titans-voz-mejorada").apply { isDaemon = true }.start()
        return ReproductorAudio.Inicio.SUENA
    }

    /** Acabó solo: suelta todo y avisa una vez. */
    private fun terminar(esta: Long, ultimo: String) {
        if (esta != sesion || actual == null) return
        val aviso = alFin
        soltar()
        aviso?.invoke(ultimo)
    }

    private fun soltar() {
        sesion++
        sonido?.calla()
        actual?.detener()
        actual = null
        alFin = null
        principal.removeCallbacksAndMessages(null)
        gestor.abandonAudioFocusRequest(foco)
    }

    override fun parar() {
        if (actual == null) return
        soltar()
    }
}
