package com.titanskeyboard.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo

/**
 * 1.3.0 · La barrita de arriba del teclado. Mantenerla pulsada (350 ms, con una vibración corta) y
 * arrastrar hace las teclas más altas o más bajas (1.5.0); doble toque vuelve a la altura de fábrica. Es una vista aparte, así
 * que los botones de la barra de herramientas nunca empiezan el arrastre. Con TalkBack: «Más alto», «Más bajo»
 * y «Altura de fábrica» como acciones.
 */
@SuppressLint("ViewConstructor") // La crea TecladoVista con sus funciones.
internal class BarritaAltura(
    contexto: Context,
    private val alEmpezar: (yPantalla: Float) -> Unit,
    private val alMover: (yPantalla: Float) -> Unit,
    private val alTerminar: () -> Unit,
    private val alRestablecer: () -> Unit,
    private val alPaso: (subir: Boolean) -> Unit,
) : View(contexto) {
    private val densidad = resources.displayMetrics.density
    private val gesto = GestoBarrita(
        ViewConfiguration.get(contexto).scaledTouchSlop.toFloat(),
        ViewConfiguration.getDoubleTapTimeout().toLong(),
    )
    private val pincel = Paint(Paint.ANTI_ALIAS_FLAG)
    private val forma = RectF()
    private var ultimaY = 0f
    /** 1.5.0: el acento del estilo (dorado de fábrica). */
    var acento = DORADO
        set(valor) { field = valor; invalidate() }
    private val empezar = Runnable {
        if (gesto.cumplirEspera()) {
            alEmpezar(ultimaY)
            invalidate()
        }
    }

    init {
        contentDescription = contexto.getString(R.string.tk_barrita)
        tooltipText = contexto.getString(R.string.tk_barrita_ayuda)
        isFocusable = true
        accessibilityDelegate = object : AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.addAction(AccessibilityNodeInfo.AccessibilityAction(
                    AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP.id, context.getString(R.string.tk_barrita_subir)))
                info.addAction(AccessibilityNodeInfo.AccessibilityAction(
                    AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.id, context.getString(R.string.tk_barrita_bajar)))
                info.addAction(AccessibilityNodeInfo.AccessibilityAction(
                    R.id.tk_accion_altura_fabrica, context.getString(R.string.tk_barrita_fabrica)))
            }

            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean = when (action) {
                AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP.id -> { alPaso(true); true }
                AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.id -> { alPaso(false); true }
                R.id.tk_accion_altura_fabrica -> { alRestablecer(); true }
                else -> super.performAccessibilityAction(host, action, args)
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val ancho = 36 * densidad
        val alto = 4 * densidad
        val x = (width - ancho) / 2f
        val y = (height - alto) / 2f
        forma.set(x, y, x + ancho, y + alto)
        pincel.color = if (gesto.arrastrando) acento else 0xFF6F665A.toInt()
        canvas.drawRoundRect(forma, alto / 2, alto / 2, pincel)
    }

    @SuppressLint("ClickableViewAccessibility") // TalkBack usa las acciones de arriba.
    override fun onTouchEvent(evento: MotionEvent): Boolean {
        ultimaY = evento.rawY
        when (evento.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                gesto.bajar(evento.eventTime, evento.rawY)
                postDelayed(empezar, DesplazamientoTeclado.ESPERA_MS)
            }
            MotionEvent.ACTION_MOVE -> if (gesto.arrastrando) alMover(evento.rawY) else {
                gesto.mover(evento.rawY)
                if (gesto.cancelado) removeCallbacks(empezar)
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(empezar)
                val arrastraba = gesto.arrastrando
                if (arrastraba) alMover(evento.rawY)
                val doble = gesto.soltar(evento.eventTime)
                if (arrastraba) alTerminar() else if (doble) alRestablecer()
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(empezar)
                val arrastraba = gesto.arrastrando
                gesto.cancelar()
                if (arrastraba) alTerminar()
                invalidate()
            }
        }
        return true
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(empezar)
        if (gesto.arrastrando) {
            gesto.cancelar()
            alTerminar()
        }
        super.onDetachedFromWindow()
    }
}

