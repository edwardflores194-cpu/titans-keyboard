package com.titanskeyboard.keyboard

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.math.roundToInt

/**
 * v0.2.7 · Frases rápidas (Constructor 1): agregar, editar y borrar. Los campos de esta pantalla piden
 * no aprender ni sugerir (IME_FLAG_NO_PERSONALIZED_LEARNING), así el teclado tampoco ofrece frases aquí.
 */
class FrasesActivity : Activity() {
    private val almacen by lazy { AlmacenFrases.de(this) }
    private lateinit var marco: FrameLayout
    private var dialogoAbierto: AlertDialog? = null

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

    override fun onResume() {
        super.onResume()
        CapturasPantalla.aplicar(window, this)
        dialogoAbierto?.let { CapturasPantalla.aplicar(it.window, this) }
    }

    private fun actualizar() {
        almacen.consultar { lista ->
            if (isDestroyed || isFinishing) return@consultar
            val columna = columna().apply { setPadding(dp(20), dp(8), dp(20), dp(24)) }
            columna.addView(titulo(getString(R.string.tk_frases_titulo), 27f))
            columna.addView(detalle(getString(R.string.tk_frases_detalle)))
            if (lista == null) {
                columna.addView(detalle(getString(R.string.tk_frases_error)))
                columna.addView(boton(R.string.tk_memoria_reintentar) { actualizar() })
            } else {
                columna.addView(titulo(getString(R.string.tk_frases_cantidad, lista.size, ReglasFrases.MAX_FRASES), 19f))
                if (lista.size < ReglasFrases.MAX_FRASES) columna.addView(boton(R.string.tk_frases_agregar, true) { editar(null) })
                if (lista.isEmpty()) columna.addView(detalle(getString(R.string.tk_frases_vacias)))
                for (frase in lista) {
                    columna.addView(TextView(this).apply {
                        text = getString(R.string.tk_frases_fila, ReglasFrases.rotulo(frase), frase.texto)
                        maxLines = 4
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        textSize = 16f
                        setTextColor(BLANCO)
                        minHeight = dp(60)
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(4), dp(10), dp(4), dp(10))
                        isClickable = true
                        contentDescription = getString(R.string.tk_frases_editar_una, ReglasFrases.rotulo(frase))
                        setOnClickListener { editar(frase) }
                    })
                }
                if (lista.isNotEmpty()) columna.addView(boton(R.string.tk_frases_borrar_todas) { confirmarBorrado(null) })
            }
            val ancho = if (resources.configuration.screenWidthDp > 584) dp(560) else -1
            marco.removeAllViews()
            marco.addView(ScrollView(this).apply { addView(columna) }, FrameLayout.LayoutParams(ancho, -1, Gravity.CENTER_HORIZONTAL))
        }
    }

    private fun editar(anterior: FraseRapida?) {
        val panel = columna().apply { setPadding(dp(20), dp(8), dp(20), dp(16)) }
        val titulo = campo(R.string.tk_frases_titulo_campo, ReglasFrases.MAX_TITULO, false).apply { setText(anterior?.titulo.orEmpty()) }
        val texto = campo(R.string.tk_frases_texto_campo, ReglasFrases.MAX_TEXTO, true).apply { setText(anterior?.texto.orEmpty()) }
        val aviso = TextView(this).apply {
            textSize = 15f
            setTextColor(0xFFE0D5C9.toInt())
            visibility = View.GONE
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        listOf(titulo, texto, aviso).forEach { panel.addView(it) }
        val dialogo = AlertDialog.Builder(this)
            .setTitle(if (anterior == null) R.string.tk_frases_agregar else R.string.tk_frases_editar)
            .setView(ScrollView(this).apply { addView(panel) })
            .setPositiveButton(R.string.tk_memoria_guardar, null)
            .setNegativeButton(android.R.string.cancel, null)
            .apply { if (anterior != null) setNeutralButton(R.string.tk_memoria_eliminar) { _, _ -> confirmarBorrado(anterior) } }
            .create()
        CapturasPantalla.aplicar(dialogo.window, this)
        dialogo.show()
        dialogoAbierto = dialogo
        dialogo.setOnDismissListener { if (dialogoAbierto === dialogo) dialogoAbierto = null }
        val guardar = dialogo.getButton(AlertDialog.BUTTON_POSITIVE)
        guardar.setOnClickListener {
            val nuevoTitulo = titulo.text.toString()
            val nuevoTexto = texto.text.toString().trim()
            guardar.isEnabled = false
            almacen.cambiar({ lista ->
                if (anterior == null) ReglasFrases.agregar(lista, nuevoTitulo, nuevoTexto)
                else ReglasFrases.editar(lista, anterior.id, nuevoTitulo, nuevoTexto)
            }) { resultado, problema ->
                if (isDestroyed || isFinishing) return@cambiar
                if (resultado == AlmacenFrases.Resultado.GUARDADO) {
                    dialogo.dismiss()
                    actualizar()
                } else {
                    guardar.isEnabled = true
                    aviso.text = getString(mensaje(problema))
                    aviso.visibility = View.VISIBLE
                }
            }
        }
    }

    private fun mensaje(problema: ReglasFrases.Problema?): Int = when (problema) {
        ReglasFrases.Problema.VACIA -> R.string.tk_frases_vacia
        ReglasFrases.Problema.TITULO_LARGO, ReglasFrases.Problema.TEXTO_LARGO -> R.string.tk_frases_larga
        ReglasFrases.Problema.TOPE -> R.string.tk_frases_tope
        ReglasFrases.Problema.PARECE_SECRETO -> R.string.tk_frases_secreto
        ReglasFrases.Problema.NO_EXISTE, null -> R.string.tk_frases_error
    }

    private fun confirmarBorrado(frase: FraseRapida?) {
        val pregunta = if (frase == null) getString(R.string.tk_frases_aviso_todas)
            else getString(R.string.tk_frases_aviso_una, ReglasFrases.rotulo(frase))
        val confirmar = AlertDialog.Builder(this)
            .setMessage(pregunta)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.tk_memoria_eliminar) { _, _ ->
                if (frase == null) almacen.borrarTodo { resultado(it) }
                else almacen.cambiar({ ReglasFrases.Cambio.Hecho(ReglasFrases.borrar(it, frase.id)) }) { r, _ -> resultado(r) }
            }.create()
        CapturasPantalla.aplicar(confirmar.window, this)
        confirmar.show()
    }

    private fun resultado(estado: AlmacenFrases.Resultado) {
        if (isDestroyed || isFinishing) return
        if (estado != AlmacenFrases.Resultado.GUARDADO) Toast.makeText(this, R.string.tk_frases_error, Toast.LENGTH_LONG).show()
        actualizar()
    }

    private fun columna() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
    }

    private fun campo(etiqueta: Int, tope: Int, largo: Boolean) = EditText(this).apply {
        setHint(etiqueta)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
            (if (largo) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
        imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or (if (largo) 0 else EditorInfo.IME_ACTION_NEXT)
        isSaveEnabled = false
        filters = arrayOf(InputFilter.LengthFilter(tope))
        minHeight = dp(52)
        if (largo) {
            minLines = 3
            maxLines = 8
        }
        setTextColor(BLANCO)
        setHintTextColor(0xFFD2C7BA.toInt())
        backgroundTintList = ColorStateList.valueOf(DORADO)
    }

    private fun titulo(valor: String, tamano: Float) = TextView(this).apply {
        text = valor
        textSize = tamano
        typeface = Typeface.DEFAULT_BOLD
        isAccessibilityHeading = true
        setTextColor(DORADO)
        setPadding(0, dp(15), 0, dp(8))
    }

    private fun detalle(valor: String) = TextView(this).apply {
        text = valor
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
