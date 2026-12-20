package com.titanskeyboard.keyboard.guia

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.titanskeyboard.keyboard.CancelarNube
import com.titanskeyboard.keyboard.DetectorIdioma
import com.titanskeyboard.keyboard.Idioma
import com.titanskeyboard.keyboard.Interfaz
import com.titanskeyboard.keyboard.LectorCopiado
import com.titanskeyboard.keyboard.LectorDeTexto
import com.titanskeyboard.keyboard.LectorLocal
import com.titanskeyboard.keyboard.ReglasNube
import com.titanskeyboard.keyboard.ReglasVozMejorada
import com.titanskeyboard.keyboard.ReproductorPcm
import com.titanskeyboard.keyboard.TraductorConNube
import com.titanskeyboard.keyboard.TraductorLocal
import java.util.concurrent.Executors

/**
 * 0.2.12 · Guía de pantalla: une el bucle (puro) con el teléfono. Vive mientras viva el proceso (el teclado y el
 * servicio de Accesibilidad comparten proceso), así la guía sigue hablando aunque el teclado se esconda al tocar
 * la otra app. Todo en el hilo principal salvo la lectura de la pantalla (va a un hilo aparte, como pide el
 * contrato). No guarda nada en disco ni escribe registros.
 */
class ControlGuia private constructor(contexto: Context) {
    private val app = contexto.applicationContext
    private val principal = Handler(Looper.getMainLooper())
    private val lectura = Executors.newSingleThreadExecutor()
    private val circulo = CirculoGuia()

    // ---------------- 1.3.0 · Modo conversación y estado visible ----------------

    /**
     * De dónde llegó una orden: de la escucha propia (la ventanita del atajo), del oído vivo (1.3.0: el servicio en
     * primer plano de la sesión live) o del dictado del teclado.
     */
    enum class Origen { ESCUCHA_PROPIA, ESCUCHA_VIVA, TECLADO }

    private val ajustesGuia get() = AjustesGuia(app)

    val sesion = SesionGuia(
        reloj = android.os.SystemClock::elapsedRealtime,
        duracionMs = { ajustesGuia.duracionSesionMin * 60_000L },
        silencioVivoMs = { ajustesGuia.silencioVivoSeg * 1_000L },
    )
    private val capa = CapaGuia()
    private var dijoUnMomento = false
    /** Lo que hay que decir al cerrar la sesión cuando la guía está a punto de hablar (se dice junto, sin cortarse). */
    private var anadir: String? = null

    /** El círculo dorado y, a la vez, el destino de la flechita del estado visible. */
    private val dibujo = object : DibujoResalte {
        override fun mostrar(contexto: Context, limites: Limites) {
            circulo.mostrar(contexto, limites)
            capa.destino(limites)
        }

        override fun quitar() {
            circulo.quitar()
            capa.destino(null)
        }
    }

    private val tic = object : Runnable {
        override fun run() {
            if (!sesion.activa) return
            // Teléfono bloqueado, llamada o Modo privado: la sesión se apaga SIEMPRE (también entre tareas).
            impedimento()?.let { cerrarPorImpedimento(it); return }
            sesion.tic()?.let { trasCierre(it) } ?: run {
                // Pensando más de 3 s: «Un momento» (por la voz del teléfono).
                if (sesion.fase == FaseConversacion.PENSANDO && sesion.enFaseMs() >= SesionGuia.UN_MOMENTO_MS && !dijoUnMomento) {
                    dijoUnMomento = true
                    hablando = true
                    vozGuia.abrir(Interfaz.t("Un momento.", "One moment."), idiomaPantallas())
                }
                refrescarCapa()
            }
            if (sesion.activa) principal.postDelayed(this, 1_000L)
        }
    }

    private fun arrancarTic() {
        principal.removeCallbacks(tic)
        principal.postDelayed(tic, 1_000L)
    }

    private fun refrescarCapa() {
        if (sesion.fase != FaseConversacion.PENSANDO) dijoUnMomento = false
        val vista = EstadoVisible.de(sesion.fase, estado, sesion.enFaseMs())
        val contexto = PuenteGuia.fuente as? Context
        if (vista.forma == FormaEstado.NADA || contexto == null) capa.quitar()
        else capa.mostrar(contexto, vista, estado?.toques ?: 0)
    }

    /** ¿Hay una sesión de la guía abierta (el estado visible se ve)? */
    val sesionActiva: Boolean get() = sesion.activa

