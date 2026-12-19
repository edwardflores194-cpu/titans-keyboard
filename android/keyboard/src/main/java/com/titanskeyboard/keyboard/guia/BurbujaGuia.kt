package com.titanskeyboard.keyboard.guia

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import com.titanskeyboard.keyboard.Interfaz
import kotlin.math.abs
import kotlin.math.min

/**
 * 1.2.0 · Burbuja de la guía: un círculo dorado flotante con una «T», dibujado en código, en una capa de Accesibilidad
 * (TYPE_ACCESSIBILITY_OVERLAY, sin permisos extra) que solo ocupa el tamaño del círculo; los toques fuera de esa
 * ventanita pasan a la app de abajo. Se arrastra y recuerda dónde quedó. El borde dorado respira lento (y más
 * rápido mientras escucha la meta). Un toque = el atajo ([alTocar]). Cuándo se ve lo decide [ReglasBurbuja.visible]
 * desde [GuiaAccesibilidad].
 */
class BurbujaGuia(private val servicio: Context, private val ajustes: AjustesGuia, private val alTocar: () -> Unit) {
    private var vista: VistaBurbuja? = null
    private var parametros: WindowManager.LayoutParams? = null
    private val gestor get() = servicio.getSystemService(WindowManager::class.java)

    val visible: Boolean get() = vista != null

    var escuchando: Boolean = false
        set(valor) {
            if (field == valor) return // el ritmo solo se rehace si cambió
            field = valor
            vista?.ritmo(valor)
        }

    @SuppressLint("ClickableViewAccessibility") // el toque sin arrastre llama a performClick
    fun mostrar() {
        if (vista != null) return
        val ventanas = gestor ?: return
        val densidad = servicio.resources.displayMetrics.density
        val tamano = (TAMANO_DP * densidad).toInt()
        val (ancho, alto) = pantalla()
        val (x, y) = ReglasBurbuja.posicion(ajustes.burbujaX, ajustes.burbujaY, ancho, alto, tamano)
        val nueva = VistaBurbuja(servicio)
        val p = WindowManager.LayoutParams(
            tamano, tamano,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = x
            this.y = y
            title = "Titans · Burbuja de la guía"
        }
        nueva.setOnTouchListener(Arrastre(p, tamano))
        try {
            ventanas.addView(nueva, p)
        } catch (_: RuntimeException) {
            return
        }
        vista = nueva
        parametros = p
        nueva.ritmo(escuchando)
    }

    /** Tras plegar o desplegar el Fold: la misma posición relativa, sin salirse de la pantalla nueva. */
    fun recolocar() {
        val actual = vista ?: return
        val p = parametros ?: return
        val (ancho, alto) = pantalla()
        val (x, y) = ReglasBurbuja.posicion(ajustes.burbujaX, ajustes.burbujaY, ancho, alto, p.width)
        p.x = x
        p.y = y
        runCatching { gestor?.updateViewLayout(actual, p) }
    }

    fun quitar() {
        val actual = vista ?: return
        vista = null
        parametros = null
        actual.detener()
        runCatching { gestor?.removeViewImmediate(actual) }
    }

    private fun pantalla(): Pair<Int, Int> {
        val limites = gestor?.currentWindowMetrics?.bounds
        return if (limites != null) limites.width() to limites.height()
        else servicio.resources.displayMetrics.let { it.widthPixels to it.heightPixels }
    }

    /** Arrastrar mueve la burbuja; soltar sin moverse es un toque. */
    private inner class Arrastre(private val p: WindowManager.LayoutParams, private val tamano: Int) : View.OnTouchListener {
        private val umbral = ViewConfiguration.get(servicio).scaledTouchSlop
        private var inicioX = 0f
        private var inicioY = 0f
        private var origenX = 0
        private var origenY = 0
        private var arrastrando = false

        override fun onTouch(v: View, evento: MotionEvent): Boolean {
            when (evento.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    inicioX = evento.rawX
                    inicioY = evento.rawY
                    origenX = p.x
                    origenY = p.y
                    arrastrando = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = evento.rawX - inicioX
                    val dy = evento.rawY - inicioY
                    if (!arrastrando && (abs(dx) > umbral || abs(dy) > umbral)) arrastrando = true
                    if (arrastrando) {
                        val (ancho, alto) = pantalla()
                        p.x = (origenX + dx).toInt().coerceIn(0, (ancho - tamano).coerceAtLeast(0))
                        p.y = (origenY + dy).toInt().coerceIn(0, (alto - tamano).coerceAtLeast(0))
                        runCatching { gestor?.updateViewLayout(v, p) }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (arrastrando) {
                        val (ancho, alto) = pantalla()
                        val (fx, fy) = ReglasBurbuja.fraccion(p.x, p.y, ancho, alto, tamano)
                        ajustes.guardarBurbuja(fx, fy)
                    } else {
                        v.performClick()
                        alTocar()
                    }
                    arrastrando = false
                }
                MotionEvent.ACTION_CANCEL -> arrastrando = false
            }
            return true
        }
    }

    @SuppressLint("ViewConstructor")
    private class VistaBurbuja(contexto: Context) : View(contexto) {
        private val densidad = resources.displayMetrics.density
        private val fondo = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = NEGRO_CALIDO }
        private val borde = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f * densidad
            color = DORADO_GUIA
        }
        private val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4f * densidad
            color = DORADO_GUIA
        }
        /** La «T» dorada del centro (sin imágenes: se dibuja con la letra del sistema). */
        private val letra = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = DORADO_GUIA
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        private var latido = 0f
        private var animador: ValueAnimator? = null

        init {
            contentDescription = Interfaz.t("Guía de pantalla: tócala para abrir el menú", "Screen guide: tap to open the menu")
            isClickable = true
        }

        fun ritmo(rapido: Boolean) {
            animador?.cancel()
            animador = null
            latido = 0f
            if (!ValueAnimator.areAnimatorsEnabled()) return invalidate()
            animador = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = if (rapido) 600L else 2_400L
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                interpolator = AccelerateDecelerateInterpolator()
                addUpdateListener {
                    latido = it.animatedValue as Float
                    invalidate()
                }
                if (isAttachedToWindow) start()
            }
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            animador?.start()
        }

        override fun onDetachedFromWindow() {
            detener()
            super.onDetachedFromWindow()
        }

        fun detener() {
            animador?.cancel()
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }

        override fun onDraw(lienzo: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val margen = 5f * densidad
            val radio = min(cx, cy) - margen
            lienzo.drawCircle(cx, cy, radio, fondo)
            letra.textSize = radio * 1.1f
            val base = cy - (letra.descent() + letra.ascent()) / 2f
            lienzo.drawText("T", cx, base, letra)
            halo.alpha = (30 + 90 * latido).toInt()
            lienzo.drawCircle(cx, cy, radio + 1.5f * densidad + latido * 2f * densidad, halo)
            lienzo.drawCircle(cx, cy, radio, borde)
        }
    }

    companion object {
        const val TAMANO_DP = 60f
        /** Negro cálido y dorado de la guía (#14110D y #D9B65E). */
        const val NEGRO_CALIDO = 0xFF14110D.toInt()
        const val DORADO_GUIA = 0xFFD9B65E.toInt()
    }
}
