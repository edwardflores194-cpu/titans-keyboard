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
import kotlin.math.sqrt

internal interface EventosDictado {
    fun inicio(desde: Long)
    fun parcial(texto: String)
    fun confirmar(segmento: SegmentoDictado)
    fun nivel(amplitud: Float)
    fun ruta(bluetooth: Boolean) {}
    /** 1.3.0 · El número de la grabación (el oído vivo lo usa para saber si Android silenció la SUYA). */
    fun sesionAudio(id: Int) {}
}

internal class CapturaDictado(private val contexto: Context) {
    private val audio = contexto.getSystemService(AudioManager::class.java)
    private val bloqueo = contexto.getSystemService(KeyguardManager::class.java)

    @SuppressLint("MissingPermission")
    fun capturar(
        control: ControlDictado,
        permisoAudio: () -> Boolean,
        eventos: EventosDictado,
        abrir: () -> ReconocedorPcm,
    ): Boolean {
        if (!vigente() || !permisoAudio() || control.actual != OrdenDictado.CAPTURAR) return false
        return abrir().use { reconocedor ->
            fun permitido() = vigente() && permisoAudio() && control.actual != OrdenDictado.CANCELAR
            if (!permitido() || control.actual != OrdenDictado.CAPTURAR) return false
            var siguiente = 0
            var ultimoParcial = ""
            fun emitir(resultado: ResultadoPcm) {
                if (!permitido()) return
                val texto = resultado.texto.trim()
                if (resultado.confirmado && texto.isNotEmpty()) {
                    eventos.confirmar(SegmentoDictado(siguiente++, texto))
                    ultimoParcial = ""
                } else {
                    val parcial = if (resultado.confirmado) "" else texto
                    if (control.actual == OrdenDictado.CAPTURAR && parcial != ultimoParcial) {
                        ultimoParcial = parcial
                        eventos.parcial(parcial)
                    }
                }
            }
            if (!grabar(control, ::permitido, eventos, reconocedor, ::emitir)) return false
            if (!permitido() || control.actual != OrdenDictado.FINALIZAR) return false
            reconocedor.finalizar({ permitido() && control.actual == OrdenDictado.FINALIZAR }, ::emitir)
            permitido() && control.actual == OrdenDictado.FINALIZAR
        }
    }