    /** El atajo otra vez (o «Parar la guía» del menú): corta al instante, sin decir nada. */
    fun cortarConAtajo() {
        if (sesion.cerrar(CierreSesion.ATAJO)) trasCierre(CierreSesion.ATAJO) else {
            parar()
            callar()
        }
    }

    /** Bloqueo, llamada o Modo privado: la sesión se apaga (en silencio; el Modo privado lo dice la guía). */
    fun cerrarPorImpedimento(motivo: Impedimento) {
        val cierre = when (motivo) {
            Impedimento.BLOQUEADO -> CierreSesion.BLOQUEO
            Impedimento.LLAMADA -> CierreSesion.LLAMADA
            Impedimento.PRIVADO -> CierreSesion.PRIVADO
        }
        if (sesion.cerrar(cierre)) trasCierre(cierre)
    }

    /** La pantalla se apagó: fuera la sesión al instante. */
    fun pantallaApagada() = cerrarPorImpedimento(Impedimento.BLOQUEADO)

    /** La escucha propia no oyó nada: si la sesión esperaba una orden, se desconecta. */
    fun escuchaPropiaSinVoz() {
        if (sesion.activa && !bucle.activa) {
            if (sesion.cerrar(CierreSesion.SILENCIO)) trasCierre(CierreSesion.SILENCIO)
        }
    }

    /**
     * Se cerró la sesión: se para la guía (si seguía), se quita el estado y se dice el motivo. [callarSiNada]: sin
     * nada que decir, la voz se calla (el atajo y «para»).
     */
    private fun trasCierre(cierre: CierreSesion, callarSiNada: Boolean = true) {
        envio.cancelar() // revisión: un «toca enviar» pendiente nunca arranca tras cerrar
        PuenteGuia.delicadoPregunta = false
        // 1.3.0 · Ningún micrófono vivo queda abierto tras cerrar, sea cual sea el motivo (si no corría, no pasa nada).
        ServicioOidoVivo.detener(app)
        principal.removeCallbacks(tic)
        dijoUnMomento = false
        val mensaje = SesionGuia.mensaje(cierre, ajustesGuia.duracionSesionMin)
        if (bucle.activa) bucle.parar() // en silencio: lo de antes se calla
        PuenteGuia.alCambiarPantalla = null
        capa.quitar()
        if (ajustesGuia.avisosSonoros && cierre != CierreSesion.UNA_TAREA) PipGuia.grave()
        when {
            mensaje != null && enPublicar -> anadir = mensaje // la guía va a hablar ahora: se dice junto
            mensaje != null -> decir(mensaje, idiomaPantallas())
            cierre == CierreSesion.UNA_TAREA -> Unit // la guía ya lo dice
            callarSiNada -> callar()
        }
    }

    /** Verdadero mientras la guía publica su estado (justo antes de hablar). */
    private var enPublicar = false

    /** Cada cambio de la guía: la sesión sigue o se cierra, y el estado visible se actualiza. */
    private fun alBucle(nuevo: EstadoGuia) {
        if (!sesion.activa) return refrescarCapa()
        enPublicar = true
        try {
            sesion.alBucle(nuevo.fase, nuevo.fin)?.let { trasCierre(it) }
        } finally {
            enPublicar = false
        }
        if (anadir != null) {
            // Si la guía no llega a hablar (se paró en silencio), lo pendiente se dice igual.
            principal.post { anadir?.let { anadir = null; decir(it, idiomaPantallas()) } }
        }
        refrescarCapa()
    }

    // ---------------- 1.3.0 · «Insértalo» ----------------