/**
 * 1.3.0 · Fondo de los cuatro botones del centro en los divididos: un círculo con borde dorado (lleno de
 * marrón al pulsarlo). Siempre redondo aunque la celda no sea cuadrada, y nunca más de 52 dp.
 */
internal class CirculoDorado(private val densidad: Float, private val pulsado: Int) : android.graphics.drawable.Drawable() {
    private val borde = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * densidad
        color = DORADO
    }
    private val relleno = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pulsado }
    private var apretado = false

    override fun draw(canvas: Canvas) {
        val caja = bounds
        val radio = minOf(caja.width(), caja.height(), (52 * densidad).toInt()) / 2f - borde.strokeWidth
        if (radio <= 0) return
        if (apretado) canvas.drawCircle(caja.exactCenterX(), caja.exactCenterY(), radio, relleno)
        canvas.drawCircle(caja.exactCenterX(), caja.exactCenterY(), radio, borde)
    }

    override fun isStateful(): Boolean = true

    override fun onStateChange(state: IntArray): Boolean {
        val nuevo = state.any { it == android.R.attr.state_pressed || it == android.R.attr.state_activated }
        if (nuevo == apretado) return false
        apretado = nuevo
        invalidateSelf()
        return true
    }

    override fun setAlpha(alpha: Int) {
        borde.alpha = alpha
        relleno.alpha = alpha
    }

    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
        borde.colorFilter = colorFilter
        relleno.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
}

/**
 * 1.5.0 · Botón redondo de los estilos nuevos (los cuatro del centro y el micrófono de la barra): borde fino, relleno
 * de acento (micrófono) o nada, según el diseño.
 */
internal class CirculoBoton(
    private val relleno: Int?, private val pulsado: Int, private val colorBorde: Int?, grosor: Float, private val maximo: Float,
) : android.graphics.drawable.Drawable() {
    private val pincelBorde = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = grosor
        color = colorBorde ?: 0
    }
    private val pincel = Paint(Paint.ANTI_ALIAS_FLAG)
    private var apretado = false

    override fun draw(canvas: Canvas) {
        val radio = minOf(bounds.width().toFloat(), bounds.height().toFloat(), maximo) / 2f
        if (radio <= 0) return
        val color = if (apretado) pulsado else relleno
        if (color != null) {
            pincel.color = color
            canvas.drawCircle(bounds.exactCenterX(), bounds.exactCenterY(), radio, pincel)
        }
        if (colorBorde != null && pincelBorde.strokeWidth > 0) {
            canvas.drawCircle(bounds.exactCenterX(), bounds.exactCenterY(), radio - pincelBorde.strokeWidth / 2, pincelBorde)
        }
    }

    override fun isStateful(): Boolean = true

    override fun onStateChange(state: IntArray): Boolean {
        val nuevo = state.any { it == android.R.attr.state_pressed || it == android.R.attr.state_activated }
        if (nuevo == apretado) return false
        apretado = nuevo
        invalidateSelf()
        return true
    }

    override fun setAlpha(alpha: Int) = Unit // se atenúa la vista entera, no el dibujo
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
}

/** 1.5.0 · «IA» en letras, como en el lienzo, para el botón del centro de los estilos nuevos (toma el tinte de la vista). */
internal class LetrasIA(private val tamano: Float) : android.graphics.drawable.Drawable() {
    private val pincel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = tamano
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
    }

    override fun getIntrinsicWidth() = (tamano * 1.8f).toInt()
    override fun getIntrinsicHeight() = (tamano * 1.4f).toInt()

    override fun draw(canvas: Canvas) {
        canvas.drawText("IA", bounds.exactCenterX(), bounds.exactCenterY() - (pincel.ascent() + pincel.descent()) / 2, pincel)
    }

    override fun setTintList(tint: android.content.res.ColorStateList?) {
        pincel.color = tint?.defaultColor ?: DORADO
        invalidateSelf()
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
}