    @SuppressLint("MissingPermission")
    private fun grabar(
        control: ControlDictado, permitido: () -> Boolean, eventos: EventosDictado,
        reconocedor: ReconocedorPcm, emitir: (ResultadoPcm) -> Unit,
    ): Boolean {
        val minimo = AudioRecord.getMinBufferSize(MUESTRAS, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minimo <= 0) return false
        val bytesBufer = maxOf(minimo, MUESTRAS / 2)
        val grabador = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, MUESTRAS, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, bytesBufer,
        )
        // Muestras de 16 bits: lo más que puede quedar guardado en el grabador al detener.
        val capacidad = bytesBufer / 2
        val buffer = ShortArray(MUESTRAS / 10)
        var supresor: NoiseSuppressor? = null
        var observador: AudioRouting.OnRoutingChangedListener? = null
        try {
            if (grabador.state != AudioRecord.STATE_INITIALIZED || !permitido() ||
                control.actual != OrdenDictado.CAPTURAR) return false
            val preferencias = contexto.getSharedPreferences("titans_keyboard", Context.MODE_PRIVATE)
            val soloBluetooth = preferencias.getBoolean("bluetooth", false)
            val solicitado = if (soloBluetooth) {
                // Cuando hay varios audífonos, Android escoge la entrada. Nunca se fuerza una salida A2DP.
                val dispositivos = audio.getDevices(AudioManager.GET_DEVICES_INPUTS)
                    .filter { it.isSource && RutaDictado.esBluetooth(it.type) }
                if (dispositivos.isEmpty()) return false
                dispositivos.singleOrNull()?.let {
                    if (!grabador.setPreferredDevice(it)) return false
                    it.id
                }
            } else null
            if (preferencias.getBoolean("ruido", false)) supresor = reducirRuido(grabador)
            if (!permitido() || control.actual != OrdenDictado.CAPTURAR) return false
            grabador.startRecording()
            if (grabador.recordingState != AudioRecord.RECORDSTATE_RECORDING) return false
            val inicio = SystemClock.elapsedRealtime()
            fun activo() = permitido() &&
                grabador.recordingState == AudioRecord.RECORDSTATE_RECORDING &&
                grabador.activeRecordingConfiguration?.isClientSilenced != true

            // No se procesa audio antes de confirmar la ruta real, incluso si se aceptó la preferencia.
            var entrada = grabador.routedDevice
            while (entrada == null) {
                if (!activo() || control.actual != OrdenDictado.CAPTURAR ||
                    SystemClock.elapsedRealtime() - inicio > 1_500) return false
                Thread.sleep(20)
                entrada = grabador.routedDevice
            }
            val ruta = RutaDictado(entrada.id, entrada.type)
            if (!ruta.acepta(soloBluetooth, solicitado)) return false
            val perdida = AtomicBoolean()
            val listener = AudioRouting.OnRoutingChangedListener { audioEnCurso ->
                // El aviso puede estar en la cola principal cuando el hilo de captura ya liberó la sesión.
                val dispositivo = try { audioEnCurso.routedDevice } catch (_: IllegalStateException) { null }
                if (!ruta.sigue(dispositivo?.id, dispositivo?.type)) perdida.set(true)
            }
            grabador.addOnRoutingChangedListener(listener, Handler(Looper.getMainLooper()))
            observador = listener
            fun grabadorVigente(): Boolean {
                if (!activo() || perdida.get()) return false
                val dispositivo = grabador.routedDevice
                return ruta.sigue(dispositivo?.id, dispositivo?.type)
            }
            if (!grabadorVigente() || control.actual != OrdenDictado.CAPTURAR) return false
            eventos.inicio(inicio)
            eventos.ruta(ruta.bluetooth)
            eventos.sesionAudio(grabador.audioSessionId)
            var ultimoNivel = inicio
            while (control.actual == OrdenDictado.CAPTURAR) {
                if (!grabadorVigente()) return false
                val ahora = SystemClock.elapsedRealtime()
                val cantidad = grabador.read(buffer, 0, buffer.size, AudioRecord.READ_NON_BLOCKING)
                if (cantidad < 0) return false
                if (cantidad == 0) {
                    if (control.actual == OrdenDictado.CAPTURAR) Thread.sleep(20)
                    continue
                }
                if (!grabadorVigente()) return false
                if (ahora - ultimoNivel >= 90) {
                    ultimoNivel = ahora
                    eventos.nivel(nivelPcm(buffer, cantidad))
                }
                val resultados = reconocedor.aceptar(buffer, cantidad)
                if (!grabadorVigente()) return false
                resultados.forEach(emitir)
            }
            if (!grabadorVigente() || control.actual != OrdenDictado.FINALIZAR) return false
            // M-2 (v0.2.1, ajustado tras la revisión R-3): el búfer del grabador guarda
            // maxOf(mínimo de Android, 8000 bytes) = 4000 muestras o más (≈ 0,25 s). Primero se copia
            // de golpe lo que había al tocar «Detener» (lecturas sin espera, sin transcribir en medio),
            // así no entra audio dicho después; luego se transcribe. Se libera igual en el finally.
            val cola = ShortArray(capacidad)
            try {
                val leidas = DrenadoAudio.recoger(capacidad) { desde, maximo ->
                    if (!grabadorVigente() || control.actual != OrdenDictado.FINALIZAR) -1
                    else grabador.read(cola, desde, minOf(maximo, buffer.size), AudioRecord.READ_NON_BLOCKING)
                }
                if (leidas < 0) return false
                var posicion = 0
                while (posicion < leidas) {
                    val cantidad = minOf(buffer.size, leidas - posicion)
                    System.arraycopy(cola, posicion, buffer, 0, cantidad)
                    val resultados = reconocedor.aceptar(buffer, cantidad)
                    if (!grabadorVigente() || control.actual != OrdenDictado.FINALIZAR) return false
                    resultados.forEach(emitir)
                    posicion += cantidad
                }
                return true
            } finally {
                cola.fill(0)
            }
        } finally {
            buffer.fill(0)
            observador?.let { runCatching { grabador.removeOnRoutingChangedListener(it) } }
            runCatching { supresor?.release() }
            try { if (grabador.recordingState == AudioRecord.RECORDSTATE_RECORDING) grabador.stop() }
            finally { grabador.release() }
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

    private fun nivelPcm(buffer: ShortArray, muestras: Int): Float {
        var energia = 0.0
        var cantidad = 0
        for (i in 0 until muestras step 4) {
            val muestra = buffer[i] / 32768.0
            energia += muestra * muestra
            cantidad++
        }
        return (sqrt(energia / cantidad) * 7).toFloat().coerceIn(0f, 1f)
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
