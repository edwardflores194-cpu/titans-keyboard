package com.titanskeyboard.keyboard.guia

import com.titanskeyboard.keyboard.AyudaNube
import com.titanskeyboard.keyboard.CancelarNube
import com.titanskeyboard.keyboard.Idioma
import com.titanskeyboard.keyboard.Interfaz
import com.titanskeyboard.keyboard.PedidoNube
import java.text.Normalizer
import java.util.Locale

/** Lo que la guía lee de la pantalla, sin tipos de Android (en el teléfono lo adapta ControlGuia). */
sealed class Lectura {
    data class Elementos(val lista: List<Visible>) : Lectura()
    data class Bloqueada(val motivo: String) : Lectura()
    data object SinServicio : Lectura()
}

/** La pantalla, vista desde la guía (en el teléfono: el servicio de Accesibilidad y su círculo). */
interface PantallaGuia {
    /**
     * Solo se llama cuando la persona lo pidió (empezar, «continúa» o un cambio de pantalla durante la guía).
     * [alTerminar] una vez, en el hilo principal (en el teléfono la lectura va fuera de él).
     */
    fun leer(alTerminar: (Lectura) -> Unit)
    fun resaltar(indice: Int)
    fun quitarResalte()

    /** Escribe una dirección web o una búsqueda (ya aprobada por [EscrituraWeb]) en el campo [indice]. */
    fun escribirWeb(indice: Int, texto: String): Boolean = false
}

/** Lo que la guía muestra y dice. */
interface SalidaGuia {
    fun decir(texto: String, idioma: Idioma)
    fun callar()
    fun estado(estado: EstadoGuia)

    /** Un texto largo o un borrador para el panel con «Copiar» e «Insertar» (la persona decide). */
    fun mostrarTexto(texto: String)
}

enum class FaseGuia {
    INACTIVA,
    /** Esperando a la IA. */
    PIDIENDO,
    /** Hay un círculo: la persona toca y la pantalla cambia. */
    ESPERA_TOQUE,
    /** Círculo sobre un campo: la persona escribe y dice «continúa» (o se abre otra ventana). */
    ESPERA_ESCRITURA,
    /** Cargando, bloqueada, sin respuesta o «no puedo»: un cambio de pantalla o «continúa» sigue. */
    ESPERA_CAMBIO,
    LISTA,
    DETENIDA,
}

data class EstadoGuia(val fase: FaseGuia, val paso: Int, val meta: String, val mensaje: String, val proveedor: String?)

/**
 * 0.2.12 · Guía de pantalla: la máquina de estados (pura, se prueba sin teléfono ni red).
 *
 * pedir paso → círculo + voz → esperar a que la persona toque (cambio de pantalla) o diga «continúa» → pedir el
 * siguiente. Topes: [MAXIMO_PASOS] pasos por meta y [LLAMADAS_POR_MINUTO] llamadas a la IA por minuto. «Para»,
 * «ya» o «cancela» detienen todo. Sin proveedor o sin Internet lo DICE (nunca falla en silencio). La guía no toca
 * nada: solo resalta y habla. Lo único que puede escribir es una dirección o una búsqueda que dijo la persona.
 */
