package com.titanskeyboard.keyboard.guia

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.titanskeyboard.keyboard.BLANCO
import com.titanskeyboard.keyboard.DORADO
import com.titanskeyboard.keyboard.NEGRO
import com.titanskeyboard.keyboard.R

/**
 * 0.2.12 · Guía de pantalla: la «pantallita» del teclado (estilo PanelRevision). Muestra en qué va la guía (con
 * «Continúa» y «Parar»), el aviso de la primera vez y, cuando hay un texto (un borrador de la IA, lo que dice la
 * pantalla o su traducción), «Copiar» e «Insertar»: la persona decide. Nada se escribe solo.
 *
 * [insertar] escribe en el campo con las mismas reglas de la Revisión (devuelve falso si no se pudo).
 */
@SuppressLint("ViewConstructor", "SetTextI18n")
internal class PanelCopiar(
    contexto: Context,
    private val insertar: (String) -> Boolean,
) : LinearLayout(contexto) {
    private val control by lazy { ControlGuia.de(context) }
    private val ajustes by lazy { AjustesGuia(context) }

    /** Lo que se hará al aceptar el aviso de la primera vez. */
    private var trasAviso: (() -> Unit)? = null

    private val mensaje = TextView(contexto).apply {
        setTextColor(DORADO)
        textSize = 14f
        maxLines = 4
        setPadding(dp(8), dp(4), dp(8), dp(2))
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val contenido = TextView(contexto).apply {
        setTextColor(BLANCO)
        textSize = 15f
        setTextIsSelectable(false)
        setBackgroundColor(0xFF27231D.toInt())
        setPadding(dp(8), dp(4), dp(8), dp(4))
    }
    private val area = ScrollView(contexto).apply { addView(contenido) }
    private val botones = LinearLayout(contexto).apply { gravity = Gravity.CENTER_VERTICAL }
    private val fila = HorizontalScrollView(contexto).apply { addView(botones) }

    private val continuar = boton(R.string.tkg_continuar, principal = true) { control.continuar() }
    private val parar = boton(R.string.tkg_parar) { control.parar() }
    private val copiar = boton(R.string.tkg_copiar, principal = true) { copiarTexto() }
    private val insertarBoton = boton(R.string.tkg_insertar) { insertarTexto() }
    private val entendido = boton(R.string.tkg_entendido, principal = true) { aceptarAviso() }
    private val cerrar = boton(R.string.tkg_cerrar) { cerrarTodo() }

    private val oyente: (ControlGuia.Vista) -> Unit = { mostrar(it) }

    val activo get() = visibility == VISIBLE

    init {
        visibility = GONE
        orientation = VERTICAL
        setBackgroundColor(NEGRO)
        addView(mensaje)
        addView(area, LayoutParams(LayoutParams.MATCH_PARENT, dp(if (resources.configuration.screenHeightDp < 500) 56 else 120)))
        addView(fila, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // Solo se engancha si la guía ya existe (nadie la crea por abrir el teclado).
        ControlGuia.siExiste()?.observar(oyente)
    }

    override fun onDetachedFromWindow() {
        ControlGuia.siExiste()?.dejarDeObservar(oyente)
        super.onDetachedFromWindow()
    }

    /** Desde el menú del teclado: «Guíame» (con la meta ya dictada por la persona). */
    fun conAviso(accion: () -> Unit) {
        if (ajustes.avisoGuiaVisto) {
            accion()
            return
        }
        trasAviso = accion
        control.observar(oyente) // por si es la primera vez que existe
        mensaje.text = s(R.string.tkg_aviso_primera_vez)
        area.visibility = GONE
        mostrarBotones(entendido, cerrar)
        visibility = VISIBLE
    }

    /** Engancharse a la guía al usarla por primera vez en este teclado. */
    fun enganchar() {
        control.dejarDeObservar(oyente)
        control.observar(oyente)
    }

    private fun aceptarAviso() {
        ajustes.avisoGuiaVisto = true
        val accion = trasAviso
        trasAviso = null
        visibility = GONE
        accion?.invoke()
    }

    private fun mostrar(v: ControlGuia.Vista) {
        if (trasAviso != null) return // el aviso de la primera vez manda hasta que se acepte o se cierre
        val estado = v.estado
        val texto = v.texto
        if (estado == null && texto == null && v.aviso == null) {
            visibility = GONE
            return
        }
        val linea = StringBuilder()
        if (estado != null) {
            linea.append(s(R.string.tkg_guia))
            if (estado.paso > 0) linea.append(" · ").append(s(R.string.tkg_paso, estado.paso))
            estado.proveedor?.let { linea.append(" · ").append(s(R.string.tkg_con, it)) }
            linea.append('\n').append(estado.mensaje)
        }
        v.aviso?.let {
            if (linea.isNotEmpty()) linea.append('\n')
            linea.append(it)
        }
        mensaje.text = linea.toString()
        contenido.text = texto.orEmpty()
        area.visibility = if (texto.isNullOrBlank()) GONE else VISIBLE
        val lista = ArrayList<Button>()
        if (!texto.isNullOrBlank()) {
            lista += copiar
            lista += insertarBoton
        }
        if (control.bucle.activa) {
            lista += continuar
            lista += parar
        }
        lista += cerrar
        mostrarBotones(*lista.toTypedArray())
        visibility = VISIBLE
    }

    private fun copiarTexto() {
        val texto = control.texto ?: return
        val portapapeles = context.getSystemService(ClipboardManager::class.java) ?: return
        try {
            portapapeles.setPrimaryClip(ClipData.newPlainText("Titans", texto))
            mensaje.text = s(R.string.tkg_copiado)
        } catch (_: RuntimeException) {
            mensaje.text = s(R.string.tkg_no_copiado)
        }
    }

    private fun insertarTexto() {
        val texto = control.texto ?: return
        if (insertar(texto)) control.cerrarPanel() else mensaje.text = s(R.string.tkg_no_insertado)
    }

    private fun cerrarTodo() {
        if (trasAviso != null) {
            trasAviso = null
            visibility = GONE
            mostrar(control.vista())
            return
        }
        control.cerrarPanel()
    }

    private fun mostrarBotones(vararg lista: Button) {
        botones.removeAllViews()
        lista.forEach { botones.addView(it, LayoutParams(LayoutParams.WRAP_CONTENT, dp(44)).apply { marginEnd = dp(6) }) }
    }

    private fun boton(texto: Int, principal: Boolean = false, accion: () -> Unit) = Button(context).apply {
        text = context.getString(texto)
        isAllCaps = false
        textSize = 15f
        setTextColor(if (principal) NEGRO else BLANCO)
        if (principal) typeface = Typeface.DEFAULT_BOLD
        background = GradientDrawable().apply {
            setColor(if (principal) DORADO else 0xFF27231D.toInt())
            cornerRadius = dp(8).toFloat()
        }
        minWidth = dp(88)
        minimumWidth = dp(88)
        setPadding(dp(14), 0, dp(14), 0)
        setOnClickListener { accion() }
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun s(id: Int, vararg datos: Any): String = context.getString(id, *datos)
}
