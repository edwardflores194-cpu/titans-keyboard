package com.titanskeyboard.keyboard.guia

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.titanskeyboard.keyboard.Interfaz
import com.titanskeyboard.keyboard.R

/**
 * Menú dorado: lo que abre el atajo de Accesibilidad (o la burbuja de la guía). Una capa
 * de Accesibilidad a pantalla completa (TYPE_ACCESSIBILITY_OVERLAY) con un fondo oscuro suave y una tarjeta negra
 * cálida con borde dorado y cuatro botones con palabras: «Guíame», «Lee mi pantalla», «Tradúcelo» y «Parar la guía».
 * Se cierra al elegir, al tocar fuera de la tarjeta o con «Atrás».
 */
class MenuDorado(private val servicio: Context) {
    /** 1.2.0 · [SI]: «Sí, tócalo», solo mientras la guía espera el «sí» de algo delicado (Modo seguro). */
    enum class Opcion { GUIAME, LEER, TRADUCIR, PARAR, SI }

    private var vista: View? = null
    private val gestor get() = servicio.getSystemService(WindowManager::class.java)

    val abierto: Boolean get() = vista != null

    fun mostrar(mostradas: List<Opcion> = NORMAL, alElegir: (Opcion) -> Unit) {
        if (vista != null) return cerrar()
        val ventanas = gestor ?: return
        val densidad = servicio.resources.displayMetrics.density
        fun dp(valor: Int) = (valor * densidad).toInt()

        val tarjeta = LinearLayout(servicio).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = GradientDrawable().apply {
                setColor(BurbujaGuia.NEGRO_CALIDO)
                cornerRadius = 18f * densidad
                setStroke(dp(1).coerceAtLeast(2), BurbujaGuia.DORADO_GUIA)
            }
            isClickable = true // los toques dentro de la tarjeta no la cierran
            elevation = 12f * densidad
        }
        tarjeta.addView(TextView(servicio).apply {
            text = Interfaz.t("Guía de pantalla", "Screen guide")
            textSize = 15f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            letterSpacing = 0.08f
            setTextColor(BurbujaGuia.DORADO_GUIA)
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, 0, 0, dp(10))
        })
        val opciones = mostradas.map { opcion ->
            opcion to when (opcion) {
                Opcion.GUIAME -> R.string.tkg_menu_guiame
                Opcion.LEER -> R.string.tkg_menu_leer
                Opcion.TRADUCIR -> R.string.tkg_menu_traducir
                Opcion.PARAR -> R.string.tkg_menu_parar
                Opcion.SI -> R.string.tkg_menu_si
            }
        }
        for ((opcion, texto) in opciones) {
            tarjeta.addView(TextView(servicio).apply {
                setText(texto)
                textSize = 17f
                setTextColor(if (opcion == Opcion.PARAR) 0xFFE9DFC8.toInt() else BurbujaGuia.DORADO_GUIA)
                gravity = Gravity.CENTER
                minHeight = dp(52)
                minWidth = dp(220)
                background = GradientDrawable().apply {
                    setColor(0xFF221C12.toInt())
                    cornerRadius = 12f * densidad
                    setStroke(dp(1), 0x66D8B46A)
                }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    cerrar()
                    alElegir(opcion)
                }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            })
        }

        val fondo = Fondo(servicio) { cerrar() }.apply {
            setBackgroundColor(0x8C000000.toInt())
            addView(tarjeta, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
            isFocusableInTouchMode = true
        }
        val parametros = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM,
            PixelFormat.TRANSLUCENT,
        ).apply { title = "Titans · Menú de la guía" }
        try {
            ventanas.addView(fondo, parametros)
        } catch (_: RuntimeException) {
            return
        }
        vista = fondo
        fondo.requestFocus()
    }

    companion object {
        val NORMAL = listOf(Opcion.GUIAME, Opcion.LEER, Opcion.TRADUCIR, Opcion.PARAR)
    }

    fun cerrar() {
        val actual = vista ?: return
        vista = null
        runCatching { gestor?.removeViewImmediate(actual) }
    }

    /** El fondo: un toque fuera de la tarjeta o «Atrás» cierran el menú. */
    @SuppressLint("ViewConstructor")
    private class Fondo(contexto: Context, private val alCerrar: () -> Unit) : FrameLayout(contexto) {
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(evento: MotionEvent): Boolean {
            if (evento.actionMasked == MotionEvent.ACTION_UP) alCerrar()
            return true
        }

        override fun dispatchKeyEvent(evento: KeyEvent): Boolean {
            if (evento.keyCode == KeyEvent.KEYCODE_BACK) {
                if (evento.action == KeyEvent.ACTION_UP) alCerrar()
                return true
            }
            return super.dispatchKeyEvent(evento)
        }
    }
}
