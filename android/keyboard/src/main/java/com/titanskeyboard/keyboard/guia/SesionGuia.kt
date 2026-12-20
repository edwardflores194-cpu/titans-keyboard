package com.titanskeyboard.keyboard.guia

import com.titanskeyboard.keyboard.Interfaz

/**
 * 1.3.0 · Lo que se ve y se oye de la guía en cada momento (un solo estado para toda la sesión).
 * - [ESCUCHANDO]: el micrófono está abierto para tu orden (anillo dorado con onda suave).
 * - [PENSANDO]: mira la pantalla o espera a la IA (anillo que gira lento; a los 3 s, «Un momento»).
 * - [ACTUANDO]: va a tocar, abrir o desplazar (la flechita viaja al botón y hace una ondita al tocarlo).
 * - [ESPERANDO_ORDEN]: terminó lo suyo y espera que hables o que toques algo (flechita quieta y tenue).
 * - [APAGADA]: no hay sesión (no se ve nada).
 */
enum class FaseConversacion { ESCUCHANDO, PENSANDO, ACTUANDO, ESPERANDO_ORDEN, APAGADA }

/** Por qué se cerró la sesión. */
enum class CierreSesion {
    /** «Ya», «para», «terminé», «listo, gracias», «cállate» (o «Parar la guía» del menú). */
    VOZ,
    /** Se tocó el atajo de Accesibilidad otra vez. */
    ATAJO,
    /** Unos 20 s sin que hables (o el oído no volvió). */
    SILENCIO,
    /** El tope de duración de la sesión (Ajustes). */
    TIEMPO,
    /** El tope de tareas por sesión. */
    TAREAS,
    BLOQUEO,
    LLAMADA,
    PRIVADO,
    /** Falta la Accesibilidad o la IA: seguir no serviría. */
    SIN_SERVICIO,
    /** Una tarea sola (la meta dictada con el teclado, sin modo conversación): terminó y no hay sesión que seguir. */
    UNA_TAREA,
    /** 1.3.0 · Oído vivo: otra app empezó a usar el micrófono. */
    OTRO_MICROFONO,
    /** 1.3.0 · Oído vivo: el micrófono no abrió dos veces seguidas o el sistema detuvo el servicio. */
    SIN_MICROFONO,
    /** 1.3.0 (revisión) · Oído vivo: el servicio no arrancó a los 3 s del toque. */
    NO_ARRANCO,
    /** 1.3.0 (revisión) · Oído vivo: Android solo dio silencio (sin permiso de micrófono con la app de fondo). */
    MICROFONO_DE_FONDO,
}

/**
 * 1.3.0 · Modo conversación de la Guía de pantalla: la máquina de estados (pura, se prueba sin teléfono).
 *
 * Hilo: SOLO el principal. [ControlGuia] la usa desde el hilo principal (el atajo, el Handler de su reloj, la
 * ventanita de escucha y el oído vivo llegan ahí o se pasan con `post`); la lectura de la pantalla, que
 * va en otro hilo, devuelve su resultado con `post` antes de tocarla. Por eso no lleva cerrojos.
 *
 * ESCUCHANDO → PENSANDO → ACTUANDO → ESPERANDO_ORDEN («Hecho. ¿Qué sigo?») → ESCUCHANDO… hasta que se cierra con la
 * voz, el atajo, el silencio, el tope de tiempo o de tareas, o SIEMPRE al bloquearse el teléfono, en una llamada o en
 * Modo privado (las reglas de seguridad de la guía no cambian: esto solo decide si se vuelve a escuchar).
 */
