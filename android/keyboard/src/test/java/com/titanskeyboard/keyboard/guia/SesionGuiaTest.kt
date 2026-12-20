package com.titanskeyboard.keyboard.guia

import com.titanskeyboard.keyboard.AyudaNube
import com.titanskeyboard.keyboard.CancelarNube
import com.titanskeyboard.keyboard.Idioma
import com.titanskeyboard.keyboard.Interfaz
import com.titanskeyboard.keyboard.PedidoNube
import com.titanskeyboard.keyboard.RespuestaNube
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 1.3.0 · Modo conversación: la sesión, el estado visible y «nunca en silencio». */
class SesionGuiaTest {
    @Before fun espanol() { Interfaz.ingles = false }

    private var ahora = 0L
    private fun sesion(minutos: Int = 10) = SesionGuia({ ahora }, { minutos * 60_000L })

    // ---------------- La máquina de estados ----------------

    @Test fun unaTareaCompletaYSigueEscuchando() {
        val s = sesion()
        assertFalse(s.activa)
        s.escuchar()
        assertEquals(FaseConversacion.ESCUCHANDO, s.fase)
        s.orden(conversacion = true)
        assertEquals(FaseConversacion.PENSANDO, s.fase)
        assertNull(s.alBucle(FaseGuia.PIDIENDO, null))
        assertEquals(FaseConversacion.PENSANDO, s.fase)
        assertNull(s.alBucle(FaseGuia.ACTUANDO, null))
        assertEquals(FaseConversacion.ACTUANDO, s.fase)
        assertNull(s.alBucle(FaseGuia.LISTA, FinGuia.HECHO))
        assertEquals(FaseConversacion.ESPERANDO_ORDEN, s.fase)
        assertEquals(1, s.tareas)
        assertTrue(s.sigueEscuchando)
        s.escuchar() // se volvió a abrir la escucha tras «¿Qué sigo?»
        assertEquals(FaseConversacion.ESCUCHANDO, s.fase)
        assertEquals(1, s.tareas) // la misma sesión
    }

    @Test fun laGuiaEsperandoALaPersonaEsEsperarOrden() {
        for (f in listOf(FaseGuia.ESPERA_TOQUE, FaseGuia.ESPERA_ESCRITURA, FaseGuia.ESPERA_CAMBIO, FaseGuia.ESPERA_SI)) {
            val s = sesion()
            s.orden(conversacion = true)
            assertNull(s.alBucle(f, null))
            assertEquals(f.name, FaseConversacion.ESPERANDO_ORDEN, s.fase)
        }
    }

    @Test fun unFalloNoCierraLaConversacionPeroSinServicioSi() {
        val s = sesion()
        s.orden(conversacion = true)
        assertNull(s.alBucle(FaseGuia.DETENIDA, FinGuia.FALLO))
        assertEquals(FaseConversacion.ESPERANDO_ORDEN, s.fase)
        assertEquals(0, s.tareas)
        assertEquals(CierreSesion.SIN_SERVICIO, s.alBucle(FaseGuia.DETENIDA, FinGuia.SIN_SERVICIO))
        assertEquals(FaseConversacion.APAGADA, s.fase)
    }

    @Test fun laMetaDictadaConElTecladoEsUnaSolaTarea() {
        val s = sesion()
        s.orden(conversacion = false) // «Guíame» dictado con el teclado
        assertFalse(s.sigueEscuchando)
        assertNull(s.alBucle(FaseGuia.ESPERA_TOQUE, null))
        assertEquals(CierreSesion.UNA_TAREA, s.alBucle(FaseGuia.LISTA, FinGuia.HECHO))
        assertFalse(s.activa)
    }

    @Test fun paraEnCualquierFaseApagaLaSesion() {
        // «Para» llega a la guía como PARADA (ControlGuia) o como cierre directo por voz: en todas las fases, APAGADA.
        val llevar = mapOf<FaseConversacion, (SesionGuia) -> Unit>(
            FaseConversacion.ESCUCHANDO to { it.escuchar() },
            FaseConversacion.PENSANDO to { it.orden(true) },
            FaseConversacion.ACTUANDO to { it.orden(true); it.alBucle(FaseGuia.ACTUANDO, null) },
            FaseConversacion.ESPERANDO_ORDEN to { it.orden(true); it.alBucle(FaseGuia.LISTA, FinGuia.HECHO) },
        )
        for ((fase, ir) in llevar) {
            val a = sesion()
            ir(a)
            assertEquals(fase, a.fase)
            assertEquals(CierreSesion.VOZ, a.alBucle(FaseGuia.DETENIDA, FinGuia.PARADA))
            assertEquals(fase.name, FaseConversacion.APAGADA, a.fase)
            val b = sesion()
            ir(b)
            assertTrue(b.cerrar(CierreSesion.VOZ))
            assertEquals(FaseConversacion.APAGADA, b.fase)
            assertFalse(b.cerrar(CierreSesion.VOZ)) // ya estaba apagada
        }
    }

