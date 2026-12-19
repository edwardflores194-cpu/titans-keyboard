package com.titanskeyboard.keyboard.guia

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.titanskeyboard.core.audio.CoordinadorAudio
import com.titanskeyboard.keyboard.CapturaDictado
import com.titanskeyboard.keyboard.ControlDictado
import com.titanskeyboard.keyboard.EventosDictado
import com.titanskeyboard.keyboard.Interfaz
import com.titanskeyboard.keyboard.MotorLocal
import com.titanskeyboard.keyboard.MotorOcupadoException
import com.titanskeyboard.keyboard.MotoresLocales
import com.titanskeyboard.keyboard.OrdenDictado
import com.titanskeyboard.keyboard.ReconocedorPcm
import com.titanskeyboard.keyboard.SegmentoDictado
import com.titanskeyboard.keyboard.VoskDictado
import java.util.concurrent.Executors

/**
 * 1.2.0 · «Guíame» desde el menú dorado, sin el teclado abierto: una ventanita transparente (visible, así Android deja usar
 * el micrófono) con un aviso dorado «Escuchando…». Usa el MISMO dictado sin Internet del teclado: [CapturaDictado]
 * con el motor que el usuario escogió (Vosk de fábrica; Canary o Whisper si los escogió en la app), el mismo
 * turno de micrófono ([CoordinadorAudio], así nunca choca con el dictado del teclado) y los mismos controles
 * (pantalla bloqueada, llamada, permiso). Nada de reconocimiento de Google ni de Internet; no guarda audio.
 *
 * Al terminar (una pausa tras hablar), manda la meta a la guía (o una orden como «continúa» si ya hay guía) y se
 * cierra sola. «Cancelar», «Atrás» o 12 s sin oír nada la cierran sin hacer nada.
 */
class EscucharMetaActivity : Activity() {
    private val principal = Handler(Looper.getMainLooper())
    private val hilo = Executors.newSingleThreadExecutor()
    private var control: ControlDictado? = null
    private var escucha: EscuchaMeta? = null
    private var terminado = false
    private var titulo: TextView? = null
    private var dicho: TextView? = null
    private var latido: ValueAnimator? = null
    private val revisar = object : Runnable {
        override fun run() {
            val actual = escucha ?: return
            if (terminado) return
            when (actual.revisar(SystemClock.elapsedRealtime())) {
                EscuchaMeta.Accion.SEGUIR -> principal.postDelayed(this, 250)
                EscuchaMeta.Accion.TERMINAR -> control?.finalizar()
                EscuchaMeta.Accion.CANCELAR -> cancelar(Interfaz.t("No te oí. Toca la burbuja otra vez cuando quieras.",
                    "I didn’t hear you. Tap the bubble again whenever you want."))
            }
        }
    }

    override fun onCreate(estado: Bundle?) {
        super.onCreate(estado)
        Interfaz.actualizar(this)
        construir()
        if (EnlaceGuia.privado(this)) { // modo privado: la guía no usa la IA
            cerrarConAviso(EnlaceGuia.avisoPrivado(this))
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            cerrarConAviso(Interfaz.t(
                "Para escucharte, permite el micrófono a Titans Keyboard en sus Ajustes.",
                "To hear you, allow the microphone for Titans Keyboard in its settings.",
            ))
            return
        }
        empezar()
    }