class SesionGuia(
    private val reloj: () -> Long,
    private val duracionMs: () -> Long = { DURACION_FABRICA_MS },
    /** 1.3.0 · Silencio con el oído vivo abierto antes de desconectarse (Ajustes: 15, 30 o 60 s). */
    private val silencioVivoMs: () -> Long = { SILENCIO_VIVO_FABRICA_MS },
) {
    var fase = FaseConversacion.APAGADA
        private set
    /** Modo conversación (la escucha propia y el oído vivo). Si no, es una sola tarea (la meta dictada con el teclado). */
    var conversacion = false
        private set
    /**
     * 1.3.0 · El oído es el del propio teclado en modo live (servicio en primer plano). Se queda con su
     * valor tras cerrar (así quien cierra sabe qué apagar); se vuelve a fijar al abrir la siguiente sesión.
     */
    var viva = false
        private set
    /** 1.3.0 (revisión) · Número de la sesión (sube con cada sesión nueva): el servicio sabe si sigue siendo la suya. */
    var numero = 0
        private set
    var tareas = 0
        private set
    var ultimoCierre: CierreSesion? = null
        private set
    private var desde = 0L
    private var faseDesde = 0L

    val activa: Boolean get() = fase != FaseConversacion.APAGADA

    /** Cuánto lleva en la fase actual (para «Un momento» a los 3 s pensando). */
    fun enFaseMs(): Long = if (activa) reloj() - faseDesde else 0L

    private fun abrir(viva: Boolean = false) {
        if (activa) return
        numero++
        desde = reloj()
        tareas = 0
        conversacion = false
        ultimoCierre = null
        this.viva = viva
    }

    /**
     * 1.3.0 · Un toque al atajo con «Escuchar entre tareas»: empieza la sesión con el oído vivo.
     * Siempre es conversación. Falso si ya había una sesión (no se mezclan dos oídos).
     */
    fun empezarViva(): Boolean {
        if (activa) return false
        abrir(viva = true)
        conversacion = true
        pasar(FaseConversacion.ESPERANDO_ORDEN) // hasta que el micrófono abra de verdad (tras el pip)
        return true
    }

    /**
     * 1.3.0 · El oído vivo abrió un turno. Si la guía espera a la persona (un «sí», que toque…), el letrero sigue
     * diciendo eso; si no (entre tareas), «Escuchando».
     */
    fun oidoVivoAbierto(guiaEsperaPersona: Boolean) {
        if (!activa || !viva || guiaEsperaPersona) return
        pasar(FaseConversacion.ESCUCHANDO)
    }

    private fun pasar(nueva: FaseConversacion) {
        if (fase != nueva) faseDesde = reloj()
        fase = nueva
    }

    /** Se abrió el micrófono para una orden (la ventanita de escucha propia). */
    fun escuchar() {
        abrir()
        pasar(FaseConversacion.ESCUCHANDO)
    }

    /**
     * Llegó una orden (lo que oyó la escucha propia, el oído vivo o el dictado del teclado). [conversacion]: la escucha
     * propia y el oído vivo son modo conversación (se recuerda toda la sesión); la meta dictada con el teclado, no.
     */
    fun orden(conversacion: Boolean) {
        abrir()
        if (conversacion) this.conversacion = true
        pasar(FaseConversacion.PENSANDO)
    }

    /**
     * Cada cambio de la guía. Devuelve el cierre si con esto la sesión se apaga (null si sigue o ya estaba apagada).
     * LISTA = una tarea más (con tope); DETENIDA se mira por [fin].
     */
    fun alBucle(faseGuia: FaseGuia, fin: FinGuia?): CierreSesion? {
        if (!activa) return null
        when (faseGuia) {
            FaseGuia.PIDIENDO -> pasar(FaseConversacion.PENSANDO)
            FaseGuia.ACTUANDO -> pasar(FaseConversacion.ACTUANDO)
            FaseGuia.ESPERA_TOQUE, FaseGuia.ESPERA_ESCRITURA, FaseGuia.ESPERA_CAMBIO, FaseGuia.ESPERA_SI ->
                pasar(FaseConversacion.ESPERANDO_ORDEN)
            FaseGuia.LISTA, FaseGuia.DETENIDA -> {
                val cierre = cierrePorFin(faseGuia, fin)
                if (cierre != null) {
                    cerrar(cierre)
                    return cierre
                }
                if (faseGuia == FaseGuia.LISTA) tareas++
                if (tareas >= MAXIMO_TAREAS) {
                    cerrar(CierreSesion.TAREAS)
                    return CierreSesion.TAREAS
                }
                pasar(FaseConversacion.ESPERANDO_ORDEN)
            }
            FaseGuia.INACTIVA -> Unit
        }
        return null
    }

    private fun cierrePorFin(faseGuia: FaseGuia, fin: FinGuia?): CierreSesion? = when (fin ?: if (faseGuia == FaseGuia.LISTA) FinGuia.HECHO else FinGuia.FALLO) {
        FinGuia.PARADA -> CierreSesion.VOZ
        FinGuia.BLOQUEADO -> CierreSesion.BLOQUEO
        FinGuia.LLAMADA -> CierreSesion.LLAMADA
        FinGuia.PRIVADO -> CierreSesion.PRIVADO
        FinGuia.SIN_SERVICIO -> CierreSesion.SIN_SERVICIO
        FinGuia.HECHO, FinGuia.FALLO -> if (conversacion) null else CierreSesion.UNA_TAREA
    }

    /** Cada segundo mientras está activa. Devuelve el cierre si toca apagarla. */
    fun tic(): CierreSesion? {
        if (!activa) return null
        val ahora = reloj()
        val cierre = when {
            ahora - desde >= duracionMs().coerceAtLeast(MINIMA_MS) -> CierreSesion.TIEMPO
            fase == FaseConversacion.ESCUCHANDO && ahora - faseDesde >= escuchaMaxima() -> CierreSesion.SILENCIO
            fase == FaseConversacion.ESPERANDO_ORDEN && ahora - faseDesde >= ESPERA_SOLO_MS ->
                CierreSesion.SILENCIO
            else -> null
        } ?: return null
        cerrar(cierre)
        return cierre
    }

    /** 1.3.0 · Con el oído vivo, el silencio que escogió la persona (micrófono abierto: menos que el minuto de antes). */
    private fun escuchaMaxima(): Long =
        if (viva) silencioVivoMs().coerceIn(SILENCIOS_VIVO_S.first() * 1_000L, SILENCIOS_VIVO_S.last() * 1_000L)
        else ESCUCHA_MAX_MS

    /** Se apaga. Falso si ya estaba apagada. */
    fun cerrar(cierre: CierreSesion): Boolean {
        if (!activa) return false
        fase = FaseConversacion.APAGADA
        ultimoCierre = cierre
        conversacion = false
        return true
    }

    /**
     * ¿La sesión sigue escuchando después de decir esto («¿Qué sigo?»)? Solo en modo conversación y con la sesión
     * abierta (una tarea que terminó y sigue la sesión, o la guía esperando a la persona).
     */
    val sigueEscuchando: Boolean get() = activa && conversacion

    companion object {
        const val DURACION_FABRICA_MS = 10 * 60_000L
        /** Las duraciones que se pueden escoger en Ajustes. */
        val DURACIONES_MIN = listOf(5, 10, 20)
        const val MINIMA_MS = 60_000L
        const val MAXIMO_TAREAS = 20
        /** Si no llega ninguna orden tras abrir la escucha, la sesión se apaga sola. */
        const val ESCUCHA_MAX_MS = 25_000L
        /** Con la ventanita (hay que tocar el atajo para hablar): un minuto esperando y se apaga. */
        const val ESPERA_SOLO_MS = 60_000L
        /** Pensando más que esto: «Un momento». */
        const val UN_MOMENTO_MS = 3_000L
        /** 1.3.0 · Silencio con el micrófono vivo abierto: 30 s de fábrica (60 era para tocar el atajo). */
        const val SILENCIO_VIVO_FABRICA_MS = 30_000L
        /** Los silencios que se pueden escoger en Ajustes (segundos). */
        val SILENCIOS_VIVO_S = listOf(15, 30, 60)

        /** Lo que se dice al cerrar (null = nada: «para» y el atajo callan; bloqueo y llamada, en silencio). */
        fun mensaje(cierre: CierreSesion, minutos: Int): String? = when (cierre) {
            CierreSesion.SILENCIO -> Interfaz.t("Me desconecto.", "I’m disconnecting.")
            CierreSesion.TIEMPO -> Interfaz.t(
                "Llegamos al tope de $minutos minutos de la guía. Me desconecto.",
                "We reached the $minutos-minute limit for the guide. I’m disconnecting.",
            )
            CierreSesion.TAREAS -> Interfaz.t(
                "Llegamos al tope de $MAXIMO_TAREAS tareas seguidas. Me desconecto.",
                "We reached the limit of $MAXIMO_TAREAS tasks in a row. I’m disconnecting.",
            )
            CierreSesion.OTRO_MICROFONO -> Interfaz.t(
                "Otra app empezó a usar el micrófono. Me desconecto.",
                "Another app started using the microphone. I’m disconnecting.",
            )
            CierreSesion.SIN_MICROFONO -> Interfaz.t(
                "Se cerró el micrófono de la guía. Me desconecto.",
                "The guide’s microphone closed. I’m disconnecting.",
            )
            CierreSesion.NO_ARRANCO -> Interfaz.t(
                "No pude abrir el micrófono de la guía. Me desconecto.",
                "I couldn’t open the guide’s microphone. I’m disconnecting.",
            )
            CierreSesion.MICROFONO_DE_FONDO -> Interfaz.t(
                "Android no le dio el micrófono a la guía con la app de fondo. Me desconecto. Apaga «Escuchar entre tareas» para usar la ventanita.",
                "Android didn’t give the guide the microphone in the background. I’m disconnecting. Turn off “Listen between tasks” to use the small window.",
            )
            else -> null
        }

        /** Lo que se añade al final de una tarea hecha cuando la sesión sigue. [viva]: oye el oído vivo (no hay que tocar nada). */
        fun queSigo(viva: Boolean): String = if (viva) Interfaz.t("¿Qué sigo?", "What’s next?")
        else Interfaz.t("¿Qué sigo? Toca el atajo para hablarme.", "What’s next? Tap the shortcut to talk to me.")
    }
}

