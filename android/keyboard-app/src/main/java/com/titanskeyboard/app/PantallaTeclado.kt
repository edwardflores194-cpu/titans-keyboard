package com.titanskeyboard.app

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.math.roundToInt

abstract class PantallaTeclado : Activity() {
    private val fondo get() = getColor(R.color.tka_fondo)
    private val dorado get() = getColor(R.color.tka_dorado)
    protected val gestorTeclados: InputMethodManager get() = getSystemService(InputMethodManager::class.java)

    protected fun montar(titulo: Int, mostrarMarca: Boolean = false): LinearLayout {
        window.setDecorFitsSystemWindows(false)
        val base = FrameLayout(this).apply {
            setBackgroundColor(fondo)
            setOnApplyWindowInsetsListener { vista, insets ->
                val area = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                val teclado = insets.getInsets(WindowInsets.Type.ime()).bottom
                vista.setPadding(area.left, area.top, area.right, maxOf(area.bottom, teclado))
                insets
            }
        }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val ancho = if (resources.configuration.screenWidthDp > 584) dp(560) else FrameLayout.LayoutParams.MATCH_PARENT
        base.addView(scroll, FrameLayout.LayoutParams(ancho, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        val columna = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(28), dp(24), dp(20))
        }
        scroll.addView(columna)
        if (mostrarMarca) {
            val marca = ImageView(this).apply {
                setImageResource(R.mipmap.tk_launcher)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            columna.addView(marca, LinearLayout.LayoutParams(dp(62), dp(62)).apply { bottomMargin = dp(14) })
        }
        columna.addView(texto(getString(titulo), 30f, getColor(R.color.tka_texto), titulo = true))
        setContentView(base)
        return columna
    }

    protected fun texto(
        valor: CharSequence, tamano: Float = 15f,
        color: Int = getColor(R.color.tka_secundario), titulo: Boolean = false,
    ): TextView = TextView(this).apply {
        text = valor
        textSize = tamano
        setTextColor(color)
        if (titulo) {
            typeface = Typeface.DEFAULT_BOLD
            isAccessibilityHeading = true
        }
        setLineSpacing(dp(2).toFloat(), 1f)
    }

    // ---------------------------------------------------------------------------------------------
    // 1.2.0 · Ajustes plegados: secciones cerradas de fábrica y las
    // explicaciones detrás de un «?» pequeño. Nada se borra: solo cambia dónde se ve.
    // ---------------------------------------------------------------------------------------------

    private val plegado = EstadoPlegado()
    private val clavesPlegado = ClavesPlegado()
    private val secciones = HashMap<LinearLayout, Seccion>()
    private val ayudas = HashMap<View, Ayuda>()
    private val silenciosos = HashSet<CheckBox>()
    private var dialogoAbierto: AlertDialog? = null
    private var cerrando = false

    private class Seccion(
        val clave: String,
        val grupo: LinearLayout,
        val cabecera: LinearLayout,
        val titulo: TextView,
        val flecha: ImageView,
        val resumen: TextView,
        val cuerpo: LinearLayout,
    )

    /** Un «?» con su texto escondido debajo. [textos] junta varias descripciones de la misma opción. */
    private class Ayuda(val clave: String, val boton: View, val texto: TextView, val textos: MutableList<CharSequence>)

    override fun onCreate(savedInstanceState: Bundle?) {
        plegado.restaurar(savedInstanceState?.getStringArrayList(ESTADO_PLEGADO))
        super.onCreate(savedInstanceState)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(ESTADO_PLEGADO, plegado.guardar())
    }

    override fun onDestroy() {
        // Una ventana «¿Seguro?» abierta al girar o plegar se cierra sin activar nada (la casilla ya está apagada).
        cerrando = true
        dialogoAbierto?.dismiss()
        dialogoAbierto = null
        super.onDestroy()
    }

    /**
     * Antes era un párrafo fijo. Ahora pone un «?» discreto junto a lo que explica y el texto se despliega debajo
     * al tocarlo. A qué se pega: si la sección aún está vacía, al título de la sección; si no, a lo último que se
     * agregó (la opción que va justo antes). Si esa opción ya tiene «?», el texto se suma al mismo.
     */
    protected fun LinearLayout.descripcion(recurso: Int) = descripcion(getString(recurso))

    protected fun LinearLayout.descripcion(valor: CharSequence) {
        val seccion = secciones[this]
        when {
            seccion != null && childCount == 0 -> ayudaEnCabecera(seccion, valor)
            childCount == 0 -> textoFijo(valor)
            else -> {
                val ultimo = getChildAt(childCount - 1)
                val deSeccion = secciones.values.firstOrNull { it.grupo === ultimo }
                if (deSeccion != null) ayudaEnCabecera(deSeccion, valor) else ayudaEn(this, ultimo, valor)
            }
        }
    }

    /** El párrafo fijo de siempre: solo para avisos que deben leerse sin tocar nada (p. ej. el del Modo abierto). */
    protected fun LinearLayout.textoFijo(recurso: Int, tamano: Float = 15f) = textoFijo(getString(recurso), tamano)

    protected fun LinearLayout.textoFijo(valor: CharSequence, tamano: Float = 15f) {
        addView(texto(valor, tamano).apply { setPadding(0, dp(6), 0, dp(8)) })
    }

    /** Una línea pequeña de estado (13 sp, color secundario). */
    protected fun estadoCorto(valor: CharSequence = ""): TextView =
        texto(valor, 13f).apply { setPadding(0, dp(2), 0, dp(6)) }

    protected fun LinearLayout.seccion(titulo: Int): LinearLayout =
        seccion(getString(titulo), "r:" + resources.getResourceEntryName(titulo))

    /**
     * Un panel plegable: la fila muestra el título y una flecha; tocarla abre o cierra. De fábrica, cerrado.
     * Devuelve el cuerpo: lo que se agregue ahí se pliega con la sección.
     */
    protected fun LinearLayout.seccion(titulo: CharSequence, clave: String): LinearLayout {
        val contexto = this@PantallaTeclado
        val unica = clavesPlegado.unica(clave)
        val grupo = LinearLayout(contexto).apply {
            orientation = LinearLayout.VERTICAL
            background = forma(getColor(R.color.tka_panel), getColor(R.color.tka_borde))
            setPadding(dp(16), dp(2), dp(6), dp(2))
        }
        val nombre = texto(titulo, 17f, dorado).apply {
            typeface = Typeface.DEFAULT_BOLD
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val flecha = ImageView(contexto).apply {
            setImageDrawable(Flecha(dorado, dp(2).toFloat()))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setPadding(dp(13), dp(13), dp(13), dp(13))
        }
        val cabecera = LinearLayout(contexto).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(52)
            isAccessibilityHeading = true
            contentDescription = titulo
            addView(nombre, LinearLayout.LayoutParams(0, -2, 1f).apply { topMargin = dp(8); bottomMargin = dp(8) })
            addView(flecha, LinearLayout.LayoutParams(dp(48), dp(48)))
        }
        val resumen = texto("", 13f).apply {
            visibility = View.GONE
            setPadding(0, 0, dp(10), dp(8))
        }
        val cuerpo = LinearLayout(contexto).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, dp(10), dp(12))
        }
        grupo.addView(cabecera, LinearLayout.LayoutParams(-1, -2))
        grupo.addView(resumen, LinearLayout.LayoutParams(-1, -2))
        grupo.addView(cuerpo, LinearLayout.LayoutParams(-1, -2))
        addView(grupo, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
        val seccion = Seccion(unica, grupo, cabecera, nombre, flecha, resumen, cuerpo)
        secciones[cuerpo] = seccion
        cabecera.setOnClickListener { alternarSeccion(seccion) }
        cabecera.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                if (seccion.cuerpo.childCount == 0) return
                info.className = Button::class.java.name
                info.addAction(
                    if (plegado.abierta(seccion.clave)) AccessibilityNodeInfo.AccessibilityAction.ACTION_COLLAPSE
                    else AccessibilityNodeInfo.AccessibilityAction.ACTION_EXPAND,
                )
            }

            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                val abierta = plegado.abierta(seccion.clave)
                if (seccion.cuerpo.childCount > 0 &&
                    (action == AccessibilityNodeInfo.ACTION_EXPAND && !abierta ||
                        action == AccessibilityNodeInfo.ACTION_COLLAPSE && abierta)
                ) {
                    alternarSeccion(seccion)
                    return true
                }
                return super.performAccessibilityAction(host, action, args)
            }
        }
        // Una sección sin nada adentro (solo su línea de estado) no se pliega: sin flecha ni toque.
        cuerpo.setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
            override fun onChildViewAdded(parent: View?, child: View?) = pintarSeccion(seccion, animar = false)
            override fun onChildViewRemoved(parent: View?, child: View?) = pintarSeccion(seccion, animar = false)
        })
        pintarSeccion(seccion, animar = false)
        return cuerpo
    }

    /** La línea pequeña bajo el título de la sección, visible aunque esté cerrada (p. ej. «Guía: activa · Modo seguro»). */
    protected fun LinearLayout.fijarResumen(valor: CharSequence?) {
        val resumen = secciones[this]?.resumen ?: return
        resumen.text = valor ?: ""
        resumen.visibility = if (valor.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    /**
     * 1.4.0 · Una fila que se ve siempre, con la sección abierta o cerrada (debajo del título y de la línea de
     * estado, antes del cuerpo plegable). No cuenta como contenido: no hace plegable a una sección vacía.
     */
    protected fun LinearLayout.agregarFijo(vista: View) {
        val seccion = secciones[this] ?: run { addView(vista); return }
        seccion.grupo.addView(vista, seccion.grupo.indexOfChild(seccion.cuerpo), LinearLayout.LayoutParams(-1, -2))
    }

    /** 1.4.0 · La tarjeta completa (borde incluido) de una sección, p. ej. para volver a ella tras recrear la pantalla. */
    protected fun LinearLayout.tarjetaDeSeccion(): View = secciones[this]?.grupo ?: this

    /** Abre la sección de ese cuerpo (p. ej. en el Laboratorio, para que se vea el progreso de lo que corre). */
    protected fun abrirSeccion(cuerpo: LinearLayout) {
        val seccion = secciones[cuerpo] ?: return
        if (plegado.abierta(seccion.clave)) return
        plegado.fijar(seccion.clave, true)
        pintarSeccion(seccion, animar = true)
    }

    private fun alternarSeccion(seccion: Seccion) {
        if (seccion.cuerpo.childCount == 0) return
        plegado.alternar(seccion.clave)
        pintarSeccion(seccion, animar = true)
    }

    private fun pintarSeccion(seccion: Seccion, animar: Boolean) {
        val plegable = seccion.cuerpo.childCount > 0
        val abierta = plegable && plegado.abierta(seccion.clave)
        seccion.cuerpo.visibility = if (abierta) View.VISIBLE else View.GONE
        seccion.flecha.visibility = if (plegable) View.VISIBLE else View.INVISIBLE
        seccion.cabecera.isClickable = plegable
        seccion.cabecera.isFocusable = true
        seccion.cabecera.background = if (plegable) {
            RippleDrawable(ColorStateList.valueOf(0x227F6846), null, forma(0xFFFFFFFF.toInt(), null))
        } else null
        seccion.cabecera.stateDescription = if (!plegable) null
            else getString(if (abierta) R.string.tka_plegado_abierta else R.string.tka_plegado_cerrada)
        girar(seccion.flecha, if (abierta) 90f else 0f, animar)
    }

    private fun ayudaEnCabecera(seccion: Seccion, valor: CharSequence) {
        ayudas[seccion.cabecera]?.let { return sumarTexto(it, valor) }
        val texto = textoAyuda()
        val boton = botonAyuda(seccion.titulo.text)
        // El «?» va entre el título y la flecha; el texto, justo debajo del título (también con la sección cerrada).
        seccion.cabecera.addView(boton, seccion.cabecera.indexOfChild(seccion.flecha), LinearLayout.LayoutParams(dp(48), dp(48)))
        seccion.grupo.addView(texto, seccion.grupo.indexOfChild(seccion.resumen) + 1, LinearLayout.LayoutParams(-1, -2))
        val ayuda = Ayuda(clavesPlegado.ayudaTitulo(seccion.clave), boton, texto, mutableListOf(valor))
        ayudas[seccion.cabecera] = ayuda
        conectarAyuda(ayuda)
    }

    /** Envuelve la opción en una fila [opción | ?] con el texto escondido debajo; la opción misma no cambia. */
    private fun ayudaEn(contenedor: LinearLayout, opcion: View, valor: CharSequence) {
        ayudas[opcion]?.let { return sumarTexto(it, valor) }
        val indice = contenedor.indexOfChild(opcion)
        val original = opcion.layoutParams as? LinearLayout.LayoutParams ?: LinearLayout.LayoutParams(-1, -2)
        contenedor.removeViewAt(indice)
        // Una lista de opciones (RadioGroup) no tiene texto propio: el «?» se nombra con el título de la sección.
        val boton = botonAyuda((opcion as? TextView)?.text ?: secciones[contenedor]?.titulo?.text)
        val texto = textoAyuda()
        val fila = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            addView(opcion, LinearLayout.LayoutParams(0, -2, 1f))
            addView(boton, LinearLayout.LayoutParams(dp(48), dp(48)))
        }
        val envoltura = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(fila, LinearLayout.LayoutParams(-1, -2))
            addView(texto, LinearLayout.LayoutParams(-1, -2))
        }
        contenedor.addView(envoltura, indice, LinearLayout.LayoutParams(original).apply { width = -1 })
        val base = secciones[contenedor]?.clave ?: "raiz"
        val ayuda = Ayuda(clavesPlegado.ayudaOpcion(base), boton, texto, mutableListOf(valor))
        ayudas[opcion] = ayuda
        ayudas[envoltura] = ayuda
        conectarAyuda(ayuda)
    }

    private fun sumarTexto(ayuda: Ayuda, valor: CharSequence) {
        ayuda.textos += valor
        ayuda.texto.text = ayuda.textos.joinToString("\n\n")
    }

    private fun conectarAyuda(ayuda: Ayuda) {
        ayuda.texto.text = ayuda.textos.joinToString("\n\n")
        fun pintar(animar: Boolean) {
            val abierta = plegado.abierta(ayuda.clave)
            ayuda.texto.visibility = if (abierta) View.VISIBLE else View.GONE
            ayuda.boton.stateDescription = getString(if (abierta) R.string.tka_plegado_abierta else R.string.tka_plegado_cerrada)
            ayuda.texto.animate().cancel()
            ayuda.texto.alpha = 1f
            if (animar && abierta && animacionesActivas()) {
                ayuda.texto.alpha = 0f
                ayuda.texto.animate().alpha(1f).setDuration(DURACION_MS).start()
            }
        }
        ayuda.boton.setOnClickListener {
            plegado.alternar(ayuda.clave)
            pintar(animar = true)
        }
        pintar(animar = false)
    }

    private fun textoAyuda(): TextView = texto("", 14f).apply {
        visibility = View.GONE
        // Al abrirse, TalkBack lo lee sin tener que buscarlo.
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        setPadding(0, dp(2), dp(4), dp(10))
    }

    /** El «?»: un círculo dorado tenue de 22 dp dibujado, con zona táctil de 48 dp. */
    private fun botonAyuda(etiqueta: CharSequence?): View {
        val tenue = (dorado and 0x00FFFFFF) or (0xC8 shl 24)
        val circulo = TextView(this).apply {
            text = "?"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            includeFontPadding = false
            setTextColor(tenue)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setStroke(maxOf(dp(1), 2), tenue)
            }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        return FrameLayout(this).apply {
            addView(circulo, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
            isClickable = true
            isFocusable = true
            background = RippleDrawable(ColorStateList.valueOf(0x227F6846), null, null)
            contentDescription = if (etiqueta.isNullOrBlank() || etiqueta.length > 60) getString(R.string.tka_mas_informacion)
                else getString(R.string.tka_mas_informacion_de, etiqueta)
            accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = Button::class.java.name
                }
            }
        }
    }

    private fun girar(vista: View, grados: Float, animar: Boolean) {
        vista.animate().cancel()
        if (animar && animacionesActivas()) vista.animate().rotation(grados).setDuration(DURACION_MS).start()
        else vista.rotation = grados
    }

    /** Respeta «Quitar animaciones» de Android: sin animaciones, todo cambia al instante. */
    private fun animacionesActivas(): Boolean = ValueAnimator.areAnimatorsEnabled()

    /** La flecha «>» dibujada (sin emojis); abierta se gira hacia abajo. */
    private class Flecha(private val color: Int, private val grosor: Float) : Drawable() {
        private val pincel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val trazo = Path()

        override fun draw(canvas: Canvas) {
            val b = bounds
            pincel.color = color
            pincel.strokeWidth = grosor
            val ancho = b.width() * 0.28f
            val alto = b.height() * 0.5f
            val cx = b.exactCenterX()
            val cy = b.exactCenterY()
            trazo.reset()
            trazo.moveTo(cx - ancho / 2, cy - alto / 2)
            trazo.lineTo(cx + ancho / 2, cy)
            trazo.lineTo(cx - ancho / 2, cy + alto / 2)
            canvas.drawPath(trazo, pincel)
        }

        override fun setAlpha(alpha: Int) {
            pincel.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            pincel.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    // ---------------------------------------------------------------------------------------------
    // 1.2.0 · Ventana «¿Seguro?» al ENCENDER algo delicado. Apagar nunca pregunta.
    // ---------------------------------------------------------------------------------------------

    /**
     * Pone el interruptor con su valor guardado y, al encenderlo, primero muestra los riesgos. Si se cancela
     * (o se toca fuera, o se pliega el teléfono con la ventana abierta), la casilla queda apagada y no se guarda
     * nada. [guardar] solo se llama con el valor final.
     */
    protected fun CheckBox.interruptorDelicado(
        tipo: InterruptorDelicado,
        actual: Boolean,
        nombre: CharSequence = getString(tipo.etiqueta),
        riesgos: List<CharSequence> = tipo.riesgos.map { getString(it) },
        guardar: (Boolean) -> Unit,
    ): CheckBox {
        fijarSinAviso(actual)
        setOnCheckedChangeListener { boton, pedido ->
            val casilla = boton as CheckBox
            if (casilla in silenciosos) return@setOnCheckedChangeListener
            if (!InterruptorDelicado.pideConfirmacion(pedido)) {
                guardar(InterruptorDelicado.valorFinal(anterior = true, pedido = false, aceptado = false))
                return@setOnCheckedChangeListener
            }
            casilla.fijarSinAviso(false)
            confirmarActivacion(nombre, riesgos, alCancelar = {}) {
                casilla.fijarSinAviso(true)
                guardar(InterruptorDelicado.valorFinal(anterior = false, pedido = true, aceptado = true))
            }
        }
        return this
    }

    /** Cambia la casilla sin pasar por la ventana (cuando ya se aceptó en otro aviso o al refrescar). */
    protected fun CheckBox.fijarSinAviso(valor: Boolean) {
        silenciosos += this
        try {
            isChecked = valor
        } finally {
            silenciosos -= this
        }
    }

    /**
     * La ventana «¿Seguro?»: «Vas a activar «…».» (o [encabezado]), los riesgos, y Cancelar / Activar (o [boton]).
     * El botón positivo ignora toques si otra app dibuja encima (contra trampas de toques).
     */
    protected fun confirmarActivacion(
        nombre: CharSequence,
        riesgos: List<CharSequence>,
        alCancelar: () -> Unit,
        encabezado: CharSequence = getString(R.string.tka_seguro_activar, nombre),
        boton: Int = R.string.tka_seguro_activar_boton,
        alAceptar: () -> Unit,
    ) {
        dialogoAbierto?.dismiss()
        val mensaje = (listOf(encabezado) + riesgos).joinToString("\n\n")
        var aceptado = false
        var este: AlertDialog? = null
        este = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(R.string.tka_seguro_titulo)
            .setMessage(mensaje)
            .setNegativeButton(R.string.tka_seguro_cancelar, null)
            .setPositiveButton(boton) { _, _ ->
                aceptado = true
                alAceptar()
            }
            .setOnDismissListener {
                if (dialogoAbierto === este) dialogoAbierto = null
                if (!aceptado && !cerrando) alCancelar()
            }
            .create()
        dialogoAbierto = este
        este.show()
        este.getButton(AlertDialog.BUTTON_POSITIVE)?.filterTouchesWhenObscured = true
    }

    protected fun LinearLayout.accion(etiqueta: Int, principal: Boolean = false, alPulsar: () -> Unit): Button {
        val boton = Button(this@PantallaTeclado).apply {
            setText(etiqueta)
            isAllCaps = false
            textSize = 16f
            setTextColor(if (principal) fondo else getColor(R.color.tka_texto))
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            minHeight = dp(52)
            setPadding(dp(15), dp(8), dp(15), dp(8))
            val color = if (principal) dorado else getColor(R.color.tka_panel)
            val borde = if (principal) null else getColor(R.color.tka_borde)
            background = RippleDrawable(ColorStateList.valueOf(0x227F6846), forma(color, borde), null)
            setOnClickListener { alPulsar() }
        }
        addView(boton, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(9) })
        return boton
    }

    private fun forma(color: Int, borde: Int?): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(13).toFloat()
        if (borde != null) setStroke(dp(1), borde)
    }

    protected fun abrirAndroid(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.tka_ajuste_no_disponible, Toast.LENGTH_SHORT).show()
        }
    }

    protected fun permisosAndroid() = abrirAndroid(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
    )

    protected fun microfonoPermitido() =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    protected fun tecladoSeleccionado(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            gestorTeclados.currentInputMethodInfo?.packageName == packageName
        } else {
            val id = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            id?.substringBefore('/') == packageName
        }

    protected fun dp(n: Int): Int = (resources.displayMetrics.density * n).roundToInt()

    private companion object {
        const val ESTADO_PLEGADO = "tka_plegado_abiertas"
        const val DURACION_MS = 150L
    }
}