    @Test fun bloqueoLlamadaYPrivadoSiempreLaApagan() {
        val casos = mapOf(FinGuia.BLOQUEADO to CierreSesion.BLOQUEO, FinGuia.LLAMADA to CierreSesion.LLAMADA, FinGuia.PRIVADO to CierreSesion.PRIVADO)
        for ((fin, cierre) in casos) {
            val s = sesion()
            s.orden(conversacion = true)
            assertEquals(cierre, s.alBucle(FaseGuia.DETENIDA, fin))
            assertFalse(s.activa)
            assertNull(SesionGuia.mensaje(cierre, 10)) // en silencio (el privado lo dice la guía)
        }
    }

    @Test fun elTopeDeTiempoLaApagaYLoDice() {
        val s = sesion(minutos = 5)
        s.orden(conversacion = true)
        ahora += 5 * 60_000L - 1
        assertNull(s.tic())
        ahora += 1
        assertEquals(CierreSesion.TIEMPO, s.tic())
        assertFalse(s.activa)
        assertTrue(SesionGuia.mensaje(CierreSesion.TIEMPO, 5)!!.contains("5 minutos"))
    }

    @Test fun elTopeDeTareas() {
        val s = sesion()
        s.orden(conversacion = true)
        repeat(SesionGuia.MAXIMO_TAREAS - 1) {
            assertNull(s.alBucle(FaseGuia.LISTA, FinGuia.HECHO))
            s.orden(conversacion = true)
        }
        assertEquals(CierreSesion.TAREAS, s.alBucle(FaseGuia.LISTA, FinGuia.HECHO))
        assertFalse(s.activa)
    }

    @Test fun silencioMientrasEscuchaYTrasUnMinutoEsperando() {
        val s = sesion()
        s.escuchar()
        ahora += SesionGuia.ESCUCHA_MAX_MS - 1
        assertNull(s.tic())
        ahora += 1
        assertEquals(CierreSesion.SILENCIO, s.tic())
        assertEquals("Me desconecto.", SesionGuia.mensaje(CierreSesion.SILENCIO, 10))

        val solo = sesion() // con la ventanita hay que tocar el atajo para hablar, así que se espera un minuto
        solo.orden(conversacion = true)
        solo.alBucle(FaseGuia.LISTA, FinGuia.HECHO)
        ahora += SesionGuia.ESPERA_SOLO_MS - 1
        assertNull(solo.tic())
        ahora += 1
        assertEquals(CierreSesion.SILENCIO, solo.tic())
    }

    @Test fun laDuracionTieneUnMinimo() {
        val s = SesionGuia({ ahora }, { 0L })
        s.orden(conversacion = true)
        ahora += 30_000L
        assertNull(s.tic())
        ahora += SesionGuia.MINIMA_MS
        assertEquals(CierreSesion.TIEMPO, s.tic())
    }

    // ---------------- El estado visible ----------------

