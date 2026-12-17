package com.titanskeyboard.keyboard

/**
 * Identidad de un campo de texto tal como la entrega Android en EditorInfo (v0.2.1, hallazgo I-1).
 *
 * Algunas apps (campos web, React Native, Flutter) «reinician» el mismo campo después de cada letra.
 * Antes, cada reinicio cerraba el editor y descartaba la tecla que el dedo estaba pulsando. Ahora solo
 * un cambio real de campo lo cierra. Nunca guarda el texto del campo: solo datos de configuración.
 */
internal data class CampoEditor(
    val paquete: String?,
    val idCampo: Int,
    val tipo: Int,
    val opciones: Int,
    val pistas: String,
    val sensible: Boolean,
)

internal enum class TransicionCampo {
    /** Campo nuevo o desconocido: se cierra todo (gestos, dictado, borradores y revisión). */
    NUEVO,

    /**
     * La app reinició el mismo campo justo después de que el teclado escribió en él (las apps que
     * reinician tras cada letra) y el cursor sigue donde se esperaba: solo se renueva la conexión.
     */
    REINICIO_MISMO,

    /**
     * Misma configuración, pero el cursor no coincide o el teclado no escribió hace poco (por ejemplo,
     * otro campo vacío e igual de la misma página web, hallazgo R-1). Se renueva la conexión y se cancela
     * todo lo que podría caer en el campo equivocado: tecla en curso, borrado repetido, dictado,
     * borradores y revisión.
     */
    REINICIO_DUDOSO;

    companion object {
        /** Sin identificador de vista: Android usa NO_ID (-1). */
        private const val SIN_ID = -1

        fun decidir(
            anterior: CampoEditor?,
            nuevo: CampoEditor?,
            restarting: Boolean,
            cursorContinuo: Boolean,
            escrituraReciente: Boolean,
        ): TransicionCampo {
            if (!restarting || anterior == null || nuevo == null) return NUEVO
            // Cualquier diferencia (paquete, id, tipo, opciones, pistas o si es sensible) es un campo nuevo:
            // así un campo que pasa a ser contraseña o sensible siempre invalida el dictado y los borradores.
            if (nuevo.paquete.isNullOrEmpty() || nuevo.idCampo == SIN_ID || nuevo != anterior) return NUEVO
            // R-1: dos campos vacíos e iguales de una página web tienen el mismo cursor (0). Solo se confía
            // en el reinicio si el teclado acaba de escribir en el campo; si no, lo más seguro gana.
            return if (cursorContinuo && escrituraReciente) REINICIO_MISMO else REINICIO_DUDOSO
        }
    }
}

/**
 * Recuerda dónde debería quedar el cursor tras lo que el teclado escribió y Android aún no confirmó.
 * Sirve para reconocer el reinicio del mismo campo sin depender del orden en que llegan los avisos.
 */
internal class ContinuidadCursor(private val reloj: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private var confirmado: IntRange? = null
    private val pendientes = ArrayDeque<Int>()
    private var ultimaEscritura: Long? = null

    /** ¿El teclado escribió o borró en este campo hace [ventanaMs] milisegundos o menos? */
    fun escrituraReciente(ventanaMs: Long = VENTANA_MS): Boolean {
        val ultima = ultimaEscritura ?: return false
        return reloj() - ultima in 0..ventanaMs
    }

    fun abrir(inicio: Int, fin: Int) {
        pendientes.clear()
        ultimaEscritura = null
        confirmado = rango(inicio, fin)
    }

    fun seleccion(inicio: Int, fin: Int) {
        val nuevo = rango(inicio, fin)
        if (nuevo != null && nuevo.first == nuevo.last) {
            val indice = pendientes.indexOf(nuevo.first)
            if (indice >= 0) repeat(indice + 1) { pendientes.removeFirst() } else pendientes.clear()
        } else pendientes.clear()
        confirmado = nuevo
    }

    /** El teclado escribió [largo] caracteres sobre la selección actual (o en el cursor). */
    fun escribio(largo: Int) {
        ultimaEscritura = reloj()
        val base = pendientes.lastOrNull() ?: confirmado?.first ?: return
        agregar(base + largo)
    }

    fun borroUno() {
        ultimaEscritura = reloj()
        val ultimo = pendientes.lastOrNull()
        val actual = confirmado
        val base = ultimo ?: if (actual != null && actual.first != actual.last) {
            agregar(actual.first)
            return
        } else actual?.first ?: return
        if (base > 0) agregar(base - 1)
    }

    fun continua(inicio: Int, fin: Int): Boolean {
        val nuevo = rango(inicio, fin) ?: return false
        if (nuevo == confirmado) return true
        return nuevo.first == nuevo.last && nuevo.first in pendientes
    }

    private fun agregar(posicion: Int) {
        if (pendientes.size >= 16) pendientes.removeFirst()
        pendientes.addLast(posicion)
    }

    private fun rango(inicio: Int, fin: Int) =
        if (inicio >= 0 && fin >= 0) minOf(inicio, fin)..maxOf(inicio, fin) else null

    companion object {
        /** Las apps que reinician tras cada letra lo hacen en milisegundos; un segundo sobra. */
        const val VENTANA_MS = 1_000L
    }
}
