package com.titanskeyboard.keyboard

import android.text.InputType
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection

internal data class PoliticaEditor(val permiteDictado: Boolean, val multilínea: Boolean) {
    companion object {
        private val sensible = Regex("""(?i)(?:\botp\b|one.?time|pass(?:word|code)|contraseña|\bpin\b|\bcvv\b|verificaci[oó]n|verification code|security code|código de seguridad|2fa|auth.?code)""")

        /** Pistas sin acentos y en minúsculas (v0.2.1): bancos y formularios latinos y de EE. UU. */
        private val sensibleAmpliado = Regex(
            """\b(?:clave|contrasena|passwd|passphrase|pwd|passcode|nip|pin|token|cvc|cvv2?|csc|ssn|""" +
                """otp|secreto|secreta|secret|tarjeta|seguro social|social security|card number|credit card|""" +
                """debit card|cc ?num(?:ber)?|cc ?csc|cc ?exp|numero de cuenta|account number|routing|""" +
                """codigo de verificacion|codigo de seguridad|codigo de acceso|codigo sms|""" +
                """verification code|security code|security answer|respuesta de seguridad|""" +
                """fecha de nacimiento|date of birth|dob|""" +
                // R-6: identificaciones de impuestos y de identidad, y datos bancarios.
                """itin|ein|tax ?id|tin number|pasaporte|passport|licencia de (?:conducir|manejo|manejar)|""" +
                """numero de licencia|driver(?:'|’)?s? licen[cs]e|drivers? lic|dl number|""" +
                """cuenta bancaria|bank account|iban|pregunta de seguridad|security question|""" +
                // v1.0.3 (revisión): apellido de soltera de la madre (pregunta de seguridad de bancos).
                """maiden|maiden name|soltera|madre|apellido de (?:la )?madre|mother(?:'|’)?s? maiden|mothers? name)\b"""
        )

        /** Frases comunes que contienen una pista pero no son secretas (búsquedas por palabra clave). */
        private val inofensivo = Regex("""\bpalabras? clave\b|\bkeywords?\b""")

        /** Quita acentos, separa camelCase y guiones, y pasa a minúsculas para comparar en español e inglés. */
        internal fun normalizarPista(pista: String): String {
            val separada = pista.replace(Regex("([a-z])([A-Z])"), "$1 $2")
                .replace(Regex("[_\\-.:]+"), " ")
            return java.text.Normalizer.normalize(separada, java.text.Normalizer.Form.NFD)
                .replace(Regex("\\p{M}+"), "")
                .lowercase(java.util.Locale.ROOT)
        }

        internal fun esSensible(pista: String): Boolean {
            val palabras = pista.replace(Regex("([a-z])([A-Z])"), "$1 $2")
                .replace(Regex("[_\\-]+"), " ")
            if (sensible.containsMatchIn(palabras) ||
                Regex("""(?i)otp|cvv\d*|pin(?:code|input)|c[oó]digo (?:sms|de acceso)""").containsMatchIn(palabras)
            ) return true
            val normal = normalizarPista(pista)
            return sensibleAmpliado.containsMatchIn(normal.replace(inofensivo, " "))
        }

        fun de(tipo: Int, opciones: Int, pista: String = ""): PoliticaEditor {
            val texto = tipo and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT
            val variacion = tipo and InputType.TYPE_MASK_VARIATION
            val clave = variacion == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variacion == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variacion == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            val privado = opciones and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
            return PoliticaEditor(
                permiteDictado = texto && !clave && !privado && !esSensible(pista),
                multilínea = texto && !clave && tipo and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0,
            )
        }
    }
}

/** Interfaz reducida: insertar texto no tiene acceso a ninguna acción del editor anfitrión. */
internal fun interface DestinoTexto {
    fun insertar(texto: String): Boolean
}

internal class EditorActivo(private val continuidad: ContinuidadCursor = ContinuidadCursor()) {
    private var conexion: InputConnection? = null
    var rango: IntRange? = null
        private set
    var seleccion = false
        private set
    var composicion = false
        private set
    private var sesion = 0L

    fun abrir(nueva: InputConnection?, inicio: Int, fin: Int) {
        sesion++
        conexion = nueva
        actualizaSeleccion(inicio, fin)
        continuidad.abrir(inicio, fin)
    }

    /**
     * La app reinició el mismo campo (I-1): solo se cambia la conexión. Los destinos entregados antes
     * siguen atados a la conexión anterior y ya no coinciden, así que no pueden escribir en otro lado.
     */
    fun reconectar(nueva: InputConnection?, inicio: Int, fin: Int) {
        conexion = nueva
        actualizaSeleccion(inicio, fin)
    }

    /** ¿El cursor que trae el reinicio es el que este teclado esperaba? */
    fun cursorContinuo(inicio: Int, fin: Int): Boolean = continuidad.continua(inicio, fin)

    /** R-1: ¿el teclado escribió en este campo hace un momento? */
    fun escrituraReciente(): Boolean = continuidad.escrituraReciente()

    fun actualizaSeleccion(inicio: Int, fin: Int, componiendo: Boolean = false) {
        rango = if (inicio >= 0 && fin >= 0) minOf(inicio, fin)..maxOf(inicio, fin) else null
        seleccion = inicio >= 0 && fin >= 0 && inicio != fin
        composicion = componiendo
        continuidad.seleccion(inicio, fin)
    }

    fun cursorDictado(actual: InputConnection?): CursorDictado? {
        if (seleccion || composicion || !coincide(actual) || actual == null) return null
        val alrededor = try { actual.getSurroundingText(1, 0, 0) } catch (_: RuntimeException) { null } ?: return null
        val inicio = alrededor.selectionStart
        val offset = alrededor.offset
        if (offset < 0 || inicio != alrededor.selectionEnd || inicio !in 0..alrededor.text.length ||
            offset > Int.MAX_VALUE - inicio
        ) return null
        return CursorDictado(offset + inicio, alrededor.text.getOrNull(inicio - 1))
    }

    fun coincide(actual: InputConnection?): Boolean = conexion != null && conexion === actual

    fun destino(actual: InputConnection?): DestinoTexto? {
        if (!coincide(actual)) return null
        val vinculo = sesion
        return DestinoTexto { contenido -> sesion == vinculo && coincide(actual) && insertar(contenido) }
    }

    fun insertar(actual: InputConnection?, texto: String): Boolean = coincide(actual) && insertar(texto)

    private fun insertar(texto: String): Boolean {
        val ok = conexion?.commitText(texto, 1) == true
        if (ok) {
            seleccion = false
            continuidad.escribio(texto.length)
        }
        return ok
    }

    fun borrar(actual: InputConnection?) {
        if (!coincide(actual) || actual == null) return
        if (seleccion) insertar("")
        else {
            if (!actual.deleteSurroundingTextInCodePoints(1, 0)) pulsar(actual, KeyEvent.KEYCODE_DEL)
            continuidad.borroUno()
        }
    }

    fun mover(actual: InputConnection?, derecha: Boolean) {
        if (!coincide(actual) || actual == null) return
        pulsar(actual, if (derecha) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT)
    }

    private fun pulsar(en: InputConnection, codigo: Int) {
        en.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, codigo))
        en.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, codigo))
    }
}