class BucleGuia(
    private val pantalla: () -> PantallaGuia?,
    private val ayuda: () -> AyudaNube?,
    private val salida: SalidaGuia,
    /** Programa [accion] dentro de [ms] en el hilo principal; devuelve con qué cancelarla. */
    private val programar: (ms: Long, accion: () -> Unit) -> CancelarNube,
    private val reloj: () -> Long = System::currentTimeMillis,
    private val idioma: () -> Idioma = { if (Interfaz.ingles) Idioma.EN else Idioma.ES },
) {
    var fase = FaseGuia.INACTIVA
        private set
    var meta = ""
        private set
    var pasos = 0
    private var sinAvance = 0 // 0.2.12: intentos seguidos sin un paso real (no_puedo, bloqueada, muy rápido)
        private set
    var proveedor: String? = null
        private set
    var ultimoMensaje = ""
        private set
    private val historial = ArrayList<String>()
    private var elementos: List<Visible> = emptyList()
    private var firma: String? = null
    private var turno = 0L
    private var pedido: CancelarNube? = null
    private var plazo: CancelarNube? = null
    private var pausa: CancelarNube? = null
    private val llamadas = ArrayDeque<Long>()

    val activa: Boolean get() = fase != FaseGuia.INACTIVA && fase != FaseGuia.LISTA && fase != FaseGuia.DETENIDA

    /** Empieza una meta nueva («guíame para…»). Corta cualquier guía anterior. */
    fun empezar(metaNueva: String) {
        cortar()
        val limpia = metaNueva.trim()
        meta = limpia.take(PromptGuia.MAXIMO_META)
        pasos = 0
        sinAvance = 0
        proveedor = null
        historial.clear()
        firma = null
        if (meta.isBlank()) {
            detener(Interfaz.t("Dime qué quieres hacer, por ejemplo: «guíame para abrir mi correo».",
                "Tell me what you want to do, for example: “guide me to open my email”."))
            return
        }
        pedirPaso()
    }

    /** «Continúa»: pide el siguiente paso aunque la pantalla no haya cambiado. */
    fun continuar() {
        if (fase == FaseGuia.INACTIVA || fase == FaseGuia.DETENIDA || fase == FaseGuia.PIDIENDO) return
        quitarCirculo()
        pedirPaso()
    }

    /** «Para», «ya», «cancela»: se calla, quita el círculo y corta la IA. */
    fun parar() {
        if (fase == FaseGuia.INACTIVA) return
        cortar()
        salida.callar()
        quitarCirculo()
        fase = FaseGuia.DETENIDA
        ultimoMensaje = Interfaz.t("Guía detenida.", "Guide stopped.")
        publicar()
    }

    /** Cierra sin decir nada (cambio de usuario, teclado destruido…). */
    fun olvidar() {
        cortar()
        quitarCirculo()
        fase = FaseGuia.INACTIVA
        meta = ""
        historial.clear()
        elementos = emptyList()
        firma = null
        llamadas.clear()
    }

    /**
     * Una orden dicha mientras la guía está activa. Devuelve verdadero si [texto] era una orden de la guía
     * (y entonces no se escribe en ningún lado).
     */
    fun orden(texto: String): Boolean {
        if (fase == FaseGuia.INACTIVA) return false
        return when (OrdenesGuia.de(texto)) {
            OrdenesGuia.Orden.CONTINUAR -> { continuar(); true }
            OrdenesGuia.Orden.PARAR -> { parar(); true }
            null -> false
        }
    }

    /**
     * Aviso del servicio de Accesibilidad: la pantalla cambió. [nuevaVentana]: se abrió otra ventana o pantalla
     * (no solo cambió un texto). Se espera [PAUSA_CAMBIO_MS] a que se asiente y solo se pide el siguiente paso si
     * lo que se ve es distinto de lo que se mandó la última vez.
     */
    fun pantallaCambio(nuevaVentana: Boolean = false) {
        val sirve = when (fase) {
            FaseGuia.ESPERA_TOQUE, FaseGuia.ESPERA_CAMBIO -> true
            FaseGuia.ESPERA_ESCRITURA -> nuevaVentana // escribir cambia el campo: no gasta llamadas
            else -> false
        }
        if (!sirve) return
        pausa?.cancelar()
        val mio = turno
        pausa = programar(PAUSA_CAMBIO_MS) {
            pausa = null
            if (mio == turno) revisarCambio()
        }
    }

    private fun esperando() =
        fase == FaseGuia.ESPERA_TOQUE || fase == FaseGuia.ESPERA_CAMBIO || fase == FaseGuia.ESPERA_ESCRITURA

    private fun revisarCambio() {
        if (!esperando()) return
        val fuente = pantalla() ?: return
        val mio = turno
        fuente.leer { lectura ->
            if (mio != turno || !esperando()) return@leer
            if (firmaDe(lectura) == firma) return@leer
            quitarCirculo()
            pedirPaso(lectura)
        }
    }

    private fun pedirPaso(yaLeida: Lectura? = null) {
        cancelarPedido()
        if (pasos >= MAXIMO_PASOS) {
            terminar(FaseGuia.DETENIDA, Interfaz.t(
                "Llegamos al tope de $MAXIMO_PASOS pasos. Si aún falta, pídeme «guíame» otra vez.",
                "We reached the limit of $MAXIMO_PASOS steps. If there’s more, ask me to guide you again.",
            ))
            return
        }
        if (yaLeida != null) {
            conLectura(yaLeida)
            return
        }
        val fuente = pantalla()
        if (fuente == null) {
            conLectura(Lectura.SinServicio)
            return
        }
        val mio = turno
        fase = FaseGuia.PIDIENDO
        ultimoMensaje = Interfaz.t("Mirando la pantalla…", "Looking at the screen…")
        publicar()
        fuente.leer { lectura -> if (mio == turno && fase == FaseGuia.PIDIENDO) conLectura(lectura) }
    }

    private fun conLectura(lectura: Lectura) {
        firma = firmaDe(lectura)
        when (lectura) {
            Lectura.SinServicio -> {
                terminar(FaseGuia.DETENIDA, Interfaz.t(
                    "Para guiarte enciende «Guía de pantalla» en los Ajustes del teclado.",
                    "To guide you, turn on “Screen guide” in the keyboard settings.",
                ))
                return
            }
            is Lectura.Bloqueada -> {
                fallar(Interfaz.t("No puedo ver esta pantalla: ", "I can’t see this screen: ") + lectura.motivo)
                return
            }
            is Lectura.Elementos -> if (lectura.lista.none { it.texto.isNotBlank() }) {
                esperarCambio(Interfaz.t("No veo nada en esta pantalla todavía. Di «continúa» cuando cargue.",
                    "I don’t see anything on this screen yet. Say “continue” when it loads."))
                return
            }
        }
        val lista = (lectura as Lectura.Elementos).lista
        val nube = ayuda()
        if (nube == null || !nube.encendida()) {
            val extra = nube?.avisoClaves()?.let { " $it" }.orEmpty()
            terminar(FaseGuia.DETENIDA, Interfaz.t(
                "Para guiarte necesito la IA conectada y con Internet. Ve a los Ajustes del teclado, Internet.",
                "To guide you I need the AI connected and the internet on. Go to the keyboard settings, Internet.",
            ) + extra)
            return
        }
        val ahora = reloj()
        while (llamadas.isNotEmpty() && ahora - llamadas.first() >= 60_000L) llamadas.removeFirst()
        if (llamadas.size >= LLAMADAS_POR_MINUTO) {
            fallar(Interfaz.t("Vamos muy rápido. Espera unos segundos y di «continúa».",
                "We’re going too fast. Wait a few seconds and say “continue”."))
            return
        }
        llamadas.addLast(ahora)
        elementos = lista
        val texto = PromptGuia.texto(meta, historial, lista)
        turno++
        val mio = turno
        fase = FaseGuia.PIDIENDO
        ultimoMensaje = Interfaz.t("Pensando el paso ${pasos + 1}…", "Working out step ${pasos + 1}…")
        publicar()
        var llego = false
        val cancelacion = nube.pedir(PedidoNube(texto, idioma(), traducir = false, guiarPantalla = true)) { respuesta ->
            if (mio != turno) return@pedir
            llego = true
            pedido = null
            plazo?.cancelar()
            plazo = null
            if (respuesta.texto == null) {
                esperarCambio(Interfaz.t("La IA no respondió. Revisa Internet y di «continúa».",
                    "The AI didn’t respond. Check the internet and say “continue”."))
                return@pedir
            }
            proveedor = respuesta.proveedor
            aplicar(PromptGuia.interpretar(respuesta.texto, lista))
        }
        if (!llego && mio == turno) {
            pedido = cancelacion
            plazo = programar(PLAZO_MS) {
                if (mio != turno || fase != FaseGuia.PIDIENDO) return@programar
                cancelarPedido()
                esperarCambio(Interfaz.t("La IA tardó demasiado. Di «continúa» para intentar otra vez.",
                    "The AI took too long. Say “continue” to try again."))
            }
        }
    }

    private fun aplicar(paso: PasoGuia) {
        val fuente = pantalla()
        when (paso.accion) {
            AccionGuia.TOCAR -> {
                pasos++
                sinAvance = 0
                historial += paso.dilo
                paso.elemento?.let { fuente?.resaltar(it) }
                fase = FaseGuia.ESPERA_TOQUE
                hablar(paso.dilo)
            }
            AccionGuia.ESCRIBIR -> {
                pasos++
                sinAvance = 0
                historial += paso.dilo
                val indice = checkNotNull(paso.elemento)
                fuente?.resaltar(indice)
                fase = FaseGuia.ESPERA_ESCRITURA
                val propuesto = paso.texto
                if (propuesto == null) {
                    hablar(paso.dilo)
                    return
                }
                val etiqueta = elementos.firstOrNull { it.indice == indice }?.texto.orEmpty()
                val escrito = EscrituraWeb.decidir(propuesto, etiqueta, meta) == EscrituraWeb.Destino.ESCRIBIR &&
                    fuente?.escribirWeb(indice, propuesto.trim()) == true
                if (escrito) {
                    hablar(paso.dilo + " " + Interfaz.t("Ya lo escribí; toca Ir o Buscar cuando quieras.",
                        "I typed it; tap Go or Search when you’re ready."))
                } else {
                    salida.mostrarTexto(propuesto)
                    hablar(paso.dilo + " " + Interfaz.t("Te dejé el texto en el teclado: toca Copiar o Insertar.",
                        "I left the text in the keyboard: tap Copy or Insert."))
                }
            }
            AccionGuia.ESPERAR -> {
                pasos++
                historial += paso.dilo
                esperarCambio(paso.dilo)
                // Si la pantalla carga sin avisar, se vuelve a mirar una vez más.
                pantallaCambio()
            }
            AccionGuia.LISTO -> terminar(FaseGuia.LISTA, paso.dilo)
            AccionGuia.NO_PUEDO -> fallar(paso.dilo)
        }
    }

    /** Un intento sin avance: tras [MAXIMO_SIN_AVANCE] seguidos la guía se apaga sola (no mira la pantalla sin fin). */
    private fun fallar(mensaje: String) {
        sinAvance++
        if (sinAvance >= MAXIMO_SIN_AVANCE) {
            terminar(FaseGuia.DETENIDA, mensaje + " " + Interfaz.t("Apagué la guía; pídeme «guíame» otra vez cuando quieras.",
                "I turned the guide off; ask me to “guide me” again whenever you want."))
            return
        }
        esperarCambio(mensaje)
    }

    private fun esperarCambio(mensaje: String) {
        fase = FaseGuia.ESPERA_CAMBIO
        hablar(mensaje)
    }

    private fun terminar(final: FaseGuia, mensaje: String) {
        cortar()
        quitarCirculo()
        fase = final
        hablar(mensaje)
    }

    private fun hablar(mensaje: String) {
        ultimoMensaje = mensaje
        publicar()
        salida.decir(mensaje, idioma())
    }

    private fun publicar() = salida.estado(EstadoGuia(fase, pasos, meta, ultimoMensaje, proveedor))

    private fun quitarCirculo() {
        pantalla()?.quitarResalte()
    }

    private fun cancelarPedido() {
        turno++
        val actual = pedido
        pedido = null
        plazo?.cancelar()
        plazo = null
        actual?.cancelar()
    }

    private fun cortar() {
        cancelarPedido()
        pausa?.cancelar()
        pausa = null
    }

    private fun detener(mensaje: String) = terminar(FaseGuia.DETENIDA, mensaje)

    private fun firmaDe(lectura: Lectura): String = when (lectura) {
        Lectura.SinServicio -> "S"
        is Lectura.Bloqueada -> "B:" + lectura.motivo
        is Lectura.Elementos -> "E:" + lectura.lista.joinToString("\u0001") { it.texto }.hashCode() + ":" + lectura.lista.size
    }

    companion object {
        const val MAXIMO_PASOS = 12
        const val MAXIMO_SIN_AVANCE = 3
        const val LLAMADAS_POR_MINUTO = 25
        const val PAUSA_CAMBIO_MS = 900L
        /** La cadena prueba proveedores de 8 s cada uno; la guía no espera más que esto. */
        const val PLAZO_MS = 30_000L
    }
}

