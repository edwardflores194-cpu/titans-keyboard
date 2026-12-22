package com.titanskeyboard.keyboard

import android.Manifest
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRouting
import android.media.MediaRecorder
import android.media.audiofx.NoiseSuppressor
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.atomic.AtomicBoolean

internal interface EventosDictado {
    fun inicio(desde: Long)
    fun parcial(texto: String)
    fun confirmar(segmento: SegmentoDictado)
    fun nivel(amplitud: Float)
    fun ruta(bluetooth: Boolean) {}
    /** 1.4.0 · Ya se graba, pero el motor sigue cargando tras unos segundos (true); cuando abre, false. */
    fun motorCargando(cargando: Boolean) {}
    /** 1.3.0 · El número de la grabación (el oído vivo lo usa para saber si Android silenció la SUYA). */
    fun sesionAudio(id: Int) {}
}

internal class CapturaDictado(private val contexto: Context) {
    private val audio = contexto.getSystemService(AudioManager::class.java)
    private val bloqueo = contexto.getSystemService(KeyguardManager::class.java)

    /**
     * 1.4.0: el micrófono se abre primero y el motor carga en paralelo ([CapturaEnParalelo]); antes se cargaba el motor
     * (2 o 3 s) y solo después se grababa, y se perdían las primeras palabras.
     */
    fun capturar(
        control: ControlDictado,
        permisoAudio: () -> Boolean,
        eventos: EventosDictado,
        abrir: () -> ReconocedorPcm,
    ): Boolean {
        fun permitido() = vigente() && permisoAudio() && control.actual != OrdenDictado.CANCELAR
        return CapturaEnParalelo(SystemClock::elapsedRealtime)
            .capturar(control, ::permitido, eventos, { abrirMicrofono(control, ::permitido) }, abrir)
    }

    /** Abre el micrófono, graba y confirma su ruta real. null si algo no se permite (queda todo cerrado). */
    @SuppressLint("MissingPermission")
    private fun abrirMicrofono(control: ControlDictado, permitido: () -> Boolean): MicrofonoPcm? {
        val minimo = AudioRecord.getMinBufferSize(MUESTRAS, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minimo <= 0) return null
        // 1.4.0: 1 s (antes 0,25 s): cargar el motor ocupa el procesador y el hilo de captura puede atrasarse.
        val bytesBufer = maxOf(minimo, MUESTRAS * 2)
        val grabador = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, MUESTRAS, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, bytesBufer,
        )
        var supresor: NoiseSuppressor? = null
        var observador: AudioRouting.OnRoutingChangedListener? = null
        fun cerrar() {
            observador?.let { runCatching { grabador.removeOnRoutingChangedListener(it) } }
            runCatching { supresor?.release() }
            try { if (grabador.recordingState == AudioRecord.RECORDSTATE_RECORDING) grabador.stop() }
            finally { grabador.release() }
        }
        var entregado = false
        try {
            if (grabador.state != AudioRecord.STATE_INITIALIZED || !permitido() ||
                control.actual != OrdenDictado.CAPTURAR) return null
            val preferencias = contexto.getSharedPreferences("titans_keyboard", Context.MODE_PRIVATE)
            val soloBluetooth = preferencias.getBoolean("bluetooth", false)
            val solicitado = if (soloBluetooth) {
                // Cuando hay varios audífonos, Android escoge la entrada. Nunca se fuerza una salida A2DP.
                val dispositivos = audio.getDevices(AudioManager.GET_DEVICES_INPUTS)
                    .filter { it.isSource && RutaDictado.esBluetooth(it.type) }
                if (dispositivos.isEmpty()) return null
                dispositivos.singleOrNull()?.let {
                    if (!grabador.setPreferredDevice(it)) return null
                    it.id
                }
            } else null
            if (preferencias.getBoolean("ruido", false)) supresor = reducirRuido(grabador)
            if (!permitido() || control.actual != OrdenDictado.CAPTURAR) return null
            grabador.startRecording()
            if (grabador.recordingState != AudioRecord.RECORDSTATE_RECORDING) return null
            val inicio = SystemClock.elapsedRealtime()
            fun activo() = permitido() &&
                grabador.recordingState == AudioRecord.RECORDSTATE_RECORDING &&
                grabador.activeRecordingConfiguration?.isClientSilenced != true

            // No se procesa audio antes de confirmar la ruta real, incluso si se aceptó la preferencia.
            var entrada = grabador.routedDevice
            while (entrada == null) {
                if (!activo() || control.actual != OrdenDictado.CAPTURAR ||
                    SystemClock.elapsedRealtime() - inicio > 1_500) return null
                Thread.sleep(20)
                entrada = grabador.routedDevice
            }
            val ruta = RutaDictado(entrada.id, entrada.type)
            if (!ruta.acepta(soloBluetooth, solicitado)) return null
            val perdida = AtomicBoolean()
            val listener = AudioRouting.OnRoutingChangedListener { audioEnCurso ->
                // El aviso puede estar en la cola principal cuando el hilo de captura ya liberó la sesión.
                val dispositivo = try { audioEnCurso.routedDevice } catch (_: IllegalStateException) { null }
                if (!ruta.sigue(dispositivo?.id, dispositivo?.type)) perdida.set(true)
            }
            grabador.addOnRoutingChangedListener(listener, Handler(Looper.getMainLooper()))
            observador = listener
            val microfono = object : MicrofonoPcm {
                override val inicio = inicio
                override val bluetooth = ruta.bluetooth
                override val sesionAudio = grabador.audioSessionId
                // Muestras de 16 bits: lo más que puede quedar guardado en el grabador al detener.
                override val capacidad = bytesBufer / 2
                override fun vigente(): Boolean {
                    if (!activo() || perdida.get()) return false
                    val dispositivo = grabador.routedDevice
                    return ruta.sigue(dispositivo?.id, dispositivo?.type)
                }
                override fun leer(destino: ShortArray, desde: Int, maximo: Int): Int =
                    grabador.read(destino, desde, maximo, AudioRecord.READ_NON_BLOCKING)
                override fun close() = cerrar()
            }
            entregado = true
            return microfono
        } finally {
            if (!entregado) cerrar()
        }
    }

    private fun reducirRuido(grabador: AudioRecord): NoiseSuppressor? {
        var efecto: NoiseSuppressor? = null
        return try {
            if (NoiseSuppressor.isAvailable()) {
                efecto = NoiseSuppressor.create(grabador.audioSessionId)
                efecto?.setEnabled(true)
            }
            efecto
        } catch (_: RuntimeException) {
            runCatching { efecto?.release() }
            null
        }
    }

    private fun vigente(): Boolean =
        contexto.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED &&
            !bloqueo.isDeviceLocked && audio.mode == AudioManager.MODE_NORMAL

    private companion object { const val MUESTRAS = 16000 }
}

/** Copia lo que quedó en el grabador al detener, sin transcribir en medio (M-2 y R-3). */
internal object DrenadoAudio {
    /**
     * [leer] recibe dónde seguir y cuántas muestras caben como máximo, y devuelve cuántas leyó
     * (0 = no queda nada, negativo = error o sesión inválida). Nunca lee más de [capacidad], que es
     * lo que cabe en el búfer del grabador. Devuelve el total leído, o -1 si hubo que cortar.
     */
    fun recoger(capacidad: Int, leer: (desde: Int, maximo: Int) -> Int): Int {
        var total = 0
        while (total < capacidad) {
            val cantidad = leer(total, capacidad - total)
            if (cantidad < 0) return -1
            if (cantidad == 0) return total
            total += minOf(cantidad, capacidad - total)
        }
        return total
    }
}
