package com.titanskeyboard.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import kotlin.math.abs

@SuppressLint("AppCompatCustomView") // La pantalla de prueba usa el tema nativo de Android.
internal class EditorDePrueba(contexto: Context) : EditText(contexto) {
    var alCambiarLectura: (Boolean) -> Unit = {}
    private var lecturaY: Int? = null
    private var contactoY = 0f
    private var desplazando = false
    private var recorriendoAccesibilidad = false
    private val umbral = ViewConfiguration.get(contexto).scaledTouchSlop
    private val revelarCursor = Runnable {
        if (isAttachedToWindow && hasFocus() && hasWindowFocus() && lecturaY == null &&
            !desplazando && selectionStart >= 0 && selectionStart == selectionEnd
        ) bringPointIntoView(selectionEnd)
    }

    init {
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                removeCallbacks(revelarCursor)
                if (lecturaY == null) post(revelarCursor)
            }
        })
    }

    fun volverAlCursor() {
        lecturaY = null
        alCambiarLectura(false)
        removeCallbacks(revelarCursor)
        post(revelarCursor)
    }

    override fun bringPointIntoView(offset: Int): Boolean =
        lecturaY == null && !desplazando && super.bringPointIntoView(offset)

    override fun moveCursorToVisibleOffset(): Boolean =
        lecturaY == null && !desplazando && super.moveCursorToVisibleOffset()

    override fun requestRectangleOnScreen(rectangle: Rect, immediate: Boolean): Boolean =
        lecturaY == null && !desplazando && super.requestRectangleOnScreen(rectangle, immediate)

    @SuppressLint("ClickableViewAccessibility") // El editor nativo conserva su selección y acciones de accesibilidad.
    override fun onTouchEvent(evento: MotionEvent): Boolean {
        when (evento.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                contactoY = evento.y
                desplazando = false
                if (canScrollVertically(1) || canScrollVertically(-1)) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
            }
            MotionEvent.ACTION_MOVE -> if (abs(evento.y - contactoY) > umbral) desplazando = true
            MotionEvent.ACTION_UP -> if (desplazando) cancelLongPress()
        }
        val resultado = super.onTouchEvent(evento)
        if (evento.actionMasked == MotionEvent.ACTION_UP || evento.actionMasked == MotionEvent.ACTION_CANCEL) {
            desplazando = false
            parent?.requestDisallowInterceptTouchEvent(false)
        }
        return resultado
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        val anterior = recorriendoAccesibilidad
        recorriendoAccesibilidad = action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD ||
            action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD ||
            action == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP.id ||
            action == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.id
        return try { super.performAccessibilityAction(action, arguments) }
        finally { recorriendoAccesibilidad = anterior }
    }

    override fun onScrollChanged(x: Int, y: Int, anteriorX: Int, anteriorY: Int) {
        super.onScrollChanged(x, y, anteriorX, anteriorY)
        if (y == anteriorY || !desplazando && !recorriendoAccesibilidad) return
        lecturaY = if (canScrollVertically(1)) y else null
        alCambiarLectura(lecturaY != null)
    }

    override fun onLayout(cambio: Boolean, izquierda: Int, arriba: Int, derecha: Int, abajo: Int) {
        super.onLayout(cambio, izquierda, arriba, derecha, abajo)
        lecturaY?.let { scrollTo(scrollX, it) }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(revelarCursor)
        super.onDetachedFromWindow()
    }
}
