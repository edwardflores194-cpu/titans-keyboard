package com.titanskeyboard.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.animation.ValueAnimator
import android.content.res.ColorStateList
import android.database.ContentObserver
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.transition.Fade
import android.transition.TransitionManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.Chronometer
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import kotlin.math.abs

internal const val NEGRO = 0xFF14110D.toInt()
internal const val DORADO = 0xFFD9B65E.toInt()
internal const val BLANCO = 0xFFF9F7F2.toInt()

/**
 * v0.2.8: fila de arriba de izquierda a derecha: Ajustes, Emoji, [estilo corto], IA, Traducir, Escuchar,
 * Hablar con la IA (1.5.0), Dictar. Pantalla grande y Privado pasaron a Ajustes (ver AjustesBarra).
 */
internal enum class AccionTeclado(val icono: Int, val etiqueta: Int) {
    AJUSTES(R.drawable.tk_ic_ajustes, R.string.tk_ajustes),
    EMOJI(R.drawable.tk_ic_emoji, R.string.tk_emojis),
    IA(R.drawable.tk_ic_ia, R.string.tk_ia),
    TRADUCIR(R.drawable.tk_ic_traducir, R.string.tk_traducir),
    ESCUCHAR(R.drawable.tk_ic_escuchar, R.string.tk_escuchar),
    /** 1.5.0 · «Hablar con la IA», justo al lado del micrófono. Su dibujo lleva color propio: no se tiñe. */
    HABLAR(R.drawable.tk_ic_hablar, R.string.tkh_boton),
    DICTAR(R.drawable.tk_ic_dictar, R.string.tk_dictar),
}

