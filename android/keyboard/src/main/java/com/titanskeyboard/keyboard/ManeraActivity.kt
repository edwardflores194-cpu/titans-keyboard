package com.titanskeyboard.keyboard

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast

/**
 * v0.2.7 · Pantalla «Mi manera de escribir»: interruptor para apagar el aprendizaje, ver y borrar
 * palabras sueltas, y «Borrar todo lo aprendido» (con confirmación). Protegida de capturas como la
 * memoria; no muestra los pares para no exponer frases.
 */
class ManeraActivity : Activity() {
    private val manera by lazy { AlmacenManera.de(this) }
    private lateinit var marco: FrameLayout
    private var dialogo: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CapturasPantalla.aplicar(window, this)
        window.setDecorFitsSystemWindows(false)
        marco = FrameLayout(this).apply {
            setBackgroundColor(NEGRO)
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
            setOnApplyWindowInsetsListener { vista, insets ->
                val area = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                vista.setPadding(area.left, area.top, area.right, area.bottom)
                insets
            }
        }
        setContentView(marco)
        actualizar()
    }

    override fun onResume() {
        super.onResume()
        CapturasPantalla.aplicar(window, this)
        dialogo?.let { CapturasPantalla.aplicar(it.window, this) }
    }

    private fun actualizar() {
        manera.consultar { vista ->
            if (isDestroyed || isFinishing) return@consultar
            val cabecera = columna()
            cabecera.addView(texto(getString(R.string.tk_manera_titulo), 27f, DORADO, negrita = true))
            cabecera.addView(texto(getString(R.string.tk_manera_explica), 15f))
            cabecera.addView(CheckBox(this).apply {
                text = getString(R.string.tk_manera_encendido)
                setTextColor(BLANCO)
                textSize = 17f
                minHeight = dp(48)
                buttonTintList = ColorStateList.valueOf(DORADO)
                isChecked = vista.encendido
                setOnCheckedChangeListener { boton, valor ->
                    boton.isEnabled = false
                    manera.encender(valor) { if (!isDestroyed && !isFinishing) actualizar() }
                }
            })
            if (!vista.encendido) cabecera.addView(texto(getString(R.string.tk_manera_apagado_aviso), 14f, DORADO))
            when {
                vista.error -> cabecera.addView(texto(getString(R.string.tk_manera_error), 15f, DORADO))
                vista.palabras.isEmpty() -> cabecera.addView(texto(getString(R.string.tk_manera_vacio), 15f))
                else -> cabecera.addView(texto(
                    getString(R.string.tk_manera_resumen, vista.palabras.size, vista.enObservacion, vista.pares), 14f,
                ))
            }
            val pie = columna()
            pie.addView(boton(getString(R.string.tk_manera_borrar_todo)) { confirmarTodo() })
            // v0.2.7 (corrección): los créditos de las listas de palabras (CC BY-SA 4.0) se ven en la app.
            pie.addView(Button(this).apply {
                text = getString(R.string.tk_creditos_diccionario)
                isAllCaps = false
                textSize = 16f
                setTextColor(DORADO)
                minHeight = dp(52)
                setBackgroundResource(android.R.drawable.list_selector_background)
                setOnClickListener { mostrarCreditos() }
            })
            val lista = ListView(this).apply {
                divider = null
                isSaveEnabled = false
                setItemsCanFocus(true)
                setPadding(dp(20), 0, dp(20), dp(16))
                clipToPadding = false
                addHeaderView(cabecera, null, false)
                addFooterView(pie, null, false)
                adapter = Adaptador(vista.palabras)
            }
            val ancho = if (resources.configuration.screenWidthDp > 584) dp(560) else -1
            marco.removeAllViews()
            marco.addView(lista, FrameLayout.LayoutParams(ancho, -1, Gravity.CENTER_HORIZONTAL))
        }
    }

    private inner class Adaptador(private val palabras: List<ManeraDeEscribir.Palabra>) : BaseAdapter() {
        override fun getCount() = palabras.size
        override fun getItem(position: Int) = palabras[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val p = palabras[position]
            return LinearLayout(this@ManeraActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(52)
                addView(texto(getString(R.string.tk_manera_fila, p.forma, p.conteo), 17f),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(Button(this@ManeraActivity).apply {
                    text = getString(R.string.tk_manera_borrar)
                    contentDescription = getString(R.string.tk_manera_borrar_desc, p.forma)
                    isAllCaps = false
                    setTextColor(DORADO)
                    minHeight = dp(48)
                    setBackgroundResource(android.R.drawable.list_selector_background)
                    setOnClickListener {
                        isEnabled = false
                        manera.olvidar(p.forma) { ok ->
                            if (isDestroyed || isFinishing) return@olvidar
                            if (!ok) Toast.makeText(this@ManeraActivity, R.string.tk_manera_fallo, Toast.LENGTH_SHORT).show()
                            actualizar()
                        }
                    }
                })
            }
        }
    }

    /** v0.2.7 (corrección): muestra assets/diccionario/LICENCIA.txt (local, sin Internet). */
    private fun mostrarCreditos() {
        val contenido = try {
            assets.open("diccionario/LICENCIA.txt").bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: java.io.IOException) {
            getString(R.string.tk_creditos_error)
        }
        val cuerpo = TextView(this).apply {
            text = contenido
            textSize = 14f
            setTextColor(BLANCO)
            setTextIsSelectable(true)
            setPadding(dp(20), dp(12), dp(20), dp(12))
            android.text.util.Linkify.addLinks(this, android.text.util.Linkify.WEB_URLS)
            linksClickable = true
        }
        val ventana = AlertDialog.Builder(this)
            .setTitle(R.string.tk_creditos_diccionario)
            .setView(android.widget.ScrollView(this).apply { setBackgroundColor(NEGRO); addView(cuerpo) })
            .setPositiveButton(R.string.tk_creditos_cerrar, null)
            .create()
        CapturasPantalla.aplicar(ventana.window, this)
        dialogo = ventana
        ventana.setOnDismissListener { if (dialogo === ventana) dialogo = null }
        ventana.show()
    }

    private fun confirmarTodo() {
        val pregunta = AlertDialog.Builder(this)
            .setTitle(R.string.tk_manera_borrar_todo)
            .setMessage(R.string.tk_manera_confirmar)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.tk_manera_confirmar_si) { _, _ ->
                manera.borrarTodo { ok ->
                    if (isDestroyed || isFinishing) return@borrarTodo
                    Toast.makeText(this, if (ok) R.string.tk_manera_borrado else R.string.tk_manera_fallo, Toast.LENGTH_SHORT).show()
                    actualizar()
                }
            }
            .create()
        CapturasPantalla.aplicar(pregunta.window, this)
        dialogo = pregunta
        pregunta.setOnDismissListener { if (dialogo === pregunta) dialogo = null }
        pregunta.show()
    }

    private fun columna() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(12), 0, dp(12))
    }

    private fun texto(valor: String, tamano: Float, color: Int = BLANCO, negrita: Boolean = false) = TextView(this).apply {
        text = valor
        textSize = tamano
        setTextColor(color)
        if (negrita) typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(6), 0, dp(6))
    }

    private fun boton(valor: String, alTocar: () -> Unit) = Button(this).apply {
        text = valor
        isAllCaps = false
        textSize = 16f
        setTextColor(NEGRO)
        backgroundTintList = ColorStateList.valueOf(DORADO)
        minHeight = dp(52)
        setOnClickListener { alTocar() }
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density + .5f).toInt()
}
