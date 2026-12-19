package com.titanskeyboard.keyboard.guia

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.titanskeyboard.keyboard.Interfaz

/**
 * v0.2.12 · Guía de pantalla · Convierte el árbol de Accesibilidad en una lista corta de [ElementoPantalla].
 *
 * La parte de decidir ([extraer]) es pura y trabaja sobre [Nodo] (se prueba sin teléfono con nodos falsos).
 * [NodoAndroid] adapta un [AccessibilityNodeInfo] real. Reglas:
 * - Solo nodos visibles para el usuario y con límites en pantalla.
 * - Un nodo tocable o un campo es UN elemento: junta el texto de sus hijos no tocables (como lo lee TalkBack).
 * - Los textos sueltos fuera de algo tocable son elementos propios (para que la IA entienda la pantalla).
 * - Campos: contraseña → solo «campo de contraseña», sin contenido (los dos modos); privado (Modo seguro) →
 *   solo «campo privado»; normal → pista + contenido limpio.
 * - Todo pasa por [PoliticaPantalla.limpiar]. Tope total [MAXIMO] caracteres, [MAX_NODOS] nodos y
 *   [MAX_PROFUNDIDAD] niveles; lo que no cabe se corta y se marca recortado.
 */
object LectorPantalla {
    const val MAXIMO = 6_000
    const val MAX_NODOS = 1_500
    const val MAX_PROFUNDIDAD = 40
    private const val MAX_POR_ELEMENTO = 400

    /** Lo mínimo de un nodo de la pantalla. */
    interface Nodo {
        val texto: String?
        val descripcion: String?
        val pista: String?
        val clase: String?
        val tocable: Boolean
        val editable: Boolean
        val contrasena: Boolean
        val visible: Boolean
        val limites: Limites
        fun hijos(): List<Nodo>
    }

    /** [nodos] va en paralelo a [elementos] (mismo índice): solo lo usa el servicio para escribir o resaltar. */
    data class Lectura(val elementos: List<ElementoPantalla>, val recortado: Boolean, val nodos: List<Nodo> = emptyList())

    private class Cuenta(var nodos: Int = 0, var caracteres: Int = 0, var recortado: Boolean = false) {
        val origen = ArrayList<Nodo>()
    }

    fun extraer(raiz: Nodo, modoAbierto: Boolean): Lectura {
        val salida = ArrayList<ElementoPantalla>()
        val cuenta = Cuenta()
        recorrer(raiz, 0, modoAbierto, salida, cuenta)
        return Lectura(salida, cuenta.recortado, cuenta.origen)
    }

    private fun recorrer(nodo: Nodo, nivel: Int, abierto: Boolean, salida: MutableList<ElementoPantalla>, cuenta: Cuenta) {
        if (cuenta.recortado) return
        if (nivel > MAX_PROFUNDIDAD || ++cuenta.nodos > MAX_NODOS) {
            cuenta.recortado = true
            return
        }
        if (!nodo.visible || nodo.limites.isEmpty) return
        if (nodo.editable || nodo.contrasena) {
            agregar(textoDeCampo(nodo, abierto), tocable = true, esCampo = true, nodo, salida, cuenta, sensible = campoSensible(nodo))
            return // el contenido de un campo no se vuelve a recorrer
        }
        if (nodo.tocable) {
            val partes = ArrayList<String>()
            propio(nodo, abierto)?.let(partes::add)
            val tocablesDentro = ArrayList<Nodo>()
            juntarTexto(nodo, nivel + 1, abierto, partes, tocablesDentro, cuenta)
            agregar(partes.joinToString(" "), tocable = true, esCampo = false, nodo, salida, cuenta)
            for (h in tocablesDentro) recorrer(h, nivel + 1, abierto, salida, cuenta)
            return
        }
        propio(nodo, abierto)?.let { agregar(it, tocable = false, esCampo = false, nodo, salida, cuenta) }
        for (h in nodo.hijos()) recorrer(h, nivel + 1, abierto, salida, cuenta)
    }

    /** Texto de los descendientes no tocables; los tocables y campos de dentro se recorren aparte. */
    private fun juntarTexto(nodo: Nodo, nivel: Int, abierto: Boolean, partes: MutableList<String>, aparte: MutableList<Nodo>, cuenta: Cuenta) {
        if (nivel > MAX_PROFUNDIDAD) return
        for (h in nodo.hijos()) {
            if (++cuenta.nodos > MAX_NODOS) {
                cuenta.recortado = true
                return
            }
            if (!h.visible) continue
            if (h.tocable || h.editable || h.contrasena) {
                cuenta.nodos-- // se cuenta otra vez al recorrerlo
                aparte.add(h)
                continue
            }
            propio(h, abierto)?.let(partes::add)
            juntarTexto(h, nivel + 1, abierto, partes, aparte, cuenta)
        }
    }

