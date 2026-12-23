package com.titanskeyboard.keyboard

import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.widget.Button

/**
 * v0.2.7 · Estilo en un toque (Constructor 1). Usa el mismo ajuste que ya existía en Ajustes →
 * Escritura (preferencia «redaccion» con ModoEscritura): el botón de la fila de iconos solo lo cambia
 * en ciclo Natural → Inteligente → Profesional → Natural. Se aplica al próximo dictado, como antes.
 */
internal object EstiloRapido {
    const val CLAVE = "redaccion"

    fun de(valor: String?): ModoEscritura = ModoEscritura.entries.find { it.name == valor } ?: ModoEscritura.NATURAL

    fun leer(preferencias: SharedPreferences): ModoEscritura = de(preferencias.getString(CLAVE, null))

    fun siguiente(actual: ModoEscritura): ModoEscritura = ModoEscritura.entries[(actual.ordinal + 1) % ModoEscritura.entries.size]

    /** Cambia al siguiente estilo, lo guarda y lo devuelve. */
    fun avanzar(preferencias: SharedPreferences): ModoEscritura =
        siguiente(leer(preferencias)).also { preferencias.edit().putString(CLAVE, it.name).apply() }

    fun etiqueta(modo: ModoEscritura): Int = when (modo) {
        ModoEscritura.NATURAL -> R.string.tk_estilo_natural
        ModoEscritura.INTELIGENTE -> R.string.tk_estilo_inteligente
        ModoEscritura.PROFESIONAL -> R.string.tk_estilo_profesional
    }

    /** v0.2.8: texto corto de la pastilla, para que la fila de arriba quepa sin verse pegada. */
    fun etiquetaCorta(modo: ModoEscritura): Int = when (modo) {
        ModoEscritura.NATURAL -> R.string.tk_estilo_natural_corto
        ModoEscritura.INTELIGENTE -> R.string.tk_estilo_inteligente_corto
        ModoEscritura.PROFESIONAL -> R.string.tk_estilo_profesional_corto
    }

    /** Botón con palabra (no icono): el estilo activo siempre se lee en la fila de arriba. */
    fun boton(contexto: Context, densidad: Float, alPulsar: () -> Unit) = Button(contexto).apply {
        isAllCaps = false
        maxLines = 1
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(DORADO)
        setAutoSizeTextTypeUniformWithConfiguration(9, 13, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        val dp = { n: Int -> (n * densidad + .5f).toInt() }
        setPadding(dp(4), 0, dp(4), 0)
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = 0
        stateListAnimator = null
        background = fondo(densidad, DORADO)
        setOnClickListener { alPulsar() }
    }

    /** 1.5.0: el borde lleva el acento del estilo del teclado. */
    fun fondo(densidad: Float, acento: Int): android.graphics.drawable.Drawable {
        val dp = { n: Int -> (n * densidad + .5f).toInt() }
        return android.graphics.drawable.InsetDrawable(GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            setColor(0x00000000)
            setStroke(dp(1), ColorStateList.valueOf(acento and 0x00FFFFFF or (0x99 shl 24)))
        }, dp(2), dp(7), dp(2), dp(7))
    }

    fun mostrar(boton: Button, modo: ModoEscritura) {
        val corto = boton.context.getString(etiquetaCorta(modo))
        if (!corto.contentEquals(boton.text)) boton.text = corto
        // La descripción (lector de pantalla y globo de ayuda) sigue diciendo el nombre completo.
        val descripcion = boton.context.getString(R.string.tk_estilo_descripcion, boton.context.getString(etiqueta(modo)))
        if (boton.contentDescription != descripcion) {
            boton.contentDescription = descripcion
            boton.tooltipText = descripcion
        }
    }
}