    @Test fun estadoVisiblePorFase() {
        assertEquals(FormaEstado.NADA, EstadoVisible.de(FaseConversacion.APAGADA, null).forma)
        assertEquals(VistaEstado(FormaEstado.ONDA, "Escuchando", "Escuchando"), EstadoVisible.de(FaseConversacion.ESCUCHANDO, null))
        assertEquals("Pensando", EstadoVisible.de(FaseConversacion.PENSANDO, null, 1_000).texto)
        assertEquals("Un momento…", EstadoVisible.de(FaseConversacion.PENSANDO, null, 3_000).texto)
        assertEquals(FormaEstado.GIRA, EstadoVisible.de(FaseConversacion.PENSANDO, null).forma)
        val tocando = EstadoGuia(FaseGuia.ACTUANDO, 1, "m", "Toco «Enviar».", null, etiqueta = "Tocando: Enviar")
        assertEquals(VistaEstado(FormaEstado.CURSOR, "Tocando: Enviar", "Tocando: Enviar"), EstadoVisible.de(FaseConversacion.ACTUANDO, tocando))
        val lista = EstadoGuia(FaseGuia.LISTA, 1, "m", "Hecho.", null, fin = FinGuia.HECHO)
        val espera = EstadoVisible.de(FaseConversacion.ESPERANDO_ORDEN, lista)
        assertEquals(FormaEstado.CURSOR_TENUE, espera.forma)
        assertEquals("¿Qué sigo?", espera.texto)
        assertTrue(espera.anuncio.startsWith("Esperando tu orden"))
        val si = EstadoGuia(FaseGuia.ESPERA_SI, 1, "m", "", null)
        assertTrue(EstadoVisible.de(FaseConversacion.ESPERANDO_ORDEN, si).texto.contains("«sí»"))
        Interfaz.ingles = true
        assertEquals("Listening", EstadoVisible.de(FaseConversacion.ESCUCHANDO, null).texto)
        assertEquals("What’s next?", SesionGuia.queSigo(true))
    }

    @Test fun queSigoConLaVentanitaDiceComoHablar() {
        assertEquals("¿Qué sigo?", SesionGuia.queSigo(viva = true))
        assertTrue(SesionGuia.queSigo(viva = false).contains("Toca el atajo"))
    }

    @Test fun laFlechitaViajaSinSalirseDelCamino() {
        assertEquals(10f to 20f, RutaCursor.punto(10f, 20f, 300f, 400f, 0f))
        assertEquals(300f to 400f, RutaCursor.punto(10f, 20f, 300f, 400f, 1f))
        val (x, y) = RutaCursor.punto(0f, 100f, 200f, 100f, 0.5f)
        assertEquals(100f, x, 0.01f)
        assertTrue(y < 100f) // un arco suave hacia arriba
        assertEquals(300f to 400f, RutaCursor.punto(10f, 20f, 300f, 400f, 7f)) // fuera de 0..1 se recorta
    }

    @Test fun elPipEsSuaveYCorto() {
        val grave = TonoPip.muestras(TonoPip.GRAVE_HZ)
        assertEquals(TonoPip.MUESTREO * TonoPip.DURACION_MS / 1000, grave.size)
        assertEquals(0, grave.first().toInt()) // sin chasquido al empezar
        assertTrue(kotlin.math.abs(grave.last().toInt()) < 400) // ni al terminar
        assertTrue(grave.maxOf { it.toInt() } < Short.MAX_VALUE / 3) // volumen bajo
    }

    // ---------------- Órdenes nuevas ----------------

    @Test fun ordenesNuevasDeLaSesion() {
        assertEquals(OrdenesGuia.Orden.Insertar(enviar = false), OrdenesGuia.de("Insértalo"))
        assertEquals(OrdenesGuia.Orden.Insertar(enviar = true), OrdenesGuia.de("insértalo y envíalo"))
        assertEquals(OrdenesGuia.Orden.Insertar(enviar = true), OrdenesGuia.de("Oye, insértalo ahí y mándalo"))
        // Revisión: «ponlo», «escríbelo» o «pégalo» son ambiguas: no insertan.
        for (ambigua in listOf("ponlo", "escríbelo", "pégalo", "pégalo y envíalo")) {
            assertFalse(ambigua, OrdenesGuia.de(ambigua) is OrdenesGuia.Orden.Insertar)
        }
        assertEquals(OrdenesGuia.Orden.Tocar("enviar"), OrdenesGuia.de("envíalo"))
        assertEquals(OrdenesGuia.Orden.Tocar("send"), OrdenesGuia.de("send it"))
        for (cierre in listOf("terminé", "Listo, gracias", "eso es todo", "ya", "para", "cállate", "nada más")) {
            assertEquals(cierre, OrdenesGuia.Orden.PARAR, OrdenesGuia.de(cierre))
        }
        // «ok», «gracias» o «listo» solos no cierran (se dicen por costumbre).
        for (no in listOf("ok", "gracias", "listo")) assertFalse(no, OrdenesGuia.de(no) == OrdenesGuia.Orden.PARAR)
        // Una meta larga no es una orden.
        assertNull(OrdenesGuia.de("envía un mensaje que diga hola, estoy probando el modo dictado"))
    }

