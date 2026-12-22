package com.titanskeyboard.keyboard

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import kotlin.math.roundToInt

class MemoriaActivity : Activity() {
    private val memoria by lazy { MemoriaEscritura.de(this) }
    private val tipos by lazy { resources.getStringArray(R.array.tk_memoria_tipos) }
    private val idiomas by lazy { resources.getStringArray(R.array.tk_memoria_idiomas) }
    private val codigos = listOf("es", "en", "ambos")
    private lateinit var marco: FrameLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CapturasPantalla.aplicar(window, this)
        window.setDecorFitsSystemWindows(false)
        marco = FrameLayout(this).apply {
            setBackgroundColor(NEGRO)
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
            setOnApplyWindowInsetsListener { vista, insets ->
                val area = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                vista.setPadding(area.left, area.top, area.right, area.bottom)
                insets
            }
        }
        setContentView(marco)
        actualizar()
    }

    private var dialogoAbierto: AlertDialog? = null

    override fun onResume() {
        super.onResume()
        CapturasPantalla.aplicar(window, this)
        dialogoAbierto?.let { CapturasPantalla.aplicar(it.window, this) }
    }

    private fun actualizar() {
        memoria.consultar { datos ->
            if (isDestroyed || isFinishing) return@consultar
            val lista = ListView(this).apply {
                divider = null
                isSaveEnabled = false
                setItemsCanFocus(true)
                setPadding(dp(20), 0, dp(20), dp(16))
                clipToPadding = false
            }
            val cabecera = columna()
            cabecera.addView(titulo(getString(R.string.tk_memoria_titulo), 27f))
            if (datos == null) {
                cabecera.addView(detalle(R.string.tk_memoria_error_lectura))
                cabecera.addView(boton(R.string.tk_memoria_reintentar) { actualizar() })
                lista.addHeaderView(cabecera, null, false)
                lista.adapter = ArrayAdapter<String>(this, android.R.layout.simple_list_item_1)
            } else {
                montar(cabecera, lista, datos)
            }
            val pie = columna()
            pie.addView(boton(R.string.tk_memoria_vaciar) { confirmarBorrado(null) })
            lista.addFooterView(pie, null, false)
            val ancho = if (resources.configuration.screenWidthDp > 584) dp(560) else -1
            marco.removeAllViews()
            marco.addView(lista, FrameLayout.LayoutParams(ancho, -1, Gravity.CENTER_HORIZONTAL))
        }
    }

    private fun montar(cabecera: LinearLayout, lista: ListView, datos: DiccionarioEscritura) {
        cabecera.addView(detalle(R.string.tk_memoria_detalle))
        fun casilla(
            etiqueta: Int,
            marcada: Boolean,
            habilitada: Boolean = true,
            cambiar: (DiccionarioEscritura, Boolean) -> DiccionarioEscritura,
        ) {
            cabecera.addView(CheckBox(this).apply {
                setText(etiqueta)
                setTextColor(BLANCO)
                buttonTintList = ColorStateList.valueOf(DORADO)
                textSize = 16f
                minHeight = dp(48)
                isChecked = marcada
                isEnabled = habilitada
                alpha = if (habilitada) 1f else .55f
                setOnCheckedChangeListener { _, valor ->
                    isEnabled = false
                    memoria.actualizar({ cambiar(it, valor) }, ::resultado)
                }
            })
        }
        casilla(R.string.tk_memoria_sugerir, datos.sugerir) { d, activar -> d.copy(sugerir = activar) }
        casilla(R.string.tk_memoria_usar, datos.personalizar) { d, activar -> d.copy(personalizar = activar) }
        casilla(R.string.tk_memoria_aprender, datos.aprender, datos.personalizar && datos.sugerir) { d, activar ->
            d.copy(aprender = activar)
        }
        casilla(R.string.tk_memoria_corregir, datos.corregir, datos.personalizar) { d, activar ->
            d.copy(corregir = activar)
        }
        // 1.4.0 · «Aprender de mis correcciones del dictado» (apagado de fábrica; al encender, «¿Seguro?»).
        casillaAprenderCorrecciones(cabecera, datos)
        seccionAprendido(cabecera, datos)
        seccionFabrica(cabecera, datos)
        cabecera.addView(detalle(R.string.tk_memoria_reglas))
        cabecera.addView(detalle(R.string.tk_memoria_nombres))
        cabecera.addView(titulo(getString(R.string.tk_memoria_cantidad, datos.entradas.size, DiccionarioEscritura.LIMITE), 19f))
        if (datos.entradas.size < DiccionarioEscritura.LIMITE) {
            cabecera.addView(boton(R.string.tk_memoria_agregar, true) { editar(null) })
        }
        // 1.4.0: lo aprendido tiene su propia lista plegada arriba.
        val entradas = datos.entradas.filterNot { it.aprendida }.sortedWith(compareByDescending<EntradaEscritura> { it.usos }.thenBy { it.texto.lowercase() })
        val filas = object : ArrayAdapter<EntradaEscritura>(this, android.R.layout.simple_list_item_1, entradas.toMutableList()) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val fila = convertView as? TextView ?: TextView(context).apply {
                    minHeight = dp(60)
                    textSize = 16f
                    setTextColor(BLANCO)
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(4), dp(10), dp(4), dp(10))
                }
                val entrada = checkNotNull(getItem(position))
                val etiqueta = if (entrada.origen.isEmpty()) entrada.texto
                    else getString(R.string.tk_memoria_par, entrada.origen, entrada.texto)
                val tipo = tipos[entrada.clase.ordinal]
                val idioma = idiomas[codigos.indexOf(entrada.idioma)]
                val ficha = getString(R.string.tk_memoria_ficha, etiqueta, tipo, idioma)
                fila.text = if (entrada.usos == 0) ficha else getString(R.string.tk_memoria_frecuencia, ficha, entrada.usos)
                return fila
            }
        }
        if (entradas.isEmpty()) cabecera.addView(detalle(R.string.tk_memoria_vacia))
        if (entradas.size > 5) {
            val buscar = campo(R.string.tk_memoria_buscar, 64)
            buscar.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun afterTextChanged(s: Editable?) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    val consulta = s?.toString()?.trim().orEmpty()
                    filas.setNotifyOnChange(false)
                    filas.clear()
                    filas.addAll(entradas.filter { it.texto.contains(consulta, true) || it.origen.contains(consulta, true) })
                    filas.notifyDataSetChanged()
                }
            })
            cabecera.addView(buscar)
        }
        lista.addHeaderView(cabecera, null, false)
        lista.adapter = filas
        lista.setOnItemClickListener { _, _, posicion, _ ->
            (lista.getItemAtPosition(posicion) as? EntradaEscritura)?.let(::editar)
        }
    }

    private fun editar(anterior: EntradaEscritura?) {
        val panel = columna().apply { setPadding(dp(20), dp(8), dp(20), dp(16)) }
        val clase = selector(tipos, R.string.tk_memoria_tipo, anterior?.clase?.ordinal ?: 0)
        val idioma = selector(idiomas, R.string.tk_memoria_idioma, codigos.indexOf(anterior?.idioma ?: "ambos"))
        val origen = campo(R.string.tk_memoria_original, 32).apply { setText(anterior?.origen.orEmpty()) }
        val texto = campo(R.string.tk_memoria_palabra, 64).apply { setText(anterior?.texto.orEmpty()) }
        val aviso = detalle(R.string.tk_memoria_formato).apply {
            visibility = View.GONE
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        fun aplicarClase(posicion: Int) {
            val par = posicion == ClaseEntrada.CORRECCION.ordinal
            origen.visibility = if (par) View.VISIBLE else View.GONE
            texto.setHint(if (par) R.string.tk_memoria_sustitucion else R.string.tk_memoria_palabra)
        }
        aplicarClase(clase.selectedItemPosition)
        clase.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>, view: View?, position: Int, id: Long) = aplicarClase(position)
            override fun onNothingSelected(parent: AdapterView<*>) = Unit
        }
        listOf(clase, idioma, origen, texto, aviso).forEach { panel.addView(it) }
        val dialogo = AlertDialog.Builder(this)
            .setTitle(if (anterior == null) R.string.tk_memoria_agregar else R.string.tk_memoria_editar)
            .setView(ScrollView(this).apply { addView(panel) })
            .setPositiveButton(R.string.tk_memoria_guardar, null)
            .setNegativeButton(android.R.string.cancel, null)
            .apply {
                if (anterior != null) setNeutralButton(R.string.tk_memoria_eliminar) { _, _ -> confirmarBorrado(anterior) }
            }
            .create()
        CapturasPantalla.aplicar(dialogo.window, this)
        dialogo.show()
        val guardar = dialogo.getButton(AlertDialog.BUTTON_POSITIVE)
        dialogoAbierto = dialogo
        dialogo.setOnDismissListener { if (dialogoAbierto === dialogo) dialogoAbierto = null }
        guardar.setOnClickListener {
            val tipo = ClaseEntrada.entries[clase.selectedItemPosition]
            val nueva = EntradaEscritura(
                tipo, codigos[idioma.selectedItemPosition], texto.text.toString().trim(),
                if (tipo == ClaseEntrada.CORRECCION) DiccionarioEscritura.normalizarOrigen(origen.text.toString()) else "",
                anterior?.usos ?: 0,
            )
            if (!nueva.valida()) {
                aviso.setText(R.string.tk_memoria_formato)
                aviso.visibility = View.VISIBLE
                return@setOnClickListener
            }
            val riesgo = if (tipo == ClaseEntrada.CORRECCION) DiccionarioEscritura.riesgoOrigen(nueva.origen)
                else DiccionarioEscritura.RiesgoOrigen.NINGUNO
            if (riesgo == DiccionarioEscritura.RiesgoOrigen.PROHIBIDO) {
                aviso.text = getString(R.string.tk_memoria_origen_prohibido, nueva.origen)
                aviso.visibility = View.VISIBLE
                return@setOnClickListener
            }
            if (riesgo == DiccionarioEscritura.RiesgoOrigen.COMUN) {
                confirmarComun(nueva.origen) { guardarEntrada(dialogo, guardar, aviso, anterior, nueva) }
                return@setOnClickListener
            }
            guardarEntrada(dialogo, guardar, aviso, anterior, nueva)
        }
    }

    // ---------- 1.4.0 · Términos de fábrica y lo aprendido de las correcciones ----------

    /** Secciones abiertas (se recuerdan mientras la pantalla está abierta). */
    private val abiertas = mutableSetOf<String>()

    private fun casillaAprenderCorrecciones(cabecera: LinearLayout, datos: DiccionarioEscritura) {
        val habilitada = datos.personalizar && datos.sugerir && datos.aprender
        cabecera.addView(CheckBox(this).apply {
            setText(R.string.tk_memapr_interruptor)
            setTextColor(BLANCO)
            buttonTintList = ColorStateList.valueOf(DORADO)
            textSize = 16f
            minHeight = dp(48)
            isChecked = datos.aprenderCorrecciones
            isEnabled = habilitada
            alpha = if (habilitada) 1f else .55f
            setOnCheckedChangeListener { casilla, valor ->
                if (!valor) {
                    isEnabled = false
                    memoria.actualizar({ it.copy(aprenderCorrecciones = false) }, ::resultado)
                    return@setOnCheckedChangeListener
                }
                // Encender pide un sí claro: solo en el teléfono, nunca sale, sin contraseñas, se ve y se borra todo.
                val dialogo = AlertDialog.Builder(this@MemoriaActivity)
                    .setTitle(R.string.tk_memapr_seguro_titulo)
                    .setMessage(R.string.tk_memapr_seguro)
                    .setNegativeButton(android.R.string.cancel) { _, _ -> casilla.isChecked = false }
                    .setPositiveButton(R.string.tk_memapr_encender) { _, _ ->
                        isEnabled = false
                        memoria.actualizar({ it.copy(aprenderCorrecciones = true) }, ::resultado)
                    }
                    .setOnCancelListener { casilla.isChecked = false }
                    .create()
                CapturasPantalla.aplicar(dialogo.window, this@MemoriaActivity)
                dialogo.show()
            }
        })
    }

    /** Una sección plegada: encabezado con su flecha y un «?» pequeño; el contenido empieza cerrado. */
    private fun seccion(cabecera: LinearLayout, clave: String, nombre: String, ayuda: Int): LinearLayout {
        val contenido = columna().apply { visibility = if (clave in abiertas) View.VISIBLE else View.GONE }
        val fila = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val encabezado = Button(this).apply {
            isAllCaps = false
            textSize = 17f
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setTextColor(DORADO)
            typeface = Typeface.DEFAULT_BOLD
            background = null
            minHeight = dp(48)
            fun pintar() {
                text = getString(if (contenido.visibility == View.VISIBLE) R.string.tk_mem_seccion_abierta else R.string.tk_mem_seccion_cerrada, nombre)
            }
            pintar()
            contentDescription = getString(R.string.tk_mem_abrir_desc, nombre)
            setOnClickListener {
                val abrir = contenido.visibility != View.VISIBLE
                contenido.visibility = if (abrir) View.VISIBLE else View.GONE
                if (abrir) abiertas += clave else abiertas -= clave
                pintar()
            }
        }
        val signo = Button(this).apply {
            setText(R.string.tk_mem_ayuda_boton)
            contentDescription = getString(R.string.tk_mem_ayuda_desc)
            isAllCaps = false
            setTextColor(DORADO)
            background = null
            minWidth = dp(48)
            minimumWidth = dp(48)
            minHeight = dp(48)
            setOnClickListener {
                val d = AlertDialog.Builder(this@MemoriaActivity).setTitle(nombre).setMessage(ayuda)
                    .setPositiveButton(android.R.string.ok, null).create()
                CapturasPantalla.aplicar(d.window, this@MemoriaActivity)
                d.show()
            }
        }
        fila.addView(encabezado, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        fila.addView(signo)
        cabecera.addView(fila)
        cabecera.addView(contenido)
        return contenido
    }

    private fun texto(valor: String) = TextView(this).apply {
        text = valor
        textSize = 15f
        setTextColor(BLANCO)
        gravity = Gravity.CENTER_VERTICAL
        minHeight = dp(48)
    }

    /** Una fila «texto … [botón]». */
    private fun filaConBoton(etiqueta: String, nombreBoton: Int, accion: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(texto(etiqueta), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(boton(nombreBoton) { accion() })
    }

    private fun preguntar(mensaje: String, si: Int, accion: () -> Unit) {
        val d = AlertDialog.Builder(this).setMessage(mensaje)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(si) { _, _ -> accion() }
            .create()
        CapturasPantalla.aplicar(d.window, this)
        d.show()
    }

    private fun seccionAprendido(cabecera: LinearLayout, datos: DiccionarioEscritura) {
        val aprendidas = datos.aprendidas
        if (!datos.aprenderCorrecciones && aprendidas.isEmpty() && datos.candidatas.isEmpty()) return
        val nombre = getString(R.string.tk_memapr_titulo) + " (" + aprendidas.size + ")"
        val contenido = seccion(cabecera, "aprendido", nombre, R.string.tk_memapr_ayuda)
        if (aprendidas.isEmpty()) contenido.addView(texto(getString(R.string.tk_memapr_vacio)))
        for (entrada in aprendidas.sortedByDescending { it.usos }) {
            val par = getString(R.string.tk_memoria_par, entrada.origen, entrada.texto)
            contenido.addView(filaConBoton(resources.getQuantityString(R.plurals.tk_memapr_usos, entrada.usos, par, entrada.usos), R.string.tk_memapr_olvidar) {
                memoria.actualizar({ d -> d.entradas.firstOrNull { it.aprendida && it.clase == entrada.clase && it.idioma == entrada.idioma && it.origen == entrada.origen && it.texto == entrada.texto }?.let { d.olvidar(it) } ?: d }, ::resultado)
            })
        }
        if (datos.candidatas.isNotEmpty()) contenido.addView(texto(resources.getQuantityString(R.plurals.tk_memapr_esperando, datos.candidatas.size, datos.candidatas.size)))
        if (aprendidas.isNotEmpty() || datos.candidatas.isNotEmpty()) {
            contenido.addView(boton(R.string.tk_memapr_olvidar_todo) {
                preguntar(getString(R.string.tk_memapr_olvidar_todo_aviso), R.string.tk_memapr_olvidar) {
                    memoria.actualizar({ it.olvidarTodo() }, ::resultado)
                }
            })
        }
    }

    private fun seccionFabrica(cabecera: LinearLayout, datos: DiccionarioEscritura) {
        if (datos.fabrica.isEmpty()) return
        val titulo = TerminosDeFabrica.titulo.takeIf { it != 0 }?.let { getString(it) } ?: getString(R.string.tk_memfab_titulo)
        val vigentes = datos.fabricaVigente
        val contenido = seccion(cabecera, "fabrica", "$titulo (${vigentes.size})", R.string.tk_memfab_ayuda)
        contenido.addView(CheckBox(this).apply {
            setText(R.string.tk_memfab_interruptor)
            setTextColor(BLANCO)
            buttonTintList = ColorStateList.valueOf(DORADO)
            textSize = 16f
            minHeight = dp(48)
            isChecked = datos.fabricaActiva
            setOnCheckedChangeListener { _, valor ->
                isEnabled = false
                memoria.actualizar({ it.copy(fabricaActiva = valor) }, ::resultado)
            }
        })
        if (!datos.fabricaActiva) return
        for (entrada in vigentes) {
            val etiqueta = if (entrada.origen.isEmpty()) entrada.texto else getString(R.string.tk_memoria_par, entrada.origen, entrada.texto)
            contenido.addView(filaConBoton(etiqueta, R.string.tk_memfab_quitar) {
                preguntar(getString(R.string.tk_memfab_quitar_aviso, etiqueta), R.string.tk_memfab_quitar) {
                    memoria.actualizar({ d -> if (entrada in d.fabrica) d.quitarFabrica(entrada) else d }, ::resultado)
                }
            })
        }
    }

    /** v0.2.2 (I-2): una corrección de palabras comunes cambiaría muchos dictados; se pide un sí claro. */
    private fun confirmarComun(origen: String, seguir: () -> Unit) {
        val pregunta = AlertDialog.Builder(this)
            .setMessage(getString(R.string.tk_memoria_origen_comun, origen))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.tk_memoria_guardar_igual) { _, _ -> seguir() }
            .create()
        CapturasPantalla.aplicar(pregunta.window, this)
        pregunta.show()
    }

    private fun guardarEntrada(
        dialogo: AlertDialog, guardar: Button, aviso: TextView, anterior: EntradaEscritura?, nueva: EntradaEscritura,
    ) {
        val tipo = nueva.clase
        guardar.isEnabled = false
        memoria.actualizar({ it.guardar(anterior, nueva) }) { estado ->
            if (isDestroyed || isFinishing) return@actualizar
            if (estado == MemoriaEscritura.Resultado.GUARDADO) {
                dialogo.dismiss()
                if (tipo == ClaseEntrada.CORRECCION && !memoria.correccionesActivas) {
                    Toast.makeText(this, R.string.tk_memoria_corregir_apagado, Toast.LENGTH_LONG).show()
                }
                actualizar()
            } else {
                guardar.isEnabled = true
                aviso.setText(error(estado))
                aviso.visibility = View.VISIBLE
            }
        }
    }

    private fun confirmarBorrado(entrada: EntradaEscritura?) {
        val pregunta = if (entrada == null) getString(R.string.tk_memoria_aviso_borrar)
            else getString(R.string.tk_memoria_aviso_entrada, entrada.texto)
        val confirmar = AlertDialog.Builder(this)
            .setMessage(pregunta)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.tk_memoria_eliminar) { _, _ ->
                if (entrada == null) memoria.borrarTodo(::resultado)
                else memoria.actualizar({ it.quitar(entrada) }, ::resultado)
            }.create()
        CapturasPantalla.aplicar(confirmar.window, this)
        confirmar.show()
    }

    private fun error(estado: MemoriaEscritura.Resultado) =
        if (estado == MemoriaEscritura.Resultado.INVALIDO) R.string.tk_memoria_invalida else R.string.tk_memoria_error

    private fun resultado(estado: MemoriaEscritura.Resultado) {
        if (isDestroyed || isFinishing) return
        if (estado != MemoriaEscritura.Resultado.GUARDADO) Toast.makeText(this, error(estado), Toast.LENGTH_LONG).show()
        actualizar()
    }

    private fun columna() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, dp(12))
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
    }

    private fun campo(etiqueta: Int, tope: Int) = EditText(this).apply {
        setHint(etiqueta)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or EditorInfo.IME_ACTION_DONE
        isSaveEnabled = false
        filters = arrayOf(InputFilter.LengthFilter(tope))
        minHeight = dp(52)
        setTextColor(BLANCO)
        setHintTextColor(0xFFD2C7BA.toInt())
        backgroundTintList = ColorStateList.valueOf(DORADO)
    }

    private fun selector(opciones: Array<String>, etiqueta: Int, indice: Int) = Spinner(this).apply {
        adapter = ArrayAdapter(this@MemoriaActivity, android.R.layout.simple_spinner_dropdown_item, opciones)
        prompt = getString(etiqueta)
        contentDescription = prompt
        minimumHeight = dp(52)
        setSelection(indice)
    }

    private fun titulo(valor: String, tamano: Float) = TextView(this).apply {
        text = valor
        textSize = tamano
        typeface = Typeface.DEFAULT_BOLD
        isAccessibilityHeading = true
        setTextColor(DORADO)
        setPadding(0, dp(15), 0, dp(8))
    }

    private fun detalle(etiqueta: Int) = TextView(this).apply {
        setText(etiqueta)
        textSize = 15f
        setTextColor(0xFFE0D5C9.toInt())
        setPadding(0, dp(6), 0, dp(12))
    }

    private fun boton(etiqueta: Int, principal: Boolean = false, accion: () -> Unit) = Button(this).apply {
        setText(etiqueta)
        isAllCaps = false
        minHeight = dp(52)
        setTextColor(if (principal) NEGRO else BLANCO)
        val forma = GradientDrawable().apply {
            setColor(if (principal) DORADO else 0xFF302B27.toInt())
            cornerRadius = dp(13).toFloat()
        }
        background = RippleDrawable(ColorStateList.valueOf(0x447F6846), forma, null)
        setOnClickListener { accion() }
    }

    private fun dp(n: Int) = (resources.displayMetrics.density * n).roundToInt()
}
