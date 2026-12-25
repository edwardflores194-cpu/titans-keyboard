package com.titanskeyboard.keyboard.hablar

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.PaintDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.StateListDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.titanskeyboard.keyboard.BLANCO
import com.titanskeyboard.keyboard.DORADO
import com.titanskeyboard.keyboard.NEGRO
import com.titanskeyboard.keyboard.R
import com.titanskeyboard.keyboard.VozInstalada

/**
 * 1.5.0 · Lo que aparece detrás de las teclas cuando bajan: el orbe, una línea de estado, la tarjeta con el texto y un botón.
 * Mide exactamente lo que medía el teclado (la app de arriba no se mueve). Siempre oscuro, como los demás paneles.
 */
@SuppressLint("ViewConstructor")
internal class PanelHablar(
    contexto: Context, nivelVoz: () -> Float?,
    private val alTocarOrbe: () -> Unit, private val alCerrar: () -> Unit, private val alInsertar: () -> Unit,
    private val alUsarMias: () -> Unit,
    private val alMirar: () -> Unit,
    private val alAbrirFuente: (String) -> Unit,
) : ViewGroup(contexto) {
    private val densidad = resources.displayMetrics.density
    val orbe = OrbeVista(contexto, nivelVoz)
    private val tocar = View(contexto).apply {
        isClickable = true
        isFocusable = true
        setOnClickListener { alTocarOrbe() }
    }
    private val titulo = TextView(contexto).apply {
        setTextColor(0xFFF4EEDF.toInt())
        textSize = 17f
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val detalle = TextView(contexto).apply {
        setTextColor(0xFFBDB29A.toInt())
        textSize = 13f
        maxLines = 3
        ellipsize = TextUtils.TruncateAt.END
        setPadding(0, dp(3f), 0, 0)
    }
    private val estado = LinearLayout(contexto).apply {
        orientation = LinearLayout.VERTICAL
        addView(titulo, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(detalle, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }
    private val texto = TextView(contexto).apply {
        setTextColor(BLANCO)
        textSize = 16f
        setLineSpacing(0f, 1.12f)
        setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
    }
    /** 1.5.0 · «Te oí: …»: pequeño y aparte, encima del texto; «Insertar» nunca lo escribe. */
    private val oido = TextView(contexto).apply {
        setTextColor(0xFFBDB29A.toInt())
        textSize = 13f
        setPadding(dp(14f), dp(10f), dp(14f), 0)
        visibility = GONE
    }
    /** 1.5.0 · Un aviso largo («Sin verificar: …», cómo encender la guía) no cabe en las líneas de estado: va aquí, entero. */
    private val nota = TextView(contexto).apply {
        setTextColor(DORADO)
        textSize = 14f
        setPadding(dp(14f), dp(10f), dp(14f), 0)
        visibility = GONE
    }
    /** 1.5.0 · Las páginas que citó la respuesta; tocar una la abre en el navegador. «Insertar» nunca las escribe. */
    private val fuentes = LinearLayout(contexto).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14f), 0, dp(14f), dp(8f))
        visibility = GONE
    }
    /** 1.6.0 · Los segundos de la última vuelta: una línea pequeña al final de la tarjeta, que se desliza con ella. */
    private val tiempos = TextView(contexto).apply {
        setTextColor(0xFF8F8570.toInt())
        textSize = 11f
        setPadding(dp(14f), 0, dp(14f), dp(8f))
        visibility = GONE
    }
    private val tarjeta = ScrollView(contexto).apply {
        overScrollMode = OVER_SCROLL_NEVER
        background = GradientDrawable().apply {
            setColor(0xF01F1912.toInt())
            cornerRadius = 14 * densidad
            setStroke(dp(1f), 0xFF4A4028.toInt())
        }
        clipToOutline = true
        addView(LinearLayout(contexto).apply {
            orientation = LinearLayout.VERTICAL
            for (hijo in listOf(oido, nota, texto, fuentes, tiempos)) addView(hijo, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }
    private val boton = Button(contexto).apply {
        isAllCaps = false
        textSize = 16f
        minHeight = 0
        minimumHeight = 0
        stateListAnimator = null
        maxLines = 1
        setPadding(dp(12f), 0, dp(12f), 0)
        setOnClickListener { if (vista.borrador != null) alInsertar() else alCerrar() }
    }
    /** 1.5.0 · En vez de lo que redactó la IA, lo que dijo la persona. */
    private val mias = Button(contexto).apply {
        isAllCaps = false
        textSize = 15f
        minHeight = 0
        minimumHeight = 0
        stateListAnimator = null
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setPadding(dp(8f), 0, dp(8f), 0)
        setText(R.string.tkh_mis_palabras)
        setTextColor(BLANCO)
        background = fondoBoton(0xFF302B27.toInt(), 0xFF493C29.toInt())
        visibility = GONE
        setOnClickListener { alUsarMias() }
    }
    /** 1.5.0 · Lo siguiente que pidas es sobre lo que ves. Encendido se rellena de dorado. */
    private val mirar = Button(contexto).apply {
        isAllCaps = false
        minHeight = 0
        minimumHeight = 0
        minWidth = 0
        minimumWidth = 0
        stateListAnimator = null
        maxLines = 1
        setPadding(dp(4f), 0, dp(4f), 0)
        setText(R.string.tkh_mirar)
        setAutoSizeTextTypeUniformWithConfiguration(10, 14, 1, TypedValue.COMPLEX_UNIT_SP)
        contentDescription = context.getString(R.string.tkh_mirar_desc)
        setOnClickListener { alMirar() }
    }
    private val equis = ImageButton(contexto).apply {
        background = null
        setImageResource(R.drawable.tk_ic_cerrar)
        setColorFilter(0xFFBDB29A.toInt())
        contentDescription = context.getString(R.string.tkh_cerrar)
        tooltipText = contentDescription
        setOnClickListener { alCerrar() }
    }
    private var vista = VistaHablar()
    private var margenes = floatArrayOf(0f, 0f, 0f, 0f)
    private var lugar: DisposicionHablar? = null
    private val fondo = PaintDrawable().apply {
        shape = android.graphics.drawable.shapes.RectShape() // sin forma no usa el degradado
        shaderFactory = object : ShapeDrawable.ShaderFactory() {
            override fun resize(ancho: Int, alto: Int): Shader = RadialGradient(ancho / 2f, alto * .5f, maxOf(ancho, alto, 1) * .7f, // un radio de 0 cerraría el teclado
                
                intArrayOf(0xFF2A1C0E.toInt(), 0xFF120D08.toInt()), null, Shader.TileMode.CLAMP)
        }
    }

    init {
        visibility = GONE
        isClickable = true // lo que no cae en un botón no pasa a las teclas de atrás
        background = fondo
        for (hijo in listOf(orbe, estado, tarjeta, tocar, boton, mias, mirar, equis)) addView(hijo)
        pintarMirar(false)
    }

    /** Barra de gestos, botones y cámara (px): el fondo llega al borde, lo que se toca no. */
    fun espacio(izquierda: Int, arriba: Int, derecha: Int, abajo: Int) {
        val nuevos = floatArrayOf(izquierda / densidad, arriba / densidad, derecha / densidad, abajo / densidad)
        if (nuevos.contentEquals(margenes)) return
        margenes = nuevos
        requestLayout()
    }

    fun presentar(nueva: VistaHablar) {
        if (nueva.fase == FaseHablar.CERRADO) return // al cerrar se queda como estaba mientras suben las teclas
        val antes = vista
        vista = nueva
        orbe.fase(nueva.fase)
        val (t, d) = rotulos(nueva)
        if (!t.contentEquals(titulo.text)) titulo.text = t
        if (!d.contentEquals(detalle.text)) detalle.text = d
        detalle.setOnClickListener(null)
        detalle.isClickable = false
        if (nueva.aviso != null && VozInstalada.idiomaSinVoz(nueva.aviso) != null) VozInstalada.ofrecer(detalle, nueva.aviso)
        tocar.contentDescription = context.getString(accionOrbe(nueva))
        val contenido = contenido(nueva)
        if (!contenido.contentEquals(texto.text)) {
            texto.text = contenido
            tarjeta.scrollTo(0, 0)
        }
        val teOi = if (nueva.oido.isBlank()) "" else context.getString(R.string.tkh_te_oi, nueva.oido)
        if (!teOi.contentEquals(oido.text)) oido.text = teOi
        oido.visibility = if (teOi.isEmpty()) GONE else VISIBLE
        texto.visibility = if (contenido.isEmpty()) GONE else VISIBLE
        val avisoLargo = avisoLargo(nueva).orEmpty()
        if (!avisoLargo.contentEquals(nota.text)) nota.text = avisoLargo
        nota.visibility = if (avisoLargo.isEmpty()) GONE else VISIBLE
        nota.setPadding(nota.paddingLeft, nota.paddingTop, nota.paddingRight, if (contenido.isEmpty()) dp(10f) else 0)
        if (antes.fuentes != nueva.fuentes) ponerFuentes(nueva.fuentes)
        if (antes.tiempos != nueva.tiempos) ponerTiempos(nueva.tiempos)
        if (antes.mirar != nueva.mirar) pintarMirar(nueva.mirar)
        mirar.visibility = if (conMirar(nueva)) VISIBLE else GONE
        mias.visibility = if (conDos(nueva)) VISIBLE else GONE
        val conBoton = conBoton(nueva)
        boton.visibility = if (conBoton) VISIBLE else GONE
        if (conBoton) {
            val inserta = nueva.borrador != null
            boton.setText(if (inserta) R.string.tk_insertar else R.string.tkh_no_gracias)
            boton.setTextColor(if (inserta) NEGRO else BLANCO)
            boton.background = fondoBoton(if (inserta) DORADO else 0xFF302B27.toInt(), if (inserta) 0xFFB08F3E.toInt() else 0xFF493C29.toInt())
        }
        if (antes.fase != nueva.fase || conBoton(antes) != conBoton || contenido(antes) != contenido || antes.aviso != nueva.aviso ||
            antes.oido != nueva.oido || antes.fuentes != nueva.fuentes || conMirar(antes) != conMirar(nueva) || conDos(antes) != conDos(nueva)) requestLayout()
    }

    /** Ya tapado por las teclas: nada de lo hablado se queda en la pantalla escondida. */
    fun olvidar() {
        vista = VistaHablar()
        for (t in listOf(titulo, detalle, texto, oido, nota)) t.text = ""
        ponerFuentes(emptyList())
        ponerTiempos(null)
        pintarMirar(false)
    }

    private fun pintarMirar(encendido: Boolean) {
        mirar.setTextColor(if (encendido) NEGRO else 0xFFF4EEDF.toInt())
        mirar.stateDescription = context.getString(if (encendido) R.string.tkh_mirar_si else R.string.tkh_mirar_no)
        // Se ve de 36 dp y se toca de 48.
        mirar.background = InsetDrawable(GradientDrawable().apply {
            setColor(if (encendido) DORADO else 0x66302B27)
            cornerRadius = 18 * densidad
            setStroke(dp(1f), if (encendido) DORADO else 0xFF6B5A33.toInt())
        }, dp(3f), dp(6f), dp(3f), dp(6f))
    }

    private fun ponerTiempos(t: TiemposCharla?) {
        tiempos.text = listOf(R.string.tkh_t_pausa to t?.pausa, R.string.tkh_t_entender to t?.entender, R.string.tkh_t_contestar to t?.contestar,
            R.string.tkh_t_sonar to t?.sonar).mapNotNull { (rotulo, ms) -> ms?.let { context.getString(rotulo, it / 1000f) } }.joinToString(" · ")
        tiempos.visibility = if (tiempos.text.isEmpty()) GONE else VISIBLE
    }

    private fun ponerFuentes(lista: List<FuenteWeb>) {
        fuentes.removeAllViews()
        fuentes.visibility = if (lista.isEmpty()) GONE else VISIBLE
        if (lista.isEmpty()) return
        fuentes.addView(TextView(context).apply {
            setText(R.string.tkh_fuentes)
            setTextColor(0xFFBDB29A.toInt())
            textSize = 13f
        })
        for (f in lista) fuentes.addView(TextView(context).apply {
            // El sitio de verdad va siempre a la vista, en su propio renglón: el título lo pone la página.
            text = SpannableStringBuilder(f.titulo).append('\n').append(f.sitio, ForegroundColorSpan(DORADO), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setTextColor(0xFFF4EEDF.toInt())
            textSize = 14f
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(48f)
            setPadding(0, dp(4f), 0, dp(4f))
            contentDescription = context.getString(R.string.tkh_abrir_fuente, f.titulo, f.sitio)
            setOnClickListener { alAbrirFuente(f.url) }
        })
    }

    private fun conMirar(v: VistaHablar) = !v.esperaTexto

    private fun avisoLargo(v: VistaHablar): String? = v.aviso?.takeIf { it.length > 90 && VozInstalada.idiomaSinVoz(it) == null }
    private fun avisoCorto(v: VistaHablar): String? = v.aviso.takeIf { avisoLargo(v) == null }

    /** Con un borrador, la tarjeta es ese texto (lo que «Insertar» va a escribir), nunca la frase que lo acompaña. */
    private fun contenido(v: VistaHablar) = v.borrador ?: v.respuesta

    private fun conBoton(v: VistaHablar) = v.borrador != null || v.preguntaMas && (v.fase == FaseHablar.LISTO || v.fase == FaseHablar.HABLANDO)

    private fun conDos(v: VistaHablar) = v.borrador != null && v.misPalabras != null

    private fun accionOrbe(v: VistaHablar): Int = when (v.fase) {
        FaseHablar.ESCUCHANDO -> R.string.tkh_toca_terminar
        FaseHablar.PENSANDO -> R.string.tkh_toca_cancelar
        FaseHablar.HABLANDO -> R.string.tkh_toca_interrumpir
        else -> when {
            v.esperaTexto -> R.string.tkh_toca_texto
            v.borrador != null -> R.string.tkh_toca_cambiar
            v.preguntaMas -> R.string.tkh_toca_contestar
            else -> R.string.tkh_toca_hablar
        }
    }

    private fun rotulos(v: VistaHablar): Pair<String, String> {
        val accion = context.getString(accionOrbe(v))
        return when (v.fase) {
            FaseHablar.ESCUCHANDO -> context.getString(if (!v.oyendo) R.string.tk_preparando else if (v.esperaTexto) R.string.tkh_dime_texto else if (v.mirar) R.string.tkh_escucho_mirar else R.string.tkh_escucho) to
                if (v.parcial.isBlank()) accion else ultimas(v.parcial)
            FaseHablar.PENSANDO -> context.getString(if (v.buscando) R.string.tkh_buscando else R.string.tkh_pensando) to if (v.parcial.isBlank()) accion else ultimas(v.parcial)
            FaseHablar.HABLANDO -> context.getString(R.string.tkh_hablando) to (avisoCorto(v) ?: accion)
            else -> when {
                avisoCorto(v) != null -> accion to v.aviso.orEmpty()
                v.borrador != null -> context.getString(R.string.tkh_borrador) to accion
                v.preguntaMas -> context.getString(R.string.tkh_algo_mas) to accion
                else -> context.getString(R.string.tkh_titulo) to accion
            }
        }
    }

    /** Las últimas palabras de lo que se va entendiendo (lo nuevo es lo que importa ver). */
    private fun ultimas(texto: String): String = if (texto.length <= 90) texto else "…" + texto.takeLast(90).substringAfter(' ')

    override fun onMeasure(anchoSpec: Int, altoSpec: Int) {
        val ancho = MeasureSpec.getSize(anchoSpec)
        // El alto lo ponen las teclas: en la primera pasada del padre este panel no pide nada.
        if (MeasureSpec.getMode(altoSpec) != MeasureSpec.EXACTLY) return setMeasuredDimension(ancho, 0)
        val alto = MeasureSpec.getSize(altoSpec)
        setMeasuredDimension(ancho, alto)
        val w = ancho / densidad - margenes[0] - margenes[2]
        val h = alto / densidad - margenes[1] - margenes[3]
        val conTexto = contenido(vista).isNotEmpty() || vista.oido.isNotBlank() || avisoLargo(vista) != null || vista.fuentes.isNotEmpty()
        val conBoton = conBoton(vista)
        // Primero el ancho que tocaría y, con él, cuánto miden de verdad las líneas de estado.
        val previo = DisposicionHablar.calcular(w, h, 44f, conTexto, conBoton)
        estado.measure(exacto(previo.estado.ancho), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val d = DisposicionHablar.calcular(w, h, estado.measuredHeight / densidad, conTexto, conBoton, conDos(vista))
        lugar = d
        val junto = if (d.centrado) Gravity.CENTER_HORIZONTAL else Gravity.START
        titulo.gravity = junto
        detalle.gravity = junto
        estado.gravity = if (d.centrado) Gravity.TOP else Gravity.CENTER_VERTICAL
        estado.measure(exacto(d.estado.ancho), exacto(d.estado.alto))
        orbe.measure(MeasureSpec.makeMeasureSpec(ancho, MeasureSpec.EXACTLY), altoSpec)
        tocar.measure(exacto(d.radio * 2), exacto(d.radio * 2))
        // Sin sitio ni para dos renglones (teléfono apaisado con letra enorme) la tarjeta no se dibuja a medias.
        val cabe = d.texto != null && d.texto.alto >= 36f
        tarjeta.visibility = if (cabe) VISIBLE else GONE
        if (cabe) tarjeta.measure(exacto(d.texto!!.ancho), exacto(d.texto.alto))
        d.boton?.let { boton.measure(exacto(it.ancho), exacto(it.alto)) }
        d.boton2?.let { mias.measure(exacto(it.ancho), exacto(it.alto)) }
        // Sin sitio (pantallas de menos de 360 dp), se pide de voz: «mira la pantalla».
        d.mirar?.let { mirar.measure(exacto(it.ancho), exacto(it.alto)) }
        equis.measure(exacto(d.equis.ancho), exacto(d.equis.alto))
    }

    override fun onLayout(cambio: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val d = lugar ?: return
        orbe.layout(0, 0, r - l, b - t)
        orbe.colocar((d.orbeX + margenes[0]) * densidad, (d.orbeY + margenes[1]) * densidad, d.radio * densidad)
        poner(tocar, Caja(d.orbeX - d.radio, d.orbeY - d.radio, d.radio * 2, d.radio * 2))
        poner(estado, d.estado)
        if (tarjeta.visibility == VISIBLE) d.texto?.let { poner(tarjeta, it) }
        d.boton?.let { poner(boton, it) }
        d.boton2?.let { poner(mias, it) }
        d.mirar?.let { poner(mirar, it) } ?: mirar.layout(0, 0, 0, 0)
        poner(equis, d.equis)
    }

    private fun poner(hijo: View, caja: Caja) {
        val x = dp(caja.x + margenes[0])
        val y = dp(caja.y + margenes[1])
        hijo.layout(x, y, x + hijo.measuredWidth, y + hijo.measuredHeight)
    }

    private fun fondoBoton(color: Int, pulsado: Int) = StateListDrawable().apply {
        fun forma(c: Int) = GradientDrawable().apply {
            setColor(c)
            cornerRadius = 14 * densidad
        }
        addState(intArrayOf(android.R.attr.state_pressed), forma(pulsado))
        addState(intArrayOf(), forma(color))
    }

    private fun exacto(dp: Float) = MeasureSpec.makeMeasureSpec(dp(dp).coerceAtLeast(0), MeasureSpec.EXACTLY)
    private fun dp(valor: Float) = (valor * densidad + .5f).toInt()
}