    /**
     * «Insértalo» (y «insértalo y envíalo»): el borrador que la guía dejó en el teclado va al campo, igual que tocar
     * «Insertar» (mismas reglas: nunca en contraseñas ni en Modo privado; solo con el teclado abierto en ese campo).
     * Con [enviar], después se busca y se toca «Enviar» (Modo seguro pregunta antes, como siempre).
     */
    private fun insertarBorrador(enviar: Boolean) {
        // Revisión: solo el borrador que dejó la acción de escribir, nunca lo leído o traducido de la pantalla.
        val borrador = borradorGuia.paraInsertar(texto)
        if (borrador == null) {
            avisarDiciendo(Interfaz.t("No tengo ningún texto para insertar. Dime qué mensaje quieres escribir.",
                "I don’t have any text to insert. Tell me what message you want to write."))
            return
        }
        val hecho = try { insertador?.invoke(borrador) == true } catch (_: RuntimeException) { false }
        if (!hecho) {
            avisarDiciendo(Interfaz.t(
                "No pude insertarlo. Toca el campo del mensaje para que se abra el teclado y dime «insértalo» otra vez.",
                "I couldn’t insert it. Tap the message box so the keyboard opens and say “insert it” again.",
            ))
            return
        }
        texto = null
        aviso = null
        borradorGuia.olvidar()
        avisar()
        if (!enviar) {
            avisarDiciendo(Interfaz.t("Listo, lo inserté. Di «envíalo» cuando quieras.", "Done, I inserted it. Say “send it” when you’re ready."))
            return
        }
        // La app tarda un instante en cambiar el botón del micrófono por «Enviar». Se cancela con «para», el atajo, el
        // bloqueo o el cierre; y al llegar su hora solo sigue si la sesión sigue abierta y nada lo impide.
        envio.programar(ESPERA_INSERTAR_MS, sigue = { sesion.activa && impedimento() == null }) {
            bucle.empezar(Interfaz.t("toca enviar", "tap send"))
        }
    }

    private val borradorGuia = BorradorGuia()
    private val envio = EnvioDiferido { ms, accion ->
        val tarea = Runnable { accion() }
        principal.postDelayed(tarea, ms)
        CancelarNube { principal.removeCallbacks(tarea) }
    }

    /** Lo que se ve en el panel del teclado (si está abierto). */
    data class Vista(val estado: EstadoGuia?, val texto: String?, val aviso: String?)

    private val oyentes = LinkedHashSet<(Vista) -> Unit>()
    private var estado: EstadoGuia? = null
    /** Texto del panel «Copiar / Insertar» (un borrador, la pantalla leída o su traducción). Solo en memoria. */
    var texto: String? = null
        private set
    var aviso: String? = null
        private set

    // ---------------- Voz ----------------

    /** Lo que dice la guía (frases cortas de la IA, ya tapadas): la voz de «Escuchar» (mejorada si está encendida). */
    private var hablando = false
    private val telefonoGuia = LectorLocal(app, { hablando }, { hablando = false }, seguirConAvisoCorto = true) { }
    private val vozGuia = LectorCopiado(
        voz = { ReglasVozMejorada.de(app) },
        telefono = object : LectorDeTexto {
            override fun abrir(texto: String, idioma: Idioma) = telefonoGuia.abrir(texto, idioma)
            override fun cerrar() = telefonoGuia.cerrar()
        },
        reproductor = ReproductorPcm(app),
        permitido = { hablando },
        alConcluir = { hablando = false },
        alVoz = { },
    )

    /** Lo que sale de la pantalla («Lee mi pantalla», «Tradúcelo»): solo la voz del teléfono, nada a la nube. */
    private var leyendo = false
    private val telefonoPantalla = LectorLocal(app, { leyendo }, { leyendo = false }, seguirConAvisoCorto = true) { }

    private fun decir(fraseGuia: String, idioma: Idioma, deLaGuia: Boolean = false) {
        callar()
        var frase = fraseGuia
        anadir?.let { frase = "$frase $it"; anadir = null }
        // 1.3.0 · Modo conversación: al terminar una tarea con la sesión abierta, «¿Qué sigo?».
        val terminada = deLaGuia && !bucle.activa && (estado?.fase == FaseGuia.LISTA || estado?.fase == FaseGuia.DETENIDA)
        if (terminada && sesion.sigueEscuchando) frase = "$frase ${SesionGuia.queSigo(sesion.viva)}"
        hablando = true
        vozGuia.abrir(frase, idioma)
    }

    private fun leerEnVoz(texto: String, idioma: Idioma) {
        callar()
        leyendo = true
        telefonoPantalla.abrir(texto, idioma)
    }

    fun callar() {
        hablando = false
        leyendo = false
        vozGuia.cerrar()
        telefonoPantalla.cerrar()
    }

    /** Un aviso solo en el panel, sin voz (p. ej. no se pudo abrir el micrófono para la meta). */
    fun avisoPanel(mensaje: String) {
        aviso = mensaje
        avisar()
    }

    // ---------------- La pantalla ----------------

