package com.titanskeyboard.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView

/** Un editor propio, sin EditText enfocable que reemplace la conexión anfitriona del IME. */
@SuppressLint("ViewConstructor", "SetTextI18n")
internal class PanelRevision(
    contexto: Context,
    private val ime: TitansInputMethodService,
) : LinearLayout(contexto) {
    private var documento = TextoEnRevision("")
    private var original = ""
    /** 1.4.0 · El texto tal como lo vio la persona al abrir (ya con la redacción local): de ahí se aprende, no de lo que cambió el teclado. */
    private var baseAprender = ""
    /** v0.2.2 · Punto 3: lo que devolvió el motor de voz antes de cualquier arreglo (solo en memoria). */
    private var crudoMotor = ""
    /** 1.4.0: el texto de la Revisión llegó de un dictado normal (no escrito, no «Dictar respuesta» ni Traducir). */
    private var vieneDeDictado = false
    private var idioma = Idioma.ES
    private var idiomaOriginal = Idioma.ES
    private var idiomaAnterior = Idioma.ES
    private var generacion = 0L
    private var menu: PopupMenu? = null
    // v0.2.5: con «Usar Internet» encendido traduce un modelo; si no, o si falla, lo local de siempre.
    private val traductor: ProveedorTraduccion =
        TraductorConNube(TraductorLocal(contexto), { ReglasNube.de(context) }, { activo && ime.revisionPermitida() })
    /** 1.4.0: la traducción del teléfono sin IA, para lo que parece un dato privado. */
    private val traductorSinIA: ProveedorTraduccion = TraductorLocal(contexto)
    /** v0.2.5: el pedido a Internet de «IA» en curso (se cancela con detener()). */
    private var pedidoNube: CancelarNube? = null
    /** v0.2.10 · «Corregir el dictado con IA»: el pedido en curso, el texto de antes y el que dejó la IA. */
    private val correccion = PedidoCorreccion()
    private var antesDeIA: String? = null
    private var textoDeIA: String? = null
    /** v0.2.10 (revisión): cuándo la IA cambió el texto visible (para la pausa de Insertar). */
    private var cambioDeIA: Long? = null
    private val mensaje = TextView(contexto).apply {
        setTextColor(DORADO)
        textSize = 13f
        maxLines = 2
        setPadding(dp(8), 0, dp(4), 0)
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val lector = LectorLocal(contexto, { activo && ime.revisionPermitida() }, evitarCorte = true) {
        mensaje.text = it
        VozInstalada.ofrecer(mensaje, it) // 1.4.0: «No hay voz en … instalada · Toca aquí para instalarla»
    }
    private val contenido = object : TextView(contexto) {
        private var destino = 0
        override fun onTouchEvent(evento: MotionEvent): Boolean {
            if (evento.actionMasked == MotionEvent.ACTION_UP) destino = getOffsetForPosition(evento.x, evento.y)
            return super.onTouchEvent(evento)
        }
        override fun performClick(): Boolean {
            if (!activo || !ime.revisionPermitida()) return false
            documento.situar(if (destino > documento.cursor) destino - 1 else destino)
            mostrarTexto()
            super.performClick()
            return true
        }
    }.apply {
        isClickable = true
        isFocusable = false
        textSize = 17f
        setTextColor(BLANCO)
        setBackgroundColor(0xFF27231D.toInt())
        setPadding(dp(8), dp(4), dp(8), dp(4))
    }
    private val area = ScrollView(contexto).apply {
        addView(contenido)
        isFillViewport = true
    }
    /**
     * [alturaVoz] (v0.2.3): si el dictado esconde las teclas, el texto ocupa su lugar: lo que miden
     * las teclas menos el mensaje y la fila de botones, para que el teclado no cambie de alto.
     */
    fun ajustarAltura(ampliado: Boolean, alturaVoz: Int? = null) {
        val corto = resources.configuration.screenHeightDp < 500
        val normal = dp(if (ampliado) (if (corto) 98 else 188) else (if (corto) 48 else 84))
        if (this.alturaVoz != alturaVoz) {
            this.alturaVoz = alturaVoz
            requestLayout()
        }
        if (alturaVoz != null) return // El alto del texto lo decide onMeasure con lo medido de verdad.
        val alto = normal
        if (area.layoutParams.height != alto) area.layoutParams = area.layoutParams.apply { height = alto }
    }
    /** v0.2.3 · I-2: alto que debe ocupar todo el panel (el de las teclas) o null. */
    private var alturaVoz: Int? = null
    /** Alto de lo que el teclado muestra encima del panel (un aviso), que también cuenta. */
    var alturaExterna: () -> Int = { 0 }

    /**
     * I-2 (revisión): con las teclas escondidas, el área de texto toma exactamente lo que sobra del
     * alto de las teclas después de medir el mensaje, la fila de botones y la de audio (si se ve), así
     * el teclado no se encoge al abrir la revisión ni crece al aparecer la fila de audio.
     */
    override fun onMeasure(anchoSpec: Int, altoSpec: Int) {
        val objetivo = alturaVoz
        if (objetivo != null) {
            var fijo = paddingTop + paddingBottom + alturaExterna()
            for (i in 0 until childCount) {
                val hijo = getChildAt(i)
                if (hijo === area || hijo.visibility == GONE) continue
                val lp = hijo.layoutParams as LayoutParams
                hijo.measure(
                    getChildMeasureSpec(anchoSpec, paddingLeft + paddingRight + lp.leftMargin + lp.rightMargin, lp.width),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
                )
                fijo += hijo.measuredHeight + lp.topMargin + lp.bottomMargin
            }
            val alto = ModoVoz.altoRevision(objetivo, fijo, dp(48))
            if (area.layoutParams.height != alto) area.layoutParams.height = alto
        }
        super.onMeasure(anchoSpec, altoSpec)
    }
    private val herramientas = LinearLayout(contexto)
    private val desplazable = HorizontalScrollView(contexto).apply { addView(herramientas) }
    private val filaAcciones = LinearLayout(contexto).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
    private var mano = ManoTeclado.DERECHA
    private val redactar: Button
    private val tecladoBoton: Button
    private val motorBoton: Button
    /** v0.2.2 · Punto 2: «Insertar» fijo, grande y fuera de la lista que se desliza. */
    private val insertar = Button(contexto).apply {
        text = context.getString(R.string.tkr_insertar)
        isAllCaps = false
        textSize = 16f
        setTextColor(NEGRO)
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        // Se oscurece al pulsarlo, para que se note el toque (menor M-5 del revisor).
        background = android.graphics.drawable.StateListDrawable().apply {
            fun forma(color: Int) = android.graphics.drawable.GradientDrawable().apply {
                setColor(color)
                cornerRadius = dp(8).toFloat()
            }
            addState(intArrayOf(android.R.attr.state_pressed), forma(0xFFB08F3E.toInt()))
            addState(intArrayOf(android.R.attr.state_focused), forma(0xFFE6C77A.toInt()))
            addState(intArrayOf(), forma(DORADO))
        }
        minWidth = dp(104)
        minimumWidth = dp(104)
        setPadding(dp(16), 0, dp(16), 0)
        setOnClickListener {
            // v0.2.10: Insertar usa el texto que se ve ahora y corta la corrección con IA que esté esperando.
            // v0.2.10 (revisión): justo después de que la IA cambió el texto, Insertar espera 600 ms para que se vea.
            val recienCambiado = !CorreccionDictado.insertarPermitido(android.os.SystemClock.uptimeMillis(), cambioDeIA)
            if (!recienCambiado && ime.revisionPermitida() && documento.texto.isNotBlank()) {
                cortarCorreccion()
                // 1.4.0 · «Aprender de mis correcciones del dictado»: se mira ANTES de insertar (al insertar se cierra
                // la Revisión) si el campo lo permite; solo un texto dictado y en el mismo idioma (no traducido).
                val aprender = if (vieneDeDictado && idioma == idiomaOriginal && ime.puedeAprenderDictado()) {
                    Triple(baseAprender.ifBlank { original }, crudoMotor, documento.texto)
                } else null
                val idiomaAprender = idiomaOriginal.name.lowercase()
                if (!ime.insertarRevision(documento.texto)) mensaje.text = s(R.string.tkr_no_insertado)
                else aprender?.let { (antes, crudo, final) -> ime.aprenderDeRevision(antes, crudo, final, idiomaAprender) }
            }
        }
    }
    private val audio = LinearLayout(contexto)
    private val filaAudio = HorizontalScrollView(contexto).apply { addView(audio) }
    private val idiomaBoton: Button
    private val deshacer: Button
    /** v0.2.10: vuelve al texto de antes de «Corregir el dictado con IA» (solo se ve tras una corrección). */
    private val deshacerIA: Button
    /** v0.2.7 · Responder: «Dictar respuesta» solo se ve mientras un mensaje espera la idea del usuario. */
    private lateinit var botonDictarRespuesta: Button
    /** v0.2.7 · Responder: el mensaje copiado (corto) o su resumen, a la vista mientras se contesta. */
    private val resumenRespuesta = TextView(contexto).apply {
        setTextColor(BLANCO)
        textSize = 14f
        maxLines = 3
        ellipsize = android.text.TextUtils.TruncateAt.END
        setBackgroundColor(0xFF1E1A15.toInt())
        setPadding(dp(8), dp(2), dp(8), dp(2))
        visibility = GONE
    }
    val activo get() = visibility == VISIBLE

    /**
     * 1.4.0 · Pantalla «Traducir»: botones grandes al frente (Corregir, Inglés, Español). Solo se ve mientras se
     * traduce. 1.4.0: ya no hay botón «Hablar»: el micrófono de siempre del teclado dicta hacia aquí (ver
     * [TitansInputMethodService.microfono]) y únicamente «Insertar» escribe en la app.
     */
    private val flujo = FlujoTraducir()
    var modoTraducir = false
        private set
    private val barraTraducir = LinearLayout(contexto).apply {
        orientation = HORIZONTAL
        gravity = android.view.Gravity.CENTER_VERTICAL
        visibility = GONE
    }
    private lateinit var tradCorregir: Button
    private lateinit var tradIngles: Button
    private lateinit var tradEspanol: Button

    init {
        visibility = GONE
        orientation = VERTICAL
        val corto = resources.configuration.screenHeightDp < 500
        addView(mensaje)
        addView(resumenRespuesta) // v0.2.7 · Responder
        addView(area, LayoutParams(LayoutParams.MATCH_PARENT, dp(if (corto) 48 else 84)))
        addView(barraTraducir, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        tradCorregir = barraTraducir.botonGrande(s(R.string.tk_trad_corregir)) { corregirParaTraducir() }
        tradIngles = barraTraducir.botonGrande(s(R.string.tk_trad_ingles)) { traducirA(Idioma.EN) }.apply {
            contentDescription = s(R.string.tk_trad_ingles_desc)
        }
        tradEspanol = barraTraducir.botonGrande(s(R.string.tk_trad_espanol)) { traducirA(Idioma.ES) }.apply {
            contentDescription = s(R.string.tk_trad_espanol_desc)
        }
        addView(filaAcciones, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        colocarAcciones()
        addView(filaAudio)
        herramientas.accion(s(R.string.tkr_cerrar)) { ime.cancelar() }
        deshacerIA = herramientas.accion(s(R.string.tkr_ia_deshacer)) { deshacerCorreccion() }.apply { visibility = GONE }
        // v0.2.7 · Responder un mensaje de punta a punta (lo copiado nunca sale; solo «Insertar» escribe).
        herramientas.accion(s(R.string.tkr_responder)) { responder() }.contentDescription = s(R.string.tkr_responder_desc)
        botonDictarRespuesta = herramientas.accion(s(R.string.tkr_dictar_respuesta)) { ime.dictarRespuesta() }.apply { visibility = GONE }
        tecladoBoton = herramientas.accion(s(R.string.tkr_teclado)) {
            if (cortarCorreccion()) mensaje.text = s(R.string.tkr_revisa) // v0.2.10: «Teclado» corta la corrección
            ime.mostrarTeclas()
        }.apply {
            contentDescription = context.getString(R.string.tk_voz_teclado_desc)
            visibility = GONE
        }
        redactar = herramientas.accion(s(R.string.tkr_redactar)) { opciones(it) }
        idiomaBoton = herramientas.accion("ES") {
            detener()
            idioma = otroIdioma()
            flujo.fijarIdioma(idioma)
            mostrarTexto()
            mensaje.text = s(R.string.tkr_idioma_origen, idioma.visible)
        }
        herramientas.accion(s(R.string.tkr_traducir)) { alternarTraducir() }
        herramientas.accion(s(R.string.tkr_android_local)) { boton ->
            elegir(boton, listOf(s(R.string.tkr_android_una_vez))) { traducir(true) }
        }
        herramientas.accion(s(R.string.tkr_escuchar)) { escuchar() }
        deshacer = herramientas.accion(s(R.string.tkr_deshacer)) {
            detener()
            documento.deshacer()
            val previo = idioma
            idioma = idiomaAnterior
            idiomaAnterior = previo
            mostrarTexto()
        }
        herramientas.accion(s(R.string.tkr_original)) {
            detener()
            sustituir(original, idiomaOriginal)
            mostrarTexto()
        }
        motorBoton = herramientas.accion(s(R.string.tkr_texto_motor)) {
            detener()
            mensaje.text = if (crudoMotor == documento.texto) s(R.string.tkr_motor_igual)
                else s(R.string.tkr_motor_antes)
            sustituir(crudoMotor, idiomaOriginal)
            mostrarTexto()
        }.apply { visibility = GONE }
        herramientas.accion("←") { mover(false) }.contentDescription = s(R.string.tkr_cursor_izquierda)
        herramientas.accion("→") { mover(true) }.contentDescription = s(R.string.tkr_cursor_derecha)
        audio.accion(s(R.string.tkr_pausa)) { lector.alternar() }
        audio.accion(s(R.string.tkr_parar)) { detener() }
        audio.accion(s(R.string.tkr_voz)) { boton ->
            // 1.6.0: solo las voces Titans, que leen en español. Lo demás lo lee la del teléfono, sin escoger.
            if (ReglasVozTitans.elegida(context) == null) mensaje.text = s(R.string.tkr_sin_titans)
            else if (idioma != Idioma.ES) mensaje.text = s(R.string.tkr_voz_ingles)
            else elegir(boton, VozTitans.entries.map { it.nombre }) { cual ->
                ReglasVozTitans.guardar(context, VozTitans.entries[cual])
                mensaje.text = s(R.string.tkr_voz) + " · " + VozTitans.entries[cual].nombre
                lector.repetir()
            }
        }
        audio.accion(s(R.string.tkr_ritmo)) { lector.cambiarRitmo() }
        audio.accion(s(R.string.tkr_anterior)) { lector.saltar(-1) }
        audio.accion(s(R.string.tkr_siguiente)) { lector.saltar(1) }
    }

    /** v0.2.3: «Teclado» solo aparece mientras el dictado tiene las teclas escondidas. */
    fun mostrarBotonTeclado(ver: Boolean) {
        val valor = if (ver) VISIBLE else GONE
        if (tecladoBoton.visibility != valor) tecladoBoton.visibility = valor
    }

    /** Pone «Insertar» del lado de la mano elegida en los ajustes. */
    fun fijarMano(nueva: ManoTeclado) {
        if (nueva == mano) return
        mano = nueva
        colocarAcciones()
    }

    private fun colocarAcciones() {
        filaAcciones.removeAllViews()
        for (vista in mano.ordenar(desplazable, insertar)) {
            if (vista === insertar) {
                filaAcciones.addView(insertar, LayoutParams(LayoutParams.WRAP_CONTENT, dp(48)).apply {
                    marginStart = dp(6)
                    marginEnd = dp(6)
                })
            } else filaAcciones.addView(desplazable, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    fun abrir(
        texto: String, accion: AccionTeclado?, modo: ModoEscritura, puntuar: Boolean, origen: Idioma,
        crudo: String = "",
        /** v0.2.7 (corrección): el dictado que trae este texto; solo el de «Dictar respuesta» prepara la respuesta. */
        dictado: Any? = null,
    ) {
        cerrar()
        idioma = origen
        idiomaOriginal = origen
        idiomaAnterior = origen
        original = texto
        crudoMotor = crudo
        motorBoton.visibility = if (crudo.isBlank()) GONE else VISIBLE
        documento = TextoEnRevision(texto)
        visibility = VISIBLE
        alpha = 0f
        animate().alpha(1f).setDuration(140).start()
        mensaje.text = if (texto.isBlank()) s(R.string.tkr_escribe_aqui) else s(R.string.tkr_revisa)
        if (accion == null) {
            val resultado = if (puntuar && modo == ModoEscritura.NATURAL) RedaccionLocal.puntuar(texto, idioma)
                else RedaccionLocal.aplicar(texto, modo, idioma)
            documento.sustituir(resultado)
        }
        baseAprender = documento.texto
        mostrarTexto()
        if (texto.isNotBlank() && accion != null) actuar(accion)
        // v0.2.7 · Responder: llega la idea dictada y se prepara la respuesta aquí (solo «Insertar» escribe).
        mostrarRespuesta()
        if (accion == null && texto.isNotBlank() && ime.respuesta.tomarDictado(dictado)) prepararRespuesta()
        // v0.2.10: un dictado normal que llega aquí se corrige con IA si el interruptor y las reglas lo permiten.
        else if (accion == null && dictado != null && texto.isNotBlank()) corregirConIA()
    }

    /**
     * v0.2.10 · «Corregir el dictado con IA». Sale solo el texto del panel (nunca el audio) y solo si
     * [CorreccionDictado.decidir] lo permite. Mientras espera, «Insertar» sigue funcionando con el texto que se
     * ve (y corta el pedido); escribir, Cerrar, Atrás o «Teclado» también lo cortan. Si la IA cambia demasiado,
     * tarda más de 18 s o falla, se queda el texto del motor.
     */
    private fun corregirConIA() {
        // 1.4.0: solo se llama con un dictado normal (no escrito, ni «Dictar respuesta», ni Traducir).
        vieneDeDictado = true
        val texto = documento.texto
        val nube = ReglasNube.de(context)
        when (CorreccionDictado.decidir(texto, activo && ime.revisionPermitida(), nube)) {
            CorreccionDictado.Decision.NO -> return
            CorreccionDictado.Decision.LARGO -> { mensaje.text = s(R.string.tkr_ia_largo); return }
            CorreccionDictado.Decision.PRIVADO -> { mensaje.text = s(R.string.tkr_ia_privado); return }
            CorreccionDictado.Decision.ENVIAR -> Unit
        }
        val turno = correccion.empezar()
        val vista = generacion
        val origen = idioma
        mensaje.text = s(R.string.tkr_ia_corrigiendo)
        val pedido = PedidoNube(texto, origen, traducir = false, corregirDictado = true)
        correccion.fijar(checkNotNull(nube).pedir(pedido) { respuesta ->
            if (!correccion.tomar(turno)) return@pedir
            if (vista != generacion || !activo || !ime.revisionPermitida() || documento.texto != texto) return@pedir
            val quien = respuesta.proveedor.orEmpty()
            when (val r = CorreccionDictado.resultado(texto, respuesta.texto)) {
                CorreccionDictado.Resultado.Fallo -> mensaje.text = s(R.string.tkr_ia_fallo)
                CorreccionDictado.Resultado.Demasiado -> mensaje.text = s(R.string.tkr_ia_demasiado)
                CorreccionDictado.Resultado.SinCambios -> mensaje.text = s(R.string.tkr_ia_sin_cambios, quien)
                is CorreccionDictado.Resultado.Corregido -> {
                    sustituir(r.texto, origen)
                    antesDeIA = texto
                    textoDeIA = r.texto
                    cambioDeIA = android.os.SystemClock.uptimeMillis()
                    mensaje.text = s(R.string.tkr_ia_corregido, quien)
                    mostrarTexto()
                }
            }
            sumarAviso(respuesta)
        })
        postDelayed({
            if (correccion.vencer(turno) && vista == generacion && activo) mensaje.text = s(R.string.tkr_ia_tiempo)
        }, CorreccionDictado.ESPERA_MS)
    }

    /** 1.5.0 · Algo que hay que saber una vez, p. ej. que se acabó el crédito de Claude (aunque haya contestado otro). */
    private fun sumarAviso(respuesta: RespuestaNube) {
        respuesta.aviso?.let { mensaje.text = "$it ${mensaje.text}" }
    }

    /** Corta la corrección pendiente. Devuelve verdadero si había una esperando. */
    private fun cortarCorreccion(): Boolean {
        val habia = correccion.pendiente
        correccion.cortar()
        return habia
    }

    /** v0.2.10 · «Deshacer IA»: vuelve al texto que había antes de la corrección. */
    private fun deshacerCorreccion() {
        val previo = antesDeIA ?: return
        detener()
        sustituir(previo, idioma)
        antesDeIA = null
        textoDeIA = null
        mensaje.text = s(R.string.tkr_ia_deshecho)
        mostrarTexto()
    }

    /** v0.2.7 · Responder: el resumen y «Dictar respuesta» se ven solo mientras hay un mensaje por contestar. */
    private fun mostrarRespuesta() {
        val resumen = ime.respuesta.resumenVigente() // v0.2.7 (corrección): caduca a los 10 minutos
        resumenRespuesta.text = resumen.orEmpty()
        resumenRespuesta.visibility = if (resumen != null) VISIBLE else GONE
        botonDictarRespuesta.visibility = if (ime.respuesta.esperandoIdea()) VISIBLE else GONE
    }

    /**
     * v0.2.7 · Responder un mensaje de punta a punta. 1) Mira lo copiado (solo en este toque; nunca sale a
     * Internet) y dice el mensaje corto o su resumen, con «¿Cómo quieres contestar?». 2) El usuario toca «Dictar
     * respuesta» o escribe su idea aquí y vuelve a tocar «Responder». 3) La respuesta queda aquí para
     * revisar; solo «Insertar» la escribe en el campo.
     */
    private fun responder() {
        vieneDeDictado = false // 1.4.0
        detener()
        val asistente = ime.respuesta
        if (asistente.esperandoIdea() && documento.texto.isNotBlank()) {
            prepararRespuesta()
            return
        }
        val texto = when (val r = ime.copiadoParaResponder()) {
            is LecturaCopiada.Resultado.Leer -> r.texto
            LecturaCopiada.Resultado.SinTexto -> { mensaje.text = s(R.string.tkr_copia_primero); return }
            LecturaCopiada.Resultado.Sensible -> { mensaje.text = s(R.string.tkr_copiado_privado); return }
            LecturaCopiada.Resultado.Largo -> { mensaje.text = s(R.string.tkr_copiado_largo); return }
            null -> return
        }
        val inicio = asistente.empezar(texto, idioma)
        mostrarRespuesta()
        ime.expandirLectura()
        filaAudio.visibility = VISIBLE
        lector.abrir(inicio.decir, inicio.idioma)
        mensaje.text = s(R.string.tkr_como_contestas)
    }

    /** v0.2.7 · Responder: de la idea del usuario a una respuesta para revisar. A Internet solo va la idea. */
    private fun prepararRespuesta() {
        detener()
        val asistente = ime.respuesta
        val idea = documento.texto
        if (idea.isBlank()) {
            mensaje.text = s(R.string.tkr_dicta_idea)
            return
        }
        asistente.preparada()
        mostrarRespuesta()
        val origen = asistente.idiomaMensaje
        val nube = ReglasNube.de(context)
        if (asistente.puedeEnviar(idea) && ReglasNube.puedeSalir(idea, activo && ime.revisionPermitida(), nube)) {
            val turno = generacion
            mensaje.text = s(R.string.tkr_preparando_respuesta)
            pedidoNube = checkNotNull(nube).pedir(asistente.pedido(idea)) { respuesta ->
                if (turno != generacion || !activo || !ime.revisionPermitida() || documento.texto != idea) return@pedir
                pedidoNube = null
                val nuevo = respuesta.texto ?: asistente.local(idea)
                mensaje.text = if (respuesta.texto == null) s(R.string.tkr_respuesta_sin_internet_fallo)
                    else s(R.string.tkr_respuesta_lista_de, respuesta.proveedor.orEmpty())
                sumarAviso(respuesta)
                sustituir(nuevo, if (respuesta.texto == null) idioma else origen)
                mostrarTexto()
            }
            return
        }
        val nuevo = asistente.local(idea)
        mensaje.text = if (!asistente.puedeEnviar(idea)) {
            s(R.string.tkr_respuesta_privada)
        } else s(R.string.tkr_respuesta_local)
        sustituir(nuevo, idioma)
        mostrarTexto()
    }

    fun actuar(accion: AccionTeclado) {
        if (!activo || !ime.revisionPermitida()) return
        when (accion) {
            AccionTeclado.IA -> opciones(redactar)
            AccionTeclado.TRADUCIR -> abrirTraducir()
            AccionTeclado.ESCUCHAR -> escuchar()
            else -> Unit
        }
    }

    private fun opciones(boton: View) {
        val etiquetas = listOf(
            R.string.tkr_modo_natural, R.string.tkr_modo_inteligente, R.string.tkr_modo_profesional,
            R.string.tkr_accion_corregir, R.string.tkr_accion_reescribir, R.string.tkr_accion_resumir,
            R.string.tkr_accion_preparar, R.string.tkr_accion_explicar,
        ).map(::s)
        elegir(boton, etiquetas) { indice ->
            detener()
            vieneDeDictado = false // 1.4.0: tras reescribir con IA no se aprende (no son correcciones de la persona)
            val modo = ModoEscritura.entries.getOrNull(indice)
            val accion = if (modo == null) AccionTexto.entries[indice - ModoEscritura.entries.size] else null
            val texto = documento.texto
            val origen = idioma
            val reglas = {
                if (accion != null) RedaccionLocal.procesar(texto, accion, origen)
                else RedaccionLocal.aplicar(texto, checkNotNull(modo), origen)
            }
            // v0.2.5: Natural devuelve el original (sin Internet); lo demás va al modelo si está encendido.
            if (modo != ModoEscritura.NATURAL && redactarEnNube(etiquetas[indice], modo, accion, reglas)) return@elegir
            val nuevo = when (modo) {
                ModoEscritura.NATURAL -> original.ifBlank { documento.texto }
                else -> reglas()
            }
            val nube = ReglasNube.de(context)
            mensaje.text = when {
                // v0.2.5: con Internet encendido, un texto de más de 4.000 caracteres no sale; se dice.
                modo != ModoEscritura.NATURAL &&
                    ReglasNube.demasiadoLargo(texto, activo && ime.revisionPermitida(), nube) ->
                    etiquetas[indice] + " · " + ReglasNube.AVISO_LARGO
                // v0.2.5: Internet encendido, pero las claves ya no se pueden leer.
                modo != ModoEscritura.NATURAL && nube?.avisoClaves() != null ->
                    s(R.string.tkr_reglas_locales_claves, etiquetas[indice], nube.avisoClaves().orEmpty())
                nuevo == documento.texto -> s(R.string.tkr_sin_cambios)
                else -> s(R.string.tkr_revisa_resultado, etiquetas[indice])
            }
            sustituir(nuevo, if (modo == ModoEscritura.NATURAL && original.isNotBlank()) idiomaOriginal else idioma)
            mostrarTexto()
        }
    }

    /**
     * v0.2.5: «IA» por Internet. Solo sale el texto del panel en este momento, si las reglas lo
     * permiten (ReglasNube). La respuesta llega como borrador; solo «Insertar» escribe en el campo.
     * Si no respondió nadie, se usan las reglas locales y el aviso lo dice.
     */
    private fun redactarEnNube(etiqueta: String, modo: ModoEscritura?, accion: AccionTexto?, reglas: () -> String): Boolean {
        val nube = ReglasNube.de(context)
        val texto = documento.texto
        if (!ReglasNube.puedeSalir(texto, activo && ime.revisionPermitida(), nube)) return false
        val turno = generacion
        val origen = idioma
        mensaje.text = s(R.string.tkr_pensando, etiqueta)
        pedidoNube = checkNotNull(nube).pedir(PedidoNube(texto, origen, traducir = false, modo = modo, accion = accion)) { respuesta ->
            if (turno != generacion || !activo || !ime.revisionPermitida() || documento.texto != texto) return@pedir
            pedidoNube = null
            val nuevo = respuesta.texto ?: reglas()
            mensaje.text = when {
                respuesta.texto == null -> s(R.string.tkr_nube_fallo, etiqueta)
                nuevo == documento.texto -> s(R.string.tkr_sin_cambios_de, respuesta.proveedor.orEmpty())
                else -> s(R.string.tkr_respondio, etiqueta, respuesta.proveedor.orEmpty())
            }
            sumarAviso(respuesta)
            sustituir(nuevo, origen)
            mostrarTexto()
        }
        return true
    }

    private fun traducir(android: Boolean) {
        detener()
        val turno = generacion
        mensaje.text = if (!android && ReglasNube.puedeSalir(documento.texto, ime.revisionPermitida(), ReglasNube.de(context))) {
            s(R.string.tkr_traduciendo_nube, otroIdioma().visible)
        } else s(R.string.tkr_traduciendo, otroIdioma().visible)
        traductor.traducir(documento.texto, idioma, android) { resultado ->
            if (turno == generacion && activo && ime.revisionPermitida()) {
                resultado.texto?.let {
                    sustituir(it, otroIdioma())
                }
                val avisoClaves = if (android) null else ReglasNube.de(context)?.avisoClaves()
                mensaje.text = if (avisoClaves != null) resultado.aviso + " · " + avisoClaves else resultado.aviso
                mostrarTexto()
            }
        }
    }

    private fun sustituir(nuevo: String, nuevoIdioma: Idioma) {
        if (nuevo.isBlank() || nuevo == documento.texto) return
        idiomaAnterior = idioma
        documento.sustituir(nuevo)
        idioma = nuevoIdioma
    }

    private fun escuchar() {
        detener()
        if (documento.texto.isBlank()) return
        ime.expandirLectura()
        filaAudio.visibility = VISIBLE
        lector.abrir(documento.texto, idioma)
    }

    fun escribir(texto: String) {
        detener()
        documento.escribir(texto)
        if (modoTraducir) flujo.editado(documento.texto.isNotBlank())
        mostrarTexto()
    }

    fun borrar() {
        detener()
        documento.borrar()
        if (modoTraducir) flujo.editado(documento.texto.isNotBlank())
        mostrarTexto()
    }

    /** 1.4.0: el texto que se ve ahora (para que dictar en Traducir lo conserve). */
    val textoActual: String get() = documento.texto
    val idiomaActual: Idioma get() = idioma

    // ---------- 1.4.0 · Pantalla «Traducir» ----------

    private fun alternarTraducir() {
        if (modoTraducir) salirTraducir() else abrirTraducir()
    }

    /**
     * Muestra los botones grandes de Traducir. [dictado]: llegó lo dictado con el micrófono (en el idioma detectado o
     * el del teclado); lo siguiente que se sugiere es «Corregir».
     */
    fun abrirTraducir(dictado: Boolean = false) {
        if (!activo || !ime.revisionPermitida()) return
        detener()
        modoTraducir = true
        val hay = documento.texto.isNotBlank()
        if (dictado) flujo.dictado(idioma, hay) else flujo.abrir(idioma, hay)
        barraTraducir.visibility = VISIBLE
        mensaje.text = when {
            dictado && hay -> s(R.string.tk_trad_dictado_listo, nombreIdioma(idioma))
            dictado -> s(R.string.tk_trad_sin_voz)
            hay -> s(R.string.tk_trad_elige)
            else -> s(R.string.tk_trad_vacio)
        }
        pintarTraducir()
        requestLayout()
        ime.traducirCambio() // 1.4.0: el micrófono del teclado se enciende para dictar aquí
    }

    private fun salirTraducir() {
        detener()
        modoTraducir = false
        barraTraducir.visibility = GONE
        requestLayout()
        ime.traducirCambio() // 1.4.0: fuera de Traducir el micrófono vuelve a apagarse con la Revisión abierta
    }

    /** El botón sugerido va dorado; los demás, oscuros con letra dorada. Todos se pueden tocar siempre. */
    private fun pintarTraducir() {
        if (!modoTraducir) return
        val sugerido = when (flujo.paso) {
            // 1.4.0: sin texto no se sugiere ningún botón: lo que toca es el micrófono (dorado siempre) o escribir.
            FlujoTraducir.Paso.ESCRIBIR -> null
            FlujoTraducir.Paso.CORREGIR -> tradCorregir
            FlujoTraducir.Paso.TRADUCIR, FlujoTraducir.Paso.LISTO ->
                if (flujo.idiomaTexto == Idioma.ES) tradIngles else tradEspanol
        }
        for (boton in listOf(tradCorregir, tradIngles, tradEspanol)) {
            val marcado = boton === sugerido
            boton.background = android.graphics.drawable.GradientDrawable().apply {
                setColor(if (marcado) DORADO else 0xFF27231D.toInt())
                setStroke(dp(1), DORADO)
                cornerRadius = dp(8).toFloat()
            }
            boton.setTextColor(if (marcado) NEGRO else DORADO)
        }
    }

    /** «Corregir»: la IA corrige en el idioma hablado; sin Internet, solo puntuación y mayúsculas en el teléfono. */
    private fun corregirParaTraducir() {
        vieneDeDictado = false // 1.4.0
        detener()
        val texto = documento.texto
        val origen = idioma
        val nube = ReglasNube.de(context)
        when (FlujoTraducir.decidirCorregir(texto, activo && ime.revisionPermitida(), nube)) {
            FlujoTraducir.Corregir.NADA -> mensaje.text = s(R.string.tk_trad_vacio)
            FlujoTraducir.Corregir.LARGO -> mensaje.text = s(R.string.tkr_ia_largo)
            FlujoTraducir.Corregir.PRIVADO -> mensaje.text = s(R.string.tkr_ia_privado)
            FlujoTraducir.Corregir.TELEFONO -> {
                sustituir(RedaccionLocal.puntuar(texto, origen), origen)
                flujo.corregido()
                mensaje.text = s(R.string.tk_trad_corregido_telefono)
            }
            FlujoTraducir.Corregir.IA -> {
                val turno = generacion
                mensaje.text = s(R.string.tk_trad_corrigiendo, nombreIdioma(origen))
                // 1.4.0: «Corregir» normal (no el automático del dictado), para que la IA del teléfono
                // también responda y no dependa del interruptor «Corregir el dictado con IA». Corrige en [origen].
                pedidoNube = checkNotNull(nube).pedir(FlujoTraducir.pedidoCorregir(texto, origen)) { respuesta ->
                    if (turno != generacion || !activo || !ime.revisionPermitida() || documento.texto != texto) return@pedir
                    pedidoNube = null
                    val quien = respuesta.proveedor.orEmpty()
                    mensaje.text = when (val r = CorreccionDictado.resultado(texto, respuesta.texto)) {
                        CorreccionDictado.Resultado.Fallo -> s(R.string.tkr_ia_fallo)
                        CorreccionDictado.Resultado.Demasiado -> s(R.string.tkr_ia_demasiado)
                        CorreccionDictado.Resultado.SinCambios -> s(R.string.tkr_ia_sin_cambios, quien)
                        is CorreccionDictado.Resultado.Corregido -> {
                            sustituir(r.texto, origen)
                            s(R.string.tkr_ia_corregido, quien)
                        }
                    }
                    sumarAviso(respuesta)
                    if (respuesta.texto != null) flujo.corregido()
                    mostrarTexto()
                }
            }
        }
        mostrarTexto()
    }

    /** «Inglés» o «Español»: traduce al idioma del botón, desde el otro, con la IA o en el teléfono. */
    private fun traducirA(destino: Idioma) {
        detener()
        val texto = documento.texto
        if (texto.isBlank()) {
            mensaje.text = s(R.string.tk_trad_vacio)
            return
        }
        val origen = FlujoTraducir.origenPara(destino)
        val turno = generacion
        val fuente = FlujoTraducir.fuenteTraduccion(texto, activo && ime.revisionPermitida(), ReglasNube.de(context))
        mensaje.text = if (fuente == FlujoTraducir.Fuente.IA) s(R.string.tk_trad_traduciendo_ia, nombreIdioma(destino))
            else s(R.string.tk_trad_traduciendo_telefono, nombreIdioma(destino))
        val quien = if (fuente == FlujoTraducir.Fuente.PRIVADO) traductorSinIA else traductor
        quien.traducir(texto, origen, false) { resultado ->
            if (turno != generacion || !activo || !ime.revisionPermitida()) return@traducir
            resultado.texto?.let {
                sustituir(it, destino)
                flujo.traducido(destino)
            }
            val avisoClaves = ReglasNube.de(context)?.avisoClaves()
            val base = when (fuente) {
                FlujoTraducir.Fuente.TELEFONO -> s(R.string.tk_trad_hecho_telefono) + " · " + resultado.aviso
                FlujoTraducir.Fuente.PRIVADO -> s(R.string.tk_trad_privado) + " · " + resultado.aviso
                FlujoTraducir.Fuente.IA -> resultado.aviso
            }
            mensaje.text = if (avisoClaves != null) base + " · " + avisoClaves else base
            mostrarTexto()
        }
    }

    /** El nombre del idioma dentro de una frase: en español va en minúscula («al inglés»). */
    private fun nombreIdioma(cual: Idioma) = s(if (cual == Idioma.EN) R.string.tk_trad_nombre_en else R.string.tk_trad_nombre_es)

    private fun LinearLayout.botonGrande(titulo: String, accion: () -> Unit): Button =
        Button(context).apply {
            text = titulo
            isAllCaps = false
            textSize = 16f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            maxLines = 1
            setPadding(dp(4), 0, dp(4), 0)
            setOnClickListener { if (ime.revisionPermitida()) accion() }
            this@botonGrande.addView(this, LayoutParams(0, dp(52), 1f).apply {
                marginStart = dp(3)
                marginEnd = dp(3)
                topMargin = dp(2)
                bottomMargin = dp(2)
            })
        }

    fun mover(derecha: Boolean) {
        documento.mover(derecha)
        mostrarTexto()
    }

    private fun mostrarTexto() {
        val cursor = documento.cursor
        contenido.text = SpannableStringBuilder(documento.texto).apply {
            insert(cursor, "│")
            setSpan(ForegroundColorSpan(DORADO), cursor, cursor + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        contenido.contentDescription = documento.texto
        idiomaBoton.text = idioma.name + " → " + otroIdioma().name
        deshacer.isEnabled = documento.hayCambio
        // v0.2.10: «Deshacer IA» solo mientras se ve justo lo que dejó la IA (si editaste, ya no).
        val verDeshacerIA = if (antesDeIA != null && documento.texto == textoDeIA) VISIBLE else GONE
        if (deshacerIA.visibility != verDeshacerIA) deshacerIA.visibility = verDeshacerIA
        pintarTraducir() // 1.4.0
        area.post {
            val lineas = contenido.layout ?: return@post
            if (!activo || cursor != documento.cursor) return@post
            val linea = lineas.getLineForOffset(cursor)
            val abajo = lineas.getLineBottom(linea) + contenido.totalPaddingBottom + contenido.totalPaddingTop
            if (abajo > area.scrollY + area.height) area.scrollTo(0, abajo - area.height)
            else if (lineas.getLineTop(linea) < area.scrollY) area.scrollTo(0, lineas.getLineTop(linea))
        }
    }

    private fun detener() {
        generacion++
        correccion.cortar() // v0.2.10: cualquier otra acción corta la corrección con IA pendiente
        traductor.cancelar()
        traductorSinIA.cancelar()
        pedidoNube?.cancelar()
        pedidoNube = null
        lector.cerrar()
        filaAudio.visibility = GONE
        val nube = ReglasNube.de(context)
        mensaje.text = when {
            nube?.internetListo() == true -> s(R.string.tkr_revision_internet)
            // 1.4.0: sin Internet, pero con la IA del teléfono lista.
            nube?.encendida() == true -> s(R.string.tk_ia_revision_telefono)
            // v0.2.5: «Usar Internet» encendido, pero Android perdió la llave de las claves guardadas.
            nube?.avisoClaves() != null -> s(R.string.tkr_revision_local_claves, nube.avisoClaves().orEmpty())
            else -> s(R.string.tkr_revision_local)
        }
    }

    fun cerrar() {
        animate().cancel()
        visibility = GONE
        menu?.dismiss()
        menu = null
        detener()
        original = ""
        baseAprender = ""
        crudoMotor = ""
        vieneDeDictado = false
        antesDeIA = null
        textoDeIA = null
        cambioDeIA = null
        deshacerIA.visibility = GONE
        modoTraducir = false // 1.4.0
        barraTraducir.visibility = GONE
        motorBoton.visibility = GONE
        resumenRespuesta.visibility = GONE // v0.2.7 · Responder
        resumenRespuesta.text = ""
        if (::botonDictarRespuesta.isInitialized) botonDictarRespuesta.visibility = GONE
        documento = TextoEnRevision("")
        contenido.text = ""
        contenido.contentDescription = null
    }

    private fun elegir(ancla: View, etiquetas: List<String>, accion: (Int) -> Unit) {
        menu?.dismiss()
        val turno = generacion
        menu = PopupMenu(context, ancla).apply {
            etiquetas.forEachIndexed { i, valor -> menu.add(0, i, i, valor) }
            setOnMenuItemClickListener {
                if (turno == generacion && activo && ime.revisionPermitida()) accion(it.itemId)
                true
            }
        }
        ancla.post { if (turno == generacion && activo && ancla.isAttachedToWindow) menu?.show() }
    }

    private fun otroIdioma() = if (idioma == Idioma.ES) Idioma.EN else Idioma.ES
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun s(id: Int, vararg datos: Any): String = context.getString(id, *datos)

    private fun LinearLayout.accion(titulo: String, accion: (Button) -> Unit = {}): Button =
        Button(context).apply {
            text = titulo
            isAllCaps = false
            setTextColor(BLANCO)
            textSize = 14f
            setBackgroundResource(android.R.drawable.list_selector_background)
            minWidth = dp(44)
            setPadding(dp(10), 0, dp(10), 0)
            setOnClickListener { if (ime.revisionPermitida()) accion(this) }
            this@accion.addView(this, LayoutParams(LayoutParams.WRAP_CONTENT, dp(42)))
        }
}