    /** El texto que muestra el propio nodo (texto o, si no tiene, su descripción), ya limpio. */
    private fun propio(nodo: Nodo, abierto: Boolean): String? {
        val crudo = nodo.texto?.takeIf { it.isNotBlank() } ?: nodo.descripcion?.takeIf { it.isNotBlank() } ?: return null
        if (PoliticaPantalla.textoSensible(crudo, abierto)) return PoliticaPantalla.OCULTO_DATO
        return PoliticaPantalla.limpiar(espacios(crudo), abierto).takeIf { it.isNotBlank() }
    }

    private fun pistaDe(nodo: Nodo): String =
        listOfNotNull(nodo.pista, nodo.descripcion).filter { it.isNotBlank() }.distinct().joinToString(" · ")

    /** 1.2.0 · ¿Es de contraseña o sensible con la regla SEGURA (en los dos modos)? Para no tocar nada ahí. */
    internal fun campoSensible(nodo: Nodo): Boolean =
        PoliticaPantalla.campo(nodo.contrasena, pistaDe(nodo), modoAbierto = false) != PoliticaPantalla.Campo.NORMAL

    internal fun textoDeCampo(nodo: Nodo, abierto: Boolean): String {
        val pista = pistaDe(nodo)
        return when (PoliticaPantalla.campo(nodo.contrasena, pista, abierto)) {
            PoliticaPantalla.Campo.CONTRASENA -> Interfaz.t("[campo de contraseña]", "[password field]") +
                (if (pista.isNotBlank()) " " + PoliticaPantalla.limpiar(espacios(pista), abierto) else "")
            PoliticaPantalla.Campo.PRIVADO -> Interfaz.t("[campo privado]", "[private field]") +
                " " + PoliticaPantalla.limpiar(espacios(pista), abierto)
            PoliticaPantalla.Campo.NORMAL -> {
                val contenido = nodo.texto?.takeIf { it.isNotBlank() && it != nodo.pista }
                val base = Interfaz.t("[campo]", "[field]")
                listOfNotNull(base, pista.takeIf { it.isNotBlank() }?.let { PoliticaPantalla.limpiar(espacios(it), abierto) },
                    contenido?.let { "= " + PoliticaPantalla.limpiar(espacios(it), abierto) }).joinToString(" ")
            }
        }
    }

    private fun espacios(texto: String): String = texto.replace(Regex("\\s+"), " ").trim()

    private fun agregar(
        texto: String, tocable: Boolean, esCampo: Boolean, nodo: Nodo, salida: MutableList<ElementoPantalla>, cuenta: Cuenta,
        sensible: Boolean = false,
    ) {
        var t = texto.trim()
        if (t.isEmpty() && !tocable) return
        if (t.isEmpty()) t = Interfaz.t("[botón sin texto]", "[unlabeled button]")
        if (t.length > MAX_POR_ELEMENTO) t = t.take(MAX_POR_ELEMENTO - 1).trimEnd() + "…"
        val queda = MAXIMO - cuenta.caracteres
        if (queda <= 0) {
            cuenta.recortado = true
            return
        }
        if (t.length > queda) {
            t = t.take(queda)
            cuenta.recortado = true
        }
        cuenta.caracteres += t.length
        salida.add(ElementoPantalla(salida.size, t, tocable, nodo.limites, esCampo, sensible))
        cuenta.origen.add(nodo)
    }

    /** Adaptador de un nodo real. Los hijos se piden al recorrer (y Android los recicla solo desde la API 33). */
    class NodoAndroid(private val info: AccessibilityNodeInfo) : Nodo {
        override val texto: String? get() = info.text?.toString()
        override val descripcion: String? get() = info.contentDescription?.toString()
        override val pista: String?
            get() = listOfNotNull(info.hintText?.toString(), info.paneTitle?.toString())
                .filter { it.isNotBlank() }.joinToString(" ").ifEmpty { null }
        override val clase: String? get() = info.className?.toString()
        override val tocable: Boolean get() = info.isClickable || info.isLongClickable || info.isCheckable
        override val editable: Boolean get() = info.isEditable
        override val contrasena: Boolean get() = info.isPassword
        override val visible: Boolean get() = info.isVisibleToUser
        override val limites: Limites
            get() = Rect().also(info::getBoundsInScreen).let(Limites::de)

        override fun hijos(): List<Nodo> = (0 until info.childCount).mapNotNull { info.getChild(it)?.let(::NodoAndroid) }

        /** El nodo real, para escribir con ACTION_SET_TEXT (solo [GuiaAccesibilidad]). */
        internal val real: AccessibilityNodeInfo get() = info
    }
}
