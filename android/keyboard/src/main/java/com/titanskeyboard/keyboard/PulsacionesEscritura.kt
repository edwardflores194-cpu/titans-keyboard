package com.titanskeyboard.keyboard

/** Estado de cada dedo que comenzó sobre esta tecla, separado del clic nativo. */
internal class PulsacionesEscritura {
    private val editores = LongArray(32) { SIN_EDITOR }
    var cantidad = 0
        private set

    fun iniciar(puntero: Int, editor: Long) {
        if (puntero !in editores.indices) return
        if (editores[puntero] == SIN_EDITOR) cantidad++
        editores[puntero] = editor
    }

    fun soltar(puntero: Int, editor: Long, dentro: Boolean): Boolean {
        if (puntero !in editores.indices || editores[puntero] == SIN_EDITOR) return false
        val coincide = editores[puntero] == editor
        cancelar(puntero)
        return coincide && dentro
    }

    fun cancelar(puntero: Int) {
        if (puntero !in editores.indices || editores[puntero] == SIN_EDITOR) return
        editores[puntero] = SIN_EDITOR
        cantidad--
    }

    fun cancelarTodas() {
        editores.fill(SIN_EDITOR)
        cantidad = 0
    }

    private companion object { const val SIN_EDITOR = -1L }
}

internal fun dentroDeTecla(x: Float, y: Float, ancho: Int, alto: Int, margen: Float): Boolean =
    x >= -margen && x < ancho + margen && y >= -margen && y < alto + margen