/** 1.3.0 · Cómo se dibuja el estado. */
enum class FormaEstado {
    /** Anillo dorado con una onda suave (escuchando). */
    ONDA,
    /** Anillo que gira lento (pensando). */
    GIRA,
    /** La flechita viaja al botón (actuando). */
    CURSOR,
    /** Flechita quieta y tenue (esperando tu orden). */
    CURSOR_TENUE,
    /** Nada en pantalla. */
    NADA,
}

/** Lo que muestra el estado visible: forma, texto corto y lo que anuncia TalkBack. */
data class VistaEstado(val forma: FormaEstado, val texto: String, val anuncio: String)

/** 1.3.0 · Del estado de la sesión y de la guía a lo que se ve. Pura. */
object EstadoVisible {
    fun de(fase: FaseConversacion, estadoGuia: EstadoGuia?, pensandoMs: Long = 0L): VistaEstado = when (fase) {
        FaseConversacion.APAGADA -> VistaEstado(FormaEstado.NADA, "", Interfaz.t("Guía apagada", "Guide off"))
        FaseConversacion.ESCUCHANDO -> Interfaz.t("Escuchando", "Listening").let { VistaEstado(FormaEstado.ONDA, it, it) }
        FaseConversacion.PENSANDO -> {
            val texto = if (pensandoMs >= SesionGuia.UN_MOMENTO_MS) Interfaz.t("Un momento…", "One moment…")
            else Interfaz.t("Pensando", "Thinking")
            VistaEstado(FormaEstado.GIRA, texto, Interfaz.t("Pensando", "Thinking"))
        }
        FaseConversacion.ACTUANDO -> {
            val texto = estadoGuia?.etiqueta?.takeIf { it.isNotBlank() } ?: Interfaz.t("Actuando", "Working")
            VistaEstado(FormaEstado.CURSOR, texto, texto)
        }
        FaseConversacion.ESPERANDO_ORDEN -> {
            val texto = when (estadoGuia?.fase) {
                FaseGuia.ESPERA_SI -> Interfaz.t("¿Lo toco? Di «sí» o «no»", "Should I? Say “yes” or “no”")
                FaseGuia.ESPERA_TOQUE -> Interfaz.t("Tu turno: toca o dime", "Your turn: tap or tell me")
                FaseGuia.ESPERA_ESCRITURA -> Interfaz.t("Escribe y di «continúa»", "Type and say “continue”")
                FaseGuia.ESPERA_CAMBIO -> Interfaz.t("Esperando la pantalla", "Waiting for the screen")
                else -> Interfaz.t("¿Qué sigo?", "What’s next?")
            }
            VistaEstado(FormaEstado.CURSOR_TENUE, texto, Interfaz.t("Esperando tu orden: ", "Waiting for you: ") + texto)
        }
    }
}

