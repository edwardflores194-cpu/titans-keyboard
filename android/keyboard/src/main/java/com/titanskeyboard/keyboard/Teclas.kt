package com.titanskeyboard.keyboard

import java.util.Locale

enum class Idioma(private val es: String, private val en: String) {
    ES("Español", "Spanish"), EN("English", "English");

    /** Nombre del idioma en el idioma de las pantallas (v0.2.10). */
    val visible: String get() = Interfaz.t(es, en)

    companion object {
        /**
         * v0.2.10 · Idioma de las teclas al abrir: el que la persona escogió (si lo hizo) y, si no, el del
         * teléfono: inglés si empieza por «en», español en cualquier otro caso.
         */
        fun inicial(guardado: String?, lenguaTelefono: String?): Idioma =
            entries.firstOrNull { it.name == guardado } ?: if (Interfaz.esIngles(lenguaTelefono)) EN else ES
    }
}

/** v0.2.8: cómo se ve la tecla de mayúscula (apagada, una vez con fondo dorado, o fijas con rayita). */
internal enum class EstadoMayuscula { APAGADA, UNA_VEZ, FIJA }

internal class Teclas {
    var idioma = Idioma.ES
        private set
    var simbolos = false
        private set
    private var mayusculas = false

    fun cambiarIdioma() { idioma = if (idioma == Idioma.ES) Idioma.EN else Idioma.ES }
    fun elegirIdioma(nuevo: Idioma) { idioma = nuevo }
    fun cambiarSimbolos() { simbolos = !simbolos }
    private var bloqueo = false
    /** La mayúscula actual la puso el teclado (M-6), no la persona: se puede quitar sola. */
    private var automatica = false
    fun cambiarMayusculas() { bloqueo = false; automatica = false; mayusculas = !mayusculas }
    fun bloquearMayusculas() { bloqueo = !bloqueo; automatica = false; mayusculas = bloqueo }
    fun escribioLetra(): Boolean {
        if (!mayusculas || simbolos || bloqueo) return false
        mayusculas = false
        automatica = false
        return true
    }

    /**
     * Pone o quita la mayúscula de inicio de oración. Nunca toca el bloqueo de mayúsculas ni quita una
     * mayúscula que la persona puso a mano. Devuelve verdadero si cambió algo que haya que redibujar.
     */
    fun mayusculaAutomatica(activa: Boolean): Boolean {
        if (bloqueo) return false
        if (activa && !mayusculas) {
            mayusculas = true
            automatica = true
            return true
        }
        if (!activa && mayusculas && automatica) {
            mayusculas = false
            automatica = false
            return true
        }
        return false
    }

    /** v0.2.8: estado visible de la tecla de mayúscula. */
    val estadoMayuscula: EstadoMayuscula
        get() = when {
            bloqueo -> EstadoMayuscula.FIJA
            mayusculas -> EstadoMayuscula.UNA_VEZ
            else -> EstadoMayuscula.APAGADA
        }

    fun rotulo(base: String): String = if (mayusculas && !simbolos) base.uppercase(Locale.ROOT) else base

    fun filasBase(): List<List<String>> {
        val filas = if (simbolos) listOf("@ # $ % & - + ( ) =", "* ' \" : ; ! ? / ¿ ¡", "_ , . € £ [ ]")
        else listOf("q w e r t y u i o p",
            if (idioma == Idioma.ES) "a s d f g h j k l ñ" else "a s d f g h j k l",
            "z x c v b n m")
        return (listOf("1 2 3 4 5 6 7 8 9 0") + filas).map { it.split(' ') }
    }

    fun variantes(tecla: String): List<String> {
        val letras = when (tecla.lowercase(Locale.ROOT)) {
            "a" -> "áàäâã"
            "e" -> "éèëê"
            "i" -> "íìïî"
            "o" -> "óòöôõ"
            "u" -> "úùüû"
            "n" -> "ñ"
            "c" -> "ç"
            "(" -> "{<"
            ")" -> "}>"
            "/" -> "\\|"
            "-" -> "—–~"
            "\"" -> "«»“”"
            "$" -> "¥¢₹"
            "+" -> "±×÷^"
            "%" -> "‰°"
            "." -> "…·"
            else -> return emptyList()
        }
        return (if (tecla.first().isUpperCase()) letras.uppercase(Locale.ROOT) else letras).map(Char::toString)
    }
}