    private val pantalla = object : PantallaGuia {
        override fun leer(alTerminar: (Lectura) -> Unit) {
            val fuente = PuenteGuia.fuente
            if (fuente == null) {
                principal.post { alTerminar(Lectura.SinServicio) }
                return
            }
            lectura.execute {
                val resultado = try { fuente.leer() } catch (_: RuntimeException) { ResultadoLectura.SinServicio }
                principal.post { alTerminar(convertir(resultado)) }
            }
        }

        override fun resaltar(indice: Int) {
            PuenteGuia.dibujo = dibujo
            PuenteGuia.fuente?.resaltar(indice)
        }

        override fun quitarResalte() {
            PuenteGuia.fuente?.quitarResalte() ?: circulo.quitar()
        }

        override fun escribirWeb(indice: Int, texto: String): Boolean =
            try { PuenteGuia.fuente?.escribirDireccion(indice, texto) == true } catch (_: RuntimeException) { false }

        // 1.2.0 · Actuar: el servicio es la segunda llave (vuelve a mirar la política con el nodo fresco).
        override val puedeActuar: Boolean get() = PuenteGuia.fuente != null

        override fun actuar(accion: AccionPantalla, confirmado: Boolean, alTerminar: (ResultadoAccion) -> Unit) {
            val fuente = PuenteGuia.fuente
            if (fuente == null) {
                principal.post { alTerminar(ResultadoAccion.SIN_SERVICIO) }
                return
            }
            // Fuera del hilo principal (recorrer nodos, la lista de apps y el clic son llamadas a Android).
            lectura.execute {
                val resultado = try { fuente.actuar(accion, confirmado) } catch (_: RuntimeException) { ResultadoAccion.NO_SE_PUDO }
                principal.post { alTerminar(resultado) }
            }
        }
    }

    /** 1.2.0 · Para «Lee mi pantalla» y «Tradúcelo»: no pisa la lectura de la guía. */
    private fun leerParaMostrar(alTerminar: (Lectura) -> Unit) {
        val fuente = PuenteGuia.fuente
        if (fuente == null) {
            principal.post { alTerminar(Lectura.SinServicio) }
            return
        }
        lectura.execute {
            val resultado = try { fuente.leerParaMostrar() } catch (_: RuntimeException) { ResultadoLectura.SinServicio }
            principal.post { alTerminar(convertir(resultado)) }
        }
    }

    private fun convertir(resultado: ResultadoLectura): Lectura = when (resultado) {
        is ResultadoLectura.Texto -> Lectura.Elementos(
            resultado.elementos.map { it.visible() },
            ContextoPantalla(resultado.paquete, resultado.modoAbierto, AjustesGuia(app).paquetesExtra,
                delicadoPregunta = PuenteGuia.delicadoPregunta),
        )
        is ResultadoLectura.Bloqueada -> Lectura.Bloqueada(resultado.motivo.explicacion())
        ResultadoLectura.SinServicio -> Lectura.SinServicio
    }

    // ---------------- El bucle ----------------

    val bucle: BucleGuia = BucleGuia(
        pantalla = { pantalla },
        ayuda = { ReglasNube.de(app) },
        salida = object : SalidaGuia {
            override fun decir(texto: String, idioma: Idioma) = this@ControlGuia.decir(texto, idioma, deLaGuia = true)
            override fun callar() = this@ControlGuia.callar()
            override fun estado(estado: EstadoGuia) {
                this@ControlGuia.estado = estado
                // Los cambios de pantalla solo se escuchan mientras se guía.
                PuenteGuia.alCambiarPantalla = if (bucle.activa) oyenteCambio else null
                alBucle(estado)
                avisar()
            }
            override fun mostrarTexto(texto: String) {
                borradorGuia.deEscritura(texto) // solo la acción de escribir de la guía llama aquí
                this@ControlGuia.texto = texto
                avisar()
            }
        },
        programar = { ms, accion ->
            val tarea = Runnable { accion() }
            principal.postDelayed(tarea, ms)
            CancelarNube { principal.removeCallbacks(tarea) }
        },
        impedimento = ::impedimento,
    )

    /** 1.2.0 · Teléfono bloqueado, Modo privado del teclado o una llamada: la guía no hace nada. */
    private fun impedimento(): Impedimento? = when {
        EnlaceGuia.bloqueado(app) -> Impedimento.BLOQUEADO
        EnlaceGuia.privado(app) -> Impedimento.PRIVADO
        enLlamada() -> Impedimento.LLAMADA
        else -> null
    }

