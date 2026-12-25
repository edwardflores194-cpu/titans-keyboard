package com.titanskeyboard.keyboard.hablar

import com.titanskeyboard.keyboard.AyudaNube
import com.titanskeyboard.keyboard.CancelarNube
import com.titanskeyboard.keyboard.DetectorIdioma
import com.titanskeyboard.keyboard.Idioma
import com.titanskeyboard.keyboard.Interfaz
import com.titanskeyboard.keyboard.PedidoNube
import com.titanskeyboard.keyboard.guia.OcultarDatos

/** Qué está haciendo el panel. [LISTO]: micrófono cerrado, espera que toquen el orbe. */
internal enum class FaseHablar { CERRADO, LISTO, ESCUCHANDO, PENSANDO, HABLANDO }

/**
 * 1.6.0 · Cuánto tardó cada paso de la última vuelta, en milisegundos. null: ese paso no hubo (o todavía no llega). Solo números.
 * [pausa]: el silencio que se esperó antes de dejar de oír; va aparte. [entender]: de ahí hasta tener el texto.
 * [contestar]: hasta tener la respuesta (con la pantalla o la búsqueda, si las hubo). [sonar]: hasta que empieza la voz.
 */
internal data class TiemposCharla(
    val pausa: Long? = null, val entender: Long? = null, val contestar: Long? = null, val sonar: Long? = null,
)

/** Todo lo que el panel dibuja. */
internal data class VistaHablar(
    val fase: FaseHablar = FaseHablar.CERRADO,
    /** El micrófono ya graba (falso: se está abriendo). */
    val oyendo: Boolean = false,
    /** Lo que se va entendiendo mientras se habla. */
    val parcial: String = "",
    /** Un aviso corto (no te oí, falta una IA, no hay voz…), o null. */
    val aviso: String? = null,
    /** Lo último que contestó. */
    val respuesta: String = "",
    /** El texto para insertar, o null. */
    val borrador: String? = null,
    /** Se preguntó «¿Algo más?»: sale «No, gracias». */
    val preguntaMas: Boolean = false,
    /** 1.5.0 · «Te oí: …»: lo que entendió el dictado en este turno. */
    val oido: String = "",
    /** 1.5.0 · El texto lo redactó la IA: esto es lo que dijo la persona, para «Usar mis palabras». */
    val misPalabras: String? = null,
    /** 1.5.0 · La orden vino sola («escribe»): lo siguiente que diga es el texto. */
    val esperaTexto: Boolean = false,
    /** 1.5.0 · «Mirar» encendido: lo siguiente que pida lleva la pantalla. */
    val mirar: Boolean = false,
    /** 1.5.0 · Este pedido busca en Internet (tarda más). */
    val buscando: Boolean = false,
    /** 1.5.0 · Las páginas que citó la respuesta. */
    val fuentes: List<FuenteWeb> = emptyList(),
    /** 1.6.0 · Los segundos de la última vuelta, o null si aún no hay ninguna. */
    val tiempos: TiemposCharla? = null,
)

/** El micrófono de un turno. Las llamadas de vuelta llegan en el hilo principal. */
internal interface OidoCharla {
    interface Oyente {
        fun abierto()
        fun parcial(texto: String)
        /** Terminó: el texto (vacío si no se oyó nada) y el idioma en que se habló. */
        fun termino(texto: String, idioma: Idioma)
        /** No se pudo usar el micrófono; nada de lo oído sirve. */
        fun fallo(aviso: String)
    }

    /** [pip]: avisa con un pip antes de abrir el micrófono. */
    fun empezar(pip: Boolean, oyente: Oyente)
    /** Ya terminó de hablar: usa lo dicho. */
    fun terminar()
    /** Cierra el micrófono y tira lo oído. */
    fun cancelar()
}

internal interface VozCharla {
    /** Lee todo [partes], en orden. [alFin]: null si terminó bien. */
    fun decir(partes: List<Pair<String, Idioma>>, alFin: (aviso: String?) -> Unit)
    fun callar()
}

/** La lectura de la pantalla (la misma de la guía, con sus mismos filtros). */
internal interface PantallaCharla {
    sealed interface Lectura {
        data class Texto(val texto: String) : Lectura
        data class No(val motivo: String) : Lectura
    }

