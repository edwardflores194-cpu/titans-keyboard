package com.titanskeyboard.keyboard

internal data class CursorDictado(val posicion: Int, val anterior: Char?)

internal class AnclaDictado(posicionInicial: Int) {
    private var esperada = posicionInicial
    private var notificada = posicionInicial
    private val pendientes = ArrayDeque<Int>()

    fun insertar(cursor: CursorDictado?, segmento: String, destino: DestinoTexto): Boolean {
        if (cursor?.posicion != esperada) return false
        val anterior = cursor.anterior
        val separar = anterior != null && !anterior.isWhitespace() && anterior !in "¿¡([{" &&
            segmento.first().isLetterOrDigit()
        val texto = if (separar) " $segmento" else segmento
        esperada += texto.length
        pendientes.addLast(esperada)
        if (pendientes.size > 32) pendientes.removeFirst()
        return destino.insertar(texto)
    }

    fun corresponde(posicion: Int): Boolean = esperada == posicion

    /** Admite confirmaciones consecutivas o agrupadas de nuestras propias inserciones. */
    fun aceptarSeleccion(anteriorInicio: Int, anteriorFin: Int, inicio: Int, fin: Int): Boolean {
        if (inicio != fin || anteriorInicio != notificada || anteriorFin != notificada) return false
        if (inicio == notificada) return true
        if (inicio !in pendientes) return false
        while (pendientes.removeFirst() != inicio) {
            // El editor puede agrupar varias actualizaciones de selección.
        }
        notificada = inicio
        return true
    }
}
