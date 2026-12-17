package com.titanskeyboard.app

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Debug
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import com.titanskeyboard.keyboard.MotorLocal
import com.titanskeyboard.keyboard.ResultadoPcm
import com.titanskeyboard.keyboard.VoskDictado
import java.text.Normalizer
import java.util.Locale
import org.json.JSONObject

internal data class MedicionVoz(
    val motor: MotorLocal, val idioma: String, val transcripcion: String,
    val cargaMs: Long, val primerParcialMs: Long?, val primerConfirmadoMs: Long?,
    val confirmacionAlCerrar: Boolean?, val cierreMs: Long, val tiempoMs: Long, val cpuMs: Long,
    val pssKiB: Long, val temperaturaInicial: Int?, val temperaturaFinal: Int?, val estadoTermico: Int,
    val wer: Double?,
) {
    /** La exportación nunca incluye audio, hipótesis ni la frase de referencia. */
    fun metricas() = JSONObject().apply {
        put("motor", motor.name)
        put("idioma", idioma)
        put("carga_ms", cargaMs)
        put("primer_parcial_ms", primerParcialMs ?: JSONObject.NULL)
        put("primer_confirmado_ms", primerConfirmadoMs ?: JSONObject.NULL)
        put("primer_confirmado_al_cerrar", confirmacionAlCerrar ?: JSONObject.NULL)
        put("cierre_ms", cierreMs)
        put("tiempo_reproduccion_y_cierre_ms", tiempoMs)
        put("cpu_proceso_ms", cpuMs)
        put("pss_maximo_muestreado_kib", pssKiB)
        put("bateria_inicio_decimas_c", temperaturaInicial ?: JSONObject.NULL)
        put("bateria_final_decimas_c", temperaturaFinal ?: JSONObject.NULL)
        put("estado_termico_final", estadoTermico)
        put("wer", wer ?: JSONObject.NULL)
        put("texto_detectado", transcripcion.isNotBlank())
    }
}

private val palabra = Regex("""[\p{L}\p{N}]+(?:'[\p{L}\p{N}]+)*""")

/** Distancia de edición por palabra, manteniendo los acentos y sin penalizar signos ni mayúsculas. */
internal fun errorPorPalabra(referencia: String, texto: String): Double? {
    fun tokens(frase: String): List<String> {
        val normalizado = Normalizer.normalize(frase.lowercase(Locale.ROOT).replace('’', '\''), Normalizer.Form.NFC)
        return palabra.findAll(normalizado).map { it.value }.toList()
    }
    val esperadas = tokens(referencia)
    if (esperadas.isEmpty()) return null
    val obtenidas = tokens(texto)
    val coste = IntArray(obtenidas.size + 1) { it }
    for ((i, esperada) in esperadas.withIndex()) {
        var diagonal = coste[0]
        coste[0] = i + 1
        for ((j, obtenida) in obtenidas.withIndex()) {
            val anterior = coste[j + 1]
            coste[j + 1] = minOf(
                anterior + 1, coste[j] + 1, diagonal + if (esperada == obtenida) 0 else 1,
            )
            diagonal = anterior
        }
    }
    return coste.last().toDouble() / esperadas.size
}

private fun temperatura(contexto: Context): Int? = contexto.registerReceiver(
    null, IntentFilter(Intent.ACTION_BATTERY_CHANGED),
)?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)?.takeUnless { it == Int.MIN_VALUE }

/** Reproduce bloques de 100 ms en tiempo real. La misma muestra se usa sin normalización adicional. */
internal fun medirVoz(
    app: MotoresAplicacion, motor: MotorLocal, idioma: String, pcm: ShortArray, referencia: String,
    vigente: () -> Boolean,
): MedicionVoz {
    app.esperarCierre()
    check(vigente())
    val inicial = temperatura(app)
    val idiomaReal = when (motor) {
        MotorLocal.NEMOTRON -> "auto"
        MotorLocal.VOSK -> "es"
        else -> idioma
    }
    val antes = SystemClock.elapsedRealtime()
    val reconocedor = if (motor == MotorLocal.VOSK) VoskDictado.abrir(app) else app.abrir(motor, idiomaReal)
    return reconocedor.use {
        val carga = SystemClock.elapsedRealtime() - antes
        var pss = Debug.getPss()
        val cpu = Process.getElapsedCpuTime()
        val inicio = SystemClock.elapsedRealtime()
        var parcial: Long? = null
        var confirmado: Long? = null
        var confirmadoAlFinalizar: Boolean? = null
        var cerrando = false
        val texto = StringBuilder()
        fun resultado(salida: ResultadoPcm) {
            val valor = salida.texto.trim()
            if (valor.isEmpty()) return
            val demora = SystemClock.elapsedRealtime() - inicio
            if (salida.confirmado) {
                if (confirmado == null) {
                    confirmado = demora
                    confirmadoAlFinalizar = cerrando
                }
                if (texto.isNotEmpty()) texto.append(' ')
                texto.append(valor)
            } else if (parcial == null && !cerrando && valor != ReconocedorSegmentado.EN_CURSO) {
                // El «…» de un tramo en curso no es texto parcial: no cuenta en la métrica.
                parcial = demora
            }
        }
        val bloque = ShortArray(1600)
        var posicion = 0
        try {
            while (posicion < pcm.size) {
                check(vigente())
                val tamano = minOf(bloque.size, pcm.size - posicion)
                pcm.copyInto(bloque, 0, posicion, posicion + tamano)
                posicion += tamano
                val espera = inicio + posicion * 1000L / FRECUENCIA_LAB - SystemClock.elapsedRealtime()
                if (espera > 0) Thread.sleep(espera)
                check(vigente())
                reconocedor.aceptar(bloque, tamano).forEach(::resultado)
                if (posicion % (2 * FRECUENCIA_LAB) == 0) pss = maxOf(pss, Debug.getPss())
            }
        } finally {
            bloque.fill(0)
        }
        cerrando = true
        val detenido = SystemClock.elapsedRealtime()
        reconocedor.finalizar(vigente, ::resultado)
        check(vigente())
        val fin = SystemClock.elapsedRealtime()
        val cpuUsada = Process.getElapsedCpuTime() - cpu
        val transcripcion = texto.toString()
        MedicionVoz(
            motor, idiomaReal, transcripcion, carga, parcial, confirmado, confirmadoAlFinalizar,
            fin - detenido, fin - inicio, cpuUsada, maxOf(pss, Debug.getPss()), inicial, temperatura(app),
            app.getSystemService(PowerManager::class.java).currentThermalStatus,
            errorPorPalabra(referencia, transcripcion),
        )
    }
}
