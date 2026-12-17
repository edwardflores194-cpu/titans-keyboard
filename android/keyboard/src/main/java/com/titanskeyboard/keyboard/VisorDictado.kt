package com.titanskeyboard.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.roundToInt

@SuppressLint("ViewConstructor") // Vista construida por el panel del IME.
internal class VisorDictado(contexto: Context) : LinearLayout(contexto) {
    private val seguimiento = SeguimientoDictado()
    private val contenido = TextView(contexto).apply {
        setTextColor(BLANCO)
        textSize = 15f
        setPadding(dp(8), dp(4), dp(8), dp(4))
    }
    private val volver = Button(contexto).apply {
        setText(R.string.tk_dictado_volver_final)
        setTextColor(DORADO)
        isAllCaps = false
        minHeight = dp(48)
        visibility = View.GONE
    }
    private var lineas = 1
    private val zona = object : ScrollView(contexto) {
        private var organizando = false

        init {
            isFillViewport = false
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(contenido, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }

        override fun onMeasure(ancho: Int, alto: Int) {
            val limite = contenido.lineHeight * lineas + contenido.totalPaddingTop + contenido.totalPaddingBottom
            val disponible = if (MeasureSpec.getMode(alto) == MeasureSpec.UNSPECIFIED) limite else MeasureSpec.getSize(alto)
            super.onMeasure(ancho, MeasureSpec.makeMeasureSpec(minOf(limite, disponible), MeasureSpec.AT_MOST))
        }

        override fun onLayout(cambio: Boolean, l: Int, t: Int, r: Int, b: Int) {
            organizando = true
            try {
                super.onLayout(cambio, l, t, r, b)
                val trazado = contenido.layout ?: return
                val ancla = seguimiento.ancla
                val posicion = if (ancla == null) contenido.height else {
                    val linea = trazado.getLineForOffset(ancla.caracter.coerceIn(0, contenido.length()))
                    contenido.totalPaddingTop + trazado.getLineTop(linea) + ancla.desplazamiento
                }
                scrollTo(0, posicion)
            } finally {
                organizando = false
            }
        }

        override fun onScrollChanged(x: Int, y: Int, anteriorX: Int, anteriorY: Int) {
            super.onScrollChanged(x, y, anteriorX, anteriorY)
            if (organizando || y == anteriorY) return
            val trazado = contenido.layout ?: return
            val arriba = (y - contenido.totalPaddingTop).coerceAtLeast(0)
            val linea = trazado.getLineForVertical(arriba)
            seguimiento.desplazar(canScrollVertically(1), trazado.getLineStart(linea), arriba - trazado.getLineTop(linea))
            volver.visibility = if (seguimiento.ancla == null) View.GONE else View.VISIBLE
        }
    }

    init {
        orientation = VERTICAL
        visibility = View.GONE
        addView(zona)
        addView(volver, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        volver.setOnClickListener {
            seguimiento.volverAlFinal()
            volver.visibility = View.GONE
            zona.requestLayout()
        }
    }

    fun presentar(texto: String, ampliado: Boolean, reiniciar: Boolean) {
        if (reiniciar) {
            seguimiento.volverAlFinal()
            volver.visibility = View.GONE
        }
        visibility = if (texto.isEmpty()) View.GONE else View.VISIBLE
        val altura = if (!ampliado) 1 else if (resources.configuration.screenHeightDp < 500) 4 else 8
        if (lineas != altura) {
            lineas = altura
            zona.requestLayout()
        }
        if (!texto.contentEquals(contenido.text)) {
            contenido.text = texto
            zona.requestLayout()
        }
    }

    private fun dp(valor: Int) = (resources.displayMetrics.density * valor).roundToInt()
}
