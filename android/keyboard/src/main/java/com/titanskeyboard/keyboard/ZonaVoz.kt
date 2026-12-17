package com.titanskeyboard.keyboard

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * v0.2.3 · B: animación de voz. Barras doradas sobre negro cálido que siguen tu voz.
 *
 * Solo dibuja cuadros nuevos (unos 30 por segundo) mientras está visible, en una ventana visible,
 * con un estado activo y con las animaciones del sistema encendidas. Si el usuario quitó las
 * animaciones, queda una figura quieta. No asigna memoria al dibujar.
 */
internal class AnimacionVoz(contexto: Context) : View(contexto) {
    private val pincel = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = DORADO }
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = DORADO; alpha = 26 }
    private var estado: EstadoVoz? = null
    private var objetivo = 0f
    private var nivel = 0f
    private val inicio = SystemClock.uptimeMillis()
    private val cuadro = Runnable { invalidate() }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    private val quieta: Boolean get() = !ValueAnimator.areAnimatorsEnabled()

    fun fijar(nuevo: EstadoVoz?) {
        if (nuevo == estado) return
        estado = nuevo
        contentDescription = when (nuevo) {
            EstadoVoz.PREPARANDO -> context.getString(R.string.tk_voz_preparando)
            EstadoVoz.ESCUCHANDO -> context.getString(R.string.tk_voz_escuchando)
            EstadoVoz.TRANSCRIBIENDO -> context.getString(R.string.tk_voz_transcribiendo)
            EstadoVoz.LEYENDO -> context.getString(R.string.tk_voz_leyendo)
            null -> null
        }
        if (nuevo == null) {
            objetivo = 0f
            nivel = 0f
            removeCallbacks(cuadro)
        }
        invalidate()
    }

    fun nivel(amplitud: Float) {
        objetivo = amplitud.coerceIn(0f, 1f)
        if (quieta) return // La versión quieta no se mueve con la voz.
        if (!estaAnimando()) invalidate()
    }

    private fun estaAnimando() = estado != null && isShown && windowVisibility == VISIBLE && !quieta

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val actual = estado ?: return
        val sinMovimiento = quieta
        nivel = OndaVoz.suavizar(nivel, objetivo)
        val fase = (SystemClock.uptimeMillis() - inicio) / 1000f
        val n = OndaVoz.BARRAS
        val ancho = width.toFloat()
        val alto = height.toFloat()
        val centro = alto / 2f
        val paso = ancho / (n + 2)
        val grosor = paso * .46f
        // Halo suave detrás, más grande cuanto más fuerte hablas.
        canvas.drawCircle(ancho / 2f, centro, alto * (.32f + .18f * nivel), halo)
        for (i in 0 until n) {
            val mitad = alto * .46f * OndaVoz.altura(i, actual, nivel, fase, sinMovimiento)
            val x = paso * (i + 1.5f) - grosor / 2f
            pincel.alpha = (255 * OndaVoz.opacidad(i)).roundToInt()
            canvas.drawRoundRect(x, centro - mitad, x + grosor, centro + mitad, grosor / 2f, grosor / 2f, pincel)
        }
        // M-4: nunca dos ciclos a la vez (se quita el pendiente antes de pedir el siguiente).
        removeCallbacks(cuadro)
        if (estaAnimando()) postDelayed(cuadro, 33)
    }

    override fun onVisibilityChanged(cambiada: View, visibilidad: Int) {
        super.onVisibilityChanged(cambiada, visibilidad)
        removeCallbacks(cuadro)
        if (visibilidad == VISIBLE) invalidate()
    }

    override fun onWindowVisibilityChanged(visibilidad: Int) {
        super.onWindowVisibilityChanged(visibilidad)
        removeCallbacks(cuadro)
        if (visibilidad == VISIBLE) invalidate()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(cuadro)
        super.onDetachedFromWindow()
    }
}

/**
 * v0.2.3 · A: lo que ocupa el lugar de las teclas mientras dictas. Arriba el estado, al centro el
 * texto en grande, debajo la animación y abajo Cancelar, Teclado y Terminar (del lado de la mano).
 */
