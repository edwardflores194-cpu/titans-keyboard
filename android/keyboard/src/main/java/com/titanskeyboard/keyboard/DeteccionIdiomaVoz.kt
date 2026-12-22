package com.titanskeyboard.keyboard

import android.content.SharedPreferences

/**
 * 1.4.0 · «Detectar idioma al dictar». Al empezar a dictar, el primer tramo de voz (lo que dijiste antes de la
 * primera pausa, como mucho [SEGUNDOS] segundos) se le pasa al detector de idioma de Whisper, que ya viene dentro
 * de la APK (`ggml-base-q5_1.bin`, multilingüe). Con lo que diga, Canary transcribe en español o en inglés. Todo en
 * el teléfono: el audio nunca sale y nada se guarda.
 *
 * Aquí solo está la decisión, comprobable sin teléfono. Si el detector no está, falla o duda, gana el idioma del
 * teclado (el globo).
 */
object DeteccionIdiomaVoz {
    /** Clave de la preferencia (archivo «titans_keyboard»). */
    const val CLAVE = "detectar_idioma"

    /** Apagado de fábrica: es nuevo, carga Whisper además de Canary (más memoria y ~1 s más) y se ha probado poco. */
    const val DE_FABRICA = false

    /** Cuánto audio del primer tramo mira el detector. */
    const val SEGUNDOS = 2

    /** Menos de medio segundo de voz no alcanza para decidir. */
    const val MINIMO_MUESTRAS = 8_000

    private const val MUESTRAS_POR_SEGUNDO = 16_000

    /** Entre español e inglés, el ganador debe llevarse al menos este peso. */
    const val SEGURIDAD = 0.75f

    /**
     * Español más inglés deben sumar al menos esto entre todos los idiomas de Whisper. Si no (ruido, otro idioma),
     * no se decide nada.
     */
    const val PESO_MINIMO = 0.30f

    fun activa(preferencias: SharedPreferences): Boolean = preferencias.getBoolean(CLAVE, DE_FABRICA)

    /**
     * ¿Se detecta en este dictado? Solo si está encendido, la app trae el detector y el motor que se va a abrir es
     * Canary (Canary entiende los dos idiomas; Vosk solo español y Whisper ya tiene su propio modo).
     */
    fun aplica(encendida: Boolean, hayDetector: Boolean, motor: MotorLocal, memoriaSuficiente: Boolean): Boolean =
        // 1.4.0: Whisper se abre junto a Canary, así que también hace falta memoria de sobra.
        encendida && hayDetector && memoriaSuficiente && motor == MotorLocal.CANARY

    /** El pedazo del primer tramo que mira el detector, o null si es muy corto. Es una copia: el original no cambia. */
    fun ventana(muestras: FloatArray): FloatArray? {
        if (muestras.size < MINIMO_MUESTRAS) return null
        return muestras.copyOf(minOf(muestras.size, SEGUNDOS * MUESTRAS_POR_SEGUNDO))
    }

    /**
     * [probabilidades] = `[español, inglés]` tal como las da Whisper (entre todos sus idiomas), o null si falló.
     * Devuelve el idioma para Canary; ante cualquier duda, [respaldo] (el del globo).
     */
    fun decidir(probabilidades: FloatArray?, respaldo: Idioma): Idioma {
        if (probabilidades == null || probabilidades.size < 2) return respaldo
        val es = probabilidades[0]
        val en = probabilidades[1]
        if (!es.isFinite() || !en.isFinite() || es < 0f || en < 0f) return respaldo
        val suma = es + en
        if (suma < PESO_MINIMO) return respaldo
        return when {
            es / suma >= SEGURIDAD -> Idioma.ES
            en / suma >= SEGURIDAD -> Idioma.EN
            else -> respaldo
        }
    }

    fun codigo(idioma: Idioma) = if (idioma == Idioma.EN) "en" else "es"
    fun deCodigo(codigo: String) = if (codigo == "en") Idioma.EN else Idioma.ES
}