    // ---------------- El bucle: nunca en silencio ----------------

    private fun boton(i: Int, t: String) = Visible(i, t, tocable = true, esCampo = false)
    private val whatsapp = ContextoPantalla("com.whatsapp", modoAbierto = false)
    private val whatsappAbierto = ContextoPantalla("com.whatsapp", modoAbierto = true)
    private val chatVacio = listOf(Visible(0, "Juan", false, false), Visible(1, "Mensaje", true, true), boton(2, "Mensaje de voz"))
    private val chatConTexto = listOf(Visible(0, "Juan", false, false), Visible(1, "hola", true, true), boton(2, "Enviar"))

    private class Nube : AyudaNube {
        val pedidos = mutableListOf<PedidoNube>()
        var pendiente: ((RespuestaNube) -> Unit)? = null
        override fun encendida() = true
        override fun pedir(pedido: PedidoNube, alTerminar: (RespuestaNube) -> Unit): CancelarNube {
            pedidos += pedido
            pendiente = alTerminar
            return CancelarNube { }
        }
        fun responder(texto: String) = checkNotNull(pendiente).invoke(RespuestaNube(texto, "Groq"))
    }

    private class Pantalla(var lectura: Lectura) : PantallaGuia {
        val acciones = mutableListOf<Pair<AccionPantalla, Boolean>>()
        var resultado = ResultadoAccion.HECHO
        override val puedeActuar = true
        override fun leer(alTerminar: (Lectura) -> Unit) = alTerminar(lectura)
        override fun resaltar(indice: Int) = Unit
        override fun quitarResalte() = Unit
        override fun actuar(accion: AccionPantalla, confirmado: Boolean, alTerminar: (ResultadoAccion) -> Unit) {
            acciones += accion to confirmado
            alTerminar(resultado)
        }
    }

    private class Salida : SalidaGuia {
        val dichos = mutableListOf<String>()
        val estados = mutableListOf<EstadoGuia>()
        val textos = mutableListOf<String>()
        var calladas = 0
        override fun decir(texto: String, idioma: Idioma) { dichos += texto }
        override fun callar() { calladas++ }
        override fun estado(estado: EstadoGuia) { estados += estado }
        override fun mostrarTexto(texto: String) { textos += texto }
    }

    private class Reloj {
        var ahora = 0L
        val programados = mutableListOf<Pair<Long, () -> Unit>>()
        fun programar(ms: Long, accion: () -> Unit): CancelarNube {
            val entrada = (ahora + ms) to accion
            programados += entrada
            return CancelarNube { programados.remove(entrada) }
        }
        fun avanzar(ms: Long) {
            val fin = ahora + ms
            while (true) {
                val siguiente = programados.filter { it.first <= fin }.minByOrNull { it.first } ?: break
                programados.remove(siguiente)
                ahora = siguiente.first
                siguiente.second()
            }
            ahora = fin
        }
    }

    private inner class Montaje(lista: List<Visible>, contexto: ContextoPantalla = whatsapp) {
        val nube = Nube()
        val pantalla = Pantalla(Lectura.Elementos(lista, contexto))
        val salida = Salida()
        val reloj = Reloj()
        val bucle = BucleGuia({ pantalla }, { nube }, salida, reloj::programar, { reloj.ahora }, { Idioma.ES }, { null })
    }

