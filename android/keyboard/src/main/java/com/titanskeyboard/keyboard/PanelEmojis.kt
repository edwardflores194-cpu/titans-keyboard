package com.titanskeyboard.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView

/**
 * v0.2.7 · Panel de emojis y frases rápidas (Constructor 1). (v0.2.8: se abre con la carita de la fila de arriba.)
 * Ocupa el lugar de las teclas. Al buscar vuelven las teclas y lo que se escribe va a la caja de búsqueda,
 * nunca al campo. Nada se escribe en el campo sin un toque en un emoji, una frase o un GIF.
 *
 * Diseño: la fila de arriba es solo de dibujitos: lupa (buscar) y reloj (Recientes)
 * a la izquierda; un emoji por grupo en el medio (se desliza si no caben); y a la derecha la pastilla «GIF»
 * (Mis GIFs) y el globo de Frases (solo donde se permiten; nunca es lo primero que se abre). Todos los emojis
 * van en una sola lista continua con un título por grupo; tocar un dibujito salta a su grupo y, al deslizar,
 * se marca en dorado el grupo que se está viendo. La lista recicla sus filas (ListView), así no se crean
 * los casi 400 emojis de golpe.
 */
@SuppressLint("ViewConstructor") // Lo crea TecladoVista, su único anfitrión.
internal class PanelEmojis(
    contexto: Context,
    private val ime: TitansInputMethodService,
    private val pulsar: () -> Unit,
) : LinearLayout(contexto) {
    private enum class Pestana { EMOJIS, FRASES, BUSCAR, GIF }

    private val densidad = resources.displayMetrics.density
    private val guardado = contexto.getSharedPreferences("titans_keyboard_emojis", Context.MODE_PRIVATE)
    private val almacen by lazy { AlmacenFrases.de(contexto) }
    private val almacenGifs by lazy { AlmacenGifs.de(contexto) }
    private val miniaturas = MiniaturasGifs(contexto)

    var abierto = false
        private set
    var buscando = false
        private set
    /** Frases o GIF en pantalla: el teclado se protege de capturas mientras tanto. */
    val mostrandoPrivado get() = abierto && (pestana == Pestana.FRASES || pestana == Pestana.GIF)

    private var pestana = Pestana.EMOJIS
    private var consulta = ""
    private var frasesPermitidas = false
    private var gifsPermitidos = false
    private var frases: List<FraseRapida>? = null
    private var turnoFrases = 0L
    private var insertando = false
    private var tono = TonoPiel.de(guardado.getString("tono", null))

    // --- Lista continua de emojis ---
    private val porFila = ListaEmojis.porFila(resources.configuration.screenWidthDp)
    private var recientesAbiertos: List<String> = emptyList()
    private var filas: List<FilaEmoji> = emptyList()
    private var grupoActivo: CategoriaEmoji? = null
    /** Tras un toque en un dibujito, el grupo marcado no cambia hasta que la persona desliza con el dedo. */
    private var saltoManual = false
    private val adaptador = AdaptadorEmojis()
    private val lista = ListView(contexto).apply {
        divider = null
        dividerHeight = 0
        isVerticalScrollBarEnabled = false
        selector = StateListDrawable()
        cacheColorHint = 0
        adapter = adaptador
        setOnScrollListener(object : AbsListView.OnScrollListener {
            override fun onScrollStateChanged(vista: AbsListView, estado: Int) {
                if (estado == AbsListView.OnScrollListener.SCROLL_STATE_TOUCH_SCROLL) saltoManual = false
            }

            override fun onScroll(vista: AbsListView, primera: Int, visibles: Int, total: Int) {
                if (saltoManual || pestana != Pestana.EMOJIS || total == 0 || filas.isEmpty()) return
                val ultima = vista.getChildAt(vista.childCount - 1)
                val alFinal = ultima != null && primera + visibles >= total && ultima.bottom <= vista.height - vista.paddingBottom
                val grupo = ListaEmojis.grupoVisible(filas, primera, visibles, alFinal)
                if (grupo != grupoActivo) {
                    grupoActivo = grupo
                    marcarPestanas()
                }
            }
        })
    }

    // --- Fila de arriba: solo dibujitos ---
    private val botonesGrupo = LinkedHashMap<CategoriaEmoji?, View>()
    private val categorias = LinearLayout(contexto).apply { gravity = Gravity.CENTER_VERTICAL }
    private val desplazaCategorias = HorizontalScrollView(contexto).apply {
        isHorizontalScrollBarEnabled = false
        isHorizontalFadingEdgeEnabled = true
        setFadingEdgeLength(dp(24))
        addView(categorias)
    }
    private val botonBuscar = icono(R.drawable.tk_ic_lupa, R.string.tk_emojis_buscar_descripcion) { empezarBusqueda() }
    private val botonGif = TextView(contexto).apply {
        setText(R.string.tk_gifs_pestana)
        contentDescription = context.getString(R.string.tk_gifs_descripcion)
        textSize = 14f
        typeface = Typeface.DEFAULT_BOLD
        letterSpacing = .04f
        gravity = Gravity.CENTER
        setPadding(dp(10), 0, dp(10), 0)
        minWidth = dp(48)
        isClickable = true
        isFocusable = true
        setOnClickListener { pulsar(); cambiarPestana(Pestana.GIF) }
    }
    private val botonFrases = icono(R.drawable.tk_ic_frases, R.string.tk_frases_descripcion) { cambiarPestana(Pestana.FRASES) }
    private val filaPestanas = LinearLayout(contexto).apply { gravity = Gravity.CENTER_VERTICAL }

    // --- Frases y resultados de búsqueda (lista desplazable común) ---
    private val contenido = LinearLayout(contexto).apply { orientation = VERTICAL }
    private val desplazable = ScrollView(contexto).apply {
        isVerticalScrollBarEnabled = false
        addView(contenido)
    }

    // --- Mis GIFs ---
    private var gifs: List<GifGuardado> = emptyList()
    private var gifsCargados = false
    private var turnoGifs = 0L
    private var gifPorQuitar: String? = null
    private val adaptadorGifs = AdaptadorGifs()
    private val avisoGifs = TextView(contexto).apply {
        setTextColor(APAGADO)
        textSize = 13f
        maxLines = 3
        ellipsize = TextUtils.TruncateAt.END
        setPadding(dp(10), dp(6), dp(10), dp(4))
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val confirmarQuitar = LinearLayout(contexto).apply {
        gravity = Gravity.CENTER_VERTICAL
        visibility = GONE
    }
    private val rejillaGifs = GridView(contexto).apply {
        numColumns = 3
        stretchMode = GridView.STRETCH_COLUMN_WIDTH
        horizontalSpacing = dp(6)
        verticalSpacing = dp(6)
        setPadding(dp(8), dp(4), dp(8), dp(4))
        clipToPadding = false
        isVerticalScrollBarEnabled = false
        selector = StateListDrawable()
        adapter = adaptadorGifs
    }
    private val panelGifs = LinearLayout(contexto).apply { orientation = VERTICAL }

    private val cuerpo = FrameLayout(contexto)

    // --- Búsqueda ---
    private val cajaBusqueda = TextView(contexto).apply {
        setTextColor(BLANCO)
        textSize = 16f
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.START
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(10), 0, dp(10), 0)
        background = GradientDrawable().apply {
            cornerRadius = dp(8).toFloat()
            setColor(TECLA)
        }
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val resultadosFila = LinearLayout(contexto).apply { gravity = Gravity.CENTER_VERTICAL }
    private val resultados = HorizontalScrollView(contexto).apply {
        isHorizontalScrollBarEnabled = false
        addView(resultadosFila)
    }
    private val barraBusqueda = LinearLayout(contexto).apply {
        gravity = Gravity.CENTER_VERTICAL
        visibility = GONE
    }

    // --- Fila de abajo: ABC, Tono (o «Agregar GIF») y borrar ---
    private val inferior = LinearLayout(contexto).apply { gravity = Gravity.CENTER_VERTICAL }
    private val botonTono = texto("") { cambiarTono() }
    private val botonAgregarGif = texto(context.getString(R.string.tk_gifs_agregar_gif)) { ime.abrirAgregarGif() }

    init {
        orientation = VERTICAL
        visibility = GONE
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        armarFilaPestanas()
        barraBusqueda.addView(texto(context.getString(R.string.tk_emojis_volver)) { terminarBusqueda() },
            LayoutParams(LayoutParams.WRAP_CONTENT, dp(44)))
        barraBusqueda.addView(cajaBusqueda, LayoutParams(0, dp(44), 1f).apply { marginStart = dp(6) })
        addView(filaPestanas, LayoutParams(LayoutParams.MATCH_PARENT, dp(48)))
        addView(barraBusqueda, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(resultados, LayoutParams(LayoutParams.MATCH_PARENT, dp(48)))
        armarPanelGifs()
        cuerpo.addView(lista, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        cuerpo.addView(desplazable, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        cuerpo.addView(panelGifs, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(cuerpo, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        inferior.addView(texto(context.getString(R.string.tk_emojis_teclas)) { cerrar(); ime.refrescarTeclado() },
            LayoutParams(0, dp(44), 1.4f))
        inferior.addView(botonTono, LayoutParams(0, dp(44), 2.4f).apply { marginStart = dp(6) })
        inferior.addView(botonAgregarGif, LayoutParams(0, dp(44), 2.4f).apply { marginStart = dp(6) })
        inferior.addView(ImageView(context).apply {
            setImageResource(R.drawable.tk_ic_borrar)
            imageTintList = ColorStateList.valueOf(BLANCO)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = context.getString(R.string.tk_borrar)
            background = fondo(TECLA)
            isClickable = true
            isFocusable = true
            setOnClickListener { pulsar(); ime.borrar() }
        }, LayoutParams(0, dp(44), 1.4f).apply { marginStart = dp(6) })
        addView(inferior, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(4)
        })
        resultados.visibility = GONE
        botonAgregarGif.visibility = GONE
        mostrarTono()
    }

    private fun armarFilaPestanas() {
        val izquierda = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        izquierda.addView(botonBuscar, LayoutParams(dp(44), dp(44)))
        val reloj = icono(R.drawable.tk_ic_reloj, R.string.tk_emojis_recientes) { saltarA(null) }
        botonesGrupo[null] = reloj
        izquierda.addView(reloj, LayoutParams(dp(44), dp(44)).apply { marginStart = dp(2) })
        for (categoria in CategoriaEmoji.entries) {
            val boton = TextView(context).apply {
                text = ListaEmojis.icono(categoria)
                textSize = 21f
                gravity = Gravity.CENTER
                contentDescription = categoria.etiqueta
                isClickable = true
                isFocusable = true
                setOnClickListener { pulsar(); saltarA(categoria) }
            }
            botonesGrupo[categoria] = boton
            categorias.addView(boton, LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(2) })
        }
        val derecha = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        derecha.addView(botonGif, LayoutParams(LayoutParams.WRAP_CONTENT, dp(44)).apply { marginStart = dp(4) })
        derecha.addView(botonFrases, LayoutParams(dp(44), dp(44)).apply { marginStart = dp(4) })
        filaPestanas.setPadding(dp(4), 0, dp(4), 0)
        filaPestanas.addView(izquierda, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        filaPestanas.addView(desplazaCategorias, LayoutParams(0, dp(44), 1f).apply { marginStart = dp(2) })
        filaPestanas.addView(derecha, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
    }

    private fun armarPanelGifs() {
        confirmarQuitar.addView(TextView(context).apply {
            setText(R.string.tk_gifs_quitar_pregunta)
            setTextColor(BLANCO)
            textSize = 14f
            maxLines = 2
            setPadding(dp(10), 0, dp(6), 0)
        }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        confirmarQuitar.addView(texto(context.getString(R.string.tk_gifs_quitar)) { quitarGif() }.apply {
            setTextColor(NEGRO)
            background = fondo(DORADO)
        }, LayoutParams(LayoutParams.WRAP_CONTENT, dp(44)).apply { marginEnd = dp(6) })
        confirmarQuitar.addView(texto(context.getString(R.string.tk_gifs_cancelar)) { cancelarQuitar() },
            LayoutParams(LayoutParams.WRAP_CONTENT, dp(44)).apply { marginEnd = dp(6) })
        panelGifs.addView(avisoGifs, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        panelGifs.addView(confirmarQuitar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(2)
            bottomMargin = dp(4)
        })
        panelGifs.addView(rejillaGifs, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    fun alternar() {
        if (abierto) cerrar() else abrir()
    }

    private fun abrir() {
        abierto = true
        buscando = false
        consulta = ""
        pestana = Pestana.EMOJIS // nunca Frases ni GIF al abrir
        recientesAbiertos = recientes()
        filas = ListaEmojis.filas(recientesAbiertos, porFila, tono)
        adaptador.notifyDataSetChanged()
        dibujar()
        saltarA(ListaEmojis.inicial(recientesAbiertos))
    }

    /** Cierra y olvida la búsqueda, las frases y los GIF en memoria (se vuelven a leer al abrir). */
    fun cerrar() {
        if (!abierto && !buscando) return
        abierto = false
        buscando = false
        consulta = ""
        frases = null
        turnoFrases++
        olvidarGifs()
        contenido.removeAllViews()
        resultadosFila.removeAllViews()
        visibility = GONE
    }

    /**
     * Lo llama TecladoVista en cada cambio de estado. [permitido]: sin dictado, revisión ni lectura.
     * [conFrases]: el campo permite frases (no es contraseña, PIN ni sensible y no hay modo privado).
     * [conGifs]: igual, y además la app trae «Mis GIFs». Devuelve si el panel está visible.
     */
    fun presentar(permitido: Boolean, conFrases: Boolean, conGifs: Boolean, altura: Int): Boolean {
        if (!permitido && abierto) cerrar()
        var redibujar = false
        if (conFrases != frasesPermitidas) {
            frasesPermitidas = conFrases
            if (!conFrases) {
                frases = null
                turnoFrases++
                if (pestana == Pestana.FRASES) pestana = Pestana.EMOJIS
            }
            redibujar = true
        }
        if (conGifs != gifsPermitidos) {
            gifsPermitidos = conGifs
            if (!conGifs) {
                olvidarGifs()
                if (pestana == Pestana.GIF) pestana = Pestana.EMOJIS
            }
            redibujar = true
        }
        botonFrases.visibility = if (frasesPermitidas) VISIBLE else GONE
        botonGif.visibility = if (gifsPermitidos) VISIBLE else GONE
        if (redibujar && abierto) dibujar()
        visibility = if (abierto) VISIBLE else GONE
        val alto = if (buscando) LayoutParams.WRAP_CONTENT else altura
        (layoutParams as? LayoutParams)?.let { parametros ->
            if (parametros.height != alto) {
                parametros.height = alto
                layoutParams = parametros
            }
        }
        return abierto
    }

    // --- Búsqueda: las teclas escriben aquí, nunca en el campo ---

    fun escribirBusqueda(texto: String): Boolean {
        if (!abierto || !buscando || insertando) return false
        consulta = (consulta + texto).take(30)
        mostrarBusqueda()
        return true
    }

    fun borrarBusqueda(): Boolean {
        if (!abierto || !buscando) return false
        if (consulta.isNotEmpty()) consulta = consulta.dropLast(1)
        mostrarBusqueda()
        return true
    }

    /** ↵ o «Atrás» al buscar: vuelven los emojis encontrados en grande, sin las teclas. */
    fun terminarBusqueda(): Boolean {
        if (!abierto || !buscando) return false
        buscando = false
        pestana = Pestana.BUSCAR
        dibujar()
        ime.refrescarTeclado()
        return true
    }

    private fun empezarBusqueda() {
        salirDe(pestana)
        buscando = true
        pestana = Pestana.BUSCAR
        dibujar()
        ime.refrescarTeclado() // vuelven las teclas (y se recalcula la protección de capturas)
    }

    // --- Pestañas ---

    /** Toque en un dibujito de grupo: vuelve a la lista (si se estaba en Frases, GIF o la búsqueda) y salta. */
    private fun saltarA(grupo: CategoriaEmoji?) {
        if (pestana != Pestana.EMOJIS || buscando) cambiarPestana(Pestana.EMOJIS)
        grupoActivo = grupo
        saltoManual = true
        lista.setSelectionFromTop(ListaEmojis.filaDeGrupo(filas, grupo), 0)
        marcarPestanas()
    }

    private fun cambiarPestana(nueva: Pestana) {
        if (nueva == pestana && !buscando) return
        val estaba = mostrandoPrivado
        salirDe(pestana)
        buscando = false
        pestana = nueva
        dibujar()
        // Frases y GIF protegen el teclado de capturas: el servicio lo vuelve a calcular.
        if (estaba != mostrandoPrivado || nueva == Pestana.EMOJIS) ime.refrescarTeclado()
    }

    /** Al salir de Frases se olvidan de la memoria; al salir de GIF, la pregunta de quitar. */
    private fun salirDe(vieja: Pestana) {
        when (vieja) {
            Pestana.FRASES -> {
                frases = null
                turnoFrases++
            }
            Pestana.GIF -> cancelarQuitar()
            else -> Unit
        }
    }

    private fun marcarPestanas() {
        val enLista = pestana == Pestana.EMOJIS && !buscando
        for ((grupo, boton) in botonesGrupo) {
            val activo = enLista && grupo == grupoActivo
            boton.background = fondoPestana(activo)
            boton.isSelected = activo
            (boton as? ImageView)?.imageTintList = ColorStateList.valueOf(if (activo) NEGRO else APAGADO)
            if (activo && grupo != null) mostrarEnFila(boton)
        }
        botonBuscar.background = fondoPestana(pestana == Pestana.BUSCAR)
        botonBuscar.imageTintList = ColorStateList.valueOf(if (pestana == Pestana.BUSCAR) NEGRO else APAGADO)
        val enGif = pestana == Pestana.GIF
        botonGif.isSelected = enGif
        botonGif.setTextColor(if (enGif) NEGRO else APAGADO)
        botonGif.background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            if (enGif) setColor(DORADO) else setStroke(dp(1), APAGADO)
        }
        val enFrases = pestana == Pestana.FRASES
        botonFrases.isSelected = enFrases
        botonFrases.background = fondoPestana(enFrases)
        botonFrases.imageTintList = ColorStateList.valueOf(if (enFrases) NEGRO else APAGADO)
    }

    /** Desliza la fila de dibujitos para que el grupo marcado quede a la vista. */
    private fun mostrarEnFila(boton: View) {
        val izquierda = boton.left
        val derecha = boton.right
        val visible = desplazaCategorias.scrollX
        val ancho = desplazaCategorias.width
        if (ancho == 0) return
        if (izquierda < visible + dp(8)) desplazaCategorias.smoothScrollTo((izquierda - dp(24)).coerceAtLeast(0), 0)
        else if (derecha > visible + ancho - dp(8)) desplazaCategorias.smoothScrollTo(derecha - ancho + dp(24), 0)
    }

    // --- Dibujo ---

    private fun dibujar() {
        marcarPestanas()
        val busqueda = buscando
        filaPestanas.visibility = if (busqueda) GONE else VISIBLE
        barraBusqueda.visibility = if (busqueda) VISIBLE else GONE
        resultados.visibility = if (busqueda) VISIBLE else GONE
        cuerpo.visibility = if (busqueda) GONE else VISIBLE
        inferior.visibility = if (busqueda) GONE else VISIBLE
        if (busqueda) {
            mostrarBusqueda()
            return
        }
        lista.visibility = if (pestana == Pestana.EMOJIS) VISIBLE else GONE
        desplazable.visibility = if (pestana == Pestana.FRASES || pestana == Pestana.BUSCAR) VISIBLE else GONE
        panelGifs.visibility = if (pestana == Pestana.GIF) VISIBLE else GONE
        botonTono.visibility = if (pestana == Pestana.GIF) GONE else VISIBLE
        botonAgregarGif.visibility = if (pestana == Pestana.GIF) VISIBLE else GONE
        contenido.removeAllViews()
        desplazable.scrollTo(0, 0)
        when (pestana) {
            Pestana.EMOJIS -> Unit
            Pestana.FRASES -> mostrarFrases()
            Pestana.BUSCAR -> {
                val encontrados = CatalogoEmojis.buscar(consulta)
                if (encontrados.isEmpty()) aviso(R.string.tk_emojis_sin_resultados)
                else rejilla(encontrados.map { CatalogoEmojis.conTono(it, tono) to (it.palabras.firstOrNull() ?: it.base) })
            }
            Pestana.GIF -> mostrarGifs()
        }
    }

    private fun mostrarBusqueda() {
        cajaBusqueda.text = if (consulta.isEmpty()) context.getString(R.string.tk_emojis_escribe) else "$consulta▏"
        cajaBusqueda.setTextColor(if (consulta.isEmpty()) APAGADO else BLANCO)
        resultadosFila.removeAllViews()
        val encontrados = CatalogoEmojis.buscar(consulta)
        if (encontrados.isEmpty()) {
            resultadosFila.addView(TextView(context).apply {
                setTextColor(APAGADO)
                textSize = 14f
                setPadding(dp(8), 0, dp(8), 0)
                setText(if (consulta.length < CatalogoEmojis.MIN_BUSQUEDA) R.string.tk_emojis_minimo else R.string.tk_emojis_sin_resultados)
            })
            return
        }
        for (emoji in encontrados) {
            val celda = celda()
            ponerEmoji(celda, CatalogoEmojis.conTono(emoji, tono), emoji.palabras.firstOrNull() ?: emoji.base)
            resultadosFila.addView(celda, LayoutParams(dp(48), dp(46)))
        }
    }

    /** Resultados de la búsqueda en grande (la lista principal usa el adaptador). */
    private fun rejilla(listaEmojis: List<Pair<String, String>>) {
        listaEmojis.chunked(porFila).forEach { trozo ->
            val fila = LinearLayout(context)
            trozo.forEach { (visible, descripcion) ->
                fila.addView(celda().also { ponerEmoji(it, visible, descripcion) }, LayoutParams(0, dp(48), 1f))
            }
            repeat(porFila - trozo.size) { fila.addView(View(context), LayoutParams(0, dp(48), 1f)) }
            contenido.addView(fila, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
    }

    /** Una celda de emoji: lo que escribe va en su etiqueta (tag), así se reutiliza al deslizar. */
    private fun celda() = TextView(context).apply {
        textSize = 25f
        gravity = Gravity.CENTER
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), fondo(0xFF493C29.toInt()))
            addState(intArrayOf(), null)
        }
        isClickable = true
        setOnClickListener { vista ->
            val emoji = vista.tag as? String ?: return@setOnClickListener
            pulsar()
            // El emoji tocado va al campo aunque se esté buscando (no a la caja de búsqueda).
            insertando = true
            try { ime.insertarEmoji(emoji) } finally { insertando = false }
            if (ime.recordarEmojis()) {
                val nuevos = EmojisRecientes.usar(recientes(), emoji)
                guardado.edit().putString("recientes", EmojisRecientes.guardar(nuevos)).apply()
            }
        }
    }

    private fun ponerEmoji(celda: TextView, visible: String?, descripcion: String?) {
        celda.tag = visible
        celda.text = visible.orEmpty()
        celda.contentDescription = descripcion
        celda.visibility = if (visible == null) INVISIBLE else VISIBLE
    }

    private inner class AdaptadorEmojis : BaseAdapter() {
        override fun getCount() = filas.size
        override fun getItem(posicion: Int): Any = filas[posicion]
        override fun getItemId(posicion: Int) = posicion.toLong()
        override fun getViewTypeCount() = FilaEmoji.Tipo.entries.size
        override fun getItemViewType(posicion: Int) = filas[posicion].tipo.ordinal
        override fun areAllItemsEnabled() = false
        override fun isEnabled(posicion: Int) = false

        override fun getView(posicion: Int, reusar: View?, padre: ViewGroup): View {
            val fila = filas[posicion]
            return when (fila.tipo) {
                FilaEmoji.Tipo.TITULO -> ((reusar as? TextView) ?: TextView(context).apply {
                    textSize = 13f
                    typeface = Typeface.DEFAULT_BOLD
                    letterSpacing = .02f
                    setTextColor(DORADO)
                    isAccessibilityHeading = true
                    setPadding(dp(14), dp(10), dp(14), dp(2))
                }).apply {
                    text = fila.grupo?.etiqueta ?: context.getString(R.string.tk_emojis_recientes)
                }
                FilaEmoji.Tipo.VACIO -> (reusar as? TextView) ?: TextView(context).apply {
                    setText(R.string.tk_emojis_sin_recientes)
                    setTextColor(APAGADO)
                    textSize = 14f
                    gravity = Gravity.CENTER
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                }
                FilaEmoji.Tipo.CELDAS -> {
                    val contenedor = (reusar as? LinearLayout) ?: LinearLayout(context).apply {
                        repeat(porFila) { addView(celda(), LayoutParams(0, dp(46), 1f)) }
                    }
                    for (indice in 0 until porFila) {
                        val par = fila.celdas.getOrNull(indice)
                        ponerEmoji(contenedor.getChildAt(indice) as TextView, par?.first, par?.second)
                    }
                    contenedor
                }
            }
        }
    }

    // --- Frases ---

    private fun mostrarFrases() {
        if (!frasesPermitidas) return
        val lista = frases
        if (lista == null) {
            aviso(R.string.tk_frases_cargando)
            val turno = ++turnoFrases
            almacen.consultar { leidas ->
                if (turno != turnoFrases || !abierto || pestana != Pestana.FRASES || !frasesPermitidas) return@consultar
                if (leidas == null) {
                    contenido.removeAllViews()
                    aviso(R.string.tk_frases_error)
                    return@consultar
                }
                frases = leidas
                contenido.removeAllViews()
                mostrarFrases()
            }
            return
        }
        if (lista.isEmpty()) aviso(R.string.tk_frases_vacias)
        for (frase in lista) {
            contenido.addView(Button(context).apply {
                isAllCaps = false
                textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                textSize = 15f
                setTextColor(BLANCO)
                text = ReglasFrases.rotulo(frase)
                contentDescription = context.getString(R.string.tk_frases_poner, ReglasFrases.rotulo(frase))
                background = fondo(TECLA)
                stateListAnimator = null
                setPadding(dp(14), dp(6), dp(14), dp(6))
                setOnClickListener {
                    pulsar()
                    ime.insertarFrase(frase.texto)
                }
            }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(5)
                minimumHeight = dp(48)
            })
        }
        contenido.addView(texto(context.getString(R.string.tk_frases_administrar)) { ime.abrirFrases() }.apply {
            setTextColor(DORADO)
        }, LayoutParams(LayoutParams.MATCH_PARENT, dp(48)).apply { topMargin = dp(8) })
    }

    // --- Mis GIFs: toca uno y se envía; mantenlo pulsado para quitarlo ---

    private fun mostrarGifs() {
        cancelarQuitar()
        if (!gifsPermitidos) return
        avisoGifs.setText(if (gifsCargados) R.string.tk_gifs_ayuda else R.string.tk_gifs_cargando)
        cargarGifs()
    }

    private fun cargarGifs() {
        val turno = ++turnoGifs
        miniaturas.enSegundoPlano({ almacenGifs.lista() }) { leidos ->
            if (turno != turnoGifs || !abierto || pestana != Pestana.GIF || !gifsPermitidos) return@enSegundoPlano
            gifs = leidos
            gifsCargados = true
            avisoGifs.setText(if (leidos.isEmpty()) R.string.tk_gifs_vacio else R.string.tk_gifs_ayuda)
            adaptadorGifs.notifyDataSetChanged()
        }
    }

    private fun enviarGif(gif: GifGuardado) {
        if (gifPorQuitar != null) cancelarQuitar()
        pulsar()
        val problema = ime.enviarGif(gif.nombre, gif.tipo)
        avisoGifs.setText(problema ?: R.string.tk_gifs_ayuda)
        if (problema != null) avisoGifs.setTextColor(BLANCO) else avisoGifs.setTextColor(APAGADO)
    }

    private fun preguntarQuitar(gif: GifGuardado) {
        pulsar()
        gifPorQuitar = gif.nombre
        confirmarQuitar.visibility = VISIBLE
        avisoGifs.visibility = GONE
    }

    private fun cancelarQuitar() {
        gifPorQuitar = null
        confirmarQuitar.visibility = GONE
        avisoGifs.visibility = VISIBLE
        avisoGifs.setTextColor(APAGADO)
    }

    private fun quitarGif() {
        val nombre = gifPorQuitar ?: return
        cancelarQuitar()
        val turno = ++turnoGifs
        miniaturas.enSegundoPlano({ almacenGifs.quitar(nombre); almacenGifs.lista() }) { leidos ->
            if (turno != turnoGifs || !abierto || pestana != Pestana.GIF || !gifsPermitidos) return@enSegundoPlano
            gifs = leidos
            avisoGifs.setText(if (leidos.isEmpty()) R.string.tk_gifs_vacio else R.string.tk_gifs_quitado)
            adaptadorGifs.notifyDataSetChanged()
        }
    }

    /** Olvida la lista y las miniaturas en memoria (campo sensible, modo privado o panel cerrado). */
    private fun olvidarGifs() {
        turnoGifs++
        gifs = emptyList()
        gifsCargados = false
        gifPorQuitar = null
        confirmarQuitar.visibility = GONE
        avisoGifs.visibility = VISIBLE
        miniaturas.olvidar()
        adaptadorGifs.notifyDataSetChanged()
    }

    private inner class AdaptadorGifs : BaseAdapter() {
        /** La primera casilla es «Agregar». */
        override fun getCount() = if (gifsPermitidos && gifsCargados) gifs.size + 1 else 0
        override fun getItem(posicion: Int): Any? = if (posicion == 0) null else gifs[posicion - 1]
        override fun getItemId(posicion: Int) = posicion.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(posicion: Int) = if (posicion == 0) 0 else 1

        override fun getView(posicion: Int, reusar: View?, padre: ViewGroup): View {
            val alto = dp(84)
            if (posicion == 0) {
                return (reusar as? TextView) ?: TextView(context).apply {
                    text = context.getString(R.string.tk_gifs_agregar).let { "+\n$it" }
                    setTextColor(DORADO)
                    textSize = 14f
                    gravity = Gravity.CENTER
                    layoutParams = AbsListView.LayoutParams(AbsListView.LayoutParams.MATCH_PARENT, alto)
                    background = GradientDrawable().apply {
                        cornerRadius = dp(10).toFloat()
                        setStroke(dp(1) + dp(1) / 2, DORADO, dp(5).toFloat(), dp(4).toFloat())
                    }
                    contentDescription = context.getString(R.string.tk_gifs_agregar_gif)
                    isClickable = true
                    setOnClickListener { pulsar(); ime.abrirAgregarGif() }
                }
            }
            val gif = gifs[posicion - 1]
            val casilla = (reusar as? FrameLayout) ?: FrameLayout(context).apply {
                layoutParams = AbsListView.LayoutParams(AbsListView.LayoutParams.MATCH_PARENT, alto)
                background = fondo(TECLA)
                clipToOutline = true
                addView(ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                addView(TextView(context).apply {
                    textSize = 10f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(BLANCO)
                    setPadding(dp(5), dp(1), dp(5), dp(1))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(4).toFloat()
                        setColor(0xB3000000.toInt())
                    }
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
                isClickable = true
                isLongClickable = true
            }
            val imagen = casilla.getChildAt(0) as ImageView
            val etiqueta = casilla.getChildAt(1) as TextView
            etiqueta.setText(if (gif.tipo == TipoGif.MP4) R.string.tk_gifs_etiqueta_mp4 else R.string.tk_gifs_etiqueta_gif)
            casilla.contentDescription = context.getString(
                if (gif.tipo == TipoGif.MP4) R.string.tk_gifs_video else R.string.tk_gifs_uno, posicion)
            casilla.setOnClickListener { enviarGif(gif) }
            casilla.setOnLongClickListener { preguntarQuitar(gif); true }
            imagen.tag = gif.nombre
            val enMemoria = miniaturas.enMemoria(gif.nombre)
            imagen.setImageBitmap(enMemoria)
            if (enMemoria == null) {
                val archivo = almacenGifs.ruta(gif.nombre)
                miniaturas.pedir(gif.nombre, archivo, gif.tipo, alto, vigente = { imagen.tag == gif.nombre }) { mapa ->
                    if (imagen.tag == gif.nombre) imagen.setImageBitmap(mapa)
                }
            }
            return casilla
        }
    }

    // --- Comunes ---

    private fun aviso(texto: Int) {
        contenido.addView(TextView(context).apply {
            setText(texto)
            setTextColor(APAGADO)
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(18), dp(12), dp(18))
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private fun recientes(): List<String> = EmojisRecientes.leer(guardado.getString("recientes", null))

    private fun cambiarTono() {
        tono = tono.siguiente()
        guardado.edit().putString("tono", tono.name).apply()
        mostrarTono()
        if (!abierto) return
        // La lista conserva su lugar: solo cambian los emojis que admiten tono (las filas no se mueven).
        filas = ListaEmojis.filas(recientesAbiertos, porFila, tono)
        adaptador.notifyDataSetChanged()
        if (pestana == Pestana.BUSCAR) dibujar()
    }

    private fun mostrarTono() {
        val mano = CatalogoEmojis.todos.first { it.base == "👋" }
        botonTono.text = context.getString(R.string.tk_emojis_tono, CatalogoEmojis.conTono(mano, tono))
        botonTono.contentDescription = context.getString(R.string.tk_emojis_tono_descripcion, tono.etiqueta)
    }

    private fun icono(recurso: Int, descripcion: Int, accion: () -> Unit) = ImageView(context).apply {
        setImageResource(recurso)
        scaleType = ImageView.ScaleType.CENTER
        imageTintList = ColorStateList.valueOf(APAGADO)
        contentDescription = context.getString(descripcion)
        isClickable = true
        isFocusable = true
        setOnClickListener {
            pulsar()
            accion()
        }
    }

    private fun texto(rotulo: String, accion: () -> Unit) = Button(context).apply {
        text = rotulo
        isAllCaps = false
        maxLines = 1
        textSize = 14f
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        setTextColor(BLANCO)
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = 0
        setPadding(dp(8), 0, dp(8), 0)
        stateListAnimator = null
        background = fondo(TECLA)
        setOnClickListener {
            pulsar()
            accion()
        }
    }

    private fun fondo(color: Int) = GradientDrawable().apply {
        cornerRadius = dp(6).toFloat()
        setColor(color)
    }

    private fun fondoPestana(activa: Boolean) = GradientDrawable().apply {
        cornerRadius = dp(12).toFloat()
        setColor(if (activa) DORADO else 0)
    }

    private fun dp(valor: Int) = (valor * densidad + .5f).toInt()

    private companion object {
        const val TECLA = 0xFF302B27.toInt()
        const val APAGADO = 0xFFB9AE9F.toInt()
    }
}
