package com.titanskeyboard.app

import android.app.Activity
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.titanskeyboard.core.audio.CoordinadorAudio
import com.titanskeyboard.keyboard.CapturasPantalla
import com.titanskeyboard.keyboard.DetectorIdioma
import com.titanskeyboard.keyboard.Idioma
import com.titanskeyboard.keyboard.LectorLocal
import kotlin.math.roundToInt

/**
 * v0.2.3 · C2: «Escuchar con Titans» en el menú de texto seleccionado de otras apps
 * (ACTION_PROCESS_TEXT). Solo lee en voz alta con una voz local: nunca devuelve ni cambia el texto,
 * no lo guarda, no lo escribe en registros y no usa la red. Se cierra al salir.
 */
class EscucharActivity : Activity() {
    private var lector: LectorLocal? = null
    private lateinit var estado: TextView
    private lateinit var idiomaBoton: Button
    private var texto = ""
    private var idioma = Idioma.ES

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED) // Solo lectura: nunca se devuelve texto a la otra app.
        CapturasPantalla.aplicar(window, this)
        // I-1 (revisión): un intent con extras dañados no debe tumbar el proceso (es el del teclado).
        val recibido = EscuchaExterna.leerSeguro {
            intent?.takeIf { it.action == Intent.ACTION_PROCESS_TEXT }?.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)
        }
        val decision = EscuchaExterna.decidir(recibido, CoordinadorAudio.compartido.ocupado())
        montar()
        when (decision) {
            is EscuchaExterna.Decision.Leer -> {
                texto = decision.texto
                idioma = DetectorIdioma.de(texto)
                leer()
            }
            EscuchaExterna.Decision.Vacio -> estado.setText(R.string.tka_escuchar_vacio)
            EscuchaExterna.Decision.Largo -> estado.setText(R.string.tka_escuchar_largo)
            EscuchaExterna.Decision.Ocupado -> estado.setText(R.string.tka_escuchar_ocupado)
        }
        idiomaBoton.isEnabled = texto.isNotEmpty()
        idiomaBoton.text = idioma.name
    }

    private fun leer() {
        lector?.cerrar()
        lector = LectorLocal(this, { !isFinishing && !CoordinadorAudio.compartido.ocupado() }, evitarCorte = true) { estado.text = it }
            .also { it.abrir(texto, idioma) }
    }

    private fun montar() {
        val fondo = FrameLayout(this).apply {
            setOnClickListener { finish() }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val tarjeta = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            setPadding(dp(20), dp(18), dp(20), dp(18))
            background = GradientDrawable().apply {
                setColor(getColor(R.color.tka_fondo))
                cornerRadii = floatArrayOf(dp(18f), dp(18f), dp(18f), dp(18f), 0f, 0f, 0f, 0f)
                setStroke(dp(1), getColor(R.color.tka_borde))
            }
        }
        tarjeta.addView(TextView(this).apply {
            setText(R.string.tka_escuchar_titans)
            textSize = 18f
            setTextColor(getColor(R.color.tka_dorado))
            isAccessibilityHeading = true
        })
        estado = TextView(this).apply {
            textSize = 15f
            setTextColor(getColor(R.color.tka_texto))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setPadding(0, dp(8), 0, dp(12))
        }
        tarjeta.addView(estado)
        val fila = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        fun boton(rotulo: String, principal: Boolean, accion: () -> Unit) = Button(this).apply {
            text = rotulo
            isAllCaps = false
            setTextColor(getColor(if (principal) R.color.tka_fondo else R.color.tka_texto))
            background = GradientDrawable().apply {
                setColor(getColor(if (principal) R.color.tka_dorado else R.color.tka_panel))
                cornerRadius = dp(12f)
            }
            setOnClickListener { accion() }
            fila.addView(this, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(8) })
        }
        boton(getString(R.string.tka_escuchar_pausa), false) { lector?.alternar() }
        idiomaBoton = boton(idioma.name, false) {
            idioma = if (idioma == Idioma.ES) Idioma.EN else Idioma.ES
            idiomaBoton.text = idioma.name
            leer()
        }
        boton(getString(R.string.tka_escuchar_cerrar), true) { finish() }
        tarjeta.addView(fila)
        fondo.addView(tarjeta, FrameLayout.LayoutParams(
            if (resources.configuration.screenWidthDp > 600) dp(560) else FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
        ))
        setContentView(fondo)
    }

    override fun onResume() {
        super.onResume()
        CapturasPantalla.aplicar(window, this)
    }

    override fun onStop() {
        // Al salir (Inicio, otra app, pantalla apagada) se calla y se cierra: el texto no se queda.
        lector?.cerrar()
        lector = null
        texto = ""
        if (!isFinishing) finish()
        super.onStop()
    }

    override fun onDestroy() {
        lector?.cerrar()
        lector = null
        super.onDestroy()
    }

    private fun dp(valor: Int) = (valor * resources.displayMetrics.density).roundToInt()
    private fun dp(valor: Float) = valor * resources.displayMetrics.density
}

/** Decisión pura de «Escuchar con Titans», probada sin Android. */
internal object EscuchaExterna {
    const val MAXIMO = 12_000

    sealed interface Decision {
        data class Leer(val texto: String) : Decision
        data object Vacio : Decision
        data object Largo : Decision
        data object Ocupado : Decision
    }

    /**
     * Lee el texto recibido sin dejar que un Bundle dañado (BadParcelableException y otras) cierre el
     * proceso. Corta lo gigante antes de convertirlo, para no gastar memoria: lo que pase de [MAXIMO]
     * queda como «muy largo».
     */
    fun leerSeguro(leer: () -> CharSequence?): CharSequence? = try {
        val valor = leer()
        if (valor != null && valor.length > MAXIMO + 1) valor.subSequence(0, MAXIMO + 1) else valor
    } catch (_: RuntimeException) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }

    fun decidir(recibido: CharSequence?, microfonoOcupado: Boolean): Decision {
        val texto = recibido?.toString()?.trim().orEmpty()
        return when {
            texto.isEmpty() -> Decision.Vacio
            texto.length > MAXIMO -> Decision.Largo
            microfonoOcupado -> Decision.Ocupado
            else -> Decision.Leer(texto)
        }
    }
}
