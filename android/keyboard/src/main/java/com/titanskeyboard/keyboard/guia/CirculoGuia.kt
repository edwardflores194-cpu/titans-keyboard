package com.titanskeyboard.keyboard.guia

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import com.titanskeyboard.keyboard.DORADO
import kotlin.math.max
import kotlin.math.min

/** Dónde y de qué tamaño va el círculo (pura: se prueba sin teléfono). Todo en píxeles. */
data class FormaCirculo(val x: Float, val y: Float, val radio: Float)

object GeometriaCirculo {
    /** Margen alrededor del elemento, radio mínimo y radio máximo (en dp). */
    const val MARGEN_DP = 10f
    const val MINIMO_DP = 30f
    const val MAXIMO_DP = 220f

    fun de(limites: Limites, densidad: Float): FormaCirculo? {
        if (limites.isEmpty) return null
        val mitad = max(limites.width(), limites.height()) / 2f
        val radio = min(max(mitad + MARGEN_DP * densidad, MINIMO_DP * densidad), MAXIMO_DP * densidad)
        return FormaCirculo((limites.left + limites.right) / 2f, (limites.top + limites.bottom) / 2f, radio)
    }
}

/**
 * 0.2.12 · Guía de pantalla: el círculo dorado sobre lo que hay que tocar. Borde fino, un halo suave y un latido
 * lento (sin latido si Android tiene las animaciones apagadas). Es una ventana TYPE_ACCESSIBILITY_OVERLAY del
 * propio servicio (sin permisos extra) que NO recibe toques: el dedo de la persona pasa a la app de abajo.
 * Se quita al cambiar la pantalla, con «ya» o «para», y sola a los [VIDA_MS] por si acaso.
 */
class CirculoGuia : DibujoResalte {
    private var vista: VistaCirculo? = null
    private var gestor: WindowManager? = null
    private val principal = Handler(Looper.getMainLooper())
    private val caducar = Runnable { quitar() }

    override fun mostrar(contexto: Context, limites: Limites) {
        val forma = GeometriaCirculo.de(limites, contexto.resources.displayMetrics.density) ?: return quitar()
        val actual = vista
        if (actual != null) {
            actual.forma = forma
            actual.invalidate()
        } else {
            val ventanas = contexto.getSystemService(WindowManager::class.java) ?: return
            val nueva = VistaCirculo(contexto, forma)
            val parametros = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT,
            ).apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                title = "Titans · Guía"
            }
            try {
                ventanas.addView(nueva, parametros)
            } catch (_: RuntimeException) {
                return // el servicio se desconectó o Android no deja dibujar ahora: sin círculo, la voz sigue
            }
            vista = nueva
            gestor = ventanas
        }
        principal.removeCallbacks(caducar)
        principal.postDelayed(caducar, VIDA_MS)
    }

    override fun quitar() {
        principal.removeCallbacks(caducar)
        val actual = vista ?: return
        vista = null
        actual.detenerLatido()
        try {
            gestor?.removeViewImmediate(actual)
        } catch (_: RuntimeException) {
            // ya no estaba
        }
        gestor = null
    }

    @SuppressLint("ViewConstructor")
    private class VistaCirculo(contexto: Context, var forma: FormaCirculo) : View(contexto) {
        private val densidad = resources.displayMetrics.density
        private val borde = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f * densidad
            color = DORADO
        }
        private val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 8f * densidad
            color = DORADO
            alpha = 60
        }
        private val posicion = IntArray(2)
        private var latido = 0f
        private val animador: ValueAnimator? = if (ValueAnimator.areAnimatorsEnabled()) {
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1_400L
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                interpolator = AccelerateDecelerateInterpolator()
                addUpdateListener {
                    latido = it.animatedValue as Float
                    invalidate()
                }
            }
        } else null

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            animador?.start()
        }

        override fun onDetachedFromWindow() {
            detenerLatido()
            super.onDetachedFromWindow()
        }

        fun detenerLatido() {
            animador?.cancel()
        }

        override fun onDraw(lienzo: Canvas) {
            // Los límites vienen en coordenadas de la pantalla: se corrige por si la ventana no empieza en 0,0.
            getLocationOnScreen(posicion)
            val x = forma.x - posicion[0]
            val y = forma.y - posicion[1]
            val extra = latido * 6f * densidad
            halo.alpha = (40 + 50 * (1f - latido)).toInt()
            lienzo.drawCircle(x, y, forma.radio + extra + 4f * densidad, halo)
            lienzo.drawCircle(x, y, forma.radio, borde)
        }
    }

    companion object {
        /** Por si nadie lo quita: a los 2 minutos se va solo. */
        const val VIDA_MS = 120_000L
    }
}
