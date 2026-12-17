package com.titanskeyboard.keyboard

import android.text.InputType

/**
 * Mayúscula automática al empezar una oración (v0.2.1, hallazgo M-6).
 *
 * Respeta lo que pide el campo (las mismas banderas que consulta getCursorCapsMode):
 * - TYPE_TEXT_FLAG_CAP_CHARACTERS: todo en mayúsculas.
 * - TYPE_TEXT_FLAG_CAP_WORDS: al empezar cada palabra.
 * - TYPE_TEXT_FLAG_CAP_SENTENCES, o un campo de mensaje: al empezar el campo, tras «. », «? », «! »,
 *   «… » y tras un salto de línea.
 * Nunca aplica en contraseñas, correos, direcciones web, filtros ni campos que no son de texto.
 */
internal object MayusculaAutomatica {
    private val sinMayuscula = setOf(
        InputType.TYPE_TEXT_VARIATION_PASSWORD,
        InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
        InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
        InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
        InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
        InputType.TYPE_TEXT_VARIATION_URI,
        InputType.TYPE_TEXT_VARIATION_FILTER,
    )

    /** Campos de mensaje: aunque la app no lo pida, ahí se escriben oraciones. */
    private val mensajes = setOf(
        InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE,
        InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE,
        InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT,
    )

    private val finDeOracion = Regex("""[.?!…]["'»”)\]]*\s+$""")

    /**
     * [antes] es el texto justo antes del cursor (unos pocos caracteres). Si es null, no se sabe qué
     * hay y no se pone mayúscula, para no equivocarse.
     */
    fun aplica(tipo: Int, antes: CharSequence?): Boolean = aplica(tipo) { antes }

    /**
     * Igual, pero solo lee el texto del campo si de verdad hace falta (nunca en contraseñas).
     * [respaldo] (v0.2.8): si el texto no se puede leer, lo que dijo el campo al abrirse
     * (EditorInfo.initialCapsMode). Solo cuenta después de las mismas comprobaciones del campo.
     */
    fun aplica(tipo: Int, respaldo: Boolean = false, leer: () -> CharSequence?): Boolean {
        if (tipo and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
        if (tipo and InputType.TYPE_MASK_VARIATION in sinMayuscula) return false
        val caracteres = tipo and InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS != 0
        val palabras = tipo and InputType.TYPE_TEXT_FLAG_CAP_WORDS != 0
        val oraciones = tipo and InputType.TYPE_TEXT_FLAG_CAP_SENTENCES != 0 ||
            tipo and InputType.TYPE_MASK_VARIATION in mensajes
        if (!caracteres && !palabras && !oraciones) return false
        if (caracteres) return true
        val leido = leer() ?: return respaldo
        // v0.2.8: «¿» y «¡» abren la oración sin cambiar la mayúscula: se mira lo que hay antes de ellos.
        val texto = leido.trimEnd { it == '¿' || it == '¡' }
        if (texto.isEmpty()) return leido.isEmpty() || leido.length < LECTURA
        val ultimo = texto.last()
        if (palabras && ultimo.isWhitespace()) return true
        if (!oraciones) return false
        if (ultimo == '\n') return true
        // Solo espacios hasta un salto de línea, o hasta el inicio del campo.
        val sinEspacios = texto.trimEnd { it == ' ' || it == '\t' }
        if (sinEspacios.length < texto.length && (sinEspacios.isEmpty() || sinEspacios.last() == '\n')) {
            return sinEspacios.isEmpty() && leido.length < LECTURA || sinEspacios.isNotEmpty()
        }
        return finDeOracion.containsMatchIn(texto)
    }

    /** Caracteres que se piden antes del cursor. */
    const val LECTURA = 8
}