    fun leer(alTerminar: (Lectura) -> Unit)
}

/**
 * 1.5.0 · «Hablar con la IA»: el orden de la charla, sin nada de Android (se prueba sin teléfono). Todo en el hilo principal.
 *
 * - El micrófono se abre con un toque; solo se abre solo tras contestar si «Micrófono abierto» está encendido.
 * - No hace nada en el teléfono: contesta y redacta. El texto solo entra al campo con «Insertar» (o diciendo «insértalo»).
 * - La pantalla se lee únicamente si la persona pregunta por ella o toca «Mirar» (1.5.0, vale para un solo pedido).
 * - 1.5.0: Internet solo si pide verificar, investigar o buscar; si no se buscó, se dice antes de la respuesta.
 * - 1.5.0: «escribe…» pone en la tarjeta exactamente lo dictado, sin IA ([OrdenEscribir]); «genera un mensaje…» lo redacta la IA.
 * - Lo hablado vive aquí, en memoria, y se borra al cerrar.
 */
internal class ConversacionHablar(
    private val oido: OidoCharla,
    private val voz: VozCharla,
    private val pantalla: PantallaCharla,
    private val ayuda: () -> AyudaNube?,
    /** Mismas reglas de siempre: campo vigente, no sensible, sin modo privado, teléfono desbloqueado. */
    private val permitido: () -> Boolean,
    private val microfonoAbierto: () -> Boolean,
    private val insertar: (String) -> Boolean,
    private val idiomaTeclas: () -> Idioma,
    private val programar: (Long, () -> Unit) -> CancelarNube,
    private val alCambiar: (VistaHablar) -> Unit,
    private val fecha: (Idioma) -> String = { "" },
    private val reloj: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    var vista = VistaHablar()
        private set
    val abierta: Boolean get() = vista.fase != FaseHablar.CERRADO

    /** Sube con cada cambio de rumbo: lo que llega de un paso anterior se ignora. */
    private var paso = 0L
    private var pedido: CancelarNube? = null
    private var espera: CancelarNube? = null
    private val historial = ArrayList<TurnoCharla>()
    /** 1.5.0 · Avisos de claves ya dichos en esta conversación. */
    private val clavesDichas = HashSet<String>()
    private var textoPantalla: String? = null
    private var pantallaHasta = 0L
    private var seguidos = 0
    /** Lo último que entendió el dictado, tal cual (nunca sale de aquí sin pasar por los filtros). */
    private var dicho = ""
    /** 1.5.0 · Una orden que vino sola: null = lo siguiente se escribe tal cual; si no, es la orden de redactar. */
    private data class Pendiente(val redactar: String?, val idioma: Idioma, val quitarQue: Boolean)
    private var pendiente: Pendiente? = null
    /** El texto de la tarjeta son palabras de la persona que no han pasado por los filtros (puede traer un teléfono). */
    private var borradorPropio = false
    /** 1.5.0 · Lo último que se le pidió a la IA en este turno, para repetirlo con la pantalla si tocan «Mirar». */
    private class Peticion(val texto: String, val idioma: Idioma, val mias: String, val conPantalla: Boolean,
        val borrador: String?, val misPalabras: String?, val borradorPropio: Boolean) { var turno: TurnoCharla? = null }
    private var ultima: Peticion? = null
    /** 1.6.0 · Lo medido en esta vuelta y desde cuándo corre el paso que toca. */
    private var medida = TiemposCharla()
    private var callo: Long? = null
    private var pidio: Long? = null
    private var contesto: Long? = null

    private fun poner(nueva: VistaHablar) {
        vista = nueva
        alCambiar(nueva)
    }

    fun abrir() {
        if (abierta || !permitido()) return
        val ia = ayuda()
        if (ia == null || !ia.charlaLista()) {
            faltaIA { poner(VistaHablar(FaseHablar.LISTO, aviso = sinIA())) }
            return
        }
        ia.prepararCharla()
        escuchar(auto = false)
    }

    /** El orbe: hablar, terminar de hablar, cancelar lo que piensa o interrumpir la voz. */
    fun tocarOrbe() {
        if (!abierta) return
        if (!permitido()) return cerrar()
        when (vista.fase) {
            FaseHablar.LISTO -> if (ayuda()?.charlaLista() == true) escuchar(auto = false) else faltaIA { poner(vista.copy(aviso = sinIA())) }
            FaseHablar.ESCUCHANDO -> if (vista.oyendo) terminarDeOir() else {
                cortar()
                poner(vista.copy(fase = FaseHablar.LISTO))
            }
            FaseHablar.PENSANDO -> {
                cortar()
                poner(vista.copy(fase = FaseHablar.LISTO, parcial = "", aviso = null, buscando = false))
            }
            // 1.5.0: si lo que lee es que no hay quien conteste, solo se calla.
            FaseHablar.HABLANDO -> if (ayuda()?.charlaLista() == true) escuchar(auto = false) else {
                cortar()
                poner(vista.copy(fase = FaseHablar.LISTO))
            }
            FaseHablar.CERRADO -> Unit
        }
    }

    /**
     * 1.5.0 · Botón «Mirar». Mientras piensa o contesta algo que no llevaba la pantalla, repite ese mismo pedido mirándola.
     * Si no, queda encendido para lo siguiente que pidas (y con el micrófono cerrado, lo abre). Otro toque lo apaga.
     */
    fun mirar() {
        if (!abierta || vista.esperaTexto) return
        if (!permitido()) return cerrar()
        if (ayuda()?.charlaLista() != true) return faltaIA { poner(vista.copy(aviso = sinIA())) }
        val u = ultima
        when (vista.fase) {
            FaseHablar.PENSANDO, FaseHablar.HABLANDO -> when {
                u != null && !u.conPantalla -> repetirMirando(u)
                vista.fase == FaseHablar.HABLANDO -> {
                    poner(vista.copy(mirar = true))
                    escuchar(auto = false)
                }
                u == null -> poner(vista.copy(mirar = !vista.mirar)) // todavía está escribiendo lo que dijiste
            }
            FaseHablar.LISTO -> if (vista.mirar) poner(vista.copy(mirar = false)) else {
                poner(vista.copy(mirar = true))
                escuchar(auto = false)
            }
            FaseHablar.ESCUCHANDO -> poner(vista.copy(mirar = !vista.mirar))
            FaseHablar.CERRADO -> Unit
        }
    }

    /** La respuesta sin pantalla no cuenta: ni en lo hablado ni en la tarjeta. */
    private fun repetirMirando(u: Peticion) {
        cortar()
        u.turno?.let { t -> historial.removeAll { it === t } }
        borradorPropio = u.borradorPropio
        medida = TiemposCharla()
        poner(vista.copy(borrador = u.borrador, misPalabras = u.misPalabras, respuesta = "", fuentes = emptyList(), mirar = true))
        atender(u.texto, u.idioma, u.mias)
    }

    /** Botón «Insertar». Si el campo no lo acepta, el panel se queda con el texto a la vista. */
    fun insertarBorrador() {
        val texto = vista.borrador ?: return
        cortar()
        if (insertar(texto)) cerrar()
        else if (abierta) poner(vista.copy(fase = FaseHablar.LISTO, aviso = Interfaz.t(
            "No pude insertarlo en este campo.", "I couldn’t insert it in this field.")))
    }

    /** 1.5.0 · «Usar mis palabras»: en vez de lo que redactó la IA, lo que dijo la persona. */
    fun usarMisPalabras() {
        val mias = vista.misPalabras ?: return
        cortar()
        borradorPropio = true
        // Lo que redactó la IA deja de contar: si luego pide un cambio, que no se mezcle.
        if (historial.lastOrNull()?.respuesta?.contains(REDACTADO) == true) historial.removeAt(historial.lastIndex)
        poner(vista.copy(fase = FaseHablar.LISTO, oyendo = false, parcial = "", aviso = null, borrador = mias, misPalabras = null,
            fuentes = emptyList()))
    }

    /** La X, «No, gracias», cambiar de campo, esconder el teclado o apagar la pantalla: corta todo y olvida lo hablado. */
    fun cerrar() {
        if (!abierta) return
        cortar()
        historial.clear()
        clavesDichas.clear()
        textoPantalla = null
        seguidos = 0
        dicho = ""
        ultima = null
        pendiente = null
        borradorPropio = false
        medida = TiemposCharla()
        poner(VistaHablar())
    }

    /** Micrófono, red, voz y lo que estuviera por pasar. */
    private fun cortar() {
        paso++
        pidio = null
        contesto = null
        espera?.cancelar()
        espera = null
        pedido?.cancelar()
        pedido = null
        oido.cancelar()
        voz.callar()
    }

    private fun escuchar(auto: Boolean) {
        cortar()
        if (!permitido()) return cerrar()
        seguidos = if (auto) seguidos + 1 else 0
        ultima = null
        medida = TiemposCharla()
        callo = null
        val este = paso
        poner(vista.copy(fase = FaseHablar.ESCUCHANDO, oyendo = false, parcial = "", aviso = null, oido = "",
            esperaTexto = pendiente != null))
        oido.empezar(pip = true, object : OidoCharla.Oyente {
            private fun vale() = este == paso && abierta
            override fun abierto() {
                if (vale() && vista.fase == FaseHablar.ESCUCHANDO) poner(vista.copy(oyendo = true))
            }
            override fun parcial(texto: String) { if (vale()) poner(vista.copy(parcial = texto)) }
            override fun termino(texto: String, idioma: Idioma) { if (vale()) oyo(texto.trim(), idioma) }
            override fun fallo(aviso: String) { if (vale()) quieto(aviso) }
        })
    }

    private fun terminarDeOir() {
        callo = reloj()
        poner(vista.copy(fase = FaseHablar.PENSANDO))
        oido.terminar()
    }

    /** El micrófono dejó de oír por la pausa: se nota enseguida, aunque el motor siga escribiendo lo último. */
    fun dejoDeHablar(pausaMs: Long = 0) {
        if (vista.fase != FaseHablar.ESCUCHANDO) return
        callo = reloj()
        medida = medida.copy(pausa = pausaMs)
        poner(vista.copy(fase = FaseHablar.PENSANDO))
    }

    /** 1.6.0 · La voz empezó a oírse. Solo cuenta la primera vez de cada respuesta. */
    fun empezoASonar() {
        val desde = contesto ?: return
        contesto = null
        if (vista.fase == FaseHablar.HABLANDO) poner(vista.copy(tiempos = vista.tiempos?.copy(sonar = reloj() - desde)))
    }

    private fun quieto(aviso: String? = null) = poner(vista.copy(fase = FaseHablar.LISTO, oyendo = false, parcial = "", aviso = aviso, buscando = false))

    private fun oyo(texto: String, idioma: Idioma) {
        if (!permitido()) return cerrar()
        val pregunto = vista.preguntaMas
        medida = medida.copy(entender = callo?.let { reloj() - it })
        if (texto.isBlank()) return quieto(Interfaz.t("No te oí.", "I didn’t hear you."))
        dicho = texto
        pendiente?.let { return completar(it, texto, idioma) }
        when {
            ReglasHablar.quiereCerrar(texto) || pregunto && ReglasHablar.esNo(texto) -> return cerrar()
            vista.borrador != null && ReglasHablar.quiereInsertar(texto) -> return insertarBorrador()
            pregunto && ReglasHablar.esSi(texto) -> return escuchar(auto = true)
        }
        OrdenEscribir.literal(texto, vista.borrador != null)?.let { orden ->
            return if (orden.texto.any { it.isLetterOrDigit() }) escribirTalCual(orden.texto, idioma)
            else pedirTexto(Pendiente(null, idioma, quitarQue = false), Interfaz.t("Dime el texto.", "Tell me the text."))
        }
        // Con un texto en la tarjeta, «hazme un mensaje más corto» es un cambio.
        if (OrdenEscribir.faltaQueDecir(texto) && !(vista.borrador != null && ReglasHablar.pideCambio(texto))) {
            return pedirTexto(Pendiente(texto.takeUnless { OrdenEscribir.ordenLiteral(texto) }, idioma, quitarQue = true),
                Interfaz.t("¿Qué quieres que diga?", "What should it say?"))
        }
        atender(texto, idioma, texto)
    }

    /** Llegó lo que faltaba. Aquí todo es texto («adiós», «insértalo»…): solo «cancela» lo suelta. */
    private fun completar(orden: Pendiente, texto: String, idioma: Idioma) {
        pendiente = null
        poner(vista.copy(esperaTexto = false))
        if (OrdenEscribir.cancela(texto)) return quieto()
        val mio = if (orden.quitarQue) OrdenEscribir.sinQue(texto) else OrdenEscribir.seguro(texto)
        if (orden.redactar == null) escribirTalCual(mio, idioma)
        else atender("${orden.redactar.trim().trimEnd('.', ',', ':', ';')}, que diga: $texto", orden.idioma, mio)
    }

    /** La orden vino sola: se pregunta y se abre el micrófono (es el mismo pedido, no una charla nueva). */
    private fun pedirTexto(orden: Pendiente, pregunta: String) {
        pendiente = orden
        poner(vista.copy(fase = FaseHablar.HABLANDO, oyendo = false, parcial = "", aviso = pregunta, preguntaMas = false,
            oido = dicho, esperaTexto = true))
        val este = paso
        voz.decir(listOf(pregunta to if (Interfaz.ingles) Idioma.EN else Idioma.ES)) { fallo ->
            if (este != paso || !abierta) return@decir
            if (!permitido()) return@decir cerrar()
            if (fallo != null) return@decir quieto(pregunta)
            espera = programar(TRAS_VOZ_MS) { if (este == paso && abierta) escuchar(auto = true) }
        }
    }

    /** 1.5.0 · Sin IA y sin salir del teléfono: exactamente lo dictado. */
    private fun escribirTalCual(texto: String, idioma: Idioma) {
        borradorPropio = true
        val limpio = OcultarDatos.limpiar(texto)
        // Al historial (que sí puede ir a la IA si sigue la charla) solo llega si no trae nada privado.
        if (!ReglasHablar.pareceDatoPrivado(limpio)) recordar(TurnoCharla(Interfaz.t("escribe esto", "write this"), "$REDACTADO $limpio"))
        poner(vista.copy(misPalabras = null, mirar = false)) // «Mirar» no toca lo literal, y no se queda encendido sin querer
        contestar(RespuestaCharla("", texto), idioma)
    }

    private fun recordar(turno: TurnoCharla) {
        historial += turno
        while (historial.size > PromptHablar.MAXIMO_TURNOS) historial.removeAt(0)
    }

    /** [mias]: lo que dijo la persona, para «Usar mis palabras» si la IA redacta. */
    private fun atender(texto: String, idioma: Idioma, mias: String) {
        pidio = reloj()
        val limpio = OcultarDatos.limpiar(texto).take(PromptHablar.MAXIMO_PREGUNTA)
        // La pantalla de hace un momento ya va sola con lo que sigue: «este tema» no la vuelve a leer.
        val prohibida = ReglasHablar.prohibePantalla(limpio)
        if (prohibida) textoPantalla = null // ni la de hace un momento
        val leer = !prohibida && (vista.mirar || ReglasHablar.pideVerPantalla(limpio, vista.borrador != null, conCharla = historial.isNotEmpty()))
        ultima = Peticion(texto, idioma, mias, leer, vista.borrador, vista.misPalabras, borradorPropio)
        if (ReglasHablar.pareceDatoPrivado(limpio)) {
            return avisarHablando(Interfaz.t(
                "Eso parece traer un número, una fecha de nacimiento o una clave privada, así que no lo envié a la IA. Dilo sin ese dato y luego lo escribes tú.",
                "That seems to include a private number, a birth date or a key, so I didn’t send it to the AI. Say it without that and type it yourself later.",
            ))
        }
        poner(vista.copy(fase = FaseHablar.PENSANDO, oyendo = false, parcial = dicho, aviso = null, preguntaMas = false, mirar = false,
            buscando = false))
        if (!leer) return preguntar(limpio, idioma, mias)
        val este = paso
        pantalla.leer { lectura ->
            if (este != paso || !abierta) return@leer
            if (!permitido()) return@leer cerrar()
            when (lectura) {
                is PantallaCharla.Lectura.Texto -> {
                    textoPantalla = lectura.texto
                    pantallaHasta = reloj() + PANTALLA_VIGENTE_MS
                    preguntar(limpio, idioma, mias)
                }
                is PantallaCharla.Lectura.No -> {
                    textoPantalla = null
                    avisarHablando(lectura.motivo)
                }
            }
        }
    }

    private fun preguntar(pregunta: String, idioma: Idioma, mias: String) {
        val ia = ayuda()
        if (ia == null || !ia.charlaLista()) return faltaIA { quieto(sinIA()) }
        // Una pregunta que sigue sobre lo mismo («¿y qué más dice?») usa la pantalla de hace un momento, no una nueva.
        val vista0 = textoPantalla?.takeIf { reloj() < pantallaHasta }
        // 1.5.0: un mensaje nuevo no lleva el de antes (ni en el borrador ni en lo ya hablado): la IA los mezclaba.
        val nuevo = OrdenEscribir.textoNuevo(pregunta) && !(vista.borrador != null && ReglasHablar.pideCambio(pregunta) && OrdenEscribir.faltaQueDecir(pregunta))
        var borrador = vista.borrador?.takeUnless { nuevo }?.take(PromptHablar.MAXIMO_BORRADOR)
        val redacta = ReglasHablar.pideRedactar(pregunta)
        val cambio = borrador != null && ReglasHablar.pideCambio(pregunta)
        val pideTexto = redacta || cambio
        var tapado = borrador?.let { OcultarDatos.limpiar(it) }
        if (borradorPropio && tapado != null && (tapado != borrador || ReglasHablar.pareceDatoPrivado(tapado))) {
            borrador = null // si pregunta otra cosa, se contesta sin mandar su texto
            tapado = null
            if (cambio) return avisarHablando(Interfaz.t(
                "Tu texto parece traer un dato privado, así que no lo envié a la IA. Puedes insertarlo tal cual.",
                "Your text seems to include private data, so I didn’t send it to the AI. You can insert it as is.",
            ))
        }
        val antes = if (nuevo) historial.filterNot { REDACTADO in it.respuesta } else historial.toList()
        val buscar = ReglasHablar.pideBuscar(pregunta)
        val busqueda = if (buscar) ia.busqueda() else EstadoBusqueda.APAGADA
        if (buscar && busqueda == EstadoBusqueda.LISTA) {
            poner(vista.copy(buscando = true))
            seguidos += PESO_BUSQUEDA // cuesta aparte: con «Micrófono abierto», pocas seguidas sin que nadie toque nada
        }
        val charla = PedidoCharla(pregunta, idioma, antes, tapado, vista0, fecha(idioma), redactar = pideTexto, buscar = buscar)
        val peticion = ultima
        val este = paso
        pedido = ia.pedir(PedidoNube(texto = pregunta, origen = idioma, traducir = false, charla = charla)) { r ->
            if (este != paso || !abierta) return@pedir
            pedido = null
            medida = medida.copy(contestar = pidio?.let { reloj() - it })
            if (!permitido()) return@pedir cerrar()
            val texto = r.texto
            // Lo dice el teclado, no la IA: así nunca parece verificado algo que no se buscó.
            val claveCaida = r.claveCaida?.takeIf(clavesDichas::add)
            val aviso = listOfNotNull(r.aviso, claveCaida).joinToString(" ").ifEmpty { null }
            // Si el aviso de la clave ya da el mismo motivo, no se repite.
            val yaDicho = claveCaida != null && r.falloBusqueda != null && r.falloBusqueda.substringBefore(" (") in claveCaida
            val sinVerificar = if (buscar) notaBusqueda(busqueda, r.busco, r.fuentes, r.falloBusqueda, yaDicho) else null
            if (texto.isNullOrBlank()) return@pedir avisarHablando(listOfNotNull(aviso, r.falloBusqueda?.let { sinVerificar }, Interfaz.t(
                "Ninguna de tus IAs pudo contestar ahora. Revisa Internet y tus claves, o inténtalo otra vez.",
                "None of your AIs could answer right now. Check the internet and your keys, or try again.",
            )).joinToString(" "))
            // 1.5.0: con que haya podido buscar basta (un proveedor puede no decir que buscó). Revisión: la pantalla, igual, salvo que
            // pregunte qué contestar.
            val leida = PromptHablar.interpretar(texto, pideTexto, deFuera = r.busco || buscar && busqueda == EstadoBusqueda.LISTA ||
                vista0 != null && !ReglasHablar.preguntaQueDecir(pregunta))
            if (leida.borrador == null && leida.dicho.isBlank()) return@pedir quieto(Interfaz.t("La IA contestó vacío.", "The AI returned an empty reply."))
            // Que en lo que sigue la IA tampoco crea que ya lo había verificado.
            val turno = TurnoCharla(pregunta, listOfNotNull(if (buscar && !r.busco) SIN_BUSCAR else null, leida.dicho.ifBlank { null }, leida.borrador?.let { "$REDACTADO $it" }).joinToString(" "))
            recordar(turno)
            peticion?.turno = turno
            if (leida.borrador != null) {
                borradorPropio = false
                // Al cambiar un borrador siguen valiendo las palabras de la primera vez.
                if (borrador == null || redacta && !ReglasHablar.pideCambio(pregunta)) {
                    poner(vista.copy(misPalabras = OrdenEscribir.misPalabras(mias).takeIf { redacta && it != leida.borrador }))
                }
            }
            contestar(leida, idioma, aviso = aviso, claveCaida = claveCaida, sinVerificar = sinVerificar,
                fuentes = r.fuentes.take(FuenteWeb.MAXIMAS))
        }
    }

    /** null: se buscó y la respuesta trae sus fuentes. */
    private fun notaBusqueda(estado: EstadoBusqueda, busco: Boolean, fuentes: List<FuenteWeb>, fallo: String?, yaDicho: Boolean): String? = when {
        busco && fuentes.isNotEmpty() -> null
        busco -> Interfaz.t("Busqué en Internet, pero la respuesta no cita ninguna fuente: no la des por confirmada.",
            "I searched the internet, but the answer doesn’t cite any source: don’t take it as confirmed.")
        estado == EstadoBusqueda.APAGADA -> Interfaz.t(
            "Sin verificar: no busqué en Internet porque está apagado. Se enciende en Ajustes, Internet y claves, «Hablar y buscar».",
            "Not verified: I didn’t search the internet because it’s off. Turn it on in Settings, Internet and keys, “Talk and search”.")
        estado == EstadoBusqueda.SIN_IA && fallo == null -> Interfaz.t(
            "Sin verificar: no busqué en Internet. Para eso hace falta una IA que busque, encendida y con su clave: ChatGPT, Claude, OpenAI, Ollama Cloud u OpenRouter. Míralo en Ajustes, Internet y claves, «Hablar y buscar».",
            "Not verified: I didn’t search the internet. That needs an AI that can search, turned on with its key: ChatGPT, Claude, OpenAI, Ollama Cloud or OpenRouter. See Settings, Internet and keys, “Talk and search”.")
        else -> Interfaz.t("Sin verificar: no pude buscar en Internet", "Not verified: I couldn’t search the internet") +
            (fallo?.takeUnless { yaDicho }?.let { " (${it.replaceFirstChar(Char::lowercase)})" } ?: "") + "."
    }

    private fun contestar(r: RespuestaCharla, idioma: Idioma, aviso: String? = null,
        claveCaida: String? = null, sinVerificar: String? = null, fuentes: List<FuenteWeb> = emptyList()) {
        val nuevo = r.borrador
        val mas = nuevo == null
        contesto = reloj()
        poner(vista.copy(fase = FaseHablar.HABLANDO, parcial = "", oido = dicho, respuesta = r.dicho,
            aviso = listOfNotNull(aviso, sinVerificar).joinToString(" ").ifEmpty { null },
            borrador = nuevo ?: vista.borrador, preguntaMas = mas, buscando = false, fuentes = fuentes, tiempos = medida))
        val pantallas = if (Interfaz.ingles) Idioma.EN else Idioma.ES
        fun lengua(t: String) = DetectorIdioma.de(t, idioma)
        val base = lengua(listOfNotNull(r.dicho.ifBlank { null }, nuevo).first())
        fun hablado(t: String, l: Idioma) = PromptHablar.sinEnlaces(t, if (l == Idioma.EN) "a link" else "un enlace") to l
        val partes = buildList {
            if (claveCaida != null) add(claveCaida to pantallas)
            if (sinVerificar != null) add(sinVerificar to pantallas)
            if (r.dicho.isNotBlank()) add(hablado(r.dicho, base))
            if (nuevo != null) {
                add(hablado(PromptHablar.paraVoz(nuevo), lengua(nuevo)))
                add(Interfaz.t("Toca Insertar, o toca el orbe y dime qué cambio.", "Tap Insert, or tap the orb and tell me what to change.") to pantallas)
            } else add((if (base == Idioma.EN) "Anything else?" else "¿Algo más?") to base)
        }
        decir(partes, seguir = true)
    }

    /** Algo que hay que decirle y que no es una respuesta: se lee, se deja escrito y nunca abre el micrófono solo. */
    private fun avisarHablando(aviso: String) {
        contesto = reloj()
        poner(vista.copy(fase = FaseHablar.HABLANDO, oyendo = false, parcial = "", aviso = aviso, preguntaMas = false, oido = dicho,
            respuesta = "", buscando = false, fuentes = emptyList(), tiempos = medida))
        decir(listOf(aviso to if (Interfaz.ingles) Idioma.EN else Idioma.ES), seguir = false)
    }

    private fun decir(partes: List<Pair<String, Idioma>>, seguir: Boolean) {
        val este = paso
        voz.decir(unir(partes)) { fallo ->
            if (este != paso || !abierta) return@decir
            if (!permitido()) return@decir cerrar()
            poner(vista.copy(fase = FaseHablar.LISTO, aviso = fallo ?: vista.aviso))
            // «Micrófono abierto»: vuelve a escuchar, salvo si la voz falló o va demasiado rato sin que nadie toque nada.
            if (seguir && fallo == null && microfonoAbierto() && seguidos < SEGUIDOS_MAXIMOS) {
                espera = programar(TRAS_VOZ_MS) { if (este == paso && abierta) escuchar(auto = true) }
            }
        }
    }

    /** Junta lo seguido en el mismo idioma: una sola lectura suena mejor que varias. */
    private fun unir(partes: List<Pair<String, Idioma>>): List<Pair<String, Idioma>> {
        val salida = ArrayList<Pair<String, Idioma>>()
        for ((texto, idioma) in partes) {
            if (texto.isBlank()) continue
            val ultimo = salida.lastOrNull()
            if (ultimo?.second == idioma) salida[salida.lastIndex] = ultimo.first + "\n" + texto to idioma else salida += texto to idioma
        }
        return salida
    }

    /** 1.5.0: si no hay quien conteste porque se perdió una clave de buscar, se lee en voz alta; si no, el aviso escrito de siempre. */
    private fun faltaIA(escrito: () -> Unit) {
        val perdida = ayuda()?.avisoCharla() ?: return escrito()
        cortar()
        avisarHablando(perdida)
    }

    private fun sinIA() = ayuda()?.avisoCharla() ?: Interfaz.t(
        "Para hablar enciende una IA en Ajustes → Internet y claves.", "To talk, turn on an AI in Settings → Internet and keys.",
    )

    companion object {
        /** Tras la voz y antes de abrir el micrófono solo: que no se oiga a sí misma. */
        const val TRAS_VOZ_MS = 450L
        private const val REDACTADO = "[texto redactado]"
        private const val SIN_BUSCAR = "(contestado sin buscar en Internet)"
        const val SEGUIDOS_MAXIMOS = 20
        /** Una búsqueda cuenta como tantas vueltas: unos 4 pedidos con búsqueda sin tocar nada, y el micrófono ya no se abre solo. */
        const val PESO_BUSQUEDA = 5
        const val PANTALLA_VIGENTE_MS = 180_000L
    }
}
