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
        /**
         * 1.3.0 · Signos que abren una palabra siempre: los mismos de [ExtraerPalabras] (¿ ¡ ( [ « " “) y las
         * rayas largas (— –), que se escriben pegadas («dijo—hola»).
         */
        private const val APERTURA = "¿¡([«\"“—–"

        /**
         * 1.3.0 · Signos que abren una palabra solo si delante no hay una letra: el apóstrofo y la comilla simple
         * («'hola'», «‘hola’») y el guion («-hola» en una lista). Pegados a una letra son parte de la palabra
         * («don't», «e-mail»), y ahí no se sugiere nada para no romperla.
         */
        private const val APERTURA_SUELTA = "'‘-"

        /** Excluir fragmentos de correos, identificadores, números y palabras cortadas. */
        fun obtener(antes: String, despues: Char?, fin: Int): PalabraActual? {
            if (fin < antes.length || despues?.isLetterOrDigit() == true || despues in listOf('@', '_', '/', '-')) return null
            val palabra = antes.takeLastWhile(Char::isLetter)
            if (palabra.length !in 1..40 || palabra.length == antes.length && antes.length < fin) return null
            val indice = antes.lastIndex - palabra.length
            val separador = antes.getOrNull(indice)
            if (separador == null || separador.isWhitespace() || separador in APERTURA) return PalabraActual(palabra, fin)
            if (separador !in APERTURA_SUELTA) return null
            // Lo que va antes del apóstrofo o del guion: nada (inicio del campo), un espacio o un signo de apertura.
            val previo = antes.getOrNull(indice - 1)
            if (previo == null) return if (antes.length == fin) PalabraActual(palabra, fin) else null
            return if (previo.isWhitespace() || previo in APERTURA) PalabraActual(palabra, fin) else null
        }

        /**
         * 1.3.0 (diagnóstico) · true solo si la palabra antes del cursor va pegada a un apóstrofo o a un guion con una
         * letra delante («don't», «e-mail»): el caso que [obtener] deja sin sugerencias a propósito. Con una letra
         * después del cursor o una palabra de más de 40 letras no cuenta.
         */
        fun pegadaASigno(antes: String, despues: Char?): Boolean {
            if (despues?.isLetterOrDigit() == true) return false
            val palabra = antes.takeLastWhile(Char::isLetter)
            if (palabra.length !in 1..40) return false
            val indice = antes.lastIndex - palabra.length
            val separador = antes.getOrNull(indice) ?: return false
            return separador in "'’-" && antes.getOrNull(indice - 1)?.isLetter() == true
        }
    }
}
