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
    /** [contexto]: la app leída y el modo (1.2.0; solo para decidir qué se puede tocar, nunca va a la IA). */
    data class Elementos(val lista: List<Visible>, val contexto: ContextoPantalla = ContextoPantalla()) : Lectura()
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

    /** 1.2.0 · ¿Puede actuar (el servicio de Accesibilidad está conectado)? Si no, la guía solo marca y habla. */
    val puedeActuar: Boolean get() = false

    /**
     * 1.2.0 · Hace [accion] (ya aprobada por [PoliticaAcciones]; el servicio la vuelve a revisar). [alTerminar] una vez,
     * en el hilo principal (en el teléfono la acción va fuera de él, como la lectura).
     */
    fun actuar(accion: AccionPantalla, confirmado: Boolean, alTerminar: (ResultadoAccion) -> Unit) =
        alTerminar(ResultadoAccion.SIN_SERVICIO)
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
    /** 1.2.0 · A punto de actuar (un instante para ver el círculo y poder decir «para»). */
    ACTUANDO,
    /** 1.2.0 · Modo seguro, algo delicado: espera el «sí» o el «no». */
    ESPERA_SI,
    /** Cargando, bloqueada, sin respuesta o «no puedo»: un cambio de pantalla o «continúa» sigue. */
    ESPERA_CAMBIO,
    LISTA,
    DETENIDA,
}

data class EstadoGuia(
    val fase: FaseGuia,
    val paso: Int,
    val meta: String,
    val mensaje: String,
    val proveedor: String?,
    /** 1.3.0 · Cómo terminó (solo en LISTA o DETENIDA): la sesión decide si sigue escuchando o se apaga. */
    val fin: FinGuia? = null,
    /** 1.3.0 · Etiqueta corta para el estado visible mientras actúa («Tocando: Enviar», «Abriendo: WhatsApp»). */
    val etiqueta: String? = null,
    /** 1.3.0 · Cuántos toques hizo la guía (cada uno sube el número: el estado visible hace su ondita). */
    val toques: Int = 0,
)

/**
 * 1.3.0 · Por qué terminó una tarea de la guía. [HECHO]: se hizo (o la persona lo hizo). [PARADA]: «para», el atajo o
 * el menú. [BLOQUEADO], [LLAMADA], [PRIVADO]: un impedimento de seguridad. [SIN_SERVICIO]: falta la Accesibilidad o la
 * IA. [FALLO]: no se pudo (tope de pasos, tres intentos sin avance…); la persona puede pedir otra cosa.
 */
enum class FinGuia { HECHO, PARADA, BLOQUEADO, LLAMADA, PRIVADO, SIN_SERVICIO, FALLO }

/**
 * 0.2.12 · Guía de pantalla: la máquina de estados (pura, se prueba sin teléfono ni red).
 *
 * pedir paso → círculo + voz → esperar a que la persona toque (cambio de pantalla) o diga «continúa» → pedir el
 * siguiente. Topes: [MAXIMO_PASOS] pasos por meta y [LLAMADAS_POR_MINUTO] llamadas a la IA por minuto. «Para»,
 * «ya» o «cancela» detienen todo. Sin proveedor o sin Internet lo DICE (nunca falla en silencio). La guía no toca
 * nada: solo resalta y habla. Lo único que puede escribir es una dirección o una búsqueda que dijo la persona.
 *
 * 1.2.0 · Además ACTÚA cuando [PantallaGuia.puedeActuar]: abre apps, Atrás, Inicio, desplaza y toca el elemento
 * marcado, según [PoliticaAcciones] (LIBRE: lo hace tras [DEMORA_TOQUE_MS]; PREGUNTAR: Modo seguro, espera «sí»;
 * BLOQUEADO: deja el círculo y lo toca la persona), [RitmoAcciones] (1 por segundo, 30 por guía; si la pantalla no
 * cambia, lo dice y solo lo intenta una vez más) e [impedimento] (teléfono bloqueado, Modo privado o llamada: no
 * hace nada). Una meta que es una orden directa («abre WhatsApp», «atrás», «toca Enviar») se hace sin la IA.
 */