/** Las órdenes de voz de la guía (también en inglés). Solo cuenta si la frase es la orden y nada más. */
object OrdenesGuia {
    enum class Orden { CONTINUAR, PARAR }

    private val continuar = setOf(
        "continua", "continuar", "sigue", "seguir", "siguiente", "siguiente paso", "cual es el siguiente paso",
        "y ahora", "ya lo hice", "ya escribi", "listo sigue", "continue", "next", "next step", "go on", "keep going",
    )
    private val parar = setOf(
        "para", "parar", "ya", "cancela", "cancelar", "detente", "alto", "basta", "callate", "termina",
        "stop", "cancel", "quit", "enough",
    )
    private val saludos = setOf("ok", "okay", "oye", "atlas", "titans", "titan", "por favor", "please", "hey")

    fun de(texto: String): Orden? {
        var t = Normalizer.normalize(texto.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("""\p{M}+"""), "")
            .replace(Regex("""[^\p{L}\p{N} ]+"""), " ")
            .replace(Regex("""\s+"""), " ").trim()
        if (t.isEmpty() || t.length > 40) return null
        var cambio = true
        while (cambio) {
            cambio = false
            for (s in saludos) {
                if (t.startsWith("$s ")) { t = t.removePrefix("$s ").trim(); cambio = true }
                if (t.endsWith(" $s")) { t = t.removeSuffix(" $s").trim(); cambio = true }
            }
        }
        return when (t) {
            in continuar -> Orden.CONTINUAR
            in parar -> Orden.PARAR
            else -> null
        }
    }
}

/** «Lee mi pantalla» (sin IA ni Internet): el texto visible en orden, tapado y recortado. */
object LecturaPantalla {
    const val MAXIMO = 6_000

    fun texto(elementos: List<Visible>): String {
        val limpios = OcultarDatos.limpiarLista(elementos.map { it.texto.replace(Regex("""\s+"""), " ").trim() })
        val salida = StringBuilder()
        for (t in limpios) {
            if (t.isBlank()) continue
            if (salida.length + t.length + 1 > MAXIMO) break
            if (salida.isNotEmpty()) salida.append(if (salida.last() in ".!?:") " " else ". ")
            salida.append(t)
        }
        return salida.toString()
    }
}