    /** Llamada de teléfono o de voz por Internet (WhatsApp…): el modo del audio lo dice sin permisos. */
    private fun enLlamada(): Boolean = try {
        when (app.getSystemService(android.media.AudioManager::class.java)?.mode) {
            android.media.AudioManager.MODE_IN_CALL, android.media.AudioManager.MODE_IN_COMMUNICATION,
            android.media.AudioManager.MODE_RINGTONE, android.media.AudioManager.MODE_CALL_SCREENING -> true
            else -> false
        }
    } catch (_: RuntimeException) {
        true
    }

    private var ultimoPaquete: String? = null
    private val oyenteCambio: (String) -> Unit = { paquete ->
        val nueva = paquete != ultimoPaquete
        ultimoPaquete = paquete
        bucle.pantallaCambio(nuevaVentana = nueva)
    }

    /**
     * Una meta u orden para la guía. [origen]: de dónde llegó. La escucha propia (la ventanita del atajo) y el oído
     * vivo son modo conversación; la meta dictada con el teclado es una sola tarea.
     */
    fun guiar(meta: String, origen: Origen = Origen.TECLADO) {
        val orden = OrdenesGuia.de(meta)
        // «Ya», «para», «terminé», «listo, gracias»: se cierra la sesión (y la guía, si seguía), sin decir nada.
        if (orden == OrdenesGuia.Orden.PARAR) {
            if (sesion.cerrar(CierreSesion.VOZ)) trasCierre(CierreSesion.VOZ)
            bucle.parar()
            PuenteGuia.alCambiarPantalla = null
            callar()
            return
        }
        sesion.orden(conversacion = origen == Origen.ESCUCHA_PROPIA || origen == Origen.ESCUCHA_VIVA)
        arrancarTic()
        refrescarCapa()
        when {
            orden is OrdenesGuia.Orden.Insertar -> {
                insertarBorrador(orden.enviar)
                if (!envio.esperando) sinGuiaViva() // 1.3.0: sin «toca enviar» pendiente, el oído vivo vuelve
                return
            }
            // Sin guía en marcha, «continúa» o «sí» no son una meta: se pide la tarea (nunca se manda «sí» a la IA).
            !bucle.activa && (orden == OrdenesGuia.Orden.CONTINUAR || orden == OrdenesGuia.Orden.SI) -> {
                avisarDiciendo(Interfaz.t("No hay nada pendiente. Dime qué hago.", "There’s nothing pending. Tell me what to do."))
                sinGuiaViva()
                return
            }
        }
        // 1.3.0 · Con el oído vivo no hay menú dorado: «lee mi pantalla» y «tradúcelo» también se piden por voz.
        if (origen == Origen.ESCUCHA_VIVA && !(bucle.activa && bucle.esperaPersona)) {
            when (OrdenesVivas.de(meta)) {
                OrdenesVivas.Orden.LEER -> { sinGuiaViva(); leerPantalla(); return }
                OrdenesVivas.Orden.TRADUCIR -> { sinGuiaViva(); traducirPantalla(); return }
                null -> Unit
            }
        }
        // 1.2.0 · Con una guía activa, «atrás», «abre X», «toca X», «sí»… son órdenes de la guía.
        // Un «sí» dicho como meta solo vale si la guía espera el «sí» y dentro de los 45 s;
        // si no, se ignora (no empieza otra guía con la meta «sí»).
        if (bucle.activa && bucle.orden(meta)) return
        texto = null
        aviso = null
        ultimoPaquete = null
        bucle.empezar(meta)
    }

    fun continuar() = bucle.continuar()

    // ---------------- 1.3.0 · Oído vivo (modo live) ----------------

    /** ¿La voz del teléfono está sonando? (La guía o «Lee mi pantalla».) Mientras tanto el oído vivo no escucha. */
    val vozOcupada: Boolean get() = hablando || leyendo || android.os.SystemClock.elapsedRealtime() < lecturaHasta

    /**
     * 1.3.0 · «Lee mi pantalla» o «Tradúcelo» en camino (todavía no suena): el oído vivo no se abre en medio. Se
     * borra al empezar a hablar; si algo se pierde, vence solo a los [LECTURA_MAX_MS].
     */
    private var lecturaHasta = 0L

    private fun lecturaEnCamino() { lecturaHasta = android.os.SystemClock.elapsedRealtime() + LECTURA_MAX_MS }

    private fun lecturaLista() { lecturaHasta = 0L }

