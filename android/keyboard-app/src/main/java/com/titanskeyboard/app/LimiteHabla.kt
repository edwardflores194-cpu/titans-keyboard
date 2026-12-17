package com.titanskeyboard.app

internal class LimiteHabla(private val limite: Int = 11 * 16000) {
    private var muestras = 0

    fun cortar(hayVoz: Boolean, nuevas: Int): Boolean {
        muestras = if (hayVoz) muestras + nuevas else 0
        if (muestras < limite) return false
        muestras = 0
        return true
    }
}
