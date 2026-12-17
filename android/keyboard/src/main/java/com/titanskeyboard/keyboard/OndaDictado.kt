package com.titanskeyboard.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View

internal class OndaDictado(contexto: Context) : View(contexto) {
    private val valores = FloatArray(13)
    private val pincel = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = DORADO }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    fun nivel(amplitud: Float) {
        valores.copyInto(valores, endIndex = valores.lastIndex, destinationOffset = 1)
        valores[0] = amplitud.coerceIn(0f, 1f)
        invalidate()
    }

    fun reiniciar() {
        valores.fill(0f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val paso = width.toFloat() / valores.size
        val centro = height * .5f
        valores.forEachIndexed { i, valor ->
            val mitad = height * (.08f + .37f * valor)
            val x = paso * (i + .28f)
            val radio = paso * .18f
            canvas.drawRoundRect(x, centro - mitad, x + radio * 2, centro + mitad, radio, radio, pincel)
        }
    }
}
