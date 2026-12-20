package com.titanskeyboard.keyboard.guia

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import com.titanskeyboard.keyboard.DORADO
import com.titanskeyboard.keyboard.NEGRO

/** Dónde está la flechita y a dónde va (pura: se prueba sin teléfono). Coordenadas de la pantalla, en píxeles. */
object RutaCursor {
    /** El punto de la flechita a una fracción [t] (0..1) del viaje, con un arco suave hacia arriba. */
    fun punto(desdeX: Float, desdeY: Float, hastaX: Float, hastaY: Float, t: Float): Pair<Float, Float> {
        val f = t.coerceIn(0f, 1f)
        val x = desdeX + (hastaX - desdeX) * f
        val arco = -kotlin.math.abs(hastaX - desdeX).coerceAtMost(240f) * 0.15f * 4f * f * (1f - f)
        val y = desdeY + (hastaY - desdeY) * f + arco
        return x to y
    }

    /** Dónde espera la flechita sin destino: abajo, al centro, encima del letrero del estado. */
    fun reposo(ancho: Int, alto: Int, densidad: Float): Pair<Float, Float> = ancho / 2f to alto - 140f * densidad
}

/**
 * 1.3.0 · El estado visible de la guía: un letrero oscuro y dorado abajo («Escuchando», «Pensando», «Tocando: Enviar»,
 * «¿Qué sigo?») con su anillo, y una flechita dorada que viaja al botón que va a tocar (y hace una ondita al tocarlo).
 *
 * Es una ventana TYPE_ACCESSIBILITY_OVERLAY del servicio que NO recibe toques (el dedo pasa a la app de abajo), como el
 * círculo dorado. Solo se mueve lo que hace falta: la onda mientras escucha, el giro lento mientras piensa y el viaje
 * de la flechita; esperando tu orden queda quieta y tenue. Con «Quitar animaciones» de Android nada se mueve: solo
 * cambian el texto, el color y la forma. Apagada, no se ve nada. El texto corto también va a TalkBack.
 */
class CapaGuia {
    private var vista: VistaCapa? = null
    private var gestor: WindowManager? = null

    /** Muestra [estado] (o quita todo con [FormaEstado.NADA]). [contexto]: el del servicio de Accesibilidad. */
    fun mostrar(contexto: Context?, estado: VistaEstado, toques: Int) {
        if (estado.forma == FormaEstado.NADA) return quitar()
        val actual = vista ?: crear(contexto ?: return) ?: return
        actual.poner(estado, toques)
    }

    /** El botón al que va la flechita (los límites del círculo dorado), o null para que vuelva a su sitio. */
    fun destino(limites: Limites?) {
        vista?.destino(limites)
    }

    fun quitar() {
        val actual = vista ?: return
        vista = null
        actual.detener()
        try {
            gestor?.removeViewImmediate(actual)
        } catch (_: RuntimeException) {
            // ya no estaba
        }
        gestor = null
    }

