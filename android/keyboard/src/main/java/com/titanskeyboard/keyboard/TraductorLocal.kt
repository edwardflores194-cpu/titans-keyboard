package com.titanskeyboard.keyboard

import android.content.Context
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.view.translation.TranslationCapability
import android.view.translation.TranslationContext
import android.view.translation.TranslationManager
import android.view.translation.TranslationRequest
import android.view.translation.TranslationRequestValue
import android.view.translation.TranslationResponse
import android.view.translation.TranslationResponseValue
import android.view.translation.TranslationSpec
import android.view.translation.Translator
import java.util.concurrent.Executors

/** Llamar desde el hilo principal y cancelar al cerrar el panel o cambiar de editor. */
interface ProveedorTraduccion {
    fun traducir(
        texto: String,
        origen: Idioma,
        permitirAndroid: Boolean = false,
        alTerminar: (ResultadoTraduccion) -> Unit,
    )

    fun cancelar()
}

class TraductorLocal(contexto: Context) : ProveedorTraduccion {
    private val app = contexto.applicationContext
    private val principal = Handler(Looper.getMainLooper())
    private var actual: Solicitud? = null

    override fun traducir(
        texto: String,
        origen: Idioma,
        permitirAndroid: Boolean,
        alTerminar: (ResultadoTraduccion) -> Unit,
    ) {
        cancelar()
        if (texto.isBlank() || texto.length > 4_000) {
            alTerminar(ResultadoTraduccion(null, Interfaz.t("Elige entre 1 y 4.000 caracteres.", "Choose between 1 and 4,000 characters.")))
            return
        }
        val pedido = Solicitud(texto, origen, alTerminar)
        actual = pedido
        if (permitirAndroid) pedido.consultarAndroid() else pedido.usarDiccionario()
    }

    override fun cancelar() {
        val anterior = actual
        actual = null
        anterior?.liberar()
    }

    private inner class Solicitud(
        private val texto: String,
        private val origen: Idioma,
        private val devolver: (ResultadoTraduccion) -> Unit,
    ) {
        private val senal = CancellationSignal()
        private var traductor: Translator? = null
        private val plazo = Runnable { usarDiccionario() }
        private var usaDiccionario = false

        fun consultarAndroid() {
            val servicio = app.getSystemService(TranslationManager::class.java) ?: return usarDiccionario()
            principal.postDelayed(plazo, 6_000L)
            // La consulta de capacidades puede esperar a un servicio del fabricante.
            consulta.execute {
                val par = try {
                    servicio.getOnDeviceTranslationCapabilities(
                        TranslationSpec.DATA_FORMAT_TEXT, TranslationSpec.DATA_FORMAT_TEXT,
                    ).firstOrNull { capacidad ->
                        capacidad.state == TranslationCapability.STATE_ON_DEVICE &&
                            capacidad.sourceSpec.locale.language == (if (origen == Idioma.ES) "es" else "en") &&
                            capacidad.targetSpec.locale.language == (if (origen == Idioma.ES) "en" else "es")
                    }
                } catch (_: RuntimeException) { null }
                principal.post {
                    if (actual !== this || usaDiccionario) return@post
                    if (par == null) usarDiccionario() else abrir(servicio, par)
                }
            }
        }

        private fun abrir(servicio: TranslationManager, par: TranslationCapability) {
            try {
                val opciones = TranslationContext.Builder(par.sourceSpec, par.targetSpec).build()
                servicio.createOnDeviceTranslator(opciones, app.mainExecutor) { motor ->
                    if (actual !== this || usaDiccionario) {
                        if (motor != null) cerrar(motor)
                    } else if (motor == null) {
                        usarDiccionario()
                    } else {
                        traductor = motor
                        procesar(motor)
                    }
                }
            } catch (_: RuntimeException) {
                usarDiccionario()
            }
        }

        private fun procesar(motor: Translator) {
            try {
                val solicitud = TranslationRequest.Builder()
                    .setTranslationRequestValues(listOf(TranslationRequestValue.forText(texto)))
                    .setFlags(TranslationRequest.FLAG_TRANSLATION_RESULT)
                    .build()
                motor.translate(solicitud, senal, app.mainExecutor) { respuesta ->
                    if (actual !== this || usaDiccionario || !respuesta.isFinalResponse) return@translate
                    val valor = respuesta.translationResponseValues[0]
                    val resultado = valor?.text?.toString()
                    if (respuesta.translationStatus != TranslationResponse.TRANSLATION_STATUS_SUCCESS ||
                        valor?.statusCode != TranslationResponseValue.STATUS_SUCCESS ||
                        resultado.isNullOrBlank() || !conservaDatos(texto, resultado)
                    ) {
                        usarDiccionario()
                    } else {
                        terminar(ResultadoTraduccion(resultado, Interfaz.t("Traducción local de Android · Revisa los nombres.", "Android on-device translation · Check the names.")))
                    }
                }
            } catch (_: RuntimeException) {
                usarDiccionario()
            }
        }

        fun usarDiccionario() {
            if (actual !== this || usaDiccionario) return
            usaDiccionario = true
            liberar()
            diccionario.execute {
                val resultado = FrasesBilingues.traducir(texto, origen)
                principal.post { terminar(resultado) }
            }
        }

        private fun terminar(resultado: ResultadoTraduccion) {
            if (actual !== this) return
            cancelar()
            devolver(resultado)
        }

        fun liberar() {
            principal.removeCallbacks(plazo)
            try { senal.cancel() } catch (_: RuntimeException) { }
            traductor?.let { cerrar(it) }
            traductor = null
        }

        private fun cerrar(motor: Translator) {
            try { motor.destroy() } catch (_: RuntimeException) { }
        }
    }

    companion object {
        private val consulta = Executors.newSingleThreadExecutor()
        private val diccionario = Executors.newSingleThreadExecutor()
        private val dato = Regex("""(?:https?://|www\.)\S+|[\w.+-]+@[\w.-]+|[+-]?\d+(?:[.,:/-]\d+)*""")

        internal fun conservaDatos(original: String, traducido: String): Boolean {
            fun datos(valor: String) = dato.findAll(valor).map { it.value }.toList()
            return datos(original) == datos(traducido)
        }
    }
}
