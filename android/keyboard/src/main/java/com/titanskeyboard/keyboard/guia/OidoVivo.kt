package com.titanskeyboard.keyboard.guia

import java.text.Normalizer
import java.util.Locale

/**
 * 1.3.0 · Modo live de la guía: quién escucha (la parte pura, se prueba sin teléfono).
 * - Con «Escuchar entre tareas» encendido: el oído propio del teclado (un servicio en primer plano que solo existe
 *   durante la sesión, con la notificación «Guía escuchando» y su botón «Parar»).
 * - Con el interruptor apagado (de fábrica): la ventanita de siempre (un toque por tarea).
 */
object QuienEscucha {
    enum class Oido { VIVO, VENTANITA }

    fun de(vivoEncendido: Boolean): Oido = if (vivoEncendido) Oido.VIVO else Oido.VENTANITA
}

/**
 * 1.3.0 · Qué hace el oído vivo en cada momento. Lo consulta el servicio cada ~150 ms desde el hilo principal.
 * El micrófono solo se abre cuando la guía espera que hables (entre tareas o esperando un «sí», que toques o que
 * digas «continúa») y el teléfono NO está hablando (más una cola corta para el eco). Mientras piensa o actúa, cerrado.
 */
object OidoVivo {
    enum class Paso {
        /** El micrófono sigue cerrado (piensa, actúa, habla o falta la cola del eco). */
        ESPERAR,
        /** Abrir un turno de escucha (con su pip si venía de estar cerrado). */
        ABRIR,
        /** El turno abierto sigue. */
        MANTENER,
        /** Cerrar el turno abierto YA y tirar lo oído (empezó a hablar, a pensar o a actuar). */
        CERRAR_TURNO,
        /** La sesión ya no es viva o se apagó: el servicio se detiene. */
        TERMINAR,
    }

    fun paso(
        sesionActiva: Boolean,
        viva: Boolean,
        fase: FaseConversacion,
        bucleActiva: Boolean,
        esperaPersona: Boolean,
        vozLibre: Boolean,
        impedimento: Boolean,
        turnoAbierto: Boolean,
        /** La guía pide «Escribe y di continúa»: la persona escribe (o dicta con el teclado); el oído vivo no se abre. */
        esperaEscritura: Boolean = false,
        /** El dictado del teclado tiene (o está por tomar) el micrófono: el oído vivo se pausa y lo cede. */
        microfonoDelTeclado: Boolean = false,
    ): Paso {
        if (!sesionActiva || !viva || impedimento) return Paso.TERMINAR
        val toca = vozLibre && !esperaEscritura && !microfonoDelTeclado && when (fase) {
            FaseConversacion.ESCUCHANDO, FaseConversacion.ESPERANDO_ORDEN -> !bucleActiva || esperaPersona
            else -> false
        }
        return when {
            toca && turnoAbierto -> Paso.MANTENER
            toca -> Paso.ABRIR
            turnoAbierto -> Paso.CERRAR_TURNO
            else -> Paso.ESPERAR
        }
    }

    /**
     * El servicio se destruyó. Si no lo pidió la sesión (la cerró ella o «Parar»), fue el sistema: la sesión se apaga
     * y la capa se quita. Devuelve el cierre que toca, o null si no hay nada que cerrar.
     */
    fun alDestruirServicio(sesionActiva: Boolean, viva: Boolean, pedido: Boolean, mismaSesion: Boolean = true): CierreSesion? =
        if (sesionActiva && viva && !pedido && mismaSesion) CierreSesion.SIN_MICROFONO else null

    /**
     * Vigilante de arranque: pasado [ARRANQUE_MAX_MS] desde el toque, si la sesión viva número [numero] sigue abierta
     * y su servicio no arrancó, se cierra con [CierreSesion.NO_ARRANCO] (y lo dice). Null si no hay que hacer nada.
     */
    fun arranqueVencido(numero: Int, sesionActiva: Boolean, viva: Boolean, numeroSesion: Int, arrancado: Int?): CierreSesion? =
        if (sesionActiva && viva && numeroSesion == numero && arrancado != numero) CierreSesion.NO_ARRANCO else null

    /** Lo que espera el vigilante de arranque. */
    const val ARRANQUE_MAX_MS = 3_000L
    /** Tras pedir el micrófono el teclado, el oído vivo no lo vuelve a abrir en este tiempo (mientras lo toma). */
    const val PAUSA_TECLADO_MS = 3_000L

    /** Cuánto se espera tras el pip antes de abrir el micrófono (para no oír el propio pip). */
    const val TRAS_PIP_MS = 260L
    /** Cada cuánto mira el servicio si toca abrir, mantener o cerrar. */
    const val VIGIA_MS = 150L
    /**
     * Un turno sin oír nada se cierra y se reabre en silencio (sin pip). Más largo que el silencio más largo de la
     * sesión (60 s): la sesión se desconecta antes, así el motor no se vuelve a cargar a cada rato (gasta batería).
     */
    const val TURNO_SIN_VOZ_MS = 65_000L
}

/**
 * 1.3.0 · Eco: mientras el teléfono habla el micrófono está cerrado, y tras callarse espera [colaMs] (el sonido que
 * rebota en la habitación). Si la voz vuelve a sonar, todo empieza otra vez. Pura.
 */
class PausaEco(private val reloj: () -> Long, private val colaMs: Long = COLA_MS) {
    private var ultimaVoz = Long.MIN_VALUE / 2

    /** Se llama en cada vuelta con lo que hace la voz ahora. */
    fun voz(hablando: Boolean) {
        if (hablando) ultimaVoz = reloj()
    }