/**
 * 1.3.0 (revisión) · Qué hace el atajo con una sesión abierta. Pura.
 * - Con la ventanita, si la guía espera a la persona (entre tareas o esperando que toque, escriba o diga «sí»), el
 *   atajo es para HABLAR (sin el oído vivo el teclado no tiene un oído abierto).
 * - En cualquier otro caso con sesión o guía activa (piensa, actúa, o el oído vivo está abierto), CORTAR al instante.
 */
object AtajoEnSesion {
    enum class Que { HABLAR, CORTAR, NADA }

    fun de(
        sesionActiva: Boolean, bucleActiva: Boolean, esperaPersona: Boolean, fase: FaseConversacion,
        viva: Boolean = false,
    ): Que {
        if (!sesionActiva && !bucleActiva) return Que.NADA
        // 1.3.0 · Con el oído vivo no hace falta tocar para hablar: el atajo siempre corta la sesión.
        if (sesionActiva && viva) return Que.CORTAR
        val esperando = (!bucleActiva && fase == FaseConversacion.ESPERANDO_ORDEN) || (bucleActiva && esperaPersona)
        return if (sesionActiva && esperando) Que.HABLAR else Que.CORTAR
    }
}

/**
 * 1.3.0 (revisión) · El borrador que «insértalo» puede poner en el campo: SOLO el que dejó la acción de escribir de la
 * guía (nunca el texto de «Lee mi pantalla» ni el de «Tradúcelo»). Pura; vive en el hilo principal con [ControlGuia].
 */