    private fun construir() {
        val densidad = resources.displayMetrics.density
        fun dp(valor: Int) = (valor * densidad).toInt()
        val tarjeta = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(22), dp(18), dp(22), dp(16))
            background = GradientDrawable().apply {
                setColor(BurbujaGuia.NEGRO_CALIDO)
                cornerRadius = 20f * densidad
                setStroke(dp(1).coerceAtLeast(2), BurbujaGuia.DORADO_GUIA)
            }
            isClickable = true
        }
        titulo = TextView(this).apply {
            text = Interfaz.t("Escuchando…", "Listening…")
            textSize = 20f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            setTextColor(BurbujaGuia.DORADO_GUIA)
            gravity = Gravity.CENTER
        }
        tarjeta.addView(titulo)
        dicho = TextView(this).apply {
            text = Interfaz.t("Dime qué quieres hacer, por ejemplo: «abrir mi correo».",
                "Tell me what you want to do, for example: “open my email”.")
            textSize = 15f
            setTextColor(0xFFE9DFC8.toInt())
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(14))
            maxLines = 4
        }
        tarjeta.addView(dicho)
        tarjeta.addView(TextView(this).apply {
            text = Interfaz.t("Cancelar", "Cancel")
            textSize = 16f
            setTextColor(BurbujaGuia.DORADO_GUIA)
            gravity = Gravity.CENTER
            minHeight = dp(48)
            minWidth = dp(160)
            background = GradientDrawable().apply {
                setColor(0xFF221C12.toInt())
                cornerRadius = 12f * densidad
                setStroke(dp(1), 0x66D8B46A)
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { cancelar(null) }
        })
        val raiz = FrameLayout(this).apply {
            setBackgroundColor(0x66000000)
            addView(tarjeta, FrameLayout.LayoutParams(dp(320).coerceAtMost(resources.displayMetrics.widthPixels - dp(32)),
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        }
        setContentView(raiz)
        if (ValueAnimator.areAnimatorsEnabled()) {
            latido = ValueAnimator.ofFloat(1f, 0.45f).apply {
                duration = 1_100L
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                addUpdateListener { titulo?.alpha = it.animatedValue as Float }
                start()
            }
        }
    }

    private fun empezar() {
        val nuevo = ControlDictado()
        control = nuevo
        escucha = EscuchaMeta(SystemClock.elapsedRealtime())
        val turno = CoordinadorAudio.compartido.reservar(CoordinadorAudio.Uso.TECLADO)
        if (turno == null) {
            cerrarConAviso(Interfaz.t("El micrófono está ocupado. Prueba otra vez en un momento.",
                "The microphone is busy. Try again in a moment."))
            return
        }
        EnlaceGuia.escuchando = true
        val app = applicationContext
        val eventos = object : EventosDictado {
            override fun inicio(desde: Long) = Unit
            override fun nivel(amplitud: Float) = Unit
            override fun parcial(texto: String) {
                principal.post {
                    escucha?.parcial(texto, SystemClock.elapsedRealtime())
                    mostrarDicho()
                }
            }
            override fun confirmar(segmento: SegmentoDictado) {
                principal.post {
                    escucha?.confirmado(segmento.texto, SystemClock.elapsedRealtime())
                    mostrarDicho()
                }
            }
        }
        hilo.execute {
            var completo = false
            try {
                val hasta = SystemClock.elapsedRealtime() + 2_000
                while (nuevo.actual == OrdenDictado.CAPTURAR) {
                    if (turno.tomar()) {
                        completo = CapturaDictado(app).capturar(nuevo, turno::puedeContinuar, eventos) { abrirMotor() }
                        break
                    }
                    if (!turno.sigueReservado() || SystemClock.elapsedRealtime() >= hasta) break
                    Thread.sleep(25)
                }
            } catch (_: Throwable) {
                // Igual que el teclado: un error del motor nunca cierra la app; sin registros.
            } finally {
                try { turno.close() } catch (_: Throwable) { }
                principal.post { alTerminar(completo) }
            }
        }
        principal.postDelayed(revisar, 250)
    }

    /** El mismo motor que el dictado del teclado (con su respaldo si Canary no abre). */
    private fun abrirMotor(): ReconocedorPcm {
        val proveedor = applicationContext as? MotoresLocales
        val idioma = if (Interfaz.ingles) "en" else "es"
        val elegido = MotorLocal.efectivo(
            if (proveedor == null) MotorLocal.VOSK else MotorLocal.leer(this), idioma,
            proveedor != null && MotorLocal.memoriaSuficiente(this), proveedor != null,
        )
        if (elegido == MotorLocal.VOSK || proveedor == null) return VoskDictado.abrir(applicationContext)
        return try {
            proveedor.abrir(elegido, idioma)
        } catch (error: Throwable) {
            val respaldo = MotorLocal.respaldo(elegido, idioma, MotorLocal.pagina())
            if (error is MotorOcupadoException || respaldo == null) throw error
            if (respaldo == MotorLocal.VOSK) VoskDictado.abrir(applicationContext) else proveedor.abrir(respaldo, idioma)
        }
    }

    private fun mostrarDicho() {
        val texto = escucha?.texto.orEmpty()
        if (texto.isNotBlank()) dicho?.text = texto
    }

    private fun alTerminar(completo: Boolean) {
        if (terminado) return
        terminado = true
        EnlaceGuia.escuchando = false
        principal.removeCallbacks(revisar)
        val cancelado = control?.actual == OrdenDictado.CANCELAR
        val meta = escucha?.texto.orEmpty().trim()
        if (cancelado) return finish()
        if (!completo || meta.isBlank()) {
            // Sin terminar bien (llamada, pantalla bloqueada, micrófono perdido) no se usa nada de lo oído.
            cerrarConAviso(if (completo) Interfaz.t("No te oí. Toca la burbuja otra vez cuando quieras.",
                "I didn’t hear you. Tap the bubble again whenever you want.")
            else Interfaz.t("No pude abrir el micrófono para escuchar tu meta.", "I couldn’t open the microphone to hear your goal."))
            return
        }
        finish()
        // La guía lee la pantalla: primero se cierra esta ventanita, así se lee la app de abajo (no esta).
        val app = applicationContext
        val guia = ControlGuia.de(app)
        principal.postDelayed({
            if (guia.bucle.activa && guia.bucle.orden(meta)) return@postDelayed
            if (EnlaceGuia.privado(app)) { // se encendió el modo privado mientras escuchaba
                EnlaceGuia.aviso(app, EnlaceGuia.avisoPrivado(app))
                return@postDelayed
            }
            guia.guiar(meta)
        }, ESPERA_CIERRE_MS)
    }

    private fun cancelar(aviso: String?) {
        control?.cancelar()
        if (terminado) return finish()
        terminado = true
        EnlaceGuia.escuchando = false
        principal.removeCallbacks(revisar)
        if (aviso != null) cerrarConAviso(aviso) else finish()
    }

    private fun cerrarConAviso(aviso: String) {
        terminado = true
        EnlaceGuia.escuchando = false
        latido?.cancel()
        titulo?.alpha = 1f
        titulo?.text = Interfaz.t("Guía de pantalla", "Screen guide")
        dicho?.text = aviso
        principal.postDelayed({ if (!isFinishing) finish() }, 3_500L)
    }

    @Deprecated("Atrás cancela la escucha")
    override fun onBackPressed() {
        cancelar(null)
    }

    override fun onStop() {
        super.onStop()
        // Si la persona se va a otra app, se deja de escuchar (el micrófono solo con la ventanita a la vista).
        if (!isChangingConfigurations) {
            control?.cancelar()
            if (!terminado) {
                terminado = true
                EnlaceGuia.escuchando = false
            }
            if (!isFinishing) finish()
        }
    }

    override fun onDestroy() {
        control?.cancelar()
        latido?.cancel()
        principal.removeCallbacks(revisar)
        EnlaceGuia.escuchando = false
        hilo.shutdown()
        super.onDestroy()
    }

    private companion object {
        const val ESPERA_CIERRE_MS = 450L
    }
}
