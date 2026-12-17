package com.titanskeyboard.keyboard

internal data class DestinoRevision(val texto: String, val rango: IntRange?)

/** Borrador efímero. No se usa InputConnection hasta que el usuario pulsa Insertar. */
internal class TextoEnRevision(inicial: String) {
    var texto = inicial
        private set
    var cursor = inicial.length
        private set
    private var anterior: String? = null

    fun situar(indice: Int) {
        cursor = indice.coerceIn(0, texto.length)
        if (cursor in 1 until texto.length && texto[cursor].isLowSurrogate() && texto[cursor - 1].isHighSurrogate()) {
            cursor--
        }
    }

    fun mover(derecha: Boolean) {
        if (derecha && cursor < texto.length) cursor = texto.offsetByCodePoints(cursor, 1)
        if (!derecha && cursor > 0) cursor = texto.offsetByCodePoints(cursor, -1)
    }

    fun escribir(fragmento: String) {
        texto = texto.replaceRange(cursor, cursor, fragmento)
        cursor += fragmento.length
    }

    fun borrar() {
        if (cursor == 0) return
        val inicio = texto.offsetByCodePoints(cursor, -1)
        texto = texto.removeRange(inicio, cursor)
        cursor = inicio
    }

    fun sustituir(nuevo: String) {
        if (texto == nuevo || nuevo.isBlank()) return
        anterior = texto
        texto = nuevo
        cursor = texto.length
    }

    fun deshacer() {
        val original = anterior ?: return
        sustituir(original)
    }

    val hayCambio: Boolean get() = anterior != null
}

internal data class PalabraActual(val texto: String, val fin: Int) {
    val inicio: Int get() = fin - texto.length

    companion object {
        /** Excluir fragmentos de correos, identificadores, números y palabras cortadas. */
        fun obtener(antes: String, despues: Char?, fin: Int): PalabraActual? {
            if (fin < antes.length || despues?.isLetterOrDigit() == true || despues in listOf('@', '_', '/', '-')) return null
            val palabra = antes.takeLastWhile(Char::isLetter)
            if (palabra.length !in 1..40 || palabra.length == antes.length && antes.length < fin) return null
            val separador = antes.getOrNull(antes.lastIndex - palabra.length)
            if (separador != null && !separador.isWhitespace() && separador !in "¿¡(«\"") return null
            return PalabraActual(palabra, fin)
        }
    }
}