    /** ¿Ya se puede oír sin eco? */
    fun libre(hablando: Boolean): Boolean {
        voz(hablando)
        return !hablando && reloj() - ultimaVoz >= colaMs
    }

    companion object {
        const val COLA_MS = 450L
    }
}

/**
 * 1.3.0 · Turnos que terminan mal (el micrófono no abrió, se perdió la ruta…). Uno suelto puede pasar; dos seguidos y
 * la sesión se apaga para no quedarse con el micrófono a medias. Un turno bueno lo pone en cero. Pura.
 */
class FallosMicrofono(private val maximo: Int = MAXIMO) {
    var seguidos = 0
        private set

    /** Devuelve verdadero si con este fallo ya hay que apagar. */
    fun fallo(): Boolean {
        seguidos++
        return seguidos >= maximo
    }

    fun bien() { seguidos = 0 }

    companion object { const val MAXIMO = 2 }
}

/**
 * 1.3.0 (revisión) · ¿Otra app nos quitó el micrófono? Solo cuenta NUESTRA grabación silenciada por Android (otra app
 * con prioridad lo tomó). Una grabación ajena que no nos afecta (apps del sistema, un asistente de voz, la del
 * propio teclado) NO cierra la sesión: Android no deja saber de qué app es, así que no se adivina. [ajenas] se ignora a
 * propósito y queda solo para documentarlo en las pruebas. Pura.
 */
object OtroMicrofono {
    @Suppress("UNUSED_PARAMETER")
    fun de(ajenas: Int, silenciada: Boolean): Boolean = silenciada
}

/**
 * 1.3.0 (revisión) · Silencio digital: si al empezar un turno el micrófono solo entrega ceros exactos (nivel 0 durante
 * [MS]), Android no le dio el micrófono a la guía con la app de fondo (permiso «mientras se usa»). Un micrófono real
 * nunca da cero exacto. Pura.
 */
class SilencioDigital(private val ms: Long = MS) {
    private var desde: Long? = null
    private var algoSono = false

    /** Cada nivel que entrega el dictado. Devuelve verdadero cuando ya se sabe que es silencio digital. */
    fun nivel(amplitud: Float, ahora: Long): Boolean {
        if (algoSono) return false
        if (desde == null) desde = ahora
        if (amplitud > 0f) {
            algoSono = true
            return false
        }
        return ahora - desde!! >= ms
    }

    companion object { const val MS = 3_000L }
}

/**
 * 1.3.0 (revisión) · Con el oído vivo, un «sí» solo vale si la persona EMPEZÓ a decirlo dentro de [ms] desde que la
 * guía terminó de preguntar, y en la misma pregunta y la misma sesión (así una voz ajena tarde no aprueba nada). Pura.
 */
class VentanaSi(private val ms: Long = MS) {
    private var pregunta: Long? = null
    private var sesion = -1
    private var desde: Long? = null

    /** Cada vuelta del oído vivo: [vozLibre] = la pregunta ya terminó de sonar. */
    fun mirar(preguntaActual: Long?, numeroSesion: Int, vozLibre: Boolean, ahora: Long) {
        if (preguntaActual == null) {
            pregunta = null
            desde = null
            return
        }
        if (preguntaActual != pregunta || numeroSesion != sesion) {
            pregunta = preguntaActual
            sesion = numeroSesion
            desde = null
        }
        if (desde == null && vozLibre) desde = ahora
    }

    fun vale(preguntaActual: Long?, numeroSesion: Int, empezoAHablar: Long): Boolean {
        val inicio = desde ?: return false
        return preguntaActual != null && preguntaActual == pregunta && numeroSesion == sesion &&
            empezoAHablar >= inicio && empezoAHablar - inicio <= ms
    }

    companion object { const val MS = 8_000L }
}

/**
 * 1.3.0 · Órdenes que solo entiende el oído vivo, porque con él no hay menú dorado: «lee mi pantalla» y «tradúcelo».
 * Las dos usan lo de siempre («Lee mi pantalla» sin IA ni Internet; «Tradúcelo» con la traducción de siempre). Pura.
 */
object OrdenesVivas {
    enum class Orden { LEER, TRADUCIR }

    private val leer = setOf(
        "lee mi pantalla", "leeme la pantalla", "lee la pantalla", "lee esta pantalla", "leeme esto", "lee esto",
        "que dice mi pantalla", "que dice la pantalla", "que dice aqui",
        "read my screen", "read the screen", "read this", "read this screen", "what does my screen say",
    )
    private val traducir = setOf(
        "traducelo", "traduce", "traduce la pantalla", "traduce mi pantalla", "traduceme esto", "traduce esto",
        "translate", "translate it", "translate this", "translate the screen", "translate my screen",
    )
    private val saludos = setOf("ok", "okay", "oye", "por favor", "please", "hey")

    fun de(texto: String): Orden? {
        var t = Normalizer.normalize(texto.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("""\p{M}+"""), "")
            .replace(Regex("""[^\p{L}\p{N} ]+"""), " ")
            .replace(Regex("""\s+"""), " ").trim()
        if (t.isEmpty() || t.length > 60) return null
        for (s in saludos) {
            if (t.startsWith("$s ")) t = t.removePrefix("$s ").trim()
            if (t.endsWith(" $s")) t = t.removeSuffix(" $s").trim()
        }
        return when (t) {
            in leer -> Orden.LEER
            in traducir -> Orden.TRADUCIR
            else -> null
        }
    }
}
