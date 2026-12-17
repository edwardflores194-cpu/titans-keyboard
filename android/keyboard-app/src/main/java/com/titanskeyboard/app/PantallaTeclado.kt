package com.titanskeyboard.app

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.Button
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

    protected fun LinearLayout.descripcion(recurso: Int) {
        addView(texto(getString(recurso)).apply { setPadding(0, dp(6), 0, dp(8)) })
    }

    protected fun LinearLayout.seccion(titulo: Int): LinearLayout {
        val grupo = LinearLayout(this@PantallaTeclado).apply {
            orientation = LinearLayout.VERTICAL
            background = forma(getColor(R.color.tka_panel), getColor(R.color.tka_borde))
            setPadding(dp(16), dp(13), dp(16), dp(12))
            addView(texto(getString(titulo), 17f, dorado, titulo = true))
        }
        addView(grupo, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
        return grupo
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
}
