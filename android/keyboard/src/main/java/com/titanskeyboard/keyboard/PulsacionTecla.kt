package com.titanskeyboard.keyboard

/** Una escritura por gesto, vinculada al puntero inicial y a su editor. */
internal class PulsacionTecla {
    var puntero = -1
        private set
    private var editor = 0L

    fun iniciar(id: Int, generacion: Long) {
        puntero = id
        editor = generacion
    }

    fun activa(id: Int): Boolean = puntero >= 0 && puntero == id

    fun cancelar() {
        puntero = -1
    }

    fun finalizar(id: Int, generacion: Long, dentro: Boolean): Boolean {
        val escribir = activa(id) && editor == generacion && dentro
        cancelar()
        return escribir
    }
}