class BucleGuia(
    private val pantalla: () -> PantallaGuia?,
    private val ayuda: () -> AyudaNube?,
    private val salida: SalidaGuia,
    /** Programa [accion] dentro de [ms] en el hilo principal; devuelve con qué cancelarla. */
    private val programar: (ms: Long, accion: () -> Unit) -> CancelarNube,
    private val reloj: () -> Long = System::currentTimeMillis,
    private val idioma: () -> Idioma = { if (Interfaz.ingles) Idioma.EN else Idioma.ES },
    /** 1.2.0 · Si hay algo que impide actuar (o usar la IA) en este momento. */
    private val impedimento: () -> Impedimento? = { null },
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

    // 1.2.0 · Acciones
    /** Uno solo mientras viva la guía (ControlGuia): el ritmo de 1 por segundo no se reinicia con una guía nueva. */
    private val ritmo = RitmoAcciones(reloj)
    private var contexto = ContextoPantalla()
    private var accionPendiente: CancelarNube? = null
    private var verificacion: CancelarNube? = null
    private var esperaSi: CancelarNube? = null
    /** Lo que espera el «sí»: la acción, su clave y lo que se dijo (para el aviso). */
    private class Pendiente(val accion: AccionPantalla, val clave: String)
    private var porConfirmar: Pendiente? = null
    private var preguntas = 0L

    // 1.3.0 · Para el estado visible y la sesión.
    private var fin: FinGuia? = null
    private var etiqueta: String? = null
    private var toques = 0

    /** Número de la pregunta que espera el «sí» (el menú dorado lo guarda; un «Sí» de una pregunta vieja no vale). */
    val preguntaActual: Long? get() = if (fase == FaseGuia.ESPERA_SI && porConfirmar != null) preguntas else null
    /** La meta era una orden directa («abre WhatsApp»): no se llama a la IA y al cambiar la pantalla se termina. */
    var directa = false
        private set
    /** 1.3.0 · La acción en marcha es la orden con la que empezó la meta (si no encuentra la app, sigue la IA). */
    private var primeraOrden = false

    /** ¿Espera el «sí» o el «no» para algo delicado? (El menú dorado muestra «Sí, tócalo».) */
    val esperandoSi: Boolean get() = fase == FaseGuia.ESPERA_SI

    /** Acciones hechas en esta guía (tope [RitmoAcciones.MAXIMO_POR_GUIA]). */
    val acciones: Int get() = ritmo.hechas

    val activa: Boolean get() = fase != FaseGuia.INACTIVA && fase != FaseGuia.LISTA && fase != FaseGuia.DETENIDA

    /**
     * 1.3.0 · ¿La guía espera a la PERSONA (un «sí», que toque, que escriba o diga «continúa»)? No cuenta el instante
     * tras actuar mientras se comprueba si la pantalla cambió: ahí la guía sigue sola. En modo conversación, solo
     * entonces vuelve a abrirse el oído.
     */
    val esperaPersona: Boolean get() = when (fase) {
        FaseGuia.ESPERA_SI, FaseGuia.ESPERA_ESCRITURA, FaseGuia.ESPERA_CAMBIO -> true
        FaseGuia.ESPERA_TOQUE -> verificacion == null && accionPendiente == null && pausa == null
        else -> false
    }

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
        ritmo.reiniciar()
        directa = false
        primeraOrden = false
        fin = null
        etiqueta = null
        if (meta.isBlank()) {
            detener(Interfaz.t("Dime qué quieres hacer, por ejemplo: «guíame para abrir mi correo».",
                "Tell me what you want to do, for example: “guide me to open my email”."))
            return
        }
        val orden = OrdenesGuia.de(meta)
        if (orden != null && orden.actua && pantalla()?.puedeActuar == true) {
            // 1.3.0 · «Abre WhatsApp y escríbele…»: se abre sin la IA, pero la guía sigue con el resto de la meta.
            directa = !(orden is OrdenesGuia.Orden.AbrirApp && orden.sigue)
            primeraOrden = true
            hacerOrden(orden)
            return
        }
        pedirPaso()
    }

    /** «Continúa»: pide el siguiente paso aunque la pantalla no haya cambiado. */
    fun continuar() {
        if (fase == FaseGuia.INACTIVA || fase == FaseGuia.DETENIDA || fase == FaseGuia.PIDIENDO) return
        if (directa) {
            terminar(FaseGuia.LISTA, Interfaz.t("Listo.", "Done."), FinGuia.HECHO)
            return
        }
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
        fin = FinGuia.PARADA
        ultimoMensaje = Interfaz.t("Guía detenida.", "Guide stopped.")
        publicar()
    }

    /** Cierra sin decir nada (cambio de usuario, teclado destruido…). */
    fun olvidar() {
        cortar()
        quitarCirculo()
        fase = FaseGuia.INACTIVA
        fin = null
        etiqueta = null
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
        val orden = OrdenesGuia.de(texto) ?: return false
        return when (orden) {
            OrdenesGuia.Orden.CONTINUAR -> { continuar(); true }
            OrdenesGuia.Orden.PARAR -> { parar(); true }
            OrdenesGuia.Orden.SI -> confirmar(true) || activa // con una guía activa, un «sí» suelto no se escribe ni empieza otra
            OrdenesGuia.Orden.NO -> confirmar(false) || activa
            is OrdenesGuia.Orden.Insertar -> false // lo hace ControlGuia (tiene el borrador del panel)
            else -> {
                if (!activa || pantalla()?.puedeActuar != true) return false
                cortar()
                quitarCirculo()
                hacerOrden(orden)
                true
            }
        }
    }

    /**
     * 1.2.0 · El «sí» ([si]) o el «no» a algo delicado (Modo seguro). Falso si no había nada esperando la respuesta.
     * Con «sí» se vuelven a mirar el ritmo, el impedimento y (en el servicio) la política con el nodo fresco.
     */
    fun confirmar(si: Boolean, pregunta: Long? = null): Boolean {
        if (fase != FaseGuia.ESPERA_SI) return false
        if (pregunta != null && pregunta != preguntas) return false // un botón «Sí» de una pregunta vieja
        esperaSi?.cancelar()
        esperaSi = null
        val pendiente = porConfirmar ?: return false
        porConfirmar = null
        if (!si) {
            fase = FaseGuia.ESPERA_TOQUE
            hablar(Interfaz.t("Está bien, no lo hago. Si quieres, hazlo tú.", "Okay, I won’t do it. You can do it yourself if you want."))
            return true
        }
        fase = FaseGuia.ACTUANDO
        etiqueta = etiquetaDe(pendiente.accion)
        publicar()
        ejecutar(pendiente.accion, pendiente.clave, confirmado = true)
        return true
    }

    /** Pide el «sí» para [accion] (Modo seguro o una app delicada que pidió la IA). Sin respuesta en 45 s, nada. */
    private fun preguntar(accion: AccionPantalla, clave: String, pregunta: String) {
        porConfirmar = Pendiente(accion, clave)
        preguntas++
        fase = FaseGuia.ESPERA_SI
        hablar(pregunta)
        val mio = turno
        esperaSi?.cancelar()
        esperaSi = programar(ESPERA_SI_MS) {
            esperaSi = null
            if (mio != turno || fase != FaseGuia.ESPERA_SI) return@programar
            porConfirmar = null
            fase = FaseGuia.ESPERA_TOQUE
            hablar(Interfaz.t("No oí el «sí», así que no lo hice. Si quieres, hazlo tú.",
                "I didn’t hear a “yes”, so I didn’t do it. You can do it yourself."))
        }
    }

    /**
     * Aviso del servicio de Accesibilidad: la pantalla cambió. [nuevaVentana]: se abrió otra ventana o pantalla
     * (no solo cambió un texto). Se espera [PAUSA_CAMBIO_MS] a que se asiente y solo se pide el siguiente paso si
     * lo que se ve es distinto de lo que se mandó la última vez.
     */
    fun pantallaCambio(nuevaVentana: Boolean = false) {
        val sirve = when (fase) {
            FaseGuia.ESPERA_TOQUE, FaseGuia.ESPERA_CAMBIO -> true // ACTUANDO y ESPERA_SI no: ahí no se cambia de paso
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
            if (directa) { // la orden directa ya se hizo (la persona tocó): no se llama a la IA
                // 1.3.0 · Antes se terminaba en silencio; ahora se dice (y la sesión pregunta «¿Qué sigo?»).
                terminar(FaseGuia.LISTA, Interfaz.t("Listo.", "Done."), FinGuia.HECHO)
                return@leer
            }
            pedirPaso(lectura)
        }
    }

    private fun pedirPaso(yaLeida: Lectura? = null) {
        primeraOrden = false
        cancelarPedido()
        impedimento()?.let { detenerPor(it); return }
        if (pasos >= MAXIMO_PASOS) {
            terminar(FaseGuia.DETENIDA, como = FinGuia.FALLO, mensaje = Interfaz.t(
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
        if (lectura is Lectura.Elementos) contexto = lectura.contexto
        when (lectura) {
            Lectura.SinServicio -> {
                terminar(FaseGuia.DETENIDA, sinServicio(), FinGuia.SIN_SERVICIO)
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
        // 1.4.0: la guía necesita Internet; la IA del teléfono sola no guía (se dice y se detiene).
        if (nube == null || !nube.internetListo()) {
            val extra = nube?.avisoClaves()?.let { " $it" }.orEmpty()
            terminar(FaseGuia.DETENIDA, como = FinGuia.SIN_SERVICIO, mensaje = Interfaz.t(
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
        // La respuesta pudo tardar: si mientras tanto se bloqueó el teléfono, entró el Modo privado o una llamada, nada.
        impedimento()?.let { detenerPor(it); return }
        val fuente = pantalla()
        when (paso.accion) {
            AccionGuia.TOCAR -> {
                pasos++
                sinAvance = 0
                historial += paso.dilo
                paso.elemento?.let { fuente?.resaltar(it) }
                val elemento = elementos.firstOrNull { it.indice == paso.elemento }
                if (fuente?.puedeActuar == true && elemento != null) {
                    decidirToque(elemento, paso.dilo)
                } else {
                    fase = FaseGuia.ESPERA_TOQUE
                    hablar(paso.dilo)
                }
            }
            AccionGuia.ABRIR_APP, AccionGuia.ATRAS, AccionGuia.INICIO, AccionGuia.DESPLAZAR -> {
                pasos++
                sinAvance = 0
                historial += paso.dilo
                val accion = when (paso.accion) {
                    AccionGuia.ABRIR_APP -> AccionPantalla.AbrirApp(checkNotNull(paso.app), porIA = true)
                    AccionGuia.ATRAS -> AccionPantalla.Atras
                    AccionGuia.INICIO -> AccionPantalla.Inicio
                    else -> AccionPantalla.Desplazar(paso.abajo != false)
                }
                if (fuente?.puedeActuar == true) accionSimple(accion) else esperarCambio(paso.dilo)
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
                if (escrito && fuente?.puedeActuar == true && EscrituraWeb.enviarTrasEscribir(propuesto, etiqueta, meta)) {
                    // 1.3.0 · La persona pidió buscar (o ir a esa dirección): la guía presiona «Buscar» o «Ir» sola.
                    enviarBusqueda(indice, propuesto.trim(), paso.dilo)
                } else if (escrito) {
                    hablar(paso.dilo + " " + Interfaz.t("Ya lo escribí; toca Ir o Buscar cuando quieras.",
                        "I typed it; tap Go or Search when you’re ready."))
                } else {
                    // Un mensaje no se escribe solo en otra app: queda en el teclado y la persona decide (con la
                    // voz, «insértalo», o con el botón). 1.3.0: se dice cómo seguir, así nunca queda en el aire.
                    salida.mostrarTexto(propuesto)
                    hablar(paso.dilo + " " + Interfaz.t(
                        "Te dejé el texto en el teclado. Di «insértalo» o toca Insertar; después, «envíalo».",
                        "I left the text in the keyboard. Say “insert it” or tap Insert; then “send it”.",
                    ))
                }
            }
            AccionGuia.ESPERAR -> {
                pasos++
                historial += paso.dilo
                esperarCambio(paso.dilo)
                // Si la pantalla carga sin avisar, se vuelve a mirar una vez más.
                pantallaCambio()
            }
            AccionGuia.LISTO -> terminar(FaseGuia.LISTA, paso.dilo, FinGuia.HECHO)
            AccionGuia.NO_PUEDO -> fallar(paso.dilo)
        }
    }

    /** Un intento sin avance: tras [MAXIMO_SIN_AVANCE] seguidos la guía se apaga sola (no mira la pantalla sin fin). */
    private fun fallar(mensaje: String) {
        sinAvance++
        if (sinAvance >= MAXIMO_SIN_AVANCE) {
            terminar(FaseGuia.DETENIDA, como = FinGuia.FALLO, mensaje = mensaje + " " + Interfaz.t("Apagué la guía; pídeme «guíame» otra vez cuando quieras.",
                "I turned the guide off; ask me to “guide me” again whenever you want."))
            return
        }
        esperarCambio(mensaje)
    }

    // ---------------- 1.3.0 · Presionar «Buscar» tras escribir ----------------

    /** Ya se escribió [texto] en el campo [indice]: se presiona la tecla «Buscar» (y, si no sirve, el botón). */
    private fun enviarBusqueda(indice: Int, texto: String, dilo: String) {
        val accion = AccionPantalla.Enviar(indice, texto)
        fase = FaseGuia.ACTUANDO
        etiqueta = etiquetaDe(accion)
        hablar(dilo + " " + Interfaz.t("Lo escribí; ahora presiono Buscar.", "I typed it; now I’ll press Search."))
        programarAccion(DEMORA_ACCION_MS) { ejecutar(accion, "e:$indice", confirmado = false) }
    }

    /**
     * La tecla «Buscar» no sirvió (o el servicio no la dejó): se busca el botón «Buscar», «Ir» o la lupa y se toca con
     * la política de siempre. Si no hay, se dice que no se pudo y se deja como antes (la persona toca Ir o Buscar).
     */
    private fun botonBuscar(accion: AccionPantalla.Enviar) {
        val boton = BotonBuscar.de(elementos, accion.indice, contexto.paquete)
        if (boton != null) {
            historial += Interfaz.t("(la tecla Buscar no respondió; toco el botón)", "(the Search key didn’t work; tapping the button)")
            pantalla()?.resaltar(boton.indice)
            decidirToque(boton, null)
            return
        }
        noPudeBuscar(accion)
    }

    /** No se presionó nada más: se dice y queda como antes (la persona toca Ir o Buscar, o dice «continúa»). */
    private fun noPudeBuscar(accion: AccionPantalla.Enviar) {
        pantalla()?.resaltar(accion.indice)
        fase = FaseGuia.ESPERA_ESCRITURA
        hablar(Interfaz.t("No pude presionar Buscar. Ya está escrito: toca Ir o Buscar tú, o di «continúa».",
            "I couldn’t press Search. It’s already typed: tap Go or Search yourself, or say “continue”."))
    }

    // ---------------- 1.2.0 · Actuar ----------------

    /** Una orden de voz que actúa (directa o dentro de una guía). */
    private fun hacerOrden(orden: OrdenesGuia.Orden) {
        when (orden) {
            is OrdenesGuia.Orden.AbrirApp -> accionSimple(AccionPantalla.AbrirApp(orden.nombre))
            OrdenesGuia.Orden.ATRAS -> accionSimple(AccionPantalla.Atras)
            OrdenesGuia.Orden.INICIO -> accionSimple(AccionPantalla.Inicio)
            is OrdenesGuia.Orden.Desplazar -> accionSimple(AccionPantalla.Desplazar(orden.abajo))
            is OrdenesGuia.Orden.Tocar -> tocarPorNombre(orden.texto)
            else -> Unit
        }
    }

    /** «Toca X»: se lee la pantalla (la última puede ser vieja) y se busca el elemento por su texto. */
    private fun tocarPorNombre(texto: String) {
        val fuente = pantalla()
        if (fuente == null) {
            terminar(FaseGuia.DETENIDA, sinServicio(), FinGuia.SIN_SERVICIO)
            return
        }
        cancelarPedido()
        val mio = turno
        fase = FaseGuia.PIDIENDO
        ultimoMensaje = Interfaz.t("Buscando en la pantalla…", "Looking on the screen…")
        publicar()
        fuente.leer { lectura ->
            if (mio != turno || fase != FaseGuia.PIDIENDO) return@leer
            firma = firmaDe(lectura)
            val nombre = OcultarDatos.limpiar(texto).take(BuscarApp.MAXIMO_NOMBRE)
            when (lectura) {
                Lectura.SinServicio -> terminar(FaseGuia.DETENIDA, sinServicio(), FinGuia.SIN_SERVICIO)
                is Lectura.Bloqueada -> noLoHice(Interfaz.t("No puedo ver esta pantalla: ", "I can’t see this screen: ") + lectura.motivo)
                is Lectura.Elementos -> {
                    elementos = lectura.lista
                    contexto = lectura.contexto
                    val elemento = BuscarElemento.de(texto, lectura.lista)
                    if (elemento == null) {
                        noLoHice(Interfaz.t("No encuentro «$nombre» en la pantalla.", "I can’t find “$nombre” on the screen."))
                    } else {
                        pantalla()?.resaltar(elemento.indice)
                        decidirToque(elemento, null)
                    }
                }
            }
        }
    }

    /** Tocar [elemento] de la última lectura: libre, con «sí» o bloqueado. [dilo]: la indicación de la IA (si hubo). */
    private fun decidirToque(elemento: Visible, dilo: String?) {
        val veredicto = PoliticaAcciones.tocar(elemento, elementos, contexto)
        val nombre = rotulo(elemento)
        when (veredicto.permiso) {
            PoliticaAcciones.Permiso.BLOQUEADO -> {
                fase = FaseGuia.ESPERA_TOQUE // el círculo se queda: la persona toca
                val indicacion = dilo ?: Interfaz.t("Está donde marca el círculo: «$nombre».", "It’s where the circle is: “$nombre”.")
                hablar(indicacion + " " + PoliticaAcciones.explicacion(veredicto.motivo))
            }
            PoliticaAcciones.Permiso.PREGUNTAR -> preguntar(AccionPantalla.Tocar(elemento.indice, elemento.texto), claveDe(elemento),
                Interfaz.t("Quiero tocar «$nombre». ¿Lo toco? Di «sí» o «no».", "I want to tap “$nombre”. Should I? Say “yes” or “no”."))
            PoliticaAcciones.Permiso.LIBRE -> {
                fase = FaseGuia.ACTUANDO
                etiqueta = etiquetaDe(AccionPantalla.Tocar(elemento.indice, elemento.texto))
                hablar(Interfaz.t("Toco «$nombre».", "Tapping “$nombre”."))
                programarAccion(DEMORA_TOQUE_MS) {
                    ejecutar(AccionPantalla.Tocar(elemento.indice, elemento.texto), claveDe(elemento), confirmado = false)
                }
            }
        }
    }

    /** Abrir, Atrás, Inicio o desplazar: se dice y se hace tras un instante (para poder decir «para»). */
    private fun accionSimple(accion: AccionPantalla) {
        fase = FaseGuia.ACTUANDO
        etiqueta = etiquetaDe(accion)
        when (accion) {
            AccionPantalla.Atras -> hablar(PromptGuia.porDefecto(AccionGuia.ATRAS))
            AccionPantalla.Inicio -> hablar(PromptGuia.porDefecto(AccionGuia.INICIO))
            is AccionPantalla.Desplazar -> hablar(if (accion.abajo) Interfaz.t("Bajo la pantalla.", "Scrolling down.")
                else Interfaz.t("Subo la pantalla.", "Scrolling up."))
            else -> publicar() // abrir: se dice al abrir, con el nombre de la app
        }
        val clave = when (accion) {
            is AccionPantalla.AbrirApp -> "a:" + BuscarApp.limpiarNombre(accion.nombre)
            AccionPantalla.Atras -> "atras"
            AccionPantalla.Inicio -> "inicio"
            is AccionPantalla.Desplazar -> "d:" + accion.abajo
            is AccionPantalla.Tocar -> "t:" + PoliticaAcciones.normal(accion.texto).take(80)
            is AccionPantalla.Enviar -> "e:" + accion.indice
        }
        programarAccion(DEMORA_ACCION_MS) { ejecutar(accion, clave, confirmado = false) }
    }

    private fun programarAccion(ms: Long, accion: () -> Unit) {
        accionPendiente?.cancelar()
        val mio = turno
        accionPendiente = programar(ms) {
            accionPendiente = null
            if (mio == turno && fase == FaseGuia.ACTUANDO) accion()
        }
    }

    /** Hace la acción de verdad, tras volver a mirar el impedimento, el tope, el ritmo y si ya se insistió. */
    private fun ejecutar(accion: AccionPantalla, clave: String, confirmado: Boolean) {
        val fuente = pantalla()
        if (fuente == null || !fuente.puedeActuar) {
            terminar(FaseGuia.DETENIDA, sinServicio(), FinGuia.SIN_SERVICIO)
            return
        }
        impedimento()?.let { detenerPor(it); return }
        if (ritmo.agotado) {
            terminar(FaseGuia.DETENIDA, como = FinGuia.FALLO, mensaje = Interfaz.t(
                "Llegué al tope de ${RitmoAcciones.MAXIMO_POR_GUIA} acciones en esta guía. Si aún falta, pídemelo otra vez.",
                "I reached the limit of ${RitmoAcciones.MAXIMO_POR_GUIA} actions for this guide. If there’s more, ask me again.",
            ))
            return
        }
        val espera = ritmo.esperaMs()
        if (espera > 0) {
            fase = FaseGuia.ACTUANDO
            programarAccion(espera) { ejecutar(accion, clave, confirmado) }
            return
        }
        if (!ritmo.puedeIntentar(clave)) {
            noLoHice(Interfaz.t("Ya lo intenté y la pantalla no cambió. Hazlo tú, por favor.",
                "I already tried and the screen didn’t change. Please do it yourself."))
            return
        }
        ritmo.registrar()
        val mio = turno
        try {
            fuente.actuar(accion, confirmado) { resultado ->
                // «Para» mientras Android lo hacía: lo hecho, hecho está, pero la guía no sigue.
                if (mio == turno && fase == FaseGuia.ACTUANDO) trasActuar(accion, clave, resultado)
            }
        } catch (_: RuntimeException) {
            trasActuar(accion, clave, ResultadoAccion.NO_SE_PUDO)
        }
    }

    private fun trasActuar(accion: AccionPantalla, clave: String, resultado: ResultadoAccion) {
        val eraPrimera = primeraOrden
        primeraOrden = false
        // 1.3.0 · La tecla «Buscar» no respondió (NO_SE_PUDO): se prueba con el botón (con la política de siempre). Si el
        // servicio NO LA DEJÓ (BLOQUEADA: p. ej. vio un campo de mensaje o una pantalla de pago), no se toca nada más.
        if (accion is AccionPantalla.Enviar && resultado.estado != ResultadoAccion.Estado.HECHO &&
            resultado.estado != ResultadoAccion.Estado.SIN_SERVICIO) {
            if (resultado.estado == ResultadoAccion.Estado.NO_SE_PUDO) botonBuscar(accion) else noPudeBuscar(accion)
            return
        }
        when (resultado.estado) {
            ResultadoAccion.Estado.HECHO -> {
                val dicho = if (accion is AccionPantalla.AbrirApp) {
                    val app = OcultarDatos.limpiar(resultado.detalle.ifBlank { accion.nombre }).take(BuscarApp.MAXIMO_NOMBRE)
                    Interfaz.t("Abrí $app.", "I opened $app.")
                } else null
                if (accion is AccionPantalla.Tocar) toques++
                if (accion is AccionPantalla.Enviar) historial += Interfaz.t("(la app presionó Buscar)", "(the app pressed Search)")
                if (directa) {
                    // 1.3.0 · Siempre se dice cómo terminó (antes, un toque directo terminaba en silencio).
                    terminar(FaseGuia.LISTA, dicho ?: Interfaz.t("Hecho.", "Done."), FinGuia.HECHO)
                    return
                }
                fase = FaseGuia.ESPERA_TOQUE
                verificar(clave) // primero: así la guía sabe que no espera a la persona todavía
                if (dicho != null) hablar(dicho) else publicar()
            }
            ResultadoAccion.Estado.BLOQUEADA -> noLoHice(PoliticaAcciones.explicacion(PoliticaAcciones.Motivo.NINGUNO) + " " +
                Interfaz.t("Por seguridad no lo hice.", "For safety I didn’t do it."))
            ResultadoAccion.Estado.FALTA_SI -> {
                val nombre = OcultarDatos.limpiar(resultado.detalle).take(BuscarApp.MAXIMO_NOMBRE).ifBlank {
                    (accion as? AccionPantalla.Tocar)?.texto?.let { OcultarDatos.limpiar(it).take(ROTULO_VOZ) }.orEmpty()
                }
                val pregunta = if (accion is AccionPantalla.AbrirApp) {
                    Interfaz.t("La guía quiere abrir «$nombre». ¿La abro? Di «sí» o «no».",
                        "The guide wants to open “$nombre”. Should I? Say “yes” or “no”.")
                } else {
                    Interfaz.t("Quiero tocar «$nombre». ¿Lo toco? Di «sí» o «no».", "I want to tap “$nombre”. Should I? Say “yes” or “no”.")
                }
                preguntar(accion, clave, pregunta)
            }
            ResultadoAccion.Estado.NO_ENCONTRADA -> {
                val mensaje = noEncontrada((accion as? AccionPantalla.AbrirApp)?.nombre.orEmpty(), resultado)
                if (resultado.empate) {
                    // Se pregunta cuál: la persona dice el nombre completo («abre Instagram») o «continúa».
                    directa = false
                    esperarCambio(mensaje)
                    return
                }
                if (directa || eraPrimera) {
                    // «Entra a la configuración de WhatsApp» no es el nombre de una app: se sigue con la guía de IA
                    // (1.3.0: diciendo antes qué buscó y qué vio, para saber la causa si tampoco la encuentra).
                    directa = false
                    hablar(mensaje + " " + Interfaz.t("Miro la pantalla.", "Let me look at the screen."))
                    pedirPaso()
                } else {
                    fallar(mensaje)
                }
            }
            ResultadoAccion.Estado.NO_SE_PUDO -> noLoHice(Interfaz.t("No pude hacerlo. Hazlo tú, por favor.",
                "I couldn’t do it. Please do it yourself."))
            ResultadoAccion.Estado.SIN_SERVICIO -> terminar(FaseGuia.DETENIDA, sinServicio(), FinGuia.SIN_SERVICIO)
        }
    }

    /**
     * 1.3.0 · «No encontré la app «guasa». Vi 87 apps; las más parecidas: WhatsApp, Waze y Wallet.» Así la persona (y
     * nosotros) sabemos si el nombre llegó mal, si la app no se ve o si Android no deja ver ninguna. Tapado y corto.
     */
    private fun noEncontrada(nombre: String, resultado: ResultadoAccion): String {
        val app = OcultarDatos.limpiar(nombre).take(BuscarApp.MAXIMO_NOMBRE).trim()
        if (resultado.empate) return varias(app, resultado.parecidas)
        val base = Interfaz.t("No encontré la app «$app».", "I couldn’t find the app “$app”.")
        if (resultado.appsVistas == 0) {
            return base + " " + Interfaz.t("Android no me dejó ver ninguna app del teléfono.",
                "Android didn’t let me see any app on the phone.")
        }
        val parecidas = resultado.parecidas.map { OcultarDatos.limpiar(it).take(BuscarApp.MAXIMO_NOMBRE).trim() }
            .filter { it.isNotEmpty() }.take(BuscarApp.PARECIDAS)
        if (parecidas.isEmpty()) return base
        val lista = when (parecidas.size) {
            1 -> parecidas[0]
            else -> parecidas.dropLast(1).joinToString(", ") + Interfaz.t(" y ", " and ") + parecidas.last()
        }
        val vistas = if (resultado.appsVistas > 0) Interfaz.t("Vi ${resultado.appsVistas} apps; ", "I saw ${resultado.appsVistas} apps; ") else ""
        return base + " " + vistas + Interfaz.t("las más parecidas: $lista.", "the closest ones: $lista.")
    }

    /** «Insta» encaja igual con Instagram e Instacart: se pregunta cuál. */
    private fun varias(app: String, nombres: List<String>): String {
        val lista = nombres.map { OcultarDatos.limpiar(it).take(BuscarApp.MAXIMO_NOMBRE).trim() }.filter { it.isNotEmpty() }
            .take(BuscarApp.PARECIDAS)
        if (lista.size < 2) return Interfaz.t("Hay varias apps que se parecen a «$app». Dime el nombre completo.",
            "Several apps look like “$app”. Tell me the full name.")
        val dichas = lista.dropLast(1).joinToString(", ") + Interfaz.t(" o ", " or ") + lista.last()
        return Interfaz.t("«$app» puede ser $dichas. ¿Cuál abro? Dime el nombre completo.",
            "“$app” could be $dichas. Which one should I open? Tell me the full name.")
    }

    /** No se hizo: el círculo (si hay) se queda y se espera a que la persona toque o diga «continúa». */
    private fun noLoHice(mensaje: String) {
        fase = FaseGuia.ESPERA_TOQUE
        hablar(mensaje)
    }

    /** Tras actuar: si a los [ESPERA_VERIFICAR_MS] la pantalla sigue igual, se dice (y solo se insiste una vez). */
    private fun verificar(clave: String) {
        verificacion?.cancelar()
        val mio = turno
        verificacion = programar(ESPERA_VERIFICAR_MS) {
            verificacion = null
            if (mio != turno || fase != FaseGuia.ESPERA_TOQUE) return@programar
            val fuente = pantalla()
            if (fuente == null) { // 1.3.0: nunca en silencio
                terminar(FaseGuia.DETENIDA, sinServicio(), FinGuia.SIN_SERVICIO)
                return@programar
            }
            fuente.leer { lectura ->
                if (mio != turno || fase != FaseGuia.ESPERA_TOQUE) return@leer
                if (firmaDe(lectura) != firma) {
                    quitarCirculo()
                    pedirPaso(lectura)
                    return@leer
                }
                val veces = ritmo.noCambio(clave)
                historial += Interfaz.t("(la pantalla no cambió)", "(the screen didn’t change)")
                if (veces >= RitmoAcciones.MAXIMO_SIN_CAMBIO) {
                    hablar(Interfaz.t("La pantalla sigue igual. Hazlo tú, por favor, y sigo cuando cambie.",
                        "The screen is still the same. Please do it yourself and I’ll continue when it changes."))
                } else {
                    // 1.3.0 · Sigue sola enseguida: se dice ya «pensando» (así el oído no se abre en medio).
                    fase = FaseGuia.PIDIENDO
                    hablar(Interfaz.t("La pantalla no cambió.", "The screen didn’t change."))
                    quitarCirculo()
                    pedirPaso(lectura)
                }
            }
        }
    }

    /** Bloqueado o en llamada: se para en silencio. Modo privado: se dice. */
    private fun detenerPor(motivo: Impedimento) {
        cortar()
        quitarCirculo()
        fase = FaseGuia.DETENIDA
        fin = when (motivo) {
            Impedimento.PRIVADO -> FinGuia.PRIVADO
            Impedimento.BLOQUEADO -> FinGuia.BLOQUEADO
            Impedimento.LLAMADA -> FinGuia.LLAMADA
        }
        when (motivo) {
            Impedimento.PRIVADO -> hablar(Interfaz.t("En modo privado la guía no usa la IA ni toca nada.",
                "In private mode the guide doesn’t use the AI or tap anything."))
            Impedimento.BLOQUEADO -> {
                ultimoMensaje = Interfaz.t("Guía detenida: el teléfono está bloqueado.", "Guide stopped: the phone is locked.")
                publicar()
            }
            Impedimento.LLAMADA -> {
                ultimoMensaje = Interfaz.t("Guía detenida: estás en una llamada.", "Guide stopped: you’re on a call.")
                publicar()
            }
        }
    }

    private fun rotulo(elemento: Visible): String =
        OcultarDatos.limpiar(elemento.texto.replace(Regex("""\s+"""), " ").trim()).take(ROTULO_VOZ).trim()
            .ifEmpty { Interfaz.t("ese botón", "that button") }

    private fun claveDe(elemento: Visible) = "t:" + PoliticaAcciones.normal(elemento.texto).take(80)

    private fun sinServicio() = Interfaz.t(
        "Para guiarte enciende «Guía de pantalla» en los Ajustes del teclado.",
        "To guide you, turn on “Screen guide” in the keyboard settings.",
    )

    private fun esperarCambio(mensaje: String) {
        fase = FaseGuia.ESPERA_CAMBIO
        hablar(mensaje)
    }

    private fun terminar(final: FaseGuia, mensaje: String, como: FinGuia = if (final == FaseGuia.LISTA) FinGuia.HECHO else FinGuia.FALLO) {
        cortar()
        quitarCirculo()
        fase = final
        fin = como
        hablar(mensaje)
    }

    private fun hablar(mensaje: String) {
        ultimoMensaje = mensaje
        publicar()
        salida.decir(mensaje, idioma())
    }

    private fun publicar() = salida.estado(EstadoGuia(
        fase, pasos, meta, ultimoMensaje, proveedor,
        fin = fin.takeIf { fase == FaseGuia.LISTA || fase == FaseGuia.DETENIDA },
        etiqueta = etiqueta.takeIf { fase == FaseGuia.ACTUANDO },
        toques = toques,
    ))

    /** 1.3.0 · «Tocando: Enviar», «Abriendo: WhatsApp»… (tapado y corto) para el estado visible. */
    private fun etiquetaDe(accion: AccionPantalla): String = when (accion) {
        is AccionPantalla.Tocar -> Interfaz.t("Tocando: ", "Tapping: ") +
            OcultarDatos.limpiar(accion.texto.replace(Regex("""\s+"""), " ").trim()).take(ETIQUETA).trim()
                .ifEmpty { Interfaz.t("un botón", "a button") }
        is AccionPantalla.AbrirApp -> Interfaz.t("Abriendo: ", "Opening: ") +
            OcultarDatos.limpiar(accion.nombre).take(ETIQUETA).trim()
        AccionPantalla.Atras -> Interfaz.t("Atrás", "Back")
        AccionPantalla.Inicio -> Interfaz.t("Inicio", "Home")
        is AccionPantalla.Desplazar -> if (accion.abajo) Interfaz.t("Bajando", "Scrolling down") else Interfaz.t("Subiendo", "Scrolling up")
        is AccionPantalla.Enviar -> Interfaz.t("Buscando", "Searching")
    }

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
        accionPendiente?.cancelar()
        accionPendiente = null
        verificacion?.cancelar()
        verificacion = null
        esperaSi?.cancelar()
        esperaSi = null
        porConfirmar = null
    }

    private fun detener(mensaje: String) = terminar(FaseGuia.DETENIDA, mensaje, FinGuia.FALLO)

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

        /** 1.2.0 · Un instante con el círculo antes de tocar (para verlo y poder decir «para»). */
        const val DEMORA_TOQUE_MS = 1_200L
        const val DEMORA_ACCION_MS = 600L
        /** Cuánto se espera después de actuar para ver si la pantalla cambió. */
        const val ESPERA_VERIFICAR_MS = 1_800L
        /** Cuánto se espera el «sí» antes de olvidarlo (no se toca). */
        const val ESPERA_SI_MS = 45_000L
        const val ROTULO_VOZ = 60
        /** 1.3.0 · Largo máximo del nombre en la etiqueta del estado visible. */
        const val ETIQUETA = 28
    }
}

/**
 * Las órdenes de voz de la guía (también en inglés). Solo cuenta si la frase es la orden y nada más.
 * 1.2.0: además «sí» y «no» (para lo delicado del Modo seguro), «atrás», «inicio», «baja» y «sube», «abre X» y
 * «toca X». [de] no decide si algo se hace: eso lo deciden [BucleGuia] y [PoliticaAcciones].
 */
object OrdenesGuia {
    sealed class Orden {
        data object CONTINUAR : Orden()
        data object PARAR : Orden()
        data object SI : Orden()
        data object NO : Orden()
        data object ATRAS : Orden()
        data object INICIO : Orden()
        /** [sigue]: la frase pedía algo más después de abrir («abre WhatsApp y escríbele a Ana»): sigue la guía. */
        data class AbrirApp(val nombre: String, val sigue: Boolean = false) : Orden()
        data class Desplazar(val abajo: Boolean) : Orden()
        data class Tocar(val texto: String) : Orden()
        /**
         * 1.3.0 · «Insértalo» (y «insértalo y envíalo»): poner en el campo el borrador que la guía dejó en el teclado,
         * como tocar «Insertar» (lo hace [ControlGuia], con las mismas reglas del botón). [enviar]: después, «toca Enviar».
         */
        data class Insertar(val enviar: Boolean) : Orden()

        /** ¿Hace algo en la pantalla? (Las demás solo manejan la guía.) */
        val actua: Boolean get() = this is AbrirApp || this is Desplazar || this is Tocar || this == ATRAS || this == INICIO
    }

    const val MAXIMO = 60

    private val continuar = setOf(
        "continua", "continuar", "sigue", "seguir", "siguiente", "siguiente paso", "cual es el siguiente paso",
        "y ahora", "ya lo hice", "ya escribi", "listo sigue", "continue", "next", "next step", "go on", "keep going",
    )
    private val parar = setOf(
        "para", "parar", "ya", "cancela", "cancelar", "detente", "alto", "basta", "callate", "termina",
        "stop", "cancel", "quit", "enough",
        // 1.3.0 · Para cerrar la sesión de conversación («ok» o «gracias» solos no cierran: se dicen por costumbre).
        "termine", "ya termine", "listo gracias", "ya gracias", "eso es todo", "nada mas", "eso es todo gracias",
        "i m done", "im done", "that s all", "thats all", "done thanks",
    )
    /** 1.3.0 · «Envíalo»: tocar el botón Enviar (Modo seguro pregunta antes, como cualquier «enviar»). */
    private val enviarEs = setOf("envialo", "enviar", "envia", "envia el mensaje", "envia eso", "mandalo", "mandalo ya", "envialo ya")
    private val enviarEn = setOf("send it", "send", "send the message", "send that")
    /** Revisión: solo «insértalo» (y «insértalo ahí»); «ponlo», «escríbelo» o «pégalo» son ambiguas. */
    private val insertar = setOf("insertalo", "insertalo ahi", "insert it", "insert it there")
    private val yEnviar = listOf(" y envialo", " y envialo ya", " y mandalo", " y envia", " y enviar", " and send it", " and send")
    private val si = setOf(
        "si", "si tocalo", "si hazlo", "si dale", "si adelante", "dale", "hazlo", "tocalo", "adelante", "si claro",
        "yes", "yes do it", "do it", "go ahead", "yes please", "tap it",
    )
    private val no = setOf(
        "no", "no lo toques", "no toques", "no lo hagas", "no gracias", "dejalo", "mejor no",
        "don t", "dont", "do not", "no thanks", "don t tap it",
    )
    private val atras = setOf("atras", "ve atras", "vuelve", "vuelve atras", "regresa", "regresar", "volver", "back", "go back")
    private val inicio = setOf(
        "inicio", "ve al inicio", "ir al inicio", "ve a inicio", "pantalla de inicio", "pantalla principal",
        "home", "go home", "home screen",
    )
    private val abajo = setOf(
        "baja", "bajar", "baja mas", "mas abajo", "hacia abajo", "desplaza abajo", "desplaza hacia abajo",
        "desplazate hacia abajo", "baja la pantalla", "sigue bajando", "scroll down", "scroll", "down",
    )
    private val arriba = setOf(
        "sube", "subir", "sube mas", "mas arriba", "hacia arriba", "desplaza arriba", "desplaza hacia arriba",
        "desplazate hacia arriba", "sube la pantalla", "scroll up", "up",
    )
    private val abrir = listOf(
        "abreme", "abre", "abrir", "entra a", "entra al", "entra en", "entra", "entrar a", "entrar en", "vete a",
        "ve a", "ir a", "open", "launch", "go to",
    )
    private val tocar = listOf(
        "toca en", "toca", "tocar", "toque", "pulsa", "presiona", "dale a", "dale al", "selecciona",
        "tap on", "tap", "click on", "click", "press", "select",
    )
    private val relleno = Regex("""^(?:(?:el|la|los|las|en|al|a|the|on|boton|button|opcion|option)\s+)+""")
    private val saludos = setOf("ok", "okay", "oye", "titans", "titan", "por favor", "please", "hey")

    fun de(texto: String): Orden? {
        var t = Normalizer.normalize(texto.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("""\p{M}+"""), "")
            .replace(Regex("""[^\p{L}\p{N} ]+"""), " ")
            .replace(Regex("""\s+"""), " ").trim()
        if (t.isEmpty() || t.length > MAXIMO) return null
        var cambio = true
        while (cambio) {
            cambio = false
            for (s in saludos) {
                if (t.startsWith("$s ")) { t = t.removePrefix("$s ").trim(); cambio = true }
                if (t.endsWith(" $s")) { t = t.removeSuffix(" $s").trim(); cambio = true }
            }
        }
        when (t) {
            in continuar -> return Orden.CONTINUAR
            in parar -> return Orden.PARAR
            in si -> return Orden.SI
            in no -> return Orden.NO
            in atras -> return Orden.ATRAS
            in inicio -> return Orden.INICIO
            in abajo -> return Orden.Desplazar(abajo = true)
            in arriba -> return Orden.Desplazar(abajo = false)
            in enviarEs -> return Orden.Tocar("enviar")
            in enviarEn -> return Orden.Tocar("send")
            in insertar -> return Orden.Insertar(enviar = false)
        }
        yEnviar.firstOrNull { t.endsWith(it) }?.let { sufijo ->
            if (t.removeSuffix(sufijo).trim() in insertar) return Orden.Insertar(enviar = true)
        }
        resto(t, tocar)?.let { return Orden.Tocar(it) }
        // 1.3.0 · «Entra a google.com» es una dirección, no una app: la guía (con la IA) la escribe en el navegador.
        if (texto.split(' ', '\t', '\n').any { EscrituraWeb.esUrl(it.trim().trimEnd('.', ',', '!', '?')) }) return null
        return abrirApp(t)
    }

    /** Las palabras que separan la app de lo que sigue («abre WhatsApp y escríbele…»). */
    private val separadores = listOf(" y ", " e ", " and ", " luego ", " despues ", " then ", " para ", " to ")

    /** «Abre X» o «abre X y …» (entonces [Orden.AbrirApp.sigue]). */
    private fun abrirApp(t: String): Orden.AbrirApp? {
        for (p in abrir) {
            if (!t.startsWith("$p ")) continue
            val todo = t.removePrefix("$p ")
            val corte = separadores.mapNotNull { s -> todo.indexOf(s).takeIf { it > 0 } }.minOrNull()
            val nombre = (if (corte == null) todo else todo.substring(0, corte)).replace(relleno, "").trim()
            if (nombre.length !in 1..BuscarApp.MAXIMO_NOMBRE) return null
            return Orden.AbrirApp(nombre, sigue = corte != null)
        }
        return null
    }

    /** Lo que queda tras uno de los [prefijos] (sin artículos), o null. */
    private fun resto(t: String, prefijos: List<String>): String? {
        for (p in prefijos) {
            if (!t.startsWith("$p ")) continue
            val r = t.removePrefix("$p ").replace(relleno, "").trim()
            return r.takeIf { it.length in 1..BuscarApp.MAXIMO_NOMBRE }
        }
        return null
    }
}

/** «Toca Enviar»: qué elemento de la pantalla es (solo tocables y campos). Puro. */
object BuscarElemento {
    fun de(texto: String, elementos: List<Visible>): Visible? {
        val buscado = PoliticaAcciones.normal(texto)
        if (buscado.isEmpty()) return null
        val candidatos = elementos.filter { it.tocable || it.esCampo }
        val palabra = Regex("""(?<![\p{L}\p{N}])${Regex.escape(buscado)}(?![\p{L}\p{N}])""")
        return candidatos.firstOrNull { PoliticaAcciones.normal(it.texto) == buscado }
            ?: candidatos.firstOrNull { PoliticaAcciones.normal(it.texto).startsWith("$buscado ") }
            ?: candidatos.firstOrNull { palabra.containsMatchIn(PoliticaAcciones.normal(it.texto)) }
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