@SuppressLint("ViewConstructor") // El IME crea la vista y es su único anfitrión.
internal class TecladoVista(contexto: Context, private val ime: TitansInputMethodService) : FrameLayout(contexto) {
    private val densidad = resources.displayMetrics.density
    /**
     * 1.3.0: estilo (Clásico, Limpio, Dividido separado o ergonómico) y tamaño ya resueltos para el ancho de hoy.
     * Se recalcula en cada dibujarTeclas (al cambiar el ajuste, plegar, desplegar o girar).
     */
    /** 1.5.0: cuánto estiró la persona el teclado con la barrita (dp), según la postura (cerrado, abierto, apaisado). */
    private var desplazamiento = 0
    private var geometria = calcularGeometria(resources.configuration.screenWidthDp)
    private val medidas: ProporcionesTeclado get() = geometria.medidas
    /** 1.5.0: con uno de los estilos nuevos (A a M, 1 a 7), dónde va cada tecla; null en los de siempre. */
    private var calculado: TableroCalculado? = null
    private var tablero: TableroTeclas? = null
    /** 1.5.0: colores del estilo; los de siempre si no es uno de los nuevos. */
    private var paleta = Paleta.FABRICA
    private var disenoPintado: DisenoTeclado? = null
    /**
     * 1.5.0 · Mientras se arrastra la barrita, la ventana mide ya lo máximo y lo que falta arriba queda transparente
     * (px). Sin esto Android recorta el dedo al borde de la ventana y el teclado se quedaba a medio camino; además así
     * la ventana no cambia de tamaño en cada movimiento. La app no lo nota: el IME descuenta esta reserva.
     */
    var reserva = 0
        private set
    private var fondoTeclado: android.graphics.drawable.Drawable = android.graphics.drawable.ColorDrawable(NEGRO)
    /** Filas dibujadas (y si es la de números), para cambiarles el alto sin rehacer las teclas. */
    private val filasDibujadas = mutableListOf<Pair<LinearLayout, Boolean>>()
    private var desplazamientoInicial = 0
    private var arrastreInicioY = 0f
    private val barrita = BarritaAltura(contexto,
        alEmpezar = { y ->
            haptica.pulsar()
            desplazamientoInicial = desplazamiento
            arrastreInicioY = y / densidad
            reservar(true)
        },
        alMover = { y ->
            val nuevo = DesplazamientoTeclado.arrastrar(desplazamientoInicial, arrastreInicioY, y / densidad,
                resources.configuration.screenHeightDp, altoTecladoDp())
            if (nuevo != desplazamiento) {
                desplazamiento = nuevo
                reservar(true)
                aplicarAltura()
            }
        },
        alTerminar = {
            reservar(false)
            ime.guardarDesplazamiento(postura(), desplazamiento)
        },
        alRestablecer = {
            haptica.pulsar()
            desplazamiento = 0
            aplicarAltura()
            ime.guardarDesplazamiento(postura(), 0)
        },
        alPaso = { subir ->
            desplazamiento = DesplazamientoTeclado.limitar(
                desplazamiento + if (subir) DesplazamientoTeclado.PASO_DP else -DesplazamientoTeclado.PASO_DP,
                resources.configuration.screenHeightDp, altoTecladoDp())
            aplicarAltura()
            ime.guardarDesplazamiento(postura(), desplazamiento)
        },
    )
    private val holguraTactil = ViewConfiguration.get(contexto).scaledTouchSlop.toFloat()
    private val haptica = RespuestaTeclas(contexto)
    private val letras = mutableListOf<Pair<String, Button>>()
    private var menuVariantes: PopupMenu? = null
    private val panel = object : LinearLayout(contexto) {
        /** 1.5.0: mientras bajan, las teclas ya no se tocan (un segundo toque en el orbe escribiría una letra). */
        override fun dispatchTouchEvent(evento: MotionEvent): Boolean {
            val dedoNuevo = evento.actionMasked == MotionEvent.ACTION_DOWN || evento.actionMasked == MotionEvent.ACTION_POINTER_DOWN
            return if (hablando && dedoNuevo) false else super.dispatchTouchEvent(evento)
        }
    }.apply {
        orientation = LinearLayout.VERTICAL
        isMotionEventSplittingEnabled = true
    }
    val revision = PanelRevision(contexto, ime)
    /** 0.2.12 · Guía de pantalla: la pantallita con «Copiar / Insertar» y «Continúa / Parar». */
    val guia = com.titanskeyboard.keyboard.guia.PanelCopiar(contexto) { ime.insertarDeGuia(it) }
    private val edicion = android.widget.HorizontalScrollView(contexto).apply {
        val fila = LinearLayout(contexto)
        val accionesCampo = listOf(
            android.R.id.selectAll to R.string.tk_todo, android.R.id.copy to R.string.tk_copiar,
            android.R.id.paste to R.string.tk_pegar, android.R.id.cut to R.string.tk_cortar,
            android.R.id.undo to R.string.tk_deshacer, android.R.id.redo to R.string.tk_rehacer,
        )
        for ((idAccion, rotulo) in accionesCampo) {
            fila.addView(boton(context.getString(rotulo), true) { ime.editarCampo(idAccion) }.apply {
                setPadding(dp(12), 0, dp(12), 0)
            }, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(42)).apply { marginEnd = dp(4) })
        }
        addView(fila)
        visibility = GONE
    }
    private var retorno: Button? = null
    /** v0.2.8: tecla de mayúscula dibujada (apagada, una vez en dorado, o fijas con rayita). */
    private var mayuscula: ImageButton? = null
    // v0.2.2 · Punto 1: las sugerencias viven dentro de la fila de iconos (ver BarraSugerencias).
    private val sugerencias = LinearLayout(contexto).apply {
        gravity = Gravity.CENTER_VERTICAL
        visibility = GONE
    }
    private val candidatos = List(3) {
        boton("", compacto = true) { ime.aceptarSugerencia(it) }.apply {
            isEnabled = false
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
            background = null
            setTextColor(DORADO)
            textSize = 16f
        }
    }
    private var sugerenciasPermitidas = false
    private var enPalabra = false

    /**
     * 1.2.0 · Autocompletar: el chip «Pegar código» y las sugerencias que dibuja el gestor de contraseñas
     * (Google, Samsung Pass, Proton Pass…) en el mismo lugar de las sugerencias, con desplazamiento lateral.
     * La fila de iconos no cambia de alto, así las teclas no se mueven (tampoco plegado ni dividido).
     */
    private val filaAutollenado = LinearLayout(contexto).apply { gravity = Gravity.CENTER_VERTICAL }
    private val autollenado = android.widget.HorizontalScrollView(contexto).apply {
        isHorizontalScrollBarEnabled = false
        isFillViewport = false
        visibility = GONE
        addView(filaAutollenado, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
    }
    private val chipCodigo = boton("", compacto = true) { ime.pegarCodigo() }.apply {
        isSingleLine = true
        setTextColor(DORADO)
        textSize = 15f
        setPadding(dp(12), 0, dp(12), 0)
    }
    private var codigoVisible = false
    private val vistasGestor = mutableListOf<View>()
    private var autollenadoPermitido = false

    /** Alto de una sugerencia del gestor: el de la fila de iconos menos un pequeño margen. */
    fun altoSugerenciaGestor(): Int = dp(medidas.altoBarra) - dp(6)

    /** Ancho máximo de una sugerencia del gestor (que no tape toda la fila). */
    fun anchoMaximoSugerencia(): Int = dp(240)

    fun anchoMinimoSugerencia(): Int = dp(48)

    /** Chip «Pegar código» (null lo quita). El código no se guarda en la vista fuera del rótulo del botón. */
    fun mostrarCodigo(rotulo: String?) {
        codigoVisible = rotulo != null
        chipCodigo.text = rotulo.orEmpty()
        chipCodigo.contentDescription = rotulo
        reordenarAutollenado()
    }

    /** Sugerencias ya infladas del gestor (lista vacía: se quitan). */
    fun mostrarGestor(vistas: List<View>) {
        vistasGestor.clear()
        vistasGestor.addAll(vistas)
        reordenarAutollenado()
    }

    private fun reordenarAutollenado() {
        filaAutollenado.removeAllViews()
        val alto = altoSugerenciaGestor()
        if (codigoVisible) {
            (chipCodigo.parent as? android.view.ViewGroup)?.removeView(chipCodigo)
            filaAutollenado.addView(chipCodigo, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, alto).apply {
                marginEnd = dp(6)
            })
        }
        for (vista in vistasGestor) {
            (vista.parent as? android.view.ViewGroup)?.removeView(vista)
            filaAutollenado.addView(vista, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER_VERTICAL
                marginEnd = dp(6)
            })
        }
        autollenado.scrollTo(0, 0)
        ordenarBarra()
    }

    /** [palabra]: hay una palabra en curso; la fila sigue en modo sugerencias aunque [lista] esté vacía. */
    fun sugerir(lista: List<String>, palabra: Boolean) {
        candidatos.forEachIndexed { indice, boton ->
            boton.text = lista.getOrNull(indice).orEmpty()
            boton.isEnabled = indice in lista.indices
        }
        enPalabra = palabra
        ordenarBarra()
    }

    /** La fila de iconos mide siempre lo mismo: cambian sus piezas, no su altura. */
    private fun ordenarBarra() {
        // 1.2.0: el autocompletar (código copiado o gestor de contraseñas) va antes que las palabras sugeridas.
        val conAutollenado = autollenadoPermitido && filaAutollenado.childCount > 0
        val conPalabras = !conAutollenado && BarraSugerencias.mostrar(sugerenciasPermitidas, enPalabra)
        val conSugerencias = conAutollenado || conPalabras
        val verAutollenado = if (conAutollenado) VISIBLE else GONE
        if (autollenado.visibility != verAutollenado) autollenado.visibility = verAutollenado
        val visibilidad = if (conPalabras) VISIBLE else GONE
        if (sugerencias.visibility != visibilidad) sugerencias.visibility = visibilidad
        // 1.3.0: en los divididos IA, Emoji, Escuchar y el micrófono van al centro (no se repiten arriba) mientras
        // se ven las teclas; con los emojis o la voz en su lugar, vuelven a la barra para poder cerrarlos.
        val centroVisible = teclas.visibility == VISIBLE && centro.isNotEmpty()
        for ((accion, vista) in herramientas) {
            val ver = if (BarraSugerencias.herramientaVisible(accion, conSugerencias) &&
                GeometriaTeclado.herramientaArriba(accion, centroVisible, centro.keys)) VISIBLE else GONE
            if (vista.visibility != ver) vista.visibility = ver
        }
        // v0.2.7: el botón de estilo se aparta mientras hay sugerencias, como los demás iconos.
        val verEstilo = if (conSugerencias) GONE else VISIBLE
        if (botonEstilo.visibility != verEstilo) botonEstilo.visibility = verEstilo
    }
    /** 1.5.0 · «Hablar con la IA»: vive detrás de las teclas y se ve cuando bajan. */
    val hablar = com.titanskeyboard.keyboard.hablar.PanelHablar(contexto, { ime.volumenVoz() },
        { ime.tocarOrbe() }, { haptica.pulsar(); ime.cerrarHablar() }, { haptica.pulsar(); ime.insertarDeHablar() },
        { haptica.pulsar(); ime.usarMisPalabras() }, { haptica.pulsar(); ime.mirarDeHablar() }, { haptica.pulsar(); ime.abrirFuente(it) })
    private var hablando = false
    private val barra = LinearLayout(contexto).apply { isBaselineAligned = false }
    private val acciones = LinearLayout(contexto)
    private val teclas = LinearLayout(contexto).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        isMotionEventSplittingEnabled = true
    }
    private val estado = TextView(contexto).apply {
        setTextColor(BLANCO)
        textSize = 13f
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        setPadding(dp(6), dp(3), dp(6), dp(3))
    }
    /** 1.4.0 · «Instalar voz»: junto al aviso de que falta la voz para Escuchar (abre la pantalla de Android). */
    private val instalarVoz = Button(contexto).apply {
        setText(R.string.tk_voz_instalar)
        isAllCaps = false
        textSize = 14f
        setTextColor(DORADO)
        setPadding(dp(10), 0, dp(10), 0)
        visibility = View.GONE
        setOnClickListener { VozInstalada.abrirInstalar(context) }
    }
    private val ondaDictado = OndaDictado(contexto)
    private val tiempoDictado = Chronometer(contexto).apply {
        setTextColor(BLANCO)
        textSize = 13f
        setPadding(dp(8), 0, dp(6), 0)
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_NONE
    }
    private val medidor = LinearLayout(contexto).apply {
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
        addView(ondaDictado, LinearLayout.LayoutParams(dp(74), dp(20)))
        addView(tiempoDictado, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }
    private var baseMedidor: Long? = null
    private val vistaPrevia = TextView(contexto).apply {
        setTextColor(BLANCO)
        textSize = 15f
        setPadding(dp(8), dp(4), dp(8), dp(4))
    }
    private val visorDictado = VisorDictado(contexto)
    /** v0.2.3 · A y B: texto grande y animación en el lugar de las teclas mientras dictas. */
    private val zonaVoz = ZonaVoz(contexto, { ime.cancelar() }, { ime.mostrarTeclas() }, { ime.microfono() }, { ime.pararLectura() })
    /** v0.2.7 · Constructor 1: panel de emojis y frases rápidas (en el lugar de las teclas). */
    val emojis = PanelEmojis(contexto, ime) { haptica.pulsar() }
    /** v0.2.7 · Constructor 1: estilo en un toque (Natural, Inteligente, Profesional). */
    private val botonEstilo = EstiloRapido.boton(contexto, densidad) {
        ime.cambiarEstilo()
        haptica.pulsar()
    }
    private var alturaTeclas = 0
    /**
     * v1.0.1: lo que Android tapa del teclado (barra de gestos o botones, corte de la cámara) y el margen
     * que piden las esquinas redondeadas. Desde Android 15 la ventana del teclado llega hasta el borde de
     * la pantalla y Android ya no deja ese espacio solo: lo dejamos nosotros.
     */
    private var insetsRecibidos: WindowInsets? = null
    private var insetIzquierdo = 0
    private var insetDerecho = 0
    private var margenSeguro = MargenSeguro(0, 0, 0)
    private var revisionPendiente = false
    /** Fila de abajo de las teclas (o de cada mitad con el teclado dividido), la que tocan las esquinas. */
    private var filaInferiorIzquierda: View? = null
    private var filaInferiorDerecha: View? = null
    /** v0.2.10 · Parte 2: teclado dividido dibujado ahora, y los botones del hueco central. */
    private var dividido = false
    private val centro = mutableMapOf<AccionTeclado, ImageButton>()
    private var teclasVisibles = true
    private val herramientas = AccionTeclado.entries.associateWith(::herramienta)
    private val cancelar = boton(context.getString(R.string.tk_cancelar), compacto = true) { ime.cancelar() }
    private val insertar = boton(context.getString(R.string.tk_insertar), compacto = true) { ime.insertarBorrador() }
    private val handler = Handler(Looper.getMainLooper())
    private val observarHaptica = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            refrescarHaptica()
        }
    }
    private var generacionBorrado = -1L
    private val repetir = object : Runnable {
        override fun run() {
            if (generacionBorrado != ime.generacionGesto) return
            ime.borrar()
            if (generacionBorrado == ime.generacionGesto) handler.postDelayed(this, 55)
        }
    }

    init {
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        isMotionEventSplittingEnabled = true
        setBackgroundColor(NEGRO)
        setPadding(dp(medidas.margen), 0, dp(medidas.margen), dp(BASE_INFERIOR_DP))
        // v1.0.1: se guardan los insets que Android le da a esta vista y se recalcula el margen seguro.
        setOnApplyWindowInsetsListener { _, insets ->
            insetsRecibidos = insets
            // El mínimo de abajo (barra de Android + 3 dp) se pone ya, en el mismo cuadro, para que el teclado
            // no aparezca un instante más bajo y salte. Es seguro: MargenSeguro nunca da menos que esto.
            val abajo = insets.getInsets(WindowInsets.Type.navigationBars() or WindowInsets.Type.captionBar()).bottom + dp(BASE_INFERIOR_DP)
            if (paddingBottom < abajo) setPadding(paddingLeft, paddingTop, paddingRight, abajo)
            // Las esquinas necesitan saber dónde quedó la vista: se afinan después.
            revisarMargenSeguro()
            insets
        }
        addView(hablar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.TOP or Gravity.START))
        addView(panel, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        candidatos.forEach {
            sugerencias.addView(it, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        }
        for ((accion, vista) in herramientas) {
            // Las sugerencias entran justo antes del micrófono, que queda siempre a la derecha.
            if (accion == AccionTeclado.DICTAR) {
                barra.addView(sugerencias, LinearLayout.LayoutParams(0, dp(medidas.altoBarra), 6f))
                barra.addView(autollenado, LinearLayout.LayoutParams(0, dp(medidas.altoBarra), 6f))
            }
            barra.addView(vista, LinearLayout.LayoutParams(0, dp(medidas.altoBarra), 1f))
        }
        // v0.2.7: el estilo va justo antes de IA y siempre muestra la palabra del estilo activo.
        barra.addView(botonEstilo, barra.indexOfChild(herramientas.getValue(AccionTeclado.IA)),
            LinearLayout.LayoutParams(0, dp(medidas.altoBarra), PESO_ESTILO))
        acciones.colocar(cancelar, altura = 36)
        acciones.colocar(insertar, altura = 36)
        // 1.3.0: la barrita para subir y bajar va encima de todo, a lo ancho.
        panel.addView(barrita, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(ALTO_BARRITA_DP)))
        panel.addView(barra)
        panel.addView(estado)
        panel.addView(instalarVoz, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(44)))
        panel.addView(medidor)
        panel.addView(vistaPrevia)
        panel.addView(visorDictado)
        panel.addView(acciones)
        panel.addView(edicion)
        panel.addView(revision)
        panel.addView(guia) // 0.2.12
        revision.alturaExterna = { if (estado.visibility == VISIBLE) estado.measuredHeight else 0 }
        panel.addView(zonaVoz, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, alturaEstimada()))
        panel.addView(emojis, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, alturaEstimada()))
        panel.addView(teclas)
        refrescarHaptica()
        dibujarTeclas()
    }

    override fun onLayout(cambio: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(cambio, l, t, r, b)
        // v1.0.1: la posición de las esquinas depende de dónde quedó la vista en la ventana.
        if (cambio) revisarMargenSeguro()
        // Se recuerda lo que miden las teclas para que la zona de voz ocupe exactamente lo mismo.
        if (teclas.visibility == VISIBLE && teclas.height > 0) alturaTeclas = teclas.height
    }

    private fun alturaVoz(): Int = if (alturaTeclas > 0) alturaTeclas else alturaEstimada()

    private fun alturaEstimada(): Int = calculado?.let { dp(it.alto.toInt()) } ?: dp(ModoVoz.alturaEstimada(medidas))

    override fun onSizeChanged(ancho: Int, alto: Int, antes: Int, antesAlto: Int) {
        super.onSizeChanged(ancho, alto, antes, antesAlto)
        // v0.2.10 · Parte 2: al plegar o desplegar (o cambiar el tamaño de la ventana) se vuelve a decidir
        // si va dividido. Solo se redibujan las teclas: el texto y el estado (idioma, mayúscula) no se tocan.
        // 1.3.0: también si cambia la forma (Automático) o las medidas (ancho de las mitades, alto de las teclas).
        if (ancho != antes && (calcularGeometria(anchoDp()) != geometria || calcularTablero(anchoDp()) != calculado)) {
            post { dibujarTeclas() }
        }
        ajustarMargen(ancho)
    }

    fun refrescarHaptica() = haptica.refrescar()

    fun dibujarTeclas() {
        leerDesplazamiento()
        redibujar()
    }

    private fun redibujar() {
        limpiarGestos()
        filasDibujadas.clear()
        tablero = null
        teclas.removeAllViews()
        letras.clear()
        mayuscula = null
        retorno = null
        centro.clear()
        filaInferiorIzquierda = null
        filaInferiorDerecha = null
        // 1.3.0: estilo escogido en Ajustes (o el Automático de antes) según el ancho de pantalla, con su tamaño.
        val nueva = calcularGeometria(anchoDp())
        val tableroNuevo = calcularTablero(anchoDp())
        if (nueva != geometria || tableroNuevo != calculado) alturaTeclas = 0
        geometria = nueva
        calculado = tableroNuevo
        dividido = tableroNuevo == null && geometria.forma.dividida
        aplicarAltoBarra()
        ajustarMargen(width)
        // 1.5.0: al cambiar de estilo cambia lo que piden las esquinas, aunque la vista mida lo mismo.
        revisarMargenSeguro()
        pintarEstilo(tableroNuevo?.diseno)
        describirBarrita()
        if (tableroNuevo != null) {
            dibujarDiseno(tableroNuevo)
            ordenarBarra()
            return
        }
        if (dividido) {
            dibujarDividido()
            ordenarBarra()
            return
        }
        val estadoTeclas = ime.teclas
        val conNumeros = GeometriaTeclado.filaNumerosVisible(geometria.numeros, estadoTeclas.simbolos)
        for ((indice, fila) in estadoTeclas.filasBase().withIndex()) {
            if (indice == 0 && !conNumeros) continue // Limpio: sin la fila 1-0 (salvo con símbolos)
            val ancho = ProporcionesTeclado.anchoFila(indice, estadoTeclas.idioma, estadoTeclas.simbolos)
            val renglon = FilaProporcional(context, ancho)
            val altura = if (indice == 0) medidas.alturaNumeros else medidas.altura
            if (indice == 3 && !estadoTeclas.simbolos) {
                renglon.colocar(teclaMayuscula(), 1.42f, altura)
            }
            fila.forEach { letra -> renglon.colocar(teclaEscritura(letra), altura = altura) }
            if (indice == 3) renglon.colocar(borrado(), 1.42f, altura)
            filasDibujadas += renglon to (indice == 0)
            agregarFila(renglon)
        }
        val inferior = FilaProporcional(context, 1f)
        val controles = listOf(
            teclaSimbolos(),
            globo(),
            boton(",") { ime.escribir(",") }.apply { responderEscritura() },
            // v0.2.8: el emoji subió a la fila de arriba; el espacio gana su lugar.
            espacio(estadoTeclas.idioma),
            boton(".") { ime.escribir(".") }.apply { responderEscritura() },
            teclaIntro(),
        )
        controles.zip(ProporcionesTeclado.barraInferior).forEach { (control, peso) -> inferior.colocar(control, peso) }
        filasDibujadas += inferior to false
        agregarFila(inferior)
        filaInferiorIzquierda = inferior
        filaInferiorDerecha = inferior
        aplicarLadosSeguros()
        ordenarBarra()
    }

    private fun calcularGeometria(anchoDp: Int, crecer: Int = desplazamiento): GeometriaTeclado {
        val alto = resources.configuration.screenHeightDp
        return when (val opcion = ime.estiloTeclado(anchoDp)) {
            is EstiloTeclado -> GeometriaTeclado.calcular(opcion.forma(anchoDp), anchoDp, alto, ime.tamanoTeclas, crecer)
            // Los estilos nuevos ponen sus teclas con TableroCalculado; de aquí salen la barra, el margen y las esquinas.
            is DisenoTeclado -> GeometriaTeclado.calcular(FormaTeclado.CLASICO, anchoDp, alto, ime.tamanoTeclas).let {
                it.copy(anchoMaximoDp = Int.MAX_VALUE / 100, medidas = it.medidas.copy(margen = MARGEN_DISENO_DP, radio = opcion.radio))
            }
        }
    }

    /** 1.5.0: el tablero del estilo nuevo escogido para este ancho, o null con los estilos de siempre. */
    private fun calcularTablero(anchoDp: Int, crecer: Int = desplazamiento): TableroCalculado? {
        val diseno = ime.estiloTeclado(anchoDp) as? DisenoTeclado ?: return null
        return TableroCalculado.calcular(diseno, (anchoDp - 2 * MARGEN_DISENO_DP).coerceAtLeast(1).toFloat(),
            resources.configuration.screenHeightDp, ime.tamanoTeclas, ime.teclas.filasBase(), ime.teclas.simbolos, crecer)
    }

    /** 1.3.0: en Limpio la fila de editar solo sale si se pidió en Ajustes («Pantalla grande» sola no basta). */
    fun permiteFilaEditar(): Boolean = calculado != null || geometria.forma != FormaTeclado.LIMPIO || ime.tamanoTeclas.limpioEdicion

    /** La barra de herramientas mide lo que diga el estilo (Limpio: más delgada); sus piezas no cambian. */
    private fun aplicarAltoBarra() {
        val alto = dp(medidas.altoBarra)
        for (i in 0 until barra.childCount) {
            val hijo = barra.getChildAt(i)
            val parametros = hijo.layoutParams ?: continue
            if (parametros.height != alto) {
                parametros.height = alto
                hijo.layoutParams = parametros
            }
        }
        val estimada = alturaEstimada()
        for (vista in listOf<View>(zonaVoz, emojis)) {
            val parametros = vista.layoutParams ?: continue
            if (alturaTeclas == 0 && parametros.height != estimada) {
                parametros.height = estimada
                vista.layoutParams = parametros
            }
        }
    }

    private fun postura() = DesplazamientoTeclado.postura(anchoDp(), resources.configuration.screenHeightDp)

    /** Alto del teclado sin lo que se estiró (dp): barrita, barra y teclas. Sirve para el tope al crecer. */
    private fun altoTecladoDp(): Int {
        val teclasDp = calcularTablero(anchoDp(), 0)?.alto?.toInt() ?: calcularGeometria(anchoDp(), 0).altoTeclasDp
        return ALTO_BARRITA_DP + medidas.altoBarra + teclasDp + (paddingBottom / densidad).toInt()
    }

    private fun leerDesplazamiento() {
        desplazamiento = DesplazamientoTeclado.limitar(ime.desplazamiento(postura()),
            resources.configuration.screenHeightDp, altoTecladoDp())
    }

    /** Lee lo guardado para esta postura y lo aplica (con el tope de esta pantalla). */
    fun aplicarDesplazamiento() {
        leerDesplazamiento()
        aplicarAltura()
    }

    /** Debajo de las teclas va solo el margen seguro (barra de Android, esquinas; ver MargenSeguro): la barrita ya no sube la fila de abajo. */
    private fun ponerPaddingInferior() {
        val abajo = maxOf(margenSeguro.inferior, dp(BASE_INFERIOR_DP))
        if (paddingBottom != abajo) setPadding(paddingLeft, paddingTop, paddingRight, abajo)
        ajustarMargenHablar()
    }

    /**
     * 1.5.0 · Estirar el teclado = teclas más altas; la fila de abajo se queda abajo, con el mismo margen de siempre.
     * (Antes solo se añadía espacio vacío debajo.) La ventana crece y Android le avisa a la app, que se acomoda
     * arriba. Al arrastrar no se rehacen las teclas: solo cambian de alto y de lugar.
     */
    private fun aplicarAltura() {
        describirBarrita()
        val nueva = calcularGeometria(anchoDp())
        val tableroNuevo = calcularTablero(anchoDp())
        if (nueva == geometria && tableroNuevo == calculado) return
        val vista = tablero
        when {
            tableroNuevo != null && vista != null && tableroNuevo.diseno == calculado?.diseno &&
                tableroNuevo.teclas.size == vista.childCount -> {
                geometria = nueva
                calculado = tableroNuevo
                ajustarLetras(vista, tableroNuevo)
                vista.recolocar(tableroNuevo)
            }
            tableroNuevo == null && calculado == null && nueva.forma == geometria.forma &&
                nueva.margenBordeDp == geometria.margenBordeDp && nueva.anchoMitadDp == geometria.anchoMitadDp &&
                nueva.medidas.separacionVertical == geometria.medidas.separacionVertical -> {
                geometria = nueva
                val vertical = dp(medidas.separacionVertical) / 2
                for ((fila, numeros) in filasDibujadas) {
                    val alto = dp(if (numeros) medidas.alturaNumeros else medidas.altura) + 2 * vertical
                    for (i in 0 until fila.childCount) {
                        val tecla = fila.getChildAt(i)
                        tecla.layoutParams = tecla.layoutParams.apply { height = alto }
                    }
                }
            }
            else -> redibujar()
        }
        // Con los emojis o la voz en el lugar de las teclas, ese panel crece igual.
        if (teclas.visibility != VISIBLE) {
            alturaTeclas = dp(calculado?.alto?.toInt() ?: geometria.altoTeclasDp)
            for (panel in listOf<View>(zonaVoz, emojis)) if (panel.visibility == VISIBLE && panel.layoutParams.height > 0) {
                panel.layoutParams = panel.layoutParams.apply { height = alturaTeclas }
            }
        }
    }

    private fun reservar(arrastrando: Boolean) {
        val limite = DesplazamientoTeclado.limite(resources.configuration.screenHeightDp, altoTecladoDp())
        reserva = if (arrastrando) dp((limite - desplazamiento).coerceAtLeast(0)) else 0
        ponerFondo()
    }

    private fun ponerFondo() {
        val (izquierda, derecha, abajo) = Triple(paddingLeft, paddingRight, paddingBottom)
        background = if (reserva > 0) android.graphics.drawable.InsetDrawable(fondoTeclado, 0, reserva, 0, 0) else fondoTeclado
        setPadding(izquierda, reserva, derecha, abajo)
    }

    private fun describirBarrita() {
        barrita.stateDescription = if (desplazamiento > 0) context.getString(R.string.tk_barrita_estado, desplazamiento) else null
    }

    // ---------- 1.5.0 · Estilos nuevos ----------

    /** Las teclas y, con la pantalla abierta, los cuatro botones del centro, cada uno en su lugar y con su giro. */
    private fun dibujarDiseno(nuevo: TableroCalculado) {
        val vista = TableroTeclas(context, nuevo)
        for (tecla in nuevo.teclas) {
            val control = tecla.pieza?.let(::vistaDe) ?: botonCentro(tecla.herramienta ?: continue, nuevo.diseno, tecla.alto)
            vista.addView(control)
        }
        ajustarLetras(vista, nuevo)
        tablero = vista
        teclas.addView(vista, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    /** Los rótulos caben enteros aunque la letra de Android esté muy agrandada (Intro se ajusta sola). */
    private fun ajustarLetras(vista: TableroTeclas, nuevo: TableroCalculado) {
        nuevo.teclas.forEachIndexed { i, tecla ->
            val boton = vista.getChildAt(i) as? Button ?: return@forEachIndexed
            if (tecla.pieza is PiezaDividida.Intro) return@forEachIndexed
            val rotulo = boton.text.toString()
            // Todas las letras miden igual, estén en mayúscula o no: manda la más ancha.
            val muestra = if (tecla.pieza is PiezaDividida.Letra) "W" else rotulo
            val pintura = android.text.TextPaint(boton.paint).apply { textSize = 100f }
            val pedida = (if (rotulo.length > 1) 14f else 21f) * resources.displayMetrics.scaledDensity
            val cabe = TableroCalculado.letraMaxima(tecla.ancho, tecla.alto, pintura.measureText(muestra) / 100f) * densidad
            boton.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, minOf(pedida, cabe))
        }
    }

    private fun botonCentro(accion: AccionTeclado, diseno: DisenoTeclado, lado: Float) = herramienta(accion).apply {
        stateListAnimator = null
        isHapticFeedbackEnabled = false
        setPadding(dp(4), dp(4), dp(4), dp(4))
        scaleType = android.widget.ImageView.ScaleType.CENTER
        if (accion == AccionTeclado.HABLAR) { // el orbe llena más el círculo que los demás dibujos
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            (lado * densidad * .19f).toInt().let { setPadding(it, it, it, it) }
        }
        if (accion == AccionTeclado.IA) setImageDrawable(LetrasIA(minOf(17 * resources.displayMetrics.scaledDensity, lado * densidad * .42f)))
        copiarEstado(herramientas.getValue(accion), this)
        val mic = accion == AccionTeclado.DICTAR
        background = CirculoBoton(if (mic) paleta.acento else null, if (mic) paleta.acentoPulsado else paleta.pulsada,
            paleta.acento.takeIf { diseno.centro.borde > 0 }, diseno.centro.borde * densidad, diseno.centro.diametro * densidad)
        imageTintList = tinte(accion, when {
            mic -> paleta.sobreAcento
            diseno.centro.iconoTexto -> paleta.texto
            else -> paleta.acento
        })
        centro[accion] = this
    }

    /** Colores de todo lo que no son teclas. Los paneles (Revisión, voz, emojis, texto dictado) siguen oscuros, en su tarjeta. */
    private fun pintarEstilo(diseno: DisenoTeclado?) {
        paleta = diseno?.paleta ?: Paleta.FABRICA
        val p = paleta
        // Antes de la salida rápida: al plegar, Android rehace esta vista pero conserva la ventana, y sin esto la franja
        // de abajo se quedaba con el color del estilo de la otra pantalla.
        ime.pintarNavegacion(p)
        if (diseno == disenoPintado) return
        disenoPintado = diseno
        if (diseno != null && diseno.esquinas > 0) {
            val r = dp(diseno.esquinas).toFloat()
            fondoTeclado = GradientDrawable().apply {
                setColor(p.fondo)
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
        } else fondoTeclado = android.graphics.drawable.ColorDrawable(p.fondo)
        ponerFondo()
        barrita.acento = p.acento
        candidatos.forEach { it.setTextColor(p.acento) }
        chipCodigo.background = fondoTecla(p.tecla)
        chipCodigo.setTextColor(p.acento)
        (edicion.getChildAt(0) as LinearLayout).let { fila ->
            for (i in 0 until fila.childCount) (fila.getChildAt(i) as Button).let {
                it.background = fondoTecla(p.tecla)
                it.setTextColor(p.texto)
            }
        }
        val horizontal = dp(medidas.separacion) / 2
        val vertical = dp(medidas.separacionVertical) / 2
        for (accion in listOf(cancelar, insertar)) {
            accion.background = android.graphics.drawable.InsetDrawable(fondoTecla(p.tecla), horizontal, vertical, horizontal, vertical)
            accion.setPadding(horizontal, vertical, horizontal, vertical)
            accion.setTextColor(p.texto)
        }
        estado.setTextColor(p.texto)
        instalarVoz.setTextColor(p.acento)
        botonEstilo.setTextColor(p.acento)
        botonEstilo.background = EstiloRapido.fondo(densidad, p.acento)
        for (panelOscuro in listOf<View>(revision, zonaVoz, emojis, visorDictado, vistaPrevia, medidor)) {
            panelOscuro.background = if (p.fondo == NEGRO) null else GradientDrawable().apply {
                setColor(NEGRO)
                cornerRadius = dp(14).toFloat()
            }
        }
        for ((accion, vista) in herramientas) {
            val mic = accion == AccionTeclado.DICTAR
            vista.background = if (mic && diseno != null) CirculoBoton(p.acento, p.acentoPulsado, null, 0f, 36 * densidad) else null
            vista.imageTintList = tinte(accion, when {
                !mic -> p.texto
                diseno != null -> p.sobreAcento
                else -> p.acento
            })
        }
    }

    /** Tecla de letra o símbolo: escribe, y con pulsación larga muestra los acentos (variantes). */
    private fun teclaEscritura(letra: String): Button {
        val estadoTeclas = ime.teclas
        val pulsaciones = PulsacionesEscritura()
        val control = boton(estadoTeclas.rotulo(letra)) { ime.escribir(estadoTeclas.rotulo(letra)) }
        val tieneVariantes = estadoTeclas.variantes(letra).isNotEmpty()
        control.responderEscritura(pulsaciones, tieneVariantes)
        if (!estadoTeclas.simbolos && letra.first().isLetter()) letras.add(letra to control)
        if (tieneVariantes) control.setOnLongClickListener {
            pulsaciones.cancelarTodas()
            control.isActivated = false
            haptica.pulsar()
            val editor = ime.generacionGesto
            PopupMenu(context, control).apply {
                menuVariantes = this
                estadoTeclas.variantes(estadoTeclas.rotulo(letra)).forEach { menu.add(it) }
                setOnMenuItemClickListener { item ->
                    if (editor == ime.generacionGesto) ime.escribir(item.title.toString())
                    true
                }
                setOnDismissListener { if (menuVariantes === it) menuVariantes = null }
                show()
            }
            true
        }
        return control
    }

    private fun teclaSimbolos(): Button {
        val simbolos = ime.teclas.simbolos
        return tecla(if (simbolos) "ABC" else if (calculado != null) "123" else "!#1", if (simbolos) R.string.tk_letras else R.string.tk_simbolos) { ime.simbolos() }.comoFuncion()
    }

    private fun teclaIntro(): Button = tecla("", descripcionIntro(false)) { ime.intro() }.also {
        retorno = it
        prepararIntro(it)
        ponerRotuloIntro(it, ime.decisionIntro(false))
    }

    /** Ancho útil en dp: el de la vista si ya se midió (1.3.0: sin lo que tapa Android a los lados); si no, el de la pantalla. */
    private fun anchoDp(): Int =
        if (width > 0) ((width - insetIzquierdo - insetDerecho).coerceAtLeast(0) / densidad).toInt()
        else resources.configuration.screenWidthDp

    /**
     * 1.3.0: antes el teclado normal se quedaba en 740 dp centrado y en un plegable abierto apaisado quedaba
     * pequeño en el medio. Ahora Clásico y Limpio llegan hasta 1100 dp; los divididos usan todo el ancho (las
     * mitades se pegan a los bordes en dibujarDividido).
     * v1.0.1: si Android tapa un lado (botones de navegación en horizontal o el corte de la cámara), ese
     * lado se respeta y el centrado se hace con el ancho que queda libre.
     */
    private fun ajustarMargen(ancho: Int) {
        if (ancho <= 0) return
        val (izquierdo, derecho) = margenesLaterales(ancho)
        if (paddingLeft != izquierdo || paddingRight != derecho) setPadding(izquierdo, paddingTop, derecho, paddingBottom)
        ajustarMargenHablar()
    }

    private fun margenesLaterales(ancho: Int): Pair<Int, Int> {
        val maximo = dp(geometria.anchoMaximoDp)
        val libre = ancho - insetIzquierdo - insetDerecho
        val margen = dp(medidas.margen) + if (dividido) 0 else ((libre - maximo).coerceAtLeast(0) / 2)
        return (insetIzquierdo + margen) to (insetDerecho + margen)
    }

    /** 1.5.0: el panel de hablar cubre también los márgenes (su fondo llega a los bordes); por dentro respeta la barra. */
    private fun ajustarMargenHablar() {
        val parametros = hablar.layoutParams as? LayoutParams ?: return
        if (parametros.leftMargin != -paddingLeft || parametros.rightMargin != -paddingRight || parametros.bottomMargin != -paddingBottom) {
            parametros.setMargins(-paddingLeft, 0, -paddingRight, -paddingBottom)
            hablar.layoutParams = parametros
        }
        hablar.espacio(insetIzquierdo, 0, insetDerecho, (paddingBottom - dp(BASE_INFERIOR_DP)).coerceAtLeast(0))
    }

    // ---------- 1.5.0 · Hablar con la IA ----------

    /** Las teclas bajan y dejan ver el orbe (o suben y lo tapan). El teclado mide lo mismo todo el tiempo. */
    fun mostrarHablar(ver: Boolean) {
        if (ver == hablando) return
        hablando = ver
        panel.animate().cancel()
        ime.pintarNavegacion(if (ver) Paleta.FABRICA else paleta)
        if (ver) {
            limpiarGestos()
            clipToPadding = false
            hablar.visibility = VISIBLE
        } else panel.visibility = VISIBLE
        // Mientras se mueven, las teclas llevan su propio fondo: el de atrás ya es el del orbe.
        panel.background = android.graphics.drawable.ColorDrawable(paleta.fondo)
        val abajo = (panel.height.takeIf { it > 0 } ?: alturaEstimada()) * 1.1f
        fun fin() {
            if (hablando != ver) return
            panel.background = null
            if (ver) {
                panel.visibility = INVISIBLE // ocupa lo mismo, pero ni se ve ni se toca
                panel.translationY = 0f
            } else {
                hablar.visibility = GONE
                hablar.olvidar()
                clipToPadding = true
            }
        }
        if (ver) hablar.orbe.abrir() else hablar.orbe.cerrar()
        if (!ValueAnimator.areAnimatorsEnabled() || !isAttachedToWindow) {
            panel.translationY = 0f
            return fin()
        }
        panel.translationY = if (ver) panel.translationY else abajo
        panel.animate().translationY(if (ver) abajo else 0f).setDuration(if (ver) 500 else 380)
            .setInterpolator(android.view.animation.PathInterpolator(.22f, 1f, .36f, 1f)).withEndAction(::fin).start()
    }

    /**
     * v1.0.1 · Causa del choque con la barra de gestos (Pixel Fold cerrado): con targetSdk 35, Android 15
     * dibuja la ventana del teclado de borde a borde y ya no aparta la barra de Android. Aquí se mide lo
     * que tapa Android y las esquinas redondeadas, y se deja el espacio justo (ver MargenSeguro).
     * En Android 12 a 14 la ventana ya viene apartada: los insets llegan en 0 y no cambia nada.
     */
    private fun revisarMargenSeguro() {
        if (revisionPendiente) return
        revisionPendiente = true
        post {
            revisionPendiente = false
            aplicarMargenSeguro()
        }
    }

    private fun aplicarMargenSeguro() {
        if (!isAttachedToWindow) return
        val ventana = rootWindowInsets
        // Lo que Android tapa: se usa lo que le llegó a esta vista (si Android ya apartó el teclado, llega 0).
        val barras = insetsRecibidos?.getInsets(WindowInsets.Type.navigationBars() or WindowInsets.Type.captionBar())
        val ubicacion = IntArray(2).also(::getLocationInWindow)
        val izquierdaVista = ubicacion[0]
        val arribaVista = ubicacion[1]
        val derechaVista = izquierdaVista + width
        val abajoVista = arribaVista + height
        val vista = CajaVentana(izquierdaVista, arribaVista, derechaVista, abajoVista)
        val cortes = if (width > 0 && height > 0) {
            MargenSeguro.clasificarCortes(vista, ventana?.displayCutout?.boundingRects.orEmpty().map { CajaVentana(it.left, it.top, it.right, it.bottom) })
        } else CortesVista(0, 0, 0)
        val corteIzquierdo = cortes.izquierdo
        val corteDerecho = cortes.derecho
        val corteInferior = cortes.inferior
        val nuevoIzquierdo = maxOf(barras?.left ?: 0, corteIzquierdo)
        val nuevoDerecho = maxOf(barras?.right ?: 0, corteDerecho)
        if (nuevoIzquierdo != insetIzquierdo || nuevoDerecho != insetDerecho) {
            insetIzquierdo = nuevoIzquierdo
            insetDerecho = nuevoDerecho
        }
        val (margenIzquierdo, margenDerecho) = if (width > 0) margenesLaterales(width) else paddingLeft to paddingRight
        val esquinaIzquierda = if (height > 0) ventana?.getRoundedCorner(android.view.RoundedCorner.POSITION_BOTTOM_LEFT)?.let {
            MargenSeguro.esquinaIzquierda(it.radius, it.center.x, it.center.y, vista)
        } else null
        val esquinaDerecha = if (height > 0) ventana?.getRoundedCorner(android.view.RoundedCorner.POSITION_BOTTOM_RIGHT)?.let {
            MargenSeguro.esquinaDerecha(it.radius, it.center.x, it.center.y, vista)
        } else null
        // 1.5.0: en los estilos nuevos las teclas van sueltas (no hay fila que estrechar): si la esquina molesta, se sube, y
        // cuenta la redondez de la propia tecla.
        val radioTecla = if (calculado != null) dp(medidas.radio) else 0
        val nuevo = MargenSeguro.calcular(
            barraInferior = maxOf(barras?.bottom ?: 0, corteInferior),
            base = dp(BASE_INFERIOR_DP),
            margenIzquierdo = margenIzquierdo,
            margenDerecho = margenDerecho,
            esquinaIzquierda = esquinaIzquierda?.conTecla(radioTecla),
            esquinaDerecha = esquinaDerecha?.conTecla(radioTecla),
            holgura = if (calculado != null) 0f else dp(HOLGURA_ESQUINA_DP).toFloat(),
            maximoLateral = if (calculado != null) 0 else dp(MAXIMO_LATERAL_DP),
        )
        ajustarMargen(width)
        if (nuevo != margenSeguro) {
            margenSeguro = nuevo
            aplicarLadosSeguros()
        }
        ponerPaddingInferior()
        // 1.3.0: si lo que tapa Android cambió el ancho útil, el estilo o las medidas pueden cambiar.
        if (calcularGeometria(anchoDp()) != geometria || calcularTablero(anchoDp()) != calculado) post { dibujarTeclas() }
    }

    /** Estrecha un poco, solo si una esquina lo pide, lo que queda abajo del todo en cada modo. */
    private fun aplicarLadosSeguros() {
        val izquierdo = margenSeguro.izquierdo
        val derecho = margenSeguro.derecho
        val unaSola = filaInferiorIzquierda === filaInferiorDerecha
        filaInferiorIzquierda?.let { fila ->
            val derechoFila = if (unaSola) derecho else fila.paddingRight
            if (fila.paddingLeft != izquierdo || fila.paddingRight != derechoFila) fila.setPadding(izquierdo, fila.paddingTop, derechoFila, fila.paddingBottom)
        }
        if (!unaSola) filaInferiorDerecha?.let { fila ->
            if (fila.paddingRight != derecho) fila.setPadding(fila.paddingLeft, fila.paddingTop, derecho, fila.paddingBottom)
        }
        // Dictado y «Escuchar» sin teclas, emojis y la Revisión ampliada ocupan el lugar de las teclas. Solo
        // el que quedó abajo del todo se estrecha; si las teclas siguen visibles debajo, ninguno.
        val fondo = (panel.childCount - 1 downTo 0).map(panel::getChildAt).firstOrNull { it.visibility != GONE }
        for (vista in listOf<View>(zonaVoz, emojis, revision)) {
            val parametros = vista.layoutParams as? LinearLayout.LayoutParams ?: continue
            val (lado1, lado2) = if (vista === fondo) izquierdo to derecho else 0 to 0
            if (parametros.leftMargin != lado1 || parametros.rightMargin != lado2) {
                parametros.leftMargin = lado1
                parametros.rightMargin = lado2
                vista.layoutParams = parametros
            }
        }
    }

    /**
     * v0.2.10 · Parte 2 y 1.3.0: dos mitades pegadas a los bordes (Dividido separado, 38 % del ancho cada una)
     * o más pequeñas e inclinadas 6° (Dividido ergonómico, 32 %, el lado de adentro más bajo y el pivote arriba
     * afuera). En el hueco del medio, de arriba a abajo, ✨ IA, emoji, escuchar y micrófono (TecladoDividido.CENTRO)
     * en círculos de borde dorado. Las teclas son las mismas del teclado normal, con los mismos gestos.
     */
    private fun dibujarDividido() {
        val estadoTeclas = ime.teclas
        val mitades = TecladoDividido.mitades(estadoTeclas.filasBase(), estadoTeclas.simbolos)
        val g = geometria
        val cuerpo = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            isBaselineAligned = false
            isMotionEventSplittingEnabled = true
            // Lo inclinado se dibuja dentro del relleno (márgenes y holgura de abajo calculados para que quepa).
            clipChildren = false
            clipToPadding = false
            val lado = (dp(g.margenBordeDp) - dp(medidas.margen)).coerceAtLeast(0)
            setPadding(lado, 0, lado, dp(g.holguraInferiorDp))
        }
        val izquierda = mitad(mitades.izquierda)
        val derecha = mitad(mitades.derecha)
        cuerpo.addView(izquierda, LinearLayout.LayoutParams(dp(g.anchoMitadDp), LayoutParams.WRAP_CONTENT))
        val columna = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isMotionEventSplittingEnabled = true
        }
        val pulsado = paleta.pulsada
        // 1.5.0: con «Hablar con la IA» si las teclas (sin lo que estira la barrita) dan alto para cinco botones cómodos.
        val altoBase = calcularGeometria(anchoDp(), 0).altoTeclasDp.toFloat()
        val acciones = if (altoBase / 5 >= TecladoDividido.ALTO_MINIMO_BOTON_DP - 6) TecladoDividido.centro(altoBase) else TecladoDividido.CENTRO
        for (accion in acciones) {
            val boton = herramienta(accion).apply {
                stateListAnimator = null
                isHapticFeedbackEnabled = false
                background = CirculoDorado(densidad, pulsado)
                setPadding(dp(4), dp(4), dp(4), dp(4))
                minimumHeight = dp(if (acciones.size > TecladoDividido.CENTRO.size) 40 else TecladoDividido.ALTO_MINIMO_BOTON_DP)
            }
            copiarEstado(herramientas.getValue(accion), boton)
            centro[accion] = boton
            columna.addView(boton, LinearLayout.LayoutParams(dp(TecladoDividido.ANCHO_CENTRO_DP), 0, 1f))
        }
        val hueco = FrameLayout(context).apply {
            addView(columna, LayoutParams(dp(TecladoDividido.ANCHO_CENTRO_DP), LayoutParams.MATCH_PARENT, Gravity.CENTER_HORIZONTAL))
        }
        cuerpo.addView(hueco, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        cuerpo.addView(derecha, LinearLayout.LayoutParams(dp(g.anchoMitadDp), LayoutParams.WRAP_CONTENT))
        if (g.inclinacion != 0f) {
            // Izquierda: gira a la derecha desde arriba-izquierda. Derecha: al revés desde arriba-derecha.
            // Android pasa los toques por la misma rotación, así que cada tecla recibe el dedo donde se ve.
            izquierda.pivotX = 0f
            izquierda.pivotY = 0f
            izquierda.rotation = g.inclinacion
            derecha.pivotY = 0f
            derecha.rotation = -g.inclinacion
            derecha.addOnLayoutChangeListener { vista, _, _, _, _, _, _, _, _ -> vista.pivotX = vista.width.toFloat() }
        }
        teclas.addView(cuerpo, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        // v1.0.1: la esquina izquierda solo toca la mitad izquierda y la derecha, la mitad derecha.
        filaInferiorIzquierda = izquierda.getChildAt(izquierda.childCount - 1)
        filaInferiorDerecha = derecha.getChildAt(derecha.childCount - 1)
        aplicarLadosSeguros()
    }

    private fun mitad(filas: List<FilaDividida>) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        isMotionEventSplittingEnabled = true
        for (fila in filas) {
            val renglon = FilaProporcional(context, fila.proporcion)
            val altura = if (fila.numeros) medidas.alturaNumeros else medidas.altura
            for (pieza in fila.piezas) renglon.colocar(vistaDe(pieza), pieza.peso, altura)
            filasDibujadas += renglon to fila.numeros
            addView(renglon, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }
    }

    private fun vistaDe(pieza: PiezaDividida): View = when (pieza) {
        is PiezaDividida.Letra -> teclaEscritura(pieza.texto)
        is PiezaDividida.Mayuscula -> teclaMayuscula()
        is PiezaDividida.Borrar -> borrado()
        is PiezaDividida.Simbolos -> teclaSimbolos()
        is PiezaDividida.Globo -> globo()
        is PiezaDividida.Coma -> boton(",") { ime.escribir(",") }.comoFuncion().apply { responderEscritura() }
        is PiezaDividida.Espacio -> espacio(ime.teclas.idioma)
        is PiezaDividida.Punto -> boton(".") { ime.escribir(".") }.comoFuncion().apply { responderEscritura() }
        is PiezaDividida.Intro -> teclaIntro()
    }

    /**
     * Al redibujar (idioma, símbolos, plegar) el botón nuevo del centro nace con el estado que ya tiene su
     * gemelo de arriba (activo o apagado por modo privado o campo sensible, icono de detener, emoji dorado).
     */
    private fun copiarEstado(desde: ImageButton, hacia: ImageButton) {
        (desde.tag as? Int)?.let { icono ->
            if (hacia.tag != icono) {
                hacia.setImageResource(icono)
                hacia.tag = icono
            }
        }
        hacia.contentDescription = desde.contentDescription
        hacia.tooltipText = desde.contentDescription
        hacia.imageTintList = desde.imageTintList
        hacia.isEnabled = desde.isEnabled
        hacia.alpha = desde.alpha
    }

    /** La misma herramienta arriba y, con el teclado dividido, en el centro: mismo estado en las dos. */
    private fun cadaHerramienta(accion: AccionTeclado, ajuste: ImageButton.() -> Unit) {
        herramientas.getValue(accion).ajuste()
        centro[accion]?.ajuste()
    }

    /**
     * M-4 y v0.2.8: la tecla Intro es dorada con dibujo oscuro: palomita de fábrica, flecha de retorno
     * cuando escribe un salto de línea, o la palabra de la acción del campo (Buscar, Ir, Siguiente).
     */
    private fun ponerRotuloIntro(tecla: Button, decision: DecisionIntro) {
        val icono = IconoIntro.de(decision)
        val rotulo = if (decision is DecisionIntro.AccionDelCampo) context.getString(etiquetaAccion(decision.accion)) else ""
        if (tecla.getTag(R.id.tk_estado_dibujo) == icono && rotulo.contentEquals(tecla.text)) return
        tecla.setTag(R.id.tk_estado_dibujo, icono)
        tecla.foreground = when (icono) {
            IconoIntro.PALABRA -> null
            IconoIntro.RETORNO -> dibujoOscuro(R.drawable.tk_ic_intro_linea)
            IconoIntro.PALOMITA -> dibujoOscuro(R.drawable.tk_ic_intro_listo)
        }
        if (icono == IconoIntro.PALABRA) {
            // 1.5.0: el mínimo no crece con la letra de Android; si no, «Siguiente» se cortaba.
            tecla.setAutoSizeTextTypeUniformWithConfiguration(dp(8), maxOf((14 * resources.displayMetrics.scaledDensity).toInt(), dp(9)), 1,
                android.util.TypedValue.COMPLEX_UNIT_PX)
        }
        tecla.text = rotulo
    }

    private fun dibujoOscuro(recurso: Int) = context.getDrawable(recurso)?.mutate()?.apply { setTint(paleta.sobreAcento) }

    /** v0.2.8: Intro dorada; la palabra (Buscar, Ir, Siguiente) se escribe en oscuro. */
    private fun prepararIntro(tecla: Button) {
        tecla.background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_activated), forma(paleta.acentoPulsado, paleta.acento))
            addState(intArrayOf(android.R.attr.state_pressed), forma(paleta.acentoPulsado, paleta.acento))
            addState(intArrayOf(), forma(paleta.acento, paleta.acento))
        }
        tecla.setTextColor(paleta.sobreAcento)
        tecla.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        tecla.foregroundGravity = Gravity.CENTER
    }

    /**
     * v0.2.8: mayúscula dibujada de 24 dp. Apagada: flecha dorada sobre tecla normal. Una vez: fondo
     * dorado y flecha oscura. Fijas (pulsación larga): igual, con una rayita oscura debajo.
     */
    private fun teclaMayuscula() = ImageButton(context).apply {
        mayuscula = this
        scaleType = android.widget.ImageView.ScaleType.CENTER
        setPadding(0, 0, 0, 0)
        prepararTecla()
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_selected, android.R.attr.state_activated), forma(paleta.acentoPulsado, paleta.acento))
            addState(intArrayOf(android.R.attr.state_selected), forma(paleta.acento, paleta.acento))
            addState(intArrayOf(android.R.attr.state_activated), forma(paleta.pulsada))
            addState(intArrayOf(android.R.attr.state_pressed), forma(paleta.pulsada))
            addState(intArrayOf(), forma(paleta.funcion))
        }
        contentDescription = context.getString(R.string.tk_mayusculas)
        setOnClickListener {
            ime.mayusculas()
            haptica.pulsar()
        }
        val pulsacion = PulsacionTecla()
        responderTexto(pulsacion)
        setOnLongClickListener {
            pulsacion.cancelar()
            isActivated = false
            ime.bloquearMayusculas()
            haptica.pulsar()
            true
        }
        pintarMayuscula(this)
    }

    private fun pintarMayuscula(tecla: ImageButton) {
        val estado = ime.teclas.estadoMayuscula
        if (tecla.getTag(R.id.tk_estado_dibujo) == estado) return
        tecla.setTag(R.id.tk_estado_dibujo, estado)
        tecla.setImageResource(when (estado) {
            EstadoMayuscula.APAGADA -> R.drawable.tk_ic_mayuscula
            EstadoMayuscula.UNA_VEZ -> R.drawable.tk_ic_mayuscula_activa
            EstadoMayuscula.FIJA -> R.drawable.tk_ic_mayuscula_fija
        })
        tecla.imageTintList = ColorStateList.valueOf(if (estado == EstadoMayuscula.APAGADA) paleta.acento else paleta.sobreAcento)
        tecla.isSelected = estado != EstadoMayuscula.APAGADA
        tecla.stateDescription = context.getString(when (estado) {
            EstadoMayuscula.APAGADA -> R.string.tk_mayuscula_apagada
            EstadoMayuscula.UNA_VEZ -> R.string.tk_mayuscula_una
            EstadoMayuscula.FIJA -> R.string.tk_mayuscula_fija
        })
    }

    private fun descripcionIntro(enRevision: Boolean): Int = when (val decision = ime.decisionIntro(enRevision)) {
        DecisionIntro.SaltoDeLinea -> R.string.tk_intro
        DecisionIntro.Ocultar -> R.string.tk_ocultar
        is DecisionIntro.AccionDelCampo -> etiquetaAccion(decision.accion)
    }

    private fun etiquetaAccion(accion: Int) = when (accion) {
        android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH -> R.string.tk_accion_buscar
        android.view.inputmethod.EditorInfo.IME_ACTION_GO -> R.string.tk_accion_ir
        else -> R.string.tk_accion_siguiente
    }

    fun actualizarMayusculas() {
        for ((base, boton) in letras) {
            val rotulo = ime.teclas.rotulo(base)
            if (!rotulo.contentEquals(boton.text)) boton.text = rotulo
        }
        mayuscula?.let(::pintarMayuscula)
    }

    private fun agregarFila(renglon: LinearLayout) {
        teclas.addView(renglon, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }

    fun presentar(
        sesion: SesionDictado, protegido: Boolean, privadoManual: Boolean, ampliado: Boolean,
        aviso: Int?, avanzado: Boolean, liberando: Boolean, cursorFuera: Boolean,
    ) {
        val fase = sesion.estado
        val capturando = fase == SesionDictado.Estado.PREPARANDO || fase == SesionDictado.Estado.GRABANDO
        val borrador = fase == SesionDictado.Estado.BORRADOR
        val libre = fase == SesionDictado.Estado.LISTO
        val esRevision = revision.activo
        val mostrarEdicion = libre && !esRevision && ampliado && avanzado && !protegido && !privadoManual
        edicion.visibility = if (mostrarEdicion) VISIBLE else GONE
        retorno?.let { tecla ->
            val descripcion = context.getString(descripcionIntro(esRevision))
            if (tecla.contentDescription != descripcion) {
                tecla.contentDescription = descripcion
                tecla.tooltipText = descripcion
            }
            ponerRotuloIntro(tecla, ime.decisionIntro(esRevision))
        }
        val finalizando = fase == SesionDictado.Estado.FINALIZANDO
        // v0.2.4: leyendo lo copiado, la zona de voz muestra el texto y «Parar» en lugar de las teclas.
        val enLectura = avanzado && ime.leyendoCopiado && libre && !esRevision
        val vozActiva = ModoVoz.activa(avanzado, ime.vozSinTeclas, capturando, finalizando, esRevision, enLectura)
        val enCaptura = vozActiva && !esRevision && !enLectura
        if (esRevision) revision.ajustarAltura(ampliado, if (vozActiva) alturaVoz() else null)
        revision.mostrarBotonTeclado(ModoVoz.botonTecladoEnRevision(vozActiva, esRevision, ampliado))
        val verTeclas = ModoVoz.teclasVisibles(vozActiva, esRevision, ampliado, enLectura)
        if (verTeclas != teclasVisibles) {
            teclasVisibles = verTeclas
            // Transición breve; sin animación si el sistema las quitó.
            if (ValueAnimator.areAnimatorsEnabled() && isAttachedToWindow) {
                TransitionManager.beginDelayedTransition(panel, Fade().setDuration(160))
            }
        }
        teclas.visibility = if (verTeclas) VISIBLE else GONE
        // v0.2.7: el panel de emojis y frases ocupa el lugar de las teclas; al buscar, las teclas vuelven.
        val conEmojis = emojis.presentar(libre && !esRevision && !vozActiva && !enLectura, ime.frasesPermitidas(),
            ime.gifsPermitidos(), alturaVoz())
        if (conEmojis && !emojis.buscando) teclas.visibility = GONE
        // v0.2.8: el emoji vive en la fila de arriba; dorado mientras su panel está abierto.
        cadaHerramienta(AccionTeclado.EMOJI) {
            isEnabled = libre && !esRevision && !vozActiva && !enLectura
            alpha = if (isEnabled) 1f else .4f
        }
        herramientas.getValue(AccionTeclado.EMOJI).imageTintList = ColorStateList.valueOf(if (conEmojis) paleta.acento else paleta.texto)
        if (calculado == null) centro[AccionTeclado.EMOJI]?.imageTintList = ColorStateList.valueOf(if (conEmojis) DORADO else BLANCO)
        EstiloRapido.mostrar(botonEstilo, ime.estiloActivo())
        zonaVoz.visibility = if (enCaptura || enLectura) VISIBLE else GONE
        sugerenciasPermitidas = libre && !esRevision && !mostrarEdicion && !enLectura && ime.mostrarSugerencias
        // 1.2.0: el autocompletar solo con las teclas a la vista (sin dictado, revisión ni lectura de lo copiado).
        autollenadoPermitido = libre && !esRevision && !enLectura && !vozActiva
        ordenarBarra()
        ordenarAcciones(ime.mano)
        for (accion in listOf(AccionTeclado.IA, AccionTeclado.TRADUCIR, AccionTeclado.ESCUCHAR, AccionTeclado.HABLAR)) {
            cadaHerramienta(accion) {
                isEnabled = avanzado && libre && !protegido && !privadoManual && !enLectura
                alpha = if (isEnabled) 1f else .4f
            }
        }
        // 1.5.0: con la Revisión abierta o el micrófono todavía cerrándose no se puede hablar (la charla no pisa el borrador).
        cadaHerramienta(AccionTeclado.HABLAR) {
            if (esRevision || liberando) {
                isEnabled = false
                alpha = .4f
            }
        }
        // 1.4.0 · En la pantalla Traducir el micrófono sigue encendido: dicta hacia el panel (ya no hay botón «Hablar»).
        val dictarTraduciendo = esRevision && FlujoTraducir.microfonoEnRevision(revision.modoTraducir, ime.revisionPermitida())
        cadaHerramienta(AccionTeclado.DICTAR) {
            configurarIcono(if (capturando) R.drawable.tk_ic_detener else R.drawable.tk_ic_dictar,
                when {
                    capturando -> R.string.tk_detener
                    dictarTraduciendo -> R.string.tk_dictar_traducir
                    else -> R.string.tk_dictar
                })
            isEnabled = !protegido && !privadoManual && !borrador && (!esRevision || dictarTraduciendo) && !liberando &&
                fase != SesionDictado.Estado.FINALIZANDO && !enLectura
            alpha = if (isEnabled) 1f else .45f
        }
        // v0.2.8: el engranaje se pone dorado con el modo privado (mantenerlo pulsado lo quita o lo pone).
        herramientas.getValue(AccionTeclado.AJUSTES).apply {
            configurarIcono(R.drawable.tk_ic_ajustes, if (privadoManual) R.string.tk_ajustes_privado else R.string.tk_ajustes)
            imageTintList = ColorStateList.valueOf(if (privadoManual) paleta.acento else paleta.texto)
        }
        val mensaje = aviso ?: when {
            protegido -> R.string.tk_privado
            privadoManual -> R.string.tk_privado_activo
            liberando -> R.string.tk_dictado_liberando
            fase == SesionDictado.Estado.PREPARANDO -> R.string.tk_preparando
            fase == SesionDictado.Estado.GRABANDO -> when {
                !avanzado -> R.string.tk_grabando
                cursorFuera -> R.string.tk_dictado_cursor_fuera
                ime.motorCargando -> R.string.tk_motor_cargando
                sesion.modoActivo == ModoDictado.DIRECTO -> R.string.tk_grabando_directo
                else -> R.string.tk_grabando_revision
            }
            fase == SesionDictado.Estado.FINALIZANDO -> R.string.tk_finalizando
            borrador -> R.string.tk_borrador
            else -> null
        }
        estado.visibility = if (mensaje == null || enCaptura || enLectura) GONE else VISIBLE
        instalarVoz.visibility = if (estado.visibility == VISIBLE && mensaje in VozInstalada.AVISOS) VISIBLE else GONE
        if (enCaptura) {
            val estadoVoz = when {
                finalizando -> EstadoVoz.TRANSCRIBIENDO
                fase == SesionDictado.Estado.GRABANDO -> EstadoVoz.ESCUCHANDO
                else -> EstadoVoz.PREPARANDO
            }
            val rotulo = if (mensaje == null) "" else context.getString(mensaje) +
                if (fase == SesionDictado.Estado.GRABANDO && ime.bluetooth) " · Bluetooth" else ""
            zonaVoz.presentar(estadoVoz, rotulo, sesion.texto, alturaVoz(), ime.mano, fase == SesionDictado.Estado.GRABANDO)
        } else if (enLectura) {
            zonaVoz.leer(ime.textoEnLectura, alturaVoz(), ime.vozEnLectura)
        } else zonaVoz.soltar()
        if (mensaje != null) {
            val ruta = if (fase == SesionDictado.Estado.GRABANDO && ime.bluetooth) " · Bluetooth" else ""
            val etiqueta = context.getString(mensaje) + ruta
            if (estado.text.toString() != etiqueta) estado.text = etiqueta
        }
        mostrarMedidor(if (avanzado) sesion.inicioGrabacion else null, fase == SesionDictado.Estado.GRABANDO)
        if (enCaptura || enLectura) medidor.visibility = GONE
        if (avanzado) {
            vistaPrevia.visibility = GONE
            visorDictado.presentar(sesion.texto, ampliado, fase == SesionDictado.Estado.LISTO)
            if (enCaptura || enLectura) visorDictado.visibility = GONE
        } else {
            vistaPrevia.visibility = if (sesion.texto.isNotEmpty()) VISIBLE else GONE
            vistaPrevia.maxLines = if (ampliado) 3 else 1
            vistaPrevia.ellipsize = android.text.TextUtils.TruncateAt.END
            if (!sesion.texto.contentEquals(vistaPrevia.text)) vistaPrevia.text = sesion.texto
        }
        acciones.visibility = if (fase == SesionDictado.Estado.LISTO || enCaptura) GONE else VISIBLE
        insertar.visibility = if (borrador) VISIBLE else GONE
        aplicarLadosSeguros() // v1.0.1: el margen de las esquinas va solo a lo que quedó abajo del todo
    }

    private var manoAcciones = ManoTeclado.DERECHA

    /** v0.2.2 · Punto 2: «Insertar» del lado de la mano que sostiene el teléfono. */
    private fun ordenarAcciones(mano: ManoTeclado) {
        if (mano == manoAcciones) return
        manoAcciones = mano
        acciones.removeAllViews()
        mano.ordenar(cancelar, insertar).forEach { acciones.addView(it, it.layoutParams) }
        revision.fijarMano(mano)
    }

    fun nivelDictado(amplitud: Float) {
        ondaDictado.nivel(amplitud)
        zonaVoz.animacion.nivel(amplitud)
    }

    private fun mostrarMedidor(inicio: Long?, grabando: Boolean) {
        medidor.visibility = if (inicio == null) View.GONE else View.VISIBLE
        if (inicio != baseMedidor) {
            baseMedidor = inicio
            ondaDictado.reiniciar()
            if (inicio != null) tiempoDictado.base = inicio
        }
        if (grabando && inicio != null) tiempoDictado.start() else tiempoDictado.stop()
    }

    private fun tinte(accion: AccionTeclado, color: Int): ColorStateList? =
        if (accion == AccionTeclado.HABLAR) null else ColorStateList.valueOf(color)

    private fun herramienta(accion: AccionTeclado) = ImageButton(context).apply {
        background = null
        // v0.2.8: 8 dp a los lados para que Ajustes, Emoji y Dictar quepan junto a las sugerencias.
        setPadding(dp(8), dp(8), dp(8), dp(8))
        configurarIcono(accion.icono, accion.etiqueta)
        imageTintList = tinte(accion, when {
            accion == AccionTeclado.DICTAR -> DORADO
            else -> BLANCO
        })
        setOnClickListener {
            when (accion) {
                AccionTeclado.AJUSTES -> ime.abrirAjustes()
                AccionTeclado.EMOJI -> { ime.alternarEmojis(); haptica.pulsar() }
                AccionTeclado.DICTAR -> ime.microfono()
                AccionTeclado.HABLAR -> { haptica.pulsar(); ime.hablarConIA() }
                else -> ime.revisar(accion)
            }
        }
        // 0.2.12 · Guía de pantalla: mantener pulsado ✨ IA abre «Guíame / Lee mi pantalla / Tradúcelo».
        if (accion == AccionTeclado.IA) {
            setOnLongClickListener {
                haptica.pulsar()
                ime.menuGuia(this)
                true
            }
            accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.addAction(AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK,
                        context.getString(R.string.tkg_menu_desc)))
                }
            }
        }
        // v0.2.8: el escudo salió de la fila; mantener pulsado el engranaje activa o quita el modo privado.
        if (accion == AccionTeclado.AJUSTES) {
            setOnLongClickListener {
                if (revision.activo) return@setOnLongClickListener true // no corta la Revisión abierta (ni abre Ajustes)
                ime.alternarPrivado()
                haptica.pulsar()
                true
            }
            accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.addAction(AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK,
                        context.getString(if (ime.enPrivado) R.string.tk_salida_privado else R.string.tk_privado_manual)))
                }
            }
        }
    }

    private fun ImageButton.configurarIcono(icono: Int, etiqueta: Int) {
        if (tag != icono) {
            setImageResource(icono)
            tag = icono
        }
        val texto = context.getString(etiqueta)
        if (contentDescription != texto) {
            contentDescription = texto
            tooltipText = texto
        }
    }

    private fun globo() = ImageButton(context).apply {
        setPadding(dp(5), dp(5), dp(5), dp(5))
        prepararTecla()
        background = fondoTecla(paleta.funcion)
        configurarIcono(R.drawable.tk_ic_globo, R.string.tk_idioma)
        imageTintList = ColorStateList.valueOf(paleta.texto)
        setOnClickListener {
            ime.cambiarIdioma()
            haptica.pulsar()
        }
        val pulsacion = PulsacionTecla()
        responderTexto(pulsacion)
        setOnLongClickListener {
            pulsacion.cancelar()
            isActivated = false
            ime.selectorAndroid()
            haptica.pulsar()
            true
        }
    }

    private fun espacio(idioma: Idioma) = boton(idioma.visible, compacto = true) { ime.escribir(" ") }.apply {
        contentDescription = "${context.getString(R.string.tk_espacio)}, ${idioma.visible}"
        val arrastre = ArrastreEspacio(dp(14).toFloat(), dp(12).toFloat())
        var puntero = -1
        var generacion = 0L
        var cancelado = false
        responderTexto { evento ->
            when (evento.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    puntero = evento.getPointerId(0)
                    generacion = ime.generacionGesto
                    cancelado = false
                    arrastre.iniciar(evento.x, evento.y)
                }
                MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                    val indice = evento.findPointerIndex(puntero)
                    if (indice >= 0 && generacion == ime.generacionGesto) {
                        val pasos = arrastre.mover(evento.getX(indice), evento.getY(indice))
                        repeat(abs(pasos).coerceAtMost(24)) { ime.mover(pasos > 0) }
                    }
                    if (evento.actionMasked == MotionEvent.ACTION_UP) puntero = -1
                }
                MotionEvent.ACTION_POINTER_UP -> if (evento.getPointerId(evento.actionIndex) == puntero) {
                    puntero = -1
                    cancelado = true
                }
                MotionEvent.ACTION_CANCEL -> puntero = -1
            }
            evento.actionMasked != MotionEvent.ACTION_DOWN && (arrastre.moviendo || cancelado)
        }
        accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT)
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT)
            }

            override fun performAccessibilityAction(host: View, action: Int, args: android.os.Bundle?): Boolean {
                if (action == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT.id ||
                    action == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT.id) {
                    ime.mover(action == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT.id)
                    return true
                }
                return super.performAccessibilityAction(host, action, args)
            }
        }
    }

    private fun borrado() = tecla("⌫", R.string.tk_borrar) { ime.borrar() }.comoFuncion().apply {
        val pulsacion = PulsacionTecla()
        var punteroRepeticion = -1
        setOnLongClickListener {
            detenerRepeticion()
            if (pulsacion.puntero >= 0 && generacionBorrado != ime.generacionGesto) return@setOnLongClickListener true
            punteroRepeticion = pulsacion.puntero
            pulsacion.cancelar()
            isActivated = false
            if (punteroRepeticion >= 0) repetir.run() else ime.borrar()
            haptica.pulsar()
            true
        }
        responderTexto(pulsacion) { evento ->
            if (evento.actionMasked == MotionEvent.ACTION_DOWN) generacionBorrado = ime.generacionGesto
            val indice = evento.findPointerIndex(punteroRepeticion)
            when (evento.actionMasked) {
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL,
                MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> detenerRepeticion()
                MotionEvent.ACTION_MOVE -> if (indice < 0 || !dentro(evento, indice)) detenerRepeticion()
            }
            evento.actionMasked == MotionEvent.ACTION_POINTER_DOWN
        }
    }

    private fun detenerRepeticion() { handler.removeCallbacks(repetir) }

    fun limpiarGestos() {
        detenerRepeticion()
        menuVariantes?.dismiss()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        requestApplyInsets() // v1.0.1
        @Suppress("DEPRECATION")
        val ajuste = Settings.System.getUriFor(Settings.System.HAPTIC_FEEDBACK_ENABLED)
        context.contentResolver.registerContentObserver(ajuste, false, observarHaptica)
        refrescarHaptica()
        requestApplyInsets()
    }

    override fun onDetachedFromWindow() {
        tiempoDictado.stop()
        context.contentResolver.unregisterContentObserver(observarHaptica)
        limpiarGestos()
        super.onDetachedFromWindow()
    }

    private fun tecla(texto: String, descripcion: Int, accion: () -> Unit) = boton(texto, alPulsar = accion).apply {
        contentDescription = context.getString(descripcion)
        responderTexto()
    }

    private fun boton(rotulo: String, compacto: Boolean = false, alPulsar: () -> Unit) = Button(context).apply {
        text = rotulo
        isAllCaps = false
        maxLines = 1
        textSize = if (compacto || rotulo.length > 1) 14f else 21f
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        setTextColor(paleta.texto)
        setPadding(0, 0, 0, 0)
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = 0
        prepararTecla()
        setOnClickListener {
            alPulsar()
            haptica.pulsar()
        }
    }

    private fun View.prepararTecla() {
        stateListAnimator = null
        isHapticFeedbackEnabled = false
        background = fondoTecla(paleta.tecla)
    }

    /** 1.5.0: «123», globo, coma, punto y borrar van con el color de función del estilo (en los de siempre es el mismo). */
    private fun Button.comoFuncion() = apply { background = fondoTecla(paleta.funcion) }

    private fun fondoTecla(color: Int) = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_activated), forma(paleta.pulsada))
        addState(intArrayOf(android.R.attr.state_pressed), forma(paleta.pulsada))
        addState(intArrayOf(), forma(color))
    }

    private fun forma(color: Int, borde: Int? = paleta.linea) = GradientDrawable().apply {
        cornerRadius = dp(medidas.radio).toFloat()
        setColor(color)
        if (paleta.linea != null && borde != null) setStroke(dp(1), borde)
    }

    @SuppressLint("ClickableViewAccessibility") // performClick conserva el clic accesible.
    private fun View.responderEscritura(
        pulsaciones: PulsacionesEscritura = PulsacionesEscritura(),
        tieneVariantes: Boolean = false,
    ) {
        var largaPendiente = false
        fun cancelarLarga() {
            if (!largaPendiente) return
            largaPendiente = false
            cancelLongPress()
            isPressed = false
        }

        setOnTouchListener { _, evento ->
            val indice = evento.actionIndex
            when (evento.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pulsaciones.cancelarTodas()
                    if (dentro(evento, indice)) {
                        pulsaciones.iniciar(evento.getPointerId(indice), ime.generacionGesto)
                        // Solo la pulsación larga de variantes necesita el Button nativo.
                        if (tieneVariantes) {
                            largaPendiente = true
                            onTouchEvent(evento)
                        }
                    }
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    if (dentro(evento, indice)) {
                        cancelarLarga()
                        pulsaciones.iniciar(evento.getPointerId(indice), ime.generacionGesto)
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    for (i in 0 until evento.pointerCount) {
                        if (!dentroConHolgura(evento, i)) pulsaciones.cancelar(evento.getPointerId(i))
                    }
                    if (pulsaciones.cantidad == 0) cancelarLarga()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                    cancelarLarga()
                    val cancelado = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        evento.flags and MotionEvent.FLAG_CANCELED != 0
                    val id = evento.getPointerId(indice)
                    if (pulsaciones.soltar(id, ime.generacionGesto, !cancelado && dentroConHolgura(evento, indice))) {
                        performClick()
                    }
                    if (evento.actionMasked == MotionEvent.ACTION_UP) pulsaciones.cancelarTodas()
                }
                MotionEvent.ACTION_CANCEL -> {
                    cancelarLarga()
                    pulsaciones.cancelarTodas()
                }
            }
            isActivated = pulsaciones.cantidad > 0
            true
        }
    }

    private fun View.dentroConHolgura(evento: MotionEvent, indice: Int): Boolean =
        dentroDeTecla(evento.getX(indice), evento.getY(indice), width, height, holguraTactil)

    @SuppressLint("ClickableViewAccessibility") // performClick conserva el clic accesible.
    private fun View.responderTexto(
        pulsacion: PulsacionTecla = PulsacionTecla(),
        gesto: ((MotionEvent) -> Boolean)? = null,
    ) {
        setOnTouchListener { _, evento ->
            val consumido = gesto?.invoke(evento) == true
            val indice = evento.actionIndex
            val puntero = evento.getPointerId(indice)
            when (evento.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (isEnabled) {
                        pulsacion.iniciar(puntero, ime.generacionGesto)
                        isActivated = true
                    }
                    false
                }
                MotionEvent.ACTION_UP -> {
                    val dentro = !consumido && dentro(evento, indice)
                    val click = pulsacion.finalizar(puntero, ime.generacionGesto, dentro)
                    // Retira el click diferido y la pulsación larga del Button.
                    cancelarToque(evento)
                    if (click) performClick()
                    isActivated = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val principal = evento.findPointerIndex(pulsacion.puntero)
                    val sale = principal >= 0 && !dentro(evento, principal)
                    if (isActivated && (consumido || sale)) {
                        pulsacion.cancelar()
                        isActivated = false
                        cancelarToque(evento)
                    }
                    consumido || sale
                }
                MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> {
                    if (consumido || (evento.actionMasked == MotionEvent.ACTION_POINTER_UP && pulsacion.activa(puntero))) {
                        pulsacion.cancelar()
                        isActivated = false
                        cancelarToque(evento)
                    }
                    consumido
                }
                MotionEvent.ACTION_CANCEL -> {
                    pulsacion.cancelar()
                    isActivated = false
                    false
                }
                else -> consumido
            }
        }
    }

    private fun View.dentro(evento: MotionEvent, indice: Int): Boolean =
        evento.getX(indice) >= 0 && evento.getX(indice) < width &&
            evento.getY(indice) >= 0 && evento.getY(indice) < height

    private fun View.cancelarToque(evento: MotionEvent) {
        val cancelacion = MotionEvent.obtainNoHistory(evento)
        cancelacion.action = MotionEvent.ACTION_CANCEL
        try { onTouchEvent(cancelacion) } finally { cancelacion.recycle() }
    }

    /**
     * M-1 (v0.2.1): la tecla ocupa toda su celda, incluido el hueco, para que ningún toque se pierda.
     * El fondo se dibuja más adentro y el relleno crece lo mismo, así que lo que se ve no cambia.
     * Detalle y prueba de la cuenta en ZonaTactil.
     */
    private fun LinearLayout.colocar(control: View, peso: Float = 1f, altura: Int = medidas.altura) {
        val horizontal = dp(medidas.separacion) / 2
        val vertical = dp(medidas.separacionVertical) / 2
        control.background = control.background?.let {
            android.graphics.drawable.InsetDrawable(it, horizontal, vertical, horizontal, vertical)
        }
        control.setPadding(
            control.paddingLeft + horizontal, control.paddingTop + vertical,
            control.paddingRight + horizontal, control.paddingBottom + vertical,
        )
        addView(control, LinearLayout.LayoutParams(2 * horizontal, dp(altura) + 2 * vertical, peso))
    }

    private fun dp(valor: Int) = (valor * densidad + .5f).toInt()

    private companion object {
        /** v0.2.8: la pastilla de estilo corta («Nat.», «Intel.», «Prof.») pesa poco más que un icono. */
        const val PESO_ESTILO = 1.4f
        /** v1.0.1: espacio de siempre debajo de las teclas (el mismo de antes). */
        const val BASE_INFERIOR_DP = 3
        /** v1.0.1: las teclas quedan un poco adentro de la curva de la pantalla, no justo encima. */
        const val HOLGURA_ESQUINA_DP = 2
        /** v1.0.1: lo más que se estrecha la fila de abajo por una esquina; si no basta, la fila sube. */
        const val MAXIMO_LATERAL_DP = 12

        /** 1.3.0: alto de la franja de la barrita para subir y bajar (la rayita mide 4 dp). */
        const val ALTO_BARRITA_DP = 14

        /** 1.5.0: aire a cada lado en los estilos nuevos (el resto del margen lo pone el tablero). */
        const val MARGEN_DISENO_DP = 6
    }

    @SuppressLint("ViewConstructor") // Anchos relativos medidos en la vista del IME.
    private class FilaProporcional(contexto: Context, private val proporcion: Float) : LinearLayout(contexto) {
        init {
            isMotionEventSplittingEnabled = true
            // v0.2.8: causa del desnivel de la fila de abajo. LinearLayout alinea por la línea base del
            // texto: el espacio (14 sp), la coma (21 sp), el emoji (20 sp) y el globo (imagen, sin línea
            // base) quedaban a alturas distintas aunque todas medían lo mismo. Sin eso, todas parejas.
            isBaselineAligned = false
        }

        override fun onMeasure(ancho: Int, alto: Int) {
            val real = (MeasureSpec.getSize(ancho) * proporcion).toInt()
            super.onMeasure(MeasureSpec.makeMeasureSpec(real, MeasureSpec.EXACTLY), alto)
        }
    }
}