    private fun crear(contexto: Context): VistaCapa? {
        val ventanas = contexto.getSystemService(WindowManager::class.java) ?: return null
        val nueva = VistaCapa(contexto)
        val parametros = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            title = "Titans · Estado de la guía"
        }
        return try {
            ventanas.addView(nueva, parametros)
            gestor = ventanas
            vista = nueva
            nueva
        } catch (_: RuntimeException) {
            null // el servicio se desconectó o Android no deja dibujar ahora: la voz sigue
        }
    }

    @SuppressLint("ViewConstructor")
    private class VistaCapa(contexto: Context) : View(contexto) {
        private val densidad = resources.displayMetrics.density
        private val animar = ValueAnimator.areAnimatorsEnabled()
        private var estado = VistaEstado(FormaEstado.NADA, "", "")
        private var toques = 0

        private val fondo = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = NEGRO; alpha = 235 }
        private val borde = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.2f * densidad
            color = DORADO
            alpha = 170
        }
        private val anillo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f * densidad
            strokeCap = Paint.Cap.ROUND
            color = DORADO
        }
        private val texto = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = DORADO
            textSize = 15f * densidad
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        private val flecha = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = DORADO; style = Paint.Style.FILL }
        private val filo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = NEGRO
            style = Paint.Style.STROKE
            strokeWidth = 1.5f * densidad
            strokeJoin = Paint.Join.ROUND
        }
        private val onda = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f * densidad
            color = DORADO
        }
        private val caja = RectF()
        private val forma = Path()
        private val posicion = IntArray(2)

        // La flechita: dónde está, de dónde viene y a dónde va (pantalla).
        private var cursorX = Float.NaN
        private var cursorY = Float.NaN
        private var desdeX = 0f
        private var desdeY = 0f
        private var hastaX = Float.NaN
        private var hastaY = Float.NaN
        private var ondaToque = 1f

        /** 0..1 que da vueltas: onda (escuchando) o giro (pensando). Solo corre en esas dos formas. */
        private var ciclo = 0f
        private val vuelta: ValueAnimator? = if (animar) ValueAnimator.ofFloat(0f, 1f).apply {
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { ciclo = it.animatedValue as Float; invalidate() }
        } else null
        private val viaje: ValueAnimator? = if (animar) ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 450L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                val (x, y) = RutaCursor.punto(desdeX, desdeY, hastaX, hastaY, it.animatedValue as Float)
                cursorX = x
                cursorY = y
                invalidate()
            }
        } else null
        private val ondita: ValueAnimator? = if (animar) ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 500L
            addUpdateListener { ondaToque = it.animatedValue as Float; invalidate() }
        } else null

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
            accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        }

        fun poner(nuevo: VistaEstado, nuevosToques: Int) {
            val antes = estado
            estado = nuevo
            if (nuevo.anuncio != antes.anuncio) contentDescription = nuevo.anuncio
            if (nuevosToques != toques) {
                toques = nuevosToques
                if (ondita != null) ondita.start() else ondaToque = 1f
            }
            if (nuevo.forma != FormaEstado.CURSOR && !hastaX.isNaN()) {
                hastaX = Float.NaN // fuera de ACTUANDO la flechita deja de seguir al botón
            }
            ajustarVuelta()
            invalidate()
        }

        fun destino(limites: Limites?) {
            if (limites == null || limites.isEmpty) {
                hastaX = Float.NaN
                invalidate()
                return
            }
            if (cursorX.isNaN()) iniciarCursor()
            desdeX = cursorX
            desdeY = cursorY
            hastaX = limites.centerX().toFloat()
            hastaY = limites.centerY().toFloat()
            if (viaje != null) {
                viaje.cancel()
                viaje.start()
            } else {
                cursorX = hastaX
                cursorY = hastaY
                invalidate()
            }
        }

        private fun iniciarCursor() {
            val (x, y) = RutaCursor.reposo(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels, densidad)
            cursorX = x
            cursorY = y
        }

        private fun ajustarVuelta() {
            val v = vuelta ?: return
            when (estado.forma) {
                FormaEstado.ONDA -> { v.duration = 1_600L; if (!v.isStarted) v.start() }
                FormaEstado.GIRA -> { v.duration = 2_400L; if (!v.isStarted) v.start() }
                else -> if (v.isStarted) { v.cancel(); ciclo = 0f } // quieto cuando no hace falta moverse
            }
        }

        fun detener() {
            vuelta?.cancel()
            viaje?.cancel()
            ondita?.cancel()
        }

        override fun onDetachedFromWindow() {
            detener()
            super.onDetachedFromWindow()
        }

        override fun onDraw(lienzo: Canvas) {
            if (estado.forma == FormaEstado.NADA) return
            getLocationOnScreen(posicion)
            dibujarLetrero(lienzo)
            if (estado.forma == FormaEstado.CURSOR || estado.forma == FormaEstado.CURSOR_TENUE) dibujarCursor(lienzo)
        }

        /** Abajo, al centro: el anillo (con su onda o su giro) y el texto corto. */
        private fun dibujarLetrero(lienzo: Canvas) {
            val r = 9f * densidad
            val margen = 14f * densidad
            val anchoTexto = texto.measureText(estado.texto)
            val ancho = margen * 2 + r * 2 + 10f * densidad + anchoTexto
            val alto = 44f * densidad
            val cx = width / 2f
            val abajo = height - 72f * densidad
            caja.set(cx - ancho / 2, abajo - alto, cx + ancho / 2, abajo)
            lienzo.drawRoundRect(caja, alto / 2, alto / 2, fondo)
            lienzo.drawRoundRect(caja, alto / 2, alto / 2, borde)
            val ax = caja.left + margen + r
            val ay = caja.centerY()
            when (estado.forma) {
                FormaEstado.ONDA -> {
                    anillo.alpha = 255
                    lienzo.drawCircle(ax, ay, r, anillo)
                    if (animar) {
                        onda.alpha = (140 * (1f - ciclo)).toInt()
                        lienzo.drawCircle(ax, ay, r + 7f * densidad * ciclo, onda)
                    }
                }
                FormaEstado.GIRA -> {
                    anillo.alpha = 90
                    lienzo.drawCircle(ax, ay, r, anillo)
                    anillo.alpha = 255
                    caja.set(ax - r, ay - r, ax + r, ay + r)
                    lienzo.drawArc(caja, 360f * ciclo - 90f, 110f, false, anillo)
                }
                FormaEstado.CURSOR -> {
                    anillo.alpha = 255
                    lienzo.drawCircle(ax, ay, r * 0.55f, flecha.apply { alpha = 255 })
                    lienzo.drawCircle(ax, ay, r, anillo)
                }
                else -> {
                    anillo.alpha = 110
                    lienzo.drawCircle(ax, ay, r, anillo)
                }
            }
            texto.alpha = if (estado.forma == FormaEstado.CURSOR_TENUE) 200 else 255
            val base = ay - (texto.descent() + texto.ascent()) / 2
            lienzo.drawText(estado.texto, ax + r + 10f * densidad, base, texto)
        }

        /** La flechita (punta arriba a la izquierda, como la de un ratón), con su ondita al tocar. */
        private fun dibujarCursor(lienzo: Canvas) {
            if (cursorX.isNaN()) iniciarCursor()
            val x = cursorX - posicion[0]
            val y = cursorY - posicion[1]
            val tenue = estado.forma == FormaEstado.CURSOR_TENUE
            if (!tenue && ondaToque < 1f) {
                onda.alpha = (200 * (1f - ondaToque)).toInt()
                lienzo.drawCircle(x, y, (8f + 26f * ondaToque) * densidad, onda)
            }
            val s = densidad
            forma.reset()
            forma.moveTo(x, y)
            forma.lineTo(x, y + 22f * s)
            forma.lineTo(x + 6f * s, y + 17f * s)
            forma.lineTo(x + 10f * s, y + 26f * s)
            forma.lineTo(x + 14f * s, y + 24f * s)
            forma.lineTo(x + 10f * s, y + 15.5f * s)
            forma.lineTo(x + 17f * s, y + 15.5f * s)
            forma.close()
            flecha.alpha = if (tenue) 110 else 255
            filo.alpha = if (tenue) 110 else 230
            lienzo.drawPath(forma, flecha)
            lienzo.drawPath(forma, filo)
        }
    }
}