    /**
     * Un toque al atajo con «Escuchar entre tareas» encendido: abre la sesión con el oído vivo. Falso si
     * algo lo impide (bloqueo, llamada, Modo privado, una sesión ya abierta). Quien llama arranca el servicio.
     */
    fun empezarViva(): Boolean {
        if (impedimento() != null || bucle.activa) return false
        if (!sesion.empezarViva()) return false
        dijoUnMomento = false
        vivoEncendido = true
        PuenteGuia.delicadoPregunta = true // lo delicado siempre pide «sí» mientras dure la sesión viva
        arrancarTic()
        refrescarCapa()
        // Vigilante de arranque: si el servicio no arrancó en 3 s, se cierra y se dice.
        val numero = sesion.numero
        principal.postDelayed({
            OidoVivo.arranqueVencido(numero, sesion.activa, sesion.viva, sesion.numero, servicioArrancado)
                ?.let { cerrarViva(it) }
        }, OidoVivo.ARRANQUE_MAX_MS)
        return true
    }

    /** 1.3.0 (revisión) · El número de la sesión cuyo servicio ya arrancó (lo pone el servicio). */
    var servicioArrancado: Int? = null

    /** 1.3.0 (revisión) · El servicio, para que el dictado del teclado le pida el micrófono (null = no corre). */
    var cederMicrofono: (() -> Boolean)? = null

    /** «Escuchar entre tareas» leído una vez por turno (no cada 150 ms). */
    private var vivoEncendido = true
    private var pausaTecladoHasta = 0L
    private val ventanaSi = VentanaSi()

    /**
     * 1.3.0 (revisión) · El dictado del teclado va a empezar: si el oído vivo tiene el micrófono, lo suelta y se pausa
     * mientras el teclado dicta. Verdadero si había que soltarlo (el teclado reintenta en un instante).
     */
    fun tecladoPideMicrofono(): Boolean {
        if (!sesion.activa || !sesion.viva) return false
        pausaTecladoHasta = android.os.SystemClock.elapsedRealtime() + OidoVivo.PAUSA_TECLADO_MS
        return cederMicrofono?.invoke() == true
    }

    /** El servicio pregunta qué hacer con el micrófono ([turnoAbierto]: tiene un turno abierto). Hilo principal. */
    fun pasoOidoVivo(turnoAbierto: Boolean, vozLibre: Boolean): OidoVivo.Paso {
        val ahora = android.os.SystemClock.elapsedRealtime()
        // Si se apagó «Escuchar entre tareas» a mitad de sesión, la sesión viva se apaga (en silencio).
        if (sesion.activa && sesion.viva && !vivoEncendido) cerrarViva(CierreSesion.VOZ)
        val libre = vozLibre && !envio.esperando // un «toca enviar» que está por arrancar: la guía va a actuar
        ventanaSi.mirar(bucle.preguntaActual, sesion.numero, libre, ahora)
        val delTeclado = ahora < pausaTecladoHasta ||
            (!turnoAbierto && com.titanskeyboard.core.audio.CoordinadorAudio.compartido.ocupado())
        val paso = OidoVivo.paso(
            sesionActiva = sesion.activa,
            viva = sesion.viva,
            fase = sesion.fase,
            bucleActiva = bucle.activa,
            esperaPersona = bucle.esperaPersona,
            vozLibre = libre,
            impedimento = impedimento() != null,
            turnoAbierto = turnoAbierto,
            esperaEscritura = bucle.activa && estado?.fase == FaseGuia.ESPERA_ESCRITURA,
            microfonoDelTeclado = delTeclado,
        )
        if (paso == OidoVivo.Paso.ABRIR) {
            // Las preferencias se leen una vez por turno, justo antes de abrir el micrófono.
            vivoEncendido = ajustesGuia.escuchaViva
            if (!vivoEncendido) {
                cerrarViva(CierreSesion.VOZ)
                return OidoVivo.Paso.TERMINAR
            }
        }
        return paso
    }

    /** El oído vivo abrió el micrófono: «Escuchando» (o lo que espera la guía, si espera a la persona). */
    fun oidoVivoAbierto() {
        sesion.oidoVivoAbierto(bucle.activa && bucle.esperaPersona)
        refrescarCapa()
    }

