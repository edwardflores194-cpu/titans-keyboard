package com.titanskeyboard.app

import android.content.res.AssetManager
import com.titanskeyboard.keyboard.DeteccionIdiomaVoz
import com.titanskeyboard.keyboard.Idioma
import java.util.concurrent.TimeUnit

/** 1.4.0 · Quien dice el idioma de un pedazo de voz: `[español, inglés]` o null. */
internal interface DetectorVoz : AutoCloseable {
    fun probabilidades(muestras: FloatArray): FloatArray?
}

/** Whisper base (ya dentro de la APK) solo para detectar el idioma. Se abre aparte y se libera al decidir. */
internal class DetectorWhisper(assets: AssetManager) : DetectorVoz {
    private val handle = WhisperNativo.abrir(assets).also { check(it != 0L) }
    override fun probabilidades(muestras: FloatArray): FloatArray? = WhisperNativo.idioma(handle, muestras)
    override fun close() = WhisperNativo.liberar(handle)
}

/**
 * 1.4.0 · Canary con detección de idioma. El detector empieza a cargarse en su propio hilo al abrir (mientras la
 * persona empieza a hablar). En el primer tramo: se le pasan hasta 2 s de voz, decide ([DeteccionIdiomaVoz.decidir]),
 * se libera, y Canary cambia su pista de idioma si hace falta. Los demás tramos siguen con ese idioma.
 *
 * Todo pasa en el teléfono; las muestras se borran con ceros al terminar y nada se guarda ni se registra.
 */
internal class CanaryDetectando(
    private val canary: MotorSegmentos,
    /** Cambia la pista de idioma de Canary («es» o «en»). */
    private val fijarIdioma: (String) -> Unit,
    abrirDetector: () -> DetectorVoz,
    private val respaldo: Idioma,
    private val alDecidir: (Idioma) -> Unit,
    /** Plazo para que el detector termine de cargar antes del primer tramo. */
    private val esperaMs: Long = ESPERA_MS,
) : MotorSegmentos {
    private val bloqueo = Object()
    private var detector: DetectorVoz? = null
    private var cargado = false
    private var cerrado = false
    private var decidido = false

    init {
        Thread({
            val abierto = try { abrirDetector() } catch (_: Throwable) { null }
            synchronized(bloqueo) {
                // Si ya no hace falta (se cerró o ya se decidió sin él), se libera aquí mismo.
                if (cerrado) cerrarSeguro(abierto) else detector = abierto
                cargado = true
                bloqueo.notifyAll()
            }
        }, "titans-idioma").apply { isDaemon = true }.start()
    }

    override fun transcribir(muestras: FloatArray): String {
        if (!decidido) {
            decidido = true
            var idioma = detectar(muestras)
            // 1.4.0: si Canary no acepta el cambio de idioma, se sigue con el del teclado.
            if (idioma != respaldo) {
                try { fijarIdioma(DeteccionIdiomaVoz.codigo(idioma)) } catch (_: Throwable) { idioma = respaldo }
            }
            alDecidir(idioma)
        }
        return canary.transcribir(muestras)
    }

    private fun detectar(muestras: FloatArray): Idioma {
        val ventana = DeteccionIdiomaVoz.ventana(muestras)
        val propio = tomarDetector(if (ventana == null) 0L else esperaMs)
        return try {
            if (ventana == null || propio == null) respaldo
            else DeteccionIdiomaVoz.decidir(propio.probabilidades(ventana), respaldo)
        } catch (_: Throwable) {
            respaldo
        } finally {
            ventana?.fill(0f)
            cerrarSeguro(propio)
        }
    }

    /** Espera la carga hasta [plazo] ms y se queda con el detector; a partir de aquí nadie más lo usa. */
    private fun tomarDetector(plazo: Long): DetectorVoz? = synchronized(bloqueo) {
        val hasta = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(plazo)
        while (!cargado && !cerrado) {
            val falta = TimeUnit.NANOSECONDS.toMillis(hasta - System.nanoTime())
            if (falta <= 0) break
            bloqueo.wait(falta)
        }
        val tomado = detector
        detector = null
        cerrado = true // un detector que llegue tarde se libera solo
        tomado
    }

    override fun cancelar() = canary.cancelar()

    override fun close() {
        try {
            val pendiente = synchronized(bloqueo) {
                cerrado = true
                detector.also { detector = null }
            }
            cerrarSeguro(pendiente)
        } finally {
            canary.close()
        }
    }

    private fun cerrarSeguro(cual: DetectorVoz?) {
        try { cual?.close() } catch (_: Throwable) { }
    }

    companion object { const val ESPERA_MS = 4_000L }
}