    @Test fun elCasoRealEscribirInsertarYEnviar() {
        // 1) «Envía un mensaje que diga…»: la IA propone escribir; un mensaje no se escribe solo en WhatsApp.
        val m = Montaje(chatVacio)
        m.bucle.empezar("envía un mensaje que diga hola, estoy probando el modo dictado")
        m.nube.responder("""{"accion":"escribir","elemento":1,"texto":"Hola, estoy probando el modo dictado","dilo":"Escribe tu mensaje."}""")
        assertEquals(FaseGuia.ESPERA_ESCRITURA, m.bucle.fase)
        assertEquals(listOf("Hola, estoy probando el modo dictado"), m.salida.textos)
        assertTrue(m.salida.dichos.last().contains("Di «insértalo»")) // dice cómo seguir, nunca queda en el aire
        assertTrue(m.bucle.esperaPersona) // en conversación, la escucha vuelve a abrirse aquí
        // 2) «Insértalo y envíalo» es de ControlGuia (tiene el borrador), no una meta para la IA.
        assertFalse(m.bucle.orden("insértalo y envíalo"))
        assertEquals(1, m.nube.pedidos.size)

        // 3) Ya insertado, «toca enviar»: Modo seguro pregunta; con «sí» lo toca y dice «Hecho.».
        val s = Montaje(chatConTexto)
        s.bucle.empezar("toca enviar")
        assertEquals(FaseGuia.ESPERA_SI, s.bucle.fase)
        assertTrue(s.bucle.esperaPersona)
        assertTrue(s.bucle.orden("sí"))
        assertEquals(AccionPantalla.Tocar(2, "Enviar") to true, s.pantalla.acciones.single())
        assertEquals(FaseGuia.LISTA, s.bucle.fase)
        assertEquals("Hecho.", s.salida.dichos.last()) // antes terminaba en silencio
        assertEquals(FinGuia.HECHO, s.salida.estados.last().fin)
        assertEquals(1, s.salida.estados.last().toques)

        // 4) Sin «Enviar» en la pantalla (el campo vacío muestra el micrófono): lo dice.
        val v = Montaje(chatVacio)
        v.bucle.empezar("envíalo")
        assertTrue(v.pantalla.acciones.isEmpty())
        assertTrue(v.salida.dichos.last().contains("No encuentro «enviar»"))
    }

    @Test fun unToqueDirectoEnModoAbiertoTerminaDiciendoHecho() {
        val m = Montaje(chatConTexto, whatsappAbierto)
        m.bucle.empezar("toca enviar")
        assertEquals(FaseGuia.ACTUANDO, m.bucle.fase)
        assertEquals("Tocando: Enviar", m.salida.estados.last().etiqueta)
        assertFalse(m.bucle.esperaPersona)
        m.reloj.avanzar(BucleGuia.DEMORA_TOQUE_MS)
        assertEquals(FaseGuia.LISTA, m.bucle.fase)
        assertEquals("Hecho.", m.salida.dichos.last())
        assertNull(m.salida.estados.last().etiqueta) // la etiqueta solo mientras actúa
    }

    @Test fun paraMientrasPiensaOActuaCortaYCalla() {
        // Pensando (esperando a la IA): «para» corta, calla y la respuesta tardía no hace nada.
        val p = Montaje(chatConTexto, whatsappAbierto)
        p.bucle.empezar("adjunta una foto")
        assertEquals(FaseGuia.PIDIENDO, p.bucle.fase)
        assertTrue(p.bucle.orden("para"))
        assertEquals(FaseGuia.DETENIDA, p.bucle.fase)
        assertEquals(FinGuia.PARADA, p.salida.estados.last().fin)
        assertTrue(p.salida.calladas > 0)
        p.nube.responder("""{"accion":"tocar","elemento":2,"dilo":"Toca Enviar."}""")
        p.reloj.avanzar(10_000)
        assertTrue(p.pantalla.acciones.isEmpty())
        assertEquals(FaseGuia.DETENIDA, p.bucle.fase)

        // Actuando (el instante antes de tocar): «ya» corta y no toca.
        val a = Montaje(chatConTexto, whatsappAbierto)
        a.bucle.empezar("toca enviar")
        assertEquals(FaseGuia.ACTUANDO, a.bucle.fase)
        assertTrue(a.bucle.orden("ya"))
        a.reloj.avanzar(10_000)
        assertTrue(a.pantalla.acciones.isEmpty())
        assertEquals(FinGuia.PARADA, a.salida.estados.last().fin)

        // Esperando el «sí»: «para» también corta.
        val s = Montaje(chatConTexto)
        s.bucle.empezar("toca enviar")
        assertEquals(FaseGuia.ESPERA_SI, s.bucle.fase)
        assertTrue(s.bucle.orden("cállate"))
        assertEquals(FaseGuia.DETENIDA, s.bucle.fase)
    }

    @Test fun trasActuarNoEsperaALaPersonaHastaVerificar() {
        val m = Montaje(chatConTexto, whatsappAbierto)
        m.bucle.empezar("adjunta una foto")
        m.nube.responder("""{"accion":"tocar","elemento":2,"dilo":"Toca Enviar."}""")
        m.reloj.avanzar(BucleGuia.DEMORA_TOQUE_MS)
        assertEquals(FaseGuia.ESPERA_TOQUE, m.bucle.fase)
        assertFalse(m.bucle.esperaPersona) // comprobando si la pantalla cambió: la guía sigue sola
        // La pantalla no cambió: lo dice ya pensando el paso siguiente (el oído no se abre en medio).
        m.reloj.avanzar(BucleGuia.ESPERA_VERIFICAR_MS)
        val dicho = m.salida.estados.last { it.mensaje == "La pantalla no cambió." }
        assertEquals(FaseGuia.PIDIENDO, dicho.fase)
    }

