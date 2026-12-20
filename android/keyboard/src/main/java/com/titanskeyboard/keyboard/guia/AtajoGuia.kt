package com.titanskeyboard.keyboard.guia

import android.app.KeyguardManager
import android.content.Context
import com.titanskeyboard.keyboard.AjustesBarra
import com.titanskeyboard.keyboard.Interfaz
import com.titanskeyboard.keyboard.R

/**
 * 1.2.0 · Atajo de Accesibilidad, burbuja y menú dorado: el estado compartido (en memoria, nunca en disco) y las
 * reglas puras que deciden qué se ve. Todo en el hilo principal.
 */
object EnlaceGuia {
    /** Avisos de cambio de estado (la burbuja se esconde o aparece). */
    private val oyentes = LinkedHashSet<() -> Unit>()

    fun observar(oyente: () -> Unit) { oyentes += oyente }

    fun dejarDeObservar(oyente: () -> Unit) { oyentes -= oyente }

    private fun avisar() = oyentes.toList().forEach { it() }

    /** La escucha propia de la meta está abierta (la burbuja late más rápido). */
    var escuchando: Boolean = false
        set(valor) {
            if (field == valor) return
            field = valor
            avisar()
        }

    /** El teclado Titans está a la vista (la burbuja se esconde para no taparlo). */
    var tecladoVisible: Boolean = false
        set(valor) {
            if (field == valor) return
            field = valor
            avisar()
        }

    /** Modo privado del teclado (el escudo): la guía y la traducción no usan la IA ni la nube. */
    fun privado(contexto: Context): Boolean = try {
        AjustesBarra.privado(contexto.getSharedPreferences(AjustesGuia.ARCHIVO, Context.MODE_PRIVATE))
    } catch (_: RuntimeException) {
        true
    }

    fun bloqueado(contexto: Context): Boolean = try {
        contexto.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == true
    } catch (_: RuntimeException) {
        true
    }

    fun avisoPrivado(contexto: Context): String = contexto.getString(R.string.tkg_guia_privado)

    /** Un aviso corto en pantalla (sin voz). */
    fun aviso(contexto: Context, texto: String) {
        runCatching {
            android.widget.Toast.makeText(contexto.applicationContext, texto, android.widget.Toast.LENGTH_LONG).show()
        }
    }

    /**
     * El atajo de Accesibilidad o un toque a la burbuja: con el teléfono bloqueado no hace nada; con la guía apagada
     * solo avisa; si no, abre el menú dorado ([menu]) o, 1.3.0, la sesión con el oído vivo ([vivo]) si «Escuchar entre
     * tareas» está encendido.
     */
    fun alAtajo(contexto: Context, menu: () -> Unit, vivo: (() -> Unit)? = null) {
        val ajustes = AjustesGuia(contexto)
        val conVivo = vivo != null && ajustes.escuchaViva
        when (ReglasAtajo.de(ajustes.guiaEncendida, bloqueado(contexto), vivo = conVivo)) {
            ReglasAtajo.Camino.NADA -> Unit
            ReglasAtajo.Camino.AVISO_GUIA_APAGADA -> aviso(contexto, Interfaz.t(
                "Enciende «Guía de pantalla» en los Ajustes de Titans Keyboard.",
                "Turn on “Screen guide” in Titans Keyboard settings.",
            ))
            ReglasAtajo.Camino.MENU_DORADO -> menu()
            ReglasAtajo.Camino.SESION_VIVA -> vivo?.invoke() ?: menu()
        }
    }
}

/** Qué hace el atajo de Accesibilidad (o la burbuja). Pura. */
object ReglasAtajo {
    enum class Camino {
        NADA,
        AVISO_GUIA_APAGADA,
        MENU_DORADO,
        /**
         * 1.3.0 · Con «Escuchar entre tareas» encendido: la sesión con el oído vivo del teclado (sin menú; «lee mi
         * pantalla» y «tradúcelo» se piden por voz).
         */
        SESION_VIVA,
    }

    fun de(guiaEncendida: Boolean, bloqueado: Boolean, vivo: Boolean = false): Camino = when {
        bloqueado -> Camino.NADA
        !guiaEncendida -> Camino.AVISO_GUIA_APAGADA
        QuienEscucha.de(vivoEncendido = vivo) == QuienEscucha.Oido.VIVO -> Camino.SESION_VIVA
        else -> Camino.MENU_DORADO
    }

