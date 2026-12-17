package com.titanskeyboard.keyboard

internal data class AnclaLectura(val caracter: Int, val desplazamiento: Int)

internal class SeguimientoDictado {
    var ancla: AnclaLectura? = null
        private set

    fun desplazar(puedeBajar: Boolean, caracter: Int, desplazamiento: Int) {
        ancla = if (puedeBajar) AnclaLectura(caracter, desplazamiento) else null
    }

    fun volverAlFinal() {
        ancla = null
    }
}