    @Test fun losFinesDeLaGuiaSonClaros() {
        val sin = BucleGuia({ null }, { null }, Salida().also { }, { _, _ -> CancelarNube { } }, { 0L }, { Idioma.ES }, { null })
        sin.empezar("abre mis reportes")
        assertEquals(FaseGuia.DETENIDA, sin.fase)
        val montaje = Montaje(chatConTexto)
        montaje.bucle.empezar("")
        assertEquals(FinGuia.FALLO, montaje.salida.estados.last().fin)
        val l = Montaje(chatConTexto)
        l.bucle.empezar("adjunta una foto")
        l.nube.responder("""{"accion":"listo","dilo":"Ya está."}""")
        assertEquals(FinGuia.HECHO, l.salida.estados.last().fin)
        val b = Montaje(chatConTexto)
        b.bucle.empezar("adjunta una foto")
        assertNull(b.salida.estados.last().fin) // a medio camino no hay fin
    }

    // ---------------- Revisión ----------------

    @Test fun elAtajoConLaVentanitaHablaSoloSiEsperaALaPersona() {
        val q = AtajoEnSesion
        // Con la ventanita, entre tareas o esperando que toque o diga «sí»: hablar.
        assertEquals(AtajoEnSesion.Que.HABLAR, q.de(true, bucleActiva = false, esperaPersona = false, fase = FaseConversacion.ESPERANDO_ORDEN))
        assertEquals(AtajoEnSesion.Que.HABLAR, q.de(true, bucleActiva = true, esperaPersona = true, fase = FaseConversacion.ESPERANDO_ORDEN))
        // Pensando o actuando: cortar.
        assertEquals(AtajoEnSesion.Que.CORTAR, q.de(true, bucleActiva = true, esperaPersona = false, fase = FaseConversacion.PENSANDO))
        assertEquals(AtajoEnSesion.Que.CORTAR, q.de(true, bucleActiva = true, esperaPersona = false, fase = FaseConversacion.ACTUANDO))
        // Guía sin sesión (1.3.0): cortar como siempre; nada abierto: nada.
        assertEquals(AtajoEnSesion.Que.CORTAR, q.de(false, bucleActiva = true, esperaPersona = true, fase = FaseConversacion.APAGADA))
        assertEquals(AtajoEnSesion.Que.NADA, q.de(false, bucleActiva = false, esperaPersona = false, fase = FaseConversacion.APAGADA))
    }

    @Test fun insertaSoloElBorradorDeEscribir() {
        val b = BorradorGuia()
        assertNull(b.paraInsertar("Esto dice tu pantalla")) // lo leído de la pantalla nunca
        b.deEscritura("Hola, estoy probando")
        assertEquals("Hola, estoy probando", b.paraInsertar("Hola, estoy probando"))
        assertNull(b.paraInsertar("Traducción de la pantalla")) // el panel ya muestra otra cosa
        b.olvidar() // «Lee mi pantalla», «Tradúcelo», cerrar o ya insertado
        assertNull(b.paraInsertar("Hola, estoy probando"))
    }

    @Test fun elEnvioTrasInsertarSeCancelaYRevisaLaSesion() {
        val r = Reloj()
        val e = EnvioDiferido(r::programar)
        var enviados = 0
        var abierta = true
        e.programar(700, sigue = { abierta }) { enviados++ }
        assertTrue(e.esperando)
        e.cancelar() // «para», el atajo o el bloqueo en esa ventana
        r.avanzar(1_000)
        assertEquals(0, enviados)
        e.programar(700, sigue = { abierta }) { enviados++ }
        abierta = false // la sesión se cerró sin cancelar (por si acaso)
        r.avanzar(1_000)
        assertEquals(0, enviados)
        abierta = true
        e.programar(700, sigue = { abierta }) { enviados++ }
        r.avanzar(1_000)
        assertEquals(1, enviados)
        assertFalse(e.esperando)
    }
}
