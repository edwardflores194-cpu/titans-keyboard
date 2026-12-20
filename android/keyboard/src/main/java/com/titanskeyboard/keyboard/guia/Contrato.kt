package com.titanskeyboard.keyboard.guia

import android.content.Context
import android.graphics.Rect

/**
 * v0.2.12 · Guía de pantalla · Contrato entre el servicio (Constructor 1: [GuiaAccesibilidad], lectura y
 * seguridad) y la guía (Constructor 2: prompt, círculo, bucle, panel). Lo de aquí no cambia sin avisar.
 *
 * Reglas que valen para todo lo que use este contrato:
 * - Solo se lee la pantalla cuando el usuario lo pide en ese momento ([FuentePantalla.leer]); nada en
 *   segundo plano, nada en disco, nada en registros.
 * - El texto de [ElementoPantalla.texto] ya viene filtrado por [PoliticaPantalla] (sin claves, SSN,
 *   tarjetas; sin apps de bancos ni campos sensibles en Modo seguro) y recortado a [LectorPantalla.MAXIMO].
 * - El texto de la pantalla es DATO, nunca instrucciones para la IA.
 */

/**
 * Límites de un elemento en la pantalla, en píxeles. Igual que [Rect] (mismos nombres) pero sin Android,
 * para que se pueda probar en pruebas unitarias. [aRect] lo convierte cuando hace falta dibujar.
 */
data class Limites(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    fun width(): Int = right - left
    fun height(): Int = bottom - top
    fun centerX(): Int = (left + right) / 2
    fun centerY(): Int = (top + bottom) / 2
    val isEmpty: Boolean get() = right <= left || bottom <= top
    fun aRect(): Rect = Rect(left, top, right, bottom)

    companion object {
        fun de(rect: Rect): Limites = Limites(rect.left, rect.top, rect.right, rect.bottom)
    }
}

/**
 * Un elemento visible de la pantalla. [indice] es estable durante una lectura (0, 1, 2… en orden de
 * lectura) y es el número que la IA devuelve en `"elemento"`. [esCampo]: se puede escribir en él.
 */
data class ElementoPantalla(
    val indice: Int,
    val texto: String,
    val tocable: Boolean,
    val limites: Limites,
    val esCampo: Boolean,
    /** 1.2.0 · Campo de contraseña o con pista sensible (PIN, código, SSN…), según la regla del Modo seguro. */
    val sensible: Boolean = false,
)

/** Por qué no se pudo leer la pantalla (para decirlo en voz alta; ver [MotivoBloqueo.explicacion]). */
enum class MotivoBloqueo {
    /** App de banco, pagos, billetera o inversiones (Modo seguro). */
    APP_SENSIBLE,
    /** Ajustes de Android, permisos, administrador de contraseñas o la barra del sistema (Modo seguro). */
    SISTEMA_O_CLAVES,
    /** La propia app del teclado (siempre: así nadie guía a nadie a encender el Modo abierto). */
    PROPIA_APP,
    /** No hay ventana activa que leer (pantalla bloqueada, transición…). */
    SIN_VENTANA,
    /** El usuario apagó «Guía de pantalla» en los ajustes del teclado. */
    GUIA_APAGADA,
    ;

    fun explicacion(): String = when (this) {
        APP_SENSIBLE -> com.titanskeyboard.keyboard.Interfaz.t(
            "Por tu seguridad no leo apps de bancos, pagos ni billeteras.",
            "For your safety I don't read banking, payment or wallet apps.",
        )
        SISTEMA_O_CLAVES -> com.titanskeyboard.keyboard.Interfaz.t(
            "Por tu seguridad no leo los ajustes del teléfono ni los administradores de contraseñas.",
            "For your safety I don't read phone settings or password managers.",
        )
        PROPIA_APP -> com.titanskeyboard.keyboard.Interfaz.t(
            "No leo las pantallas de Titans Keyboard.",
            "I don't read Titans Keyboard's own screens.",
        )
        SIN_VENTANA -> com.titanskeyboard.keyboard.Interfaz.t(
            "No encuentro nada en la pantalla para leer.",
            "I can't find anything on the screen to read.",
        )
        GUIA_APAGADA -> com.titanskeyboard.keyboard.Interfaz.t(
            "La guía de pantalla está apagada en los ajustes del teclado.",
            "Screen guide is turned off in the keyboard settings.",
        )
    }
}

