package com.titanskeyboard.app

import android.Manifest
import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import java.io.DataInputStream
import java.io.InputStream

internal const val FRECUENCIA_LAB = 16000
internal const val LIMITE_LAB = 90 * FRECUENCIA_LAB

/** WAV PCM16, mono, 16 kHz. Omite metadatos sin reservar memoria según tamaños sin validar. */
internal fun leerWavLaboratorio(origen: InputStream): ShortArray {
    val entrada = DataInputStream(origen.buffered())
    fun leer32() = Integer.reverseBytes(entrada.readInt())
    fun leer16() = java.lang.Short.reverseBytes(entrada.readShort()).toInt() and 0xffff
    fun marca() = ByteArray(4).also { entrada.readFully(it) }.toString(Charsets.US_ASCII)
    require(marca() == "RIFF")
    var restantes = leer32() - 4
    require(restantes in 36..(LIMITE_LAB * 2 + 1024 * 1024))
    require(marca() == "WAVE")
    var formato = false
    while (restantes >= 8) {
        val nombre = marca()
        val tamano = leer32()
        require(tamano in 0..(restantes - 8))
        var omitir = tamano + (tamano and 1)
        restantes -= 8 + omitir
        require(restantes >= 0)
        when (nombre) {
            "fmt " -> {
                require(tamano >= 16 && leer16() == 1 && leer16() == 1 && leer32() == FRECUENCIA_LAB)
                require(leer32() == 2 * FRECUENCIA_LAB && leer16() == 2 && leer16() == 16)
                formato = true
                omitir -= 16
            }
            "data" -> {
                require(formato && tamano in 2..(LIMITE_LAB * 2) && tamano % 2 == 0)
                return ShortArray(tamano / 2) { leer16().toShort() }
            }
        }
        while (omitir > 0) {
            val salto = entrada.skipBytes(omitir)
            require(salto > 0)
            omitir -= salto
        }
    }
    error("Falta el audio")
}

internal fun grabarMuestra(contexto: Context, detenido: () -> Boolean, progreso: (Int) -> Unit): ShortArray {
    val audio = contexto.getSystemService(AudioManager::class.java)
    val bloqueo = contexto.getSystemService(KeyguardManager::class.java)
    val canal = AudioFormat.CHANNEL_IN_MONO
    val codificacion = AudioFormat.ENCODING_PCM_16BIT
    val minimo = AudioRecord.getMinBufferSize(FRECUENCIA_LAB, canal, codificacion)
    check(minimo > 0)
    if (contexto.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
        throw SecurityException()
    }
    check(!bloqueo.isDeviceLocked && audio.mode == AudioManager.MODE_NORMAL)
    val grabador = AudioRecord(
        MediaRecorder.AudioSource.VOICE_RECOGNITION, FRECUENCIA_LAB, canal, codificacion,
        maxOf(minimo, FRECUENCIA_LAB / 2),
    )
    val pcm = ShortArray(LIMITE_LAB)
    var total = 0
    try {
        check(grabador.state == AudioRecord.STATE_INITIALIZED)
        grabador.startRecording()
        var ruta: Int? = null
        var progresoAnterior = -1
        val inicio = SystemClock.elapsedRealtime()
        var ultimaMuestra = inicio
        while (total < pcm.size && !detenido()) {
            val ahora = SystemClock.elapsedRealtime()
            check(!bloqueo.isDeviceLocked && audio.mode == AudioManager.MODE_NORMAL)
            check(!audio.isMicrophoneMute && grabador.activeRecordingConfiguration?.isClientSilenced != true)
            check(grabador.recordingState == AudioRecord.RECORDSTATE_RECORDING)
            if (ruta == null) ruta = grabador.routedDevice?.id
            if (ruta == null) check(ahora - inicio < 1500) else check(grabador.routedDevice?.id == ruta)
            val leidas = grabador.read(pcm, total, minOf(1600, pcm.size - total), AudioRecord.READ_NON_BLOCKING)
            check(leidas >= 0 && ahora - ultimaMuestra < 2000)
            if (leidas == 0) {
                Thread.sleep(20)
                continue
            }
            ultimaMuestra = ahora
            total += leidas
            if (progresoAnterior != total / FRECUENCIA_LAB) {
                progresoAnterior = total / FRECUENCIA_LAB
                progreso(progresoAnterior)
            }
        }
        check(total > 0 && !bloqueo.isDeviceLocked && grabador.activeRecordingConfiguration?.isClientSilenced != true)
        return pcm.copyOf(total)
    } finally {
        pcm.fill(0)
        try {
            if (grabador.recordingState == AudioRecord.RECORDSTATE_RECORDING) grabador.stop()
        } finally {
            grabador.release()
        }
    }
}
