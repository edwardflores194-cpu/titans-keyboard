package com.titanskeyboard.keyboard.guia

import android.accessibilityservice.AccessibilityService
import android.content.SharedPreferences
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import com.titanskeyboard.keyboard.Interfaz
import com.titanskeyboard.keyboard.R

/**
 * v0.2.12 · Guía de pantalla · Servicio de Accesibilidad. Lo enciende el usuario a mano en Ajustes de
 * Android → Accesibilidad → Titans Keyboard · Guía de pantalla (la app solo abre esa pantalla).
 *
 * - Lee la ventana activa SOLO cuando la guía lo pide ([leer]); nunca en segundo plano, nada a disco ni a registros.
 * - Los eventos de cambio de pantalla solo se pasan a [PuenteGuia.alCambiarPantalla] si la guía está guiando,
 *   y solo con el nombre del paquete (sin contenido).
 * - No toca nada por sí mismo: sin gestos ni ACTION_CLICK. La única acción es ACTION_SET_TEXT para una
 *   dirección web o búsqueda ([escribirDireccion]) que la guía ya aprobó.
 * - Con el Modo abierto encendido muestra siempre un distintivo «Modo abierto activo» (capa de
 *   Accesibilidad que no recibe toques), para que no se olvide.
 */
class GuiaAccesibilidad : AccessibilityService(), FuentePantalla {
    private val principal = Handler(Looper.getMainLooper())
    private val ajustes by lazy { AjustesGuia(this) }
    private val version by lazy { AjustesGuia.versionApp(this) }
    private var distintivo: View? = null
    private var ultimoContenido = 0L

    /** La última lectura (solo en memoria, para resaltar o escribir por índice). */
    @Volatile private var ultima: LectorPantalla.Lectura? = null

    private val oyenteAjustes = SharedPreferences.OnSharedPreferenceChangeListener { _, clave ->
        if (clave == null || clave in AjustesGuia.CLAVES_MODO) principal.post(::refrescarDistintivo)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Interfaz.actualizar(this)
        PuenteGuia.fuente = this
        getSharedPreferences(AjustesGuia.ARCHIVO, MODE_PRIVATE).registerOnSharedPreferenceChangeListener(oyenteAjustes)
        refrescarDistintivo()
    }

    override fun onAccessibilityEvent(evento: AccessibilityEvent?) {
        val oyente = PuenteGuia.alCambiarPantalla ?: return // sin guía activa no se hace nada con los eventos
        evento ?: return
        val paquete = evento.packageName?.toString().orEmpty()
        if (paquete == packageName) return // el propio teclado (sus ventanas) no cuenta como cambio de pantalla
        when (evento.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                ultimoContenido = SystemClock.uptimeMillis()
                oyente(paquete)
            }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                val ahora = SystemClock.uptimeMillis()
                if (ahora - ultimoContenido < ESPERA_CONTENIDO_MS) return
                ultimoContenido = ahora
                oyente(paquete)
            }
            else -> Unit // el servicio solo pide estos dos tipos de evento
        }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        desconectar()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        desconectar()
        super.onDestroy()
    }

    private fun desconectar() {
        if (PuenteGuia.fuente === this) PuenteGuia.fuente = null
        ultima = null
        runCatching { getSharedPreferences(AjustesGuia.ARCHIVO, MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(oyenteAjustes) }
        principal.post {
            runCatching { PuenteGuia.dibujo?.quitar() }
            quitarDistintivo()
        }
    }

    // ---- FuentePantalla ----

    override fun leer(): ResultadoLectura {
        ultima = null
        if (!ajustes.guiaEncendida) return ResultadoLectura.Bloqueada(MotivoBloqueo.GUIA_APAGADA)
        val abierto = ajustes.modoAbierto(version)
        val raiz = try {
            rootInActiveWindow
        } catch (_: RuntimeException) {
            null
        } ?: return ResultadoLectura.Bloqueada(MotivoBloqueo.SIN_VENTANA)
        val paquete = raiz.packageName?.toString().orEmpty()
        when (PoliticaPantalla.ventana(paquete, abierto, packageName, ajustes.paquetesExtra)) {
            PoliticaPantalla.Decision.LEER -> Unit
            PoliticaPantalla.Decision.APP_SENSIBLE -> return ResultadoLectura.Bloqueada(MotivoBloqueo.APP_SENSIBLE)
            PoliticaPantalla.Decision.SISTEMA_O_CLAVES -> return ResultadoLectura.Bloqueada(MotivoBloqueo.SISTEMA_O_CLAVES)
            PoliticaPantalla.Decision.PROPIA_APP -> return ResultadoLectura.Bloqueada(MotivoBloqueo.PROPIA_APP)
        }
        val lectura = try {
            LectorPantalla.extraer(LectorPantalla.NodoAndroid(raiz), abierto)
        } catch (_: RuntimeException) {
            return ResultadoLectura.Bloqueada(MotivoBloqueo.SIN_VENTANA) // la ventana cambió mientras se leía
        }
        ultima = lectura
        return ResultadoLectura.Texto(lectura.elementos, paquete, lectura.recortado, abierto)
    }

    override fun resaltar(indice: Int) {
        val elemento = ultima?.elementos?.getOrNull(indice) ?: return
        principal.post {
            val dibujo = PuenteGuia.dibujo ?: return@post
            runCatching { dibujo.mostrar(this, elemento.limites) }
        }
    }

    override fun quitarResalte() {
        principal.post { runCatching { PuenteGuia.dibujo?.quitar() } }
    }

    override fun escribirDireccion(indice: Int, texto: String): Boolean {
        val lectura = ultima ?: return false
        val elemento = lectura.elementos.getOrNull(indice) ?: return false
        if (!elemento.esCampo) return false
        val nodo = (lectura.nodos.getOrNull(indice) as? LectorPantalla.NodoAndroid)?.real ?: return false
        return try {
            if (!nodo.refresh()) return false
            val pistas = listOfNotNull(nodo.hintText?.toString(), nodo.contentDescription?.toString()).joinToString(" ")
            val campo = PoliticaPantalla.campo(nodo.isPassword, pistas, modoAbierto = false) // siempre con la regla segura
            if (!PoliticaPantalla.escrituraPermitida(texto, campo, nodo.isEditable)) return false
            val argumentos = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, texto.trim())
            }
            nodo.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, argumentos)
        } catch (_: RuntimeException) {
            false
        }
    }

    // ---- Distintivo «Modo abierto activo» ----

    private fun refrescarDistintivo() {
        if (ajustes.guiaEncendida && ajustes.modoAbierto(version)) mostrarDistintivo() else quitarDistintivo()
    }

    private fun mostrarDistintivo() {
        if (distintivo != null) return
        val gestor = getSystemService(WindowManager::class.java) ?: return
        val densidad = resources.displayMetrics.density
        val vista = TextView(this).apply {
            setText(R.string.tk_guia_distintivo)
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF15120C.toInt())
            val px = (8 * densidad).toInt()
            setPadding(px, px / 3, px, px / 3)
            background = GradientDrawable().apply {
                setColor(0xE6D8B46A.toInt())
                cornerRadius = 10 * densidad
            }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val parametros = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (34 * densidad).toInt()
        }
        try {
            gestor.addView(vista, parametros)
            distintivo = vista
        } catch (_: RuntimeException) {
            distintivo = null
        }
    }

    private fun quitarDistintivo() {
        val vista = distintivo ?: return
        distintivo = null
        runCatching { getSystemService(WindowManager::class.java)?.removeView(vista) }
    }

    private companion object {
        const val ESPERA_CONTENIDO_MS = 700L
    }
}