    /** El oído vivo oyó [texto]: va por las mismas reglas que todo lo demás (guiar, Modo privado, Modo seguro). */
    fun oyoVivo(texto: String, empezoAHablar: Long = android.os.SystemClock.elapsedRealtime()) {
        if (!sesion.activa || !sesion.viva) return
        if (EnlaceGuia.privado(app)) { // se encendió el Modo privado mientras escuchaba: no se usa nada de lo oído
            cerrarPorImpedimento(Impedimento.PRIVADO)
            EnlaceGuia.aviso(app, EnlaceGuia.avisoPrivado(app))
            return
        }
        // Revisión: un «sí» por voz solo vale si empezó dentro de 8 s tras la pregunta, de la misma sesión; si no,
        // no se hace (una voz ajena tarde no aprueba nada). El botón «Sí» del menú sigue valiendo.
        val pregunta = bucle.preguntaActual
        if (pregunta != null && OrdenesGuia.de(texto) == OrdenesGuia.Orden.SI &&
            !ventanaSi.vale(pregunta, sesion.numero, empezoAHablar)
        ) {
            bucle.confirmar(false, pregunta)
            return
        }
        guiar(texto, Origen.ESCUCHA_VIVA)
    }

    /** El oído vivo se cierra por [cierre] (otro micrófono, sin micrófono, «Parar»…). */
    fun cerrarViva(cierre: CierreSesion) {
        if (!sesion.viva) return
        if (sesion.cerrar(cierre)) trasCierre(cierre, callarSiNada = false) else ServicioOidoVivo.detener(app)
    }

    /**
     * Una orden del oído vivo que no pasa por el bucle (insertar, leer, traducir, «no hay nada pendiente»): la sesión
     * vuelve a esperar tu orden (si no, se quedaría «Pensando» con el micrófono cerrado). Solo con el oído vivo.
     */
    private fun sinGuiaViva() {
        if (!sesion.activa || !sesion.viva || bucle.activa) return
        sesion.alBucle(FaseGuia.DETENIDA, FinGuia.FALLO)?.let { trasCierre(it) }
        refrescarCapa()
    }

    /** 1.2.0 · «Sí, tócalo» del menú dorado (o «no»), atado a la [pregunta] que estaba abierta al abrir el menú. */
    fun confirmar(si: Boolean, pregunta: Long?) = bucle.confirmar(si, pregunta)

    fun parar() {
        envio.cancelar()
        if (sesion.cerrar(CierreSesion.VOZ)) trasCierre(CierreSesion.VOZ, callarSiNada = false)
        bucle.parar()
        PuenteGuia.alCambiarPantalla = null
    }

    // ---------------- La meta por voz ----------------

    /** El dictado que lanzó «Guíame» (se compara por identidad) o [PENDIENTE] mientras arranca. */
    private var dictadoMeta: Any? = null

    /** ¿El próximo dictado es para la guía (la meta o una orden)? Entonces va a la revisión, nunca directo al campo. */
    fun quiereVoz(): Boolean = dictadoMeta != null || bucle.activa

    fun esperarMeta() { dictadoMeta = PENDIENTE }

    /** El dictado que arrancó «Guíame» (o null si no arrancó: no queda nada esperando). */
    fun dictadoArranco(dictado: Any?) { dictadoMeta = dictado }

    /**
     * Llegó un dictado con [texto]. Verdadero si era para la guía (la meta de «Guíame» o una orden como «continúa»
     * o «para» con la guía activa): entonces no se abre la revisión ni se escribe nada.
     */
    fun tomarDictado(dictado: Any?, texto: String): Boolean {
        if (dictado != null && dictado === dictadoMeta) {
            dictadoMeta = null
            if (texto.isBlank()) return false
            guiar(texto, Origen.TECLADO)
            return true
        }
        return bucle.activa && bucle.orden(texto)
    }

    /** El dictado terminó (con o sin texto): si era el de «Guíame» y no llegó nada, se olvida. */
    fun finDictado(dictado: Any?) {
        if (dictado != null && dictado === dictadoMeta) dictadoMeta = null
    }

    // ---------------- Lee mi pantalla / Tradúcelo ----------------

    /** «Lee mi pantalla»: sin IA ni Internet. Muestra el texto en el panel y lo lee con la voz del teléfono. */
    fun leerPantalla() {
        lecturaEnCamino()
        leerParaMostrar { l ->
            lecturaLista()
            when (l) {
                is Lectura.Elementos -> {
                    val visible = LecturaPantalla.texto(l.lista)
                    if (visible.isBlank()) return@leerParaMostrar avisarDiciendo(nada())
                    borradorGuia.olvidar()
                    texto = visible
                    aviso = Interfaz.t("Esto dice tu pantalla:", "This is what your screen says:")
                    avisar()
                    leerEnVoz(visible, DetectorIdioma.de(visible, idiomaPantallas()))
                }
                is Lectura.Bloqueada -> avisarDiciendo(l.motivo)
                Lectura.SinServicio -> avisarDiciendo(sinServicio())
            }
        }
    }