class BorradorGuia {
    private var borrador: String? = null

    /** La guía dejó un borrador para escribir (ESCRIBIR que no era una dirección web). */
    fun deEscritura(texto: String) { borrador = texto }

    /** El panel muestra otra cosa (la pantalla leída o su traducción) o se cerró: ya no hay borrador. */
    fun olvidar() { borrador = null }

    /** Lo que se puede insertar si el panel sigue mostrando ESE borrador; si no, null. */
    fun paraInsertar(enPanel: String?): String? = borrador?.takeIf { !it.isBlank() && it == enPanel }
}

/**
 * 1.3.0 (revisión) · «Toca enviar» tras insertar, un instante después. Se cancela con «para», el atajo, el bloqueo o el
 * cierre de la sesión, y además, al llegar su hora, solo arranca si [sigue] (la sesión sigue abierta). Pura.
 */
class EnvioDiferido(private val programar: (ms: Long, accion: () -> Unit) -> com.titanskeyboard.keyboard.CancelarNube) {
    private var pendiente: com.titanskeyboard.keyboard.CancelarNube? = null

    val esperando: Boolean get() = pendiente != null

    fun programar(ms: Long, sigue: () -> Boolean, accion: () -> Unit) {
        cancelar()
        pendiente = programar(ms) {
            pendiente = null
            if (sigue()) accion()
        }
    }

    fun cancelar() {
        pendiente?.cancelar()
        pendiente = null
    }
}