@SuppressLint("ViewConstructor")
internal class ZonaVoz(
    contexto: Context,
    private val alCancelar: () -> Unit,
    private val alTeclado: () -> Unit,
    private val alTerminar: () -> Unit,
    /** v0.2.4: botón «Parar» de la lectura de lo copiado. */
    private val alParar: () -> Unit = {},
) : LinearLayout(contexto) {
    private val densidad = resources.displayMetrics.density
    private val etiqueta = TextView(contexto).apply {
        setTextColor(DORADO)
        textSize = 13f
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        setPadding(dp(8), dp(4), dp(8), dp(2))
    }
    private val texto = TextView(contexto).apply {
        setTextColor(BLANCO)
        setHintTextColor(0xFF8F8576.toInt())
        textSize = 20f
        setLineSpacing(0f, 1.12f)
        setHint(R.string.tk_voz_habla)
        setPadding(dp(10), dp(4), dp(10), dp(4))
    }
    private val desplazable = ScrollView(contexto).apply {
        isVerticalScrollBarEnabled = true
        overScrollMode = OVER_SCROLL_NEVER
        addView(texto, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }
    val animacion = AnimacionVoz(contexto)
    private val cancelar = boton(R.string.tk_cancelar, principal = false) { alCancelar() }
    private val teclado = boton(R.string.tk_voz_teclado, principal = false) { alTeclado() }.apply {
        contentDescription = context.getString(R.string.tk_voz_teclado_desc)
        textSize = 13f
    }
    private val terminar = boton(R.string.tk_voz_terminar, principal = true) { alTerminar() }.apply {
        contentDescription = context.getString(R.string.tk_voz_terminar_desc)
    }
    private val fila = LinearLayout(contexto).apply { gravity = Gravity.CENTER_VERTICAL }
    private var mano: ManoTeclado? = null
    /** v0.2.4: en la lectura de lo copiado, un solo botón «Parar», dorado, grande y ancho. */
    private val parar = boton(R.string.tk_lectura_parar, principal = true) { alParar() }.apply {
        contentDescription = context.getString(R.string.tk_lectura_parar_desc)
        textSize = 17f
    }
    private val filaLectura = LinearLayout(contexto).apply {
        gravity = Gravity.CENTER_VERTICAL
        visibility = GONE
        addView(parar, LayoutParams(0, dp(52), 1f).apply { marginStart = dp(8); marginEnd = dp(8) })
    }

    init {
        orientation = VERTICAL
        visibility = GONE
        addView(etiqueta, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(desplazable, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(animacion, LayoutParams(LayoutParams.MATCH_PARENT, dp(64)))
        addView(fila, LayoutParams(LayoutParams.MATCH_PARENT, dp(56)))
        addView(filaLectura, LayoutParams(LayoutParams.MATCH_PARENT, dp(60)))
        colocar(ManoTeclado.DERECHA)
    }

    fun presentar(
        estado: EstadoVoz, rotulo: String, valor: String, alto: Int, nuevaMano: ManoTeclado, puedeTerminar: Boolean,
    ) {
        if (layoutParams != null && layoutParams.height != alto) {
            layoutParams = layoutParams.apply { height = alto }
        }
        colocar(nuevaMano)
        if (fila.visibility != VISIBLE) fila.visibility = VISIBLE
        if (filaLectura.visibility != GONE) filaLectura.visibility = GONE
        animacion.fijar(estado)
        if (etiqueta.text.toString() != rotulo) etiqueta.text = rotulo
        if (!valor.contentEquals(texto.text)) {
            texto.text = valor
            desplazable.post { desplazable.scrollTo(0, (texto.height - desplazable.height).coerceAtLeast(0)) }
        }
        terminar.isEnabled = puedeTerminar
        terminar.alpha = if (puedeTerminar) 1f else .5f
    }

    /**
     * v0.2.4: lectura de lo copiado. Arriba «Leyendo lo copiado», el texto en grande (se puede
     * desplazar), la animación y abajo solo «Parar». Mismo alto que las teclas.
     */
    fun leer(valor: String, alto: Int, voz: VozLectura? = null) {
        if (layoutParams != null && layoutParams.height != alto) {
            layoutParams = layoutParams.apply { height = alto }
        }
        if (fila.visibility != GONE) fila.visibility = GONE
        if (filaLectura.visibility != VISIBLE) filaLectura.visibility = VISIBLE
        animacion.fijar(EstadoVoz.LEYENDO)
        // v0.2.6: con la «Voz mejorada» en juego, el rótulo dice cuál voz suena; sin ella, igual que la v0.2.4.
        val cual = when (voz) {
            VozLectura.PREPARANDO -> R.string.tk_lectura_voz_preparando
            VozLectura.MEJORADA -> R.string.tk_lectura_voz_mejorada
            VozLectura.TELEFONO_LARGO -> R.string.tk_lectura_voz_larga
            VozLectura.TELEFONO_FALLO -> R.string.tk_lectura_voz_fallo
            VozLectura.TELEFONO_CLAVE -> R.string.tk_lectura_voz_clave
            VozLectura.TELEFONO, null -> null
        }
        val rotulo = context.getString(R.string.tk_lectura_titulo) + (cual?.let { " · " + context.getString(it) } ?: "")
        if (etiqueta.text.toString() != rotulo) etiqueta.text = rotulo
        if (!valor.contentEquals(texto.text)) {
            texto.text = valor
            desplazable.post { desplazable.scrollTo(0, 0) }
        }
    }

    /** Se apaga la animación y se suelta el texto al salir del dictado. */
    fun soltar() {
        animacion.fijar(null)
        texto.text = ""
    }

    private fun colocar(nueva: ManoTeclado) {
        if (nueva == mano) return
        mano = nueva
        fila.removeAllViews()
        val (izquierda, derecha) = nueva.ordenar(cancelar, terminar).let { it[0] to it[1] }
        fila.addView(izquierda, LayoutParams(0, dp(48), 1.2f).apply { marginStart = dp(4); marginEnd = dp(4) })
        fila.addView(teclado, LayoutParams(0, dp(40), .9f).apply { marginStart = dp(4); marginEnd = dp(4) })
        fila.addView(derecha, LayoutParams(0, dp(48), 1.2f).apply { marginStart = dp(4); marginEnd = dp(4) })
    }

    private fun boton(rotulo: Int, principal: Boolean, accion: () -> Unit) = Button(context).apply {
        setText(rotulo)
        isAllCaps = false
        textSize = 15f
        minHeight = 0
        minimumHeight = 0
        minWidth = 0
        minimumWidth = 0
        stateListAnimator = null
        if (principal) typeface = Typeface.DEFAULT_BOLD
        setTextColor(if (principal) NEGRO else BLANCO)
        background = StateListDrawable().apply {
            fun forma(color: Int) = GradientDrawable().apply {
                setColor(color)
                cornerRadius = dp(10).toFloat()
            }
            val base = if (principal) DORADO else 0xFF302B27.toInt()
            val pulsado = if (principal) 0xFFB08F3E.toInt() else 0xFF493C29.toInt()
            addState(intArrayOf(android.R.attr.state_pressed), forma(pulsado))
            addState(intArrayOf(), forma(base))
        }
        setOnClickListener { accion() }
    }

    private fun dp(valor: Int) = (valor * densidad + .5f).toInt()
}