    private var traductor: TraductorConNube? = null

    /** «Tradúcelo»: la traducción de siempre (con Internet si está encendido; si no, la del teléfono) y la lee. */
    fun traducirPantalla() {
        lecturaEnCamino()
        leerParaMostrar { l ->
            if (l !is Lectura.Elementos) lecturaLista()
            when (l) {
                is Lectura.Elementos -> {
                    val visible = LecturaPantalla.texto(l.lista).take(ReglasNube.MAXIMO)
                    if (visible.isBlank()) { lecturaLista(); return@leerParaMostrar avisarDiciendo(nada()) }
                    val origen = DetectorIdioma.de(visible, idiomaPantallas())
                    val destino = if (origen == Idioma.ES) Idioma.EN else Idioma.ES
                    aviso = Interfaz.t("Traduciendo…", "Translating…")
                    texto = null
                    avisar()
                    traductor?.cancelar()
                    val nuevo = TraductorConNube(TraductorLocal(app), { ReglasNube.de(app) }, { traductor != null })
                    traductor = nuevo
                    nuevo.traducir(visible, origen) { resultado ->
                        if (traductor !== nuevo) return@traducir
                        traductor = null
                        lecturaLista()
                        val traducido = resultado.texto
                        if (traducido.isNullOrBlank()) {
                            avisarDiciendo(resultado.aviso.ifBlank { Interfaz.t("No se pudo traducir.", "Couldn’t translate.") })
                            return@traducir
                        }
                        borradorGuia.olvidar()
                        texto = traducido
                        aviso = resultado.aviso.ifBlank { Interfaz.t("Traducción:", "Translation:") }
                        avisar()
                        leerEnVoz(OcultarDatos.limpiar(traducido), destino)
                    }
                }
                is Lectura.Bloqueada -> avisarDiciendo(l.motivo)
                Lectura.SinServicio -> avisarDiciendo(sinServicio())
            }
        }
    }

    private fun avisarDiciendo(mensaje: String) {
        aviso = mensaje
        avisar()
        decir(mensaje, idiomaPantallas())
    }

    private fun nada() = Interfaz.t("No veo texto en esta pantalla.", "I don’t see any text on this screen.")

    private fun sinServicio() = Interfaz.t(
        "Para leer la pantalla enciende «Guía de pantalla» en los Ajustes del teclado.",
        "To read the screen, turn on “Screen guide” in the keyboard settings.",
    )

    private fun idiomaPantallas() = if (Interfaz.ingles) Idioma.EN else Idioma.ES

    // ---------------- Panel ----------------

    fun vista() = Vista(estado, texto, aviso)

    fun observar(oyente: (Vista) -> Unit) {
        oyentes += oyente
        oyente(vista())
    }

    fun dejarDeObservar(oyente: (Vista) -> Unit) {
        oyentes -= oyente
    }

    /** «Cerrar» del panel: borra el texto y el aviso; si la guía terminó, también su estado. */
    fun cerrarPanel() {
        borradorGuia.olvidar()
        texto = null
        aviso = null
        traductor?.cancelar()
        traductor = null
        lecturaLista()
        if (!bucle.activa) {
            estado = null
            callar()
        }
        avisar()
    }

    private fun avisar() {
        val v = vista()
        oyentes.toList().forEach { it(v) }
    }

    companion object {
        private val PENDIENTE = Any()
        const val ESPERA_INSERTAR_MS = 700L
        /** 1.3.0 · Lo más que se espera a que «Lee mi pantalla» o «Tradúcelo» empiecen a hablar. */
        const val LECTURA_MAX_MS = 35_000L

        /**
         * 1.3.0 · «Insértalo» por voz: lo pone el teclado (TitansInputMethodService) con las mismas reglas que su botón
         * «Insertar» del panel. Null si el teclado no existe.
         */
        @Volatile var insertador: ((String) -> Boolean)? = null

        @Volatile private var unico: ControlGuia? = null

        fun de(contexto: Context): ControlGuia =
            unico ?: synchronized(this) { unico ?: ControlGuia(contexto).also { unico = it } }

        /** Sin crear nada: la guía solo existe si alguien la usó. */
        fun siExiste(): ControlGuia? = unico
    }
}
