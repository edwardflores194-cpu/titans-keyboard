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

    private fun decir(frase: String, idioma: Idioma) {
        callar()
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
            PuenteGuia.dibujo = circulo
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
            ContextoPantalla(resultado.paquete, resultado.modoAbierto, AjustesGuia(app).paquetesExtra),
        )
        is ResultadoLectura.Bloqueada -> Lectura.Bloqueada(resultado.motivo.explicacion())
        ResultadoLectura.SinServicio -> Lectura.SinServicio
    }

    // ---------------- El bucle ----------------

    val bucle: BucleGuia = BucleGuia(
        pantalla = { pantalla },
        ayuda = { ReglasNube.de(app) },
        salida = object : SalidaGuia {
            override fun decir(texto: String, idioma: Idioma) = this@ControlGuia.decir(texto, idioma)
            override fun callar() = this@ControlGuia.callar()
            override fun estado(estado: EstadoGuia) {
                this@ControlGuia.estado = estado
                // Los cambios de pantalla solo se escuchan mientras se guía.
                PuenteGuia.alCambiarPantalla = if (bucle.activa) oyenteCambio else null
                avisar()
            }
            override fun mostrarTexto(texto: String) {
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

    fun guiar(meta: String) {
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

    /** 1.2.0 · «Sí, tócalo» del menú dorado (o «no»), atado a la [pregunta] que estaba abierta al abrir el menú. */
    fun confirmar(si: Boolean, pregunta: Long?) = bucle.confirmar(si, pregunta)

    fun parar() {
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
            guiar(texto)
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
        leerParaMostrar { l ->
            when (l) {
                is Lectura.Elementos -> {
                    val visible = LecturaPantalla.texto(l.lista)
                    if (visible.isBlank()) return@leerParaMostrar avisarDiciendo(nada())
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
        leerParaMostrar { l ->
            when (l) {
                is Lectura.Elementos -> {
                    val visible = LecturaPantalla.texto(l.lista).take(ReglasNube.MAXIMO)
                    if (visible.isBlank()) return@leerParaMostrar avisarDiciendo(nada())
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
                        val traducido = resultado.texto
                        if (traducido.isNullOrBlank()) {
                            avisarDiciendo(resultado.aviso.ifBlank { Interfaz.t("No se pudo traducir.", "Couldn’t translate.") })
                            return@traducir
                        }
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
        texto = null
        aviso = null
        traductor?.cancelar()
        traductor = null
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

        @Volatile private var unico: ControlGuia? = null

        fun de(contexto: Context): ControlGuia =
            unico ?: synchronized(this) { unico ?: ControlGuia(contexto).also { unico = it } }

        /** Sin crear nada: la guía solo existe si alguien la usó. */
        fun siExiste(): ControlGuia? = unico
    }
}