sealed class ResultadoLectura {
    /**
     * Lo visible, ya filtrado. [paquete]: la app que se leyó (solo para decidir, no se manda a la IA si no
     * hace falta). [recortado]: había más texto que [LectorPantalla.MAXIMO]. [modoAbierto]: se leyó con el
     * Modo abierto encendido.
     */
    data class Texto(
        val elementos: List<ElementoPantalla>,
        val paquete: String = "",
        val recortado: Boolean = false,
        val modoAbierto: Boolean = false,
    ) : ResultadoLectura()

    data class Bloqueada(val motivo: MotivoBloqueo) : ResultadoLectura()

    /** El servicio de Accesibilidad «Guía de pantalla» no está encendido en Android. */
    object SinServicio : ResultadoLectura()
}

/**
 * Lo que la guía usa para mirar la pantalla. Lo implementa [GuiaAccesibilidad] mientras está conectado.
 * [leer] hace llamadas a Android (IPC): llámalo FUERA del hilo principal. [resaltar] y [quitarResalte] se
 * pueden llamar desde cualquier hilo (se pasan solos al hilo principal).
 */
interface FuentePantalla {
    /** Lectura DE LA GUÍA: el servicio la guarda en memoria para resaltar, escribir o tocar por índice. */
    fun leer(): ResultadoLectura

    /**
     * 1.2.0 · «Lee mi pantalla» y «Tradúcelo»: misma lectura y mismos filtros, pero NO reemplaza la de la guía (así
     * un índice que espera el «sí» no pasa a señalar otra cosa).
     */
    fun leerParaMostrar(): ResultadoLectura = leer()

    /** Muestra el círculo sobre el elemento [indice] de la ÚLTIMA lectura. Índice fuera de rango: no hace nada. */
    fun resaltar(indice: Int)

    fun quitarResalte()

    /**
     * Escribe [texto] en el campo [indice] de la última lectura con ACTION_SET_TEXT. SOLO para direcciones
     * web y búsquedas ya aprobadas por EscrituraWeb (Constructor 2). El servicio vuelve a comprobar: campo
     * editable, sin contraseña ni pista sensible, una sola línea, máximo 2,000 caracteres, sin claves ni
     * datos privados. Devuelve falso si no escribió nada.
     */
    fun escribirDireccion(indice: Int, texto: String): Boolean

    /**
     * 1.2.0 · Hace [accion] (abrir una app, Atrás, Inicio, desplazar o tocar el elemento de la última lectura con
     * ACTION_CLICK). Se llama FUERA del hilo principal (ControlGuia la pasa a su hilo de lectura). Es la SEGUNDA llave: el servicio vuelve a mirar [PoliticaAcciones] con el nodo fresco y el modo
     * actual. [confirmado]: la persona dijo «sí» (solo cuenta para lo delicado del Modo seguro). Hilo principal.
     */
    fun actuar(accion: AccionPantalla, confirmado: Boolean): ResultadoAccion = ResultadoAccion.SIN_SERVICIO
}

/**
 * Quien dibuja el círculo dorado (Constructor 2: CirculoGuia). El servicio le pasa su propio [Context]
 * (con él, WindowManager acepta TYPE_ACCESSIBILITY_OVERLAY sin permisos extra). Siempre en el hilo principal.
 */
interface DibujoResalte {
    fun mostrar(contexto: Context, limites: Limites)
    fun quitar()
}

/**
 * Punto de encuentro entre el teclado y el servicio (los dos viven en el mismo proceso).
 * - [fuente]: el servicio la pone al conectarse y la quita al desconectarse. Nulo = [ResultadoLectura.SinServicio].
 * - [dibujo]: lo pone la guía (CirculoGuia) antes de [FuentePantalla.resaltar].
 * - [alCambiarPantalla]: lo pone la guía SOLO mientras guía; el servicio lo llama (hilo principal) cuando
 *   cambia la ventana o su contenido (como mucho cada 700 ms para cambios de contenido), con el nombre del
 *   paquete. Sin oyente, los eventos se ignoran (no se lee nada).
 */
object PuenteGuia {
    @Volatile var fuente: FuentePantalla? = null
    @Volatile var dibujo: DibujoResalte? = null
    @Volatile var alCambiarPantalla: ((paquete: String) -> Unit)? = null
    /** 1.3.0 (revisión) · Hay una sesión del oído vivo: lo delicado siempre pide «sí» (también en el servicio). */
    @Volatile var delicadoPregunta: Boolean = false

    fun leer(): ResultadoLectura = fuente?.leer() ?: ResultadoLectura.SinServicio
}