    /** Opciones del menú dorado que no se permiten en Modo privado (usan la IA o la nube). */
    fun menuPermitido(opcion: MenuDorado.Opcion, privado: Boolean): Boolean =
        !privado || opcion == MenuDorado.Opcion.LEER || opcion == MenuDorado.Opcion.PARAR
}

/** ¿Se ve la burbuja de la guía? Dónde va. Pura. */
object ReglasBurbuja {
    fun visible(
        guiaEncendida: Boolean,
        servicioConectado: Boolean,
        burbujaEncendida: Boolean,
        tecladoVisible: Boolean,
        bloqueado: Boolean = false,
    ): Boolean = guiaEncendida && servicioConectado && burbujaEncendida && !tecladoVisible && !bloqueado

    /** La posición guardada (fracción 0..1 de la pantalla) → píxeles, sin salirse de la pantalla. */
    fun posicion(fx: Float, fy: Float, ancho: Int, alto: Int, tamano: Int): Pair<Int, Int> {
        val maxX = (ancho - tamano).coerceAtLeast(0)
        val maxY = (alto - tamano).coerceAtLeast(0)
        val x = (fx.coerceIn(0f, 1f) * maxX).toInt().coerceIn(0, maxX)
        val y = (fy.coerceIn(0f, 1f) * maxY).toInt().coerceIn(0, maxY)
        return x to y
    }

    /** Píxeles → fracción 0..1 para guardar (así sirve igual con el Fold abierto o cerrado). */
    fun fraccion(x: Int, y: Int, ancho: Int, alto: Int, tamano: Int): Pair<Float, Float> {
        val maxX = (ancho - tamano).coerceAtLeast(1)
        val maxY = (alto - tamano).coerceAtLeast(1)
        return (x.toFloat() / maxX).coerceIn(0f, 1f) to (y.toFloat() / maxY).coerceIn(0f, 1f)
    }
}

/**
 * La escucha de la meta desde el menú dorado ([EscucharMetaActivity]). Pura, con el tiempo inyectado:
 * - Si no se oye nada en [SILENCIO_MS] (12 s), se cancela y se cierra.
 * - Cuando ya hay texto y pasan [PAUSA_FIN_MS] sin cambios, se termina y se usa lo dicho.
 * - Nunca más de [MAXIMO_MS].
 */
class EscuchaMeta(
    private val inicio: Long,
    /** Sin oír nada en este tiempo: CANCELAR (la ventanita se cierra; el oído vivo reabre en silencio). */
    private val sinVozMs: Long = SILENCIO_MS,
    /** Tope de un turno con voz. */
    private val maximoMs: Long = MAXIMO_MS,
    /** 1.3.0 · El tope cuenta desde la primera palabra (oído vivo) y no desde que se abrió el micrófono. */
    private val maximoDesdeVoz: Boolean = false,
) {
    enum class Accion { SEGUIR, TERMINAR, CANCELAR }

    private val confirmados = ArrayList<String>()
    private var parcial = ""
    private var ultimoCambio = inicio
    private var primeraVoz: Long? = null

    /** 1.3.0 · Cuándo empezó a hablar (para la ventana del «sí» del oído vivo). */
    val empezo: Long? get() = primeraVoz

    val texto: String get() = (confirmados + parcial).map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")

    fun parcial(valor: String, ahora: Long) {
        if (valor.trim() == parcial.trim()) return
        parcial = valor
        if (valor.isNotBlank()) {
            ultimoCambio = ahora
            if (primeraVoz == null) primeraVoz = ahora
        }
    }

    fun confirmado(valor: String, ahora: Long) {
        if (valor.isBlank()) return
        confirmados += valor.trim()
        parcial = ""
        ultimoCambio = ahora
        if (primeraVoz == null) primeraVoz = ahora
    }

    fun revisar(ahora: Long): Accion = when {
        texto.isBlank() -> {
            val limite = if (maximoDesdeVoz) sinVozMs else minOf(sinVozMs, maximoMs)
            if (ahora - inicio >= limite) Accion.CANCELAR else Accion.SEGUIR
        }
        ahora - (if (maximoDesdeVoz) primeraVoz ?: inicio else inicio) >= maximoMs -> Accion.TERMINAR
        ahora - ultimoCambio >= PAUSA_FIN_MS -> Accion.TERMINAR
        else -> Accion.SEGUIR
    }

    companion object {
        const val SILENCIO_MS = 12_000L
        const val PAUSA_FIN_MS = 1_800L
        const val MAXIMO_MS = 30_000L
    }
}
