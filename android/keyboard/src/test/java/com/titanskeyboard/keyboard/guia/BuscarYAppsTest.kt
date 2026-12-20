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

/**
 * 1.3.0 · Los dos fallos que se vieron en pruebas: (1) tras escribir una búsqueda que pidió, la guía presiona «Buscar» sola (nunca
 * en mensajes, siempre con la política); (2) «entra a WhatsApp» encuentra la app aunque el dictado la escriba raro, esté
 * en otro perfil o en una carpeta, y si no la encuentra dice qué vio.
 */
class BuscarYAppsTest {
    @Before fun espanol() { Interfaz.ingles = false }

    // ---------------- ¿La meta pidió buscar? ----------------

    @Test fun laMetaPideBuscar() {
        val meta = "entra a YouTube, ve al buscador, escribe Canal Ejemplo y busca el último video"
        assertTrue(EscrituraWeb.pideEnviar("Canal Ejemplo", meta))
        assertTrue(EscrituraWeb.pideEnviar("recetas de arroz", "búscame recetas de arroz"))
        assertTrue(EscrituraWeb.pideEnviar("cats", "search for cats"))
        assertTrue(EscrituraWeb.pideEnviar("weather", "Find the weather"))
        assertTrue(EscrituraWeb.pideEnviar("amazon.com", "ve a amazon.com"))
        assertTrue(EscrituraWeb.pideEnviar("google.com", "go to google.com"))
        // Ir a algo que no es una dirección no es buscar.
        assertFalse(EscrituraWeb.pideEnviar("amazon", "ve a amazon"))
        // «Buscador» o «búsqueda» solos no piden presionar nada.
        assertFalse(EscrituraWeb.pideEnviar("Canal Ejemplo", "ve al buscador y escribe Canal Ejemplo"))
        assertFalse(EscrituraWeb.pideEnviar("Canal Ejemplo", "escribe Canal Ejemplo en la búsqueda"))
    }

    @Test fun nuncaEnUnCampoDeMensaje() {
        val meta = "busca a Ana y escríbele hola"
        assertFalse(EscrituraWeb.enviarTrasEscribir("hola", "Mensaje", meta))
        assertFalse(EscrituraWeb.enviarTrasEscribir("hola", "Escribe un mensaje", meta))
        assertFalse(EscrituraWeb.enviarTrasEscribir("ana", "Buscar mensajes", "busca ana"))
        assertFalse(EscrituraWeb.enviarTrasEscribir("buen video", "Añade un comentario", "busca y comenta buen video"))
        assertTrue(EscrituraWeb.enviarTrasEscribir("canal ejemplo", "Buscar en YouTube", "busca canal ejemplo"))
        // Lo que la persona no dijo no se escribe (y menos se envía).
        assertFalse(EscrituraWeb.enviarTrasEscribir("premios gratis", "Buscar en YouTube", "busca canal ejemplo"))
        // Sin pedir buscar: se escribe pero no se presiona.
        assertFalse(EscrituraWeb.enviarTrasEscribir("canal ejemplo", "Buscar en YouTube", "escribe canal ejemplo"))
    }

    // ---------------- El botón de respaldo ----------------

    private fun boton(i: Int, t: String) = Visible(i, t, tocable = true, esCampo = false)
    private fun campo(i: Int, t: String) = Visible(i, t, tocable = true, esCampo = true)

    @Test fun elBotonBuscarMasCercano() {
        val lista = listOf(boton(3, "Buscar"), campo(5, "Buscar en YouTube"), boton(6, "Atrás"), boton(7, "Search"),
            Visible(8, "Ir", tocable = false, esCampo = false))
        assertEquals(7, BotonBuscar.de(lista, 5)?.indice)
        assertEquals(3, BotonBuscar.de(listOf(boton(3, "Buscar"), campo(5, "Buscar")), 5)?.indice)
        assertNull(BotonBuscar.de(listOf(campo(5, "Buscar"), Visible(8, "Ir", false, false), boton(9, "Buscar videos")), 5))
        // Lejos del campo (otra parte de la pantalla): nunca.
        assertNull(BotonBuscar.de(listOf(boton(0, "Buscar"), campo(5, "Buscar")), 5))
        assertNull(BotonBuscar.de(listOf(campo(5, "Buscar"), boton(20, "Search")), 5))
    }

    @Test fun irOGoSoloEnNavegadores() {
        val barra = listOf(campo(2, "Search or type URL"), boton(3, "Go"))
        assertEquals(3, BotonBuscar.de(barra, 2, "com.android.chrome")?.indice)
        assertEquals(3, BotonBuscar.de(barra, 2, "com.sec.android.app.sbrowser")?.indice)
        // «GO» en otra app (que no es un navegador) no es «ir a la página».
        assertNull(BotonBuscar.de(barra, 2, "com.ubercab.driver"))
        assertNull(BotonBuscar.de(listOf(campo(2, "Buscar"), boton(3, "Enter")), 2, "com.google.android.youtube"))
    }

    @Test fun elRotuloDelCampoNoIncluyeLoEscrito() {
        // Un borrador que dice «buscar» en un chat no vuelve el chat un campo de búsqueda.
        assertFalse(EscrituraWeb.campoEsWeb("[campo] Mensaje = quiero buscar algo"))
        assertEquals(EscrituraWeb.Destino.PANEL,
            EscrituraWeb.decidir("zapatos", "[campo] Mensaje = voy a buscar zapatos", "busca zapatos"))
        assertTrue(EscrituraWeb.campoEsWeb("[campo] Buscar en YouTube = algo viejo"))
        assertEquals("[campo] Buscar en YouTube", EscrituraWeb.rotuloDeCampo("[campo] Buscar en YouTube = algo viejo"))
        // Las cajas de asistentes no son web, aunque digan «busca».
        assertFalse(EscrituraWeb.campoEsWeb("[campo] Pregunta a Meta AI o busca"))
        assertFalse(EscrituraWeb.campoEsWeb("[campo] Ask Meta AI or Search"))
        assertFalse(EscrituraWeb.campoEsWeb("[campo] Pregúntale a Gemini o busca"))
        assertFalse(EscrituraWeb.campoEsWeb("[campo] Buscar con ChatGPT"))
        assertFalse(EscrituraWeb.enviarTrasEscribir("ana", "[campo] Pregunta a Meta AI o busca", "busca ana"))
        assertTrue(EscrituraWeb.campoEsMensaje("[campo] Pregunta a Meta AI o busca"))
        // La segunda llave tampoco lo acepta.
        assertEquals(ResultadoAccion.Estado.BLOQUEADA, revalidar(pistas = "Pregunta a Meta AI o busca"))
    }

    // ---------------- La segunda llave del servicio ----------------

    private val youtube = ContextoPantalla("com.google.android.youtube")

    private fun revalidar(
        enCampo: String? = "canal ejemplo",
        pistas: String = "Buscar en YouTube",
        contrasena: Boolean = false,
        editable: Boolean = true,
        ventana: PoliticaPantalla.Decision = PoliticaPantalla.Decision.LEER,
        pantalla: List<Visible> = listOf(campo(2, "canal ejemplo")),
    ) = Revalidar.enviar("canal ejemplo", enCampo, editable, contrasena, pistas, ventana, pantalla, youtube)

    @Test fun elServicioSoloEnviaLaBusquedaQueEscribio() {
        assertEquals(ResultadoAccion.Estado.HECHO, revalidar())
        assertEquals(ResultadoAccion.Estado.NO_SE_PUDO, revalidar(enCampo = "otra cosa"))
        assertEquals(ResultadoAccion.Estado.NO_SE_PUDO, revalidar(editable = false))
        assertEquals(ResultadoAccion.Estado.BLOQUEADA, revalidar(contrasena = true))
        assertEquals(ResultadoAccion.Estado.BLOQUEADA, revalidar(pistas = "Mensaje"))
        assertEquals(ResultadoAccion.Estado.BLOQUEADA, revalidar(pistas = "Nombre"))
        assertEquals(ResultadoAccion.Estado.BLOQUEADA, revalidar(ventana = PoliticaPantalla.Decision.APP_SENSIBLE))
        assertEquals(ResultadoAccion.Estado.BLOQUEADA,
            revalidar(pantalla = listOf(campo(2, "canal ejemplo"), Visible(3, "Método de pago", false, false))))
        assertEquals(ResultadoAccion.Estado.BLOQUEADA,
            revalidar(pantalla = listOf(campo(2, "canal ejemplo"), Visible(3, "Ingresa tu PIN", false, false))))
    }

    // ---------------- El bucle: escribir y buscar ----------------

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
        val escritos = mutableListOf<Pair<Int, String>>()
        var decidir: ((AccionPantalla, Boolean) -> ResultadoAccion)? = null
        var resultado = ResultadoAccion.HECHO
        override val puedeActuar = true
        override fun leer(alTerminar: (Lectura) -> Unit) = alTerminar(lectura)
        override fun resaltar(indice: Int) = Unit
        override fun quitarResalte() = Unit
        override fun escribirWeb(indice: Int, texto: String): Boolean { escritos += indice to texto; return true }
        override fun actuar(accion: AccionPantalla, confirmado: Boolean, alTerminar: (ResultadoAccion) -> Unit) {
            acciones += accion to confirmado
            alTerminar(decidir?.invoke(accion, confirmado) ?: resultado)
        }
    }

    private class Salida : SalidaGuia {
        val dichos = mutableListOf<String>()
        val textos = mutableListOf<String>()
        override fun decir(texto: String, idioma: Idioma) { dichos += texto }
        override fun callar() = Unit
        override fun estado(estado: EstadoGuia) = Unit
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

    private val buscadorYoutube = listOf(boton(0, "Atrás"), campo(2, "Buscar en YouTube"), boton(3, "Buscar"))

    private inner class Montaje(lista: List<Visible> = buscadorYoutube, contexto: ContextoPantalla = youtube) {
        val nube = Nube()
        val pantalla = Pantalla(Lectura.Elementos(lista, contexto))
        val salida = Salida()
        val reloj = Reloj()
        val bucle = BucleGuia({ pantalla }, { nube }, salida, reloj::programar, { reloj.ahora }, { Idioma.ES }, { null })
    }

    private val escribir = """{"accion":"escribir","elemento":2,"dilo":"Escribo Canal Ejemplo.","texto":"Canal Ejemplo"}"""
    private val meta = "entra a YouTube, ve al buscador, escribe Canal Ejemplo y busca el último video"

    @Test fun pidioBuscarYLaGuiaPresionaBuscarYSigue() {
        val m = Montaje()
        m.bucle.empezar(meta)
        m.nube.responder(escribir)
        assertEquals(listOf(2 to "Canal Ejemplo"), m.pantalla.escritos)
        assertEquals(FaseGuia.ACTUANDO, m.bucle.fase)
        assertTrue(m.salida.dichos.last().contains("presiono Buscar"))
        m.reloj.avanzar(BucleGuia.DEMORA_ACCION_MS)
        assertEquals(listOf<Pair<AccionPantalla, Boolean>>(AccionPantalla.Enviar(2, "Canal Ejemplo") to false), m.pantalla.acciones)
        // No se queda esperando: salen los resultados y la guía pide el siguiente paso sola.
        assertFalse(m.bucle.esperaPersona)
        m.pantalla.lectura = Lectura.Elementos(listOf(boton(10, "Canal Ejemplo · último video")), youtube)
        m.reloj.avanzar(BucleGuia.ESPERA_VERIFICAR_MS)
        assertEquals(2, m.nube.pedidos.size)
        assertTrue(m.nube.pedidos[1].texto.contains("(la app presionó Buscar)"))
    }

    @Test fun siLaTeclaNoSirveTocaElBotonBuscar() {
        val m = Montaje()
        m.pantalla.decidir = { accion, _ -> if (accion is AccionPantalla.Enviar) ResultadoAccion.NO_SE_PUDO else ResultadoAccion.HECHO }
        m.bucle.empezar(meta)
        m.nube.responder(escribir)
        m.reloj.avanzar(BucleGuia.DEMORA_ACCION_MS)
        assertEquals(FaseGuia.ACTUANDO, m.bucle.fase)
        assertEquals("Toco «Buscar».", m.salida.dichos.last())
        m.reloj.avanzar(BucleGuia.DEMORA_TOQUE_MS)
        assertEquals(AccionPantalla.Tocar(3, "Buscar"), m.pantalla.acciones.last().first)
    }

    @Test fun sinTeclaNiBotonLoDiceYQuedaComoAntes() {
        val m = Montaje(listOf(boton(0, "Atrás"), campo(2, "Buscar en YouTube")))
        m.pantalla.resultado = ResultadoAccion.NO_SE_PUDO
        m.bucle.empezar(meta)
        m.nube.responder(escribir)
        m.reloj.avanzar(BucleGuia.DEMORA_ACCION_MS)
        assertEquals(FaseGuia.ESPERA_ESCRITURA, m.bucle.fase)
        assertTrue(m.salida.dichos.last().startsWith("No pude presionar Buscar."))
        assertTrue(m.salida.dichos.last().contains("toca Ir o Buscar"))
        assertEquals(1, m.pantalla.acciones.size)
    }

    @Test fun siElServicioNoLaDejaNoTocaNadaMas() {
        val m = Montaje()
        m.pantalla.resultado = ResultadoAccion.BLOQUEADA // p. ej. vio que era un campo de mensaje
        m.bucle.empezar(meta)
        m.nube.responder(escribir)
        m.reloj.avanzar(10_000)
        assertEquals(1, m.pantalla.acciones.size) // solo la tecla; el botón «Buscar», no
        assertEquals(FaseGuia.ESPERA_ESCRITURA, m.bucle.fase)
        assertTrue(m.salida.dichos.last().startsWith("No pude presionar Buscar."))
    }

    @Test fun elBotonDeRespaldoRespetaLaPolitica() {
        // En el navegador, con un precio a la vista, «Ir» es dinero: no se toca (lo toca la persona).
        val tienda = listOf(campo(2, "Search or type URL"), boton(3, "Ir"), Visible(4, "Oferta $19.99", false, false))
        val m = Montaje(tienda, ContextoPantalla("com.android.chrome"))
        m.pantalla.resultado = ResultadoAccion.NO_SE_PUDO
        m.bucle.empezar("busca audífonos")
        m.nube.responder("""{"accion":"escribir","elemento":2,"dilo":"Escribo.","texto":"audífonos"}""")
        m.reloj.avanzar(BucleGuia.DEMORA_ACCION_MS + BucleGuia.DEMORA_TOQUE_MS)
        assertEquals(1, m.pantalla.acciones.size) // solo la tecla; el botón, no
        assertEquals(FaseGuia.ESPERA_TOQUE, m.bucle.fase)
        assertTrue(m.salida.dichos.last().contains("dinero"))
    }

    @Test fun sinPedirBuscarNoSePresionaNada() {
        val m = Montaje()
        m.bucle.empezar("ve al buscador y escribe Canal Ejemplo")
        m.nube.responder(escribir)
        assertEquals(listOf(2 to "Canal Ejemplo"), m.pantalla.escritos)
        m.reloj.avanzar(10_000)
        assertTrue(m.pantalla.acciones.isEmpty())
        assertEquals(FaseGuia.ESPERA_ESCRITURA, m.bucle.fase)
        assertTrue(m.salida.dichos.last().contains("toca Ir o Buscar cuando quieras"))
    }

    @Test fun unMensajeNuncaSeEnvia() {
        val chat = listOf(Visible(0, "Ana", false, false), campo(2, "Mensaje"), boton(3, "Enviar"))
        val m = Montaje(chat, ContextoPantalla("com.whatsapp"))
        m.bucle.empezar("busca a Ana y escríbele hola, cómo estás")
        m.nube.responder("""{"accion":"escribir","elemento":2,"dilo":"Escribe el mensaje.","texto":"hola, cómo estás"}""")
        m.reloj.avanzar(10_000)
        assertTrue(m.pantalla.escritos.isEmpty())
        assertTrue(m.pantalla.acciones.isEmpty())
        assertEquals(listOf("hola, cómo estás"), m.salida.textos)
        assertTrue(m.salida.dichos.last().contains("insértalo"))
    }

    // ---------------- «Entra a WhatsApp» ----------------

    private val apps = listOf(
        AppInstalada("Waze", "com.waze"),
        AppInstalada("Samsung Wallet", "com.samsung.android.spay"),
        AppInstalada("WhatsApp", "com.whatsapp"),
        AppInstalada("Telegram", "org.telegram.messenger"),
        AppInstalada("Mensajes", "com.samsung.android.messaging"),
        AppInstalada("YouTube", "com.google.android.youtube"),
        AppInstalada("Instagram", "com.instagram.android"),
        AppInstalada("Titans Keyboard", "com.titanskeyboard.app"),
    )

    @Test fun whatsappComoLoEscribaElDictado() {
        for (dicho in listOf("WhatsApp", "whatsapp", "WHATSAPP", "Whats App", "whats app", "what's app", "WhatsApp.",
            "guasap", "guasa", "wasap", "wassap", "whatsap", "watsapp", "la app de WhatsApp", "mi whatsapp")) {
            assertEquals(dicho, "com.whatsapp", BuscarApp.mejor(dicho, apps)?.paquete)
        }
        assertEquals("com.google.android.youtube", BuscarApp.mejor("you tube", apps)?.paquete)
        assertEquals("com.instagram.android", BuscarApp.mejor("insta", apps)?.paquete)
        assertEquals("org.telegram.messenger", BuscarApp.mejor("telegran", apps)?.paquete)
        assertEquals("com.samsung.android.messaging", BuscarApp.mejor("mensajes", apps)?.paquete)
        assertNull(BuscarApp.mejor("Facebook", apps))
    }

    @Test fun etiquetasConMayusculasYAcentos() {
        val raras = listOf(AppInstalada("TELÉFONO", "com.samsung.android.dialer"), AppInstalada("Cámara", "com.sec.android.app.camera"))
        assertEquals("com.samsung.android.dialer", BuscarApp.mejor("telefono", raras)?.paquete)
        assertEquals("com.sec.android.app.camera", BuscarApp.mejor("camara", raras)?.paquete)
        assertEquals("com.sec.android.app.camera", BuscarApp.mejor("Cámara", raras)?.paquete)
    }

    @Test fun whatsappBusinessYDuplicadas() {
        val soloBusiness = listOf(AppInstalada("WA Business", "com.whatsapp.w4b"), AppInstalada("Waze", "com.waze"))
        assertEquals("com.whatsapp.w4b", BuscarApp.mejor("whatsapp", soloBusiness)?.paquete)
        val las2 = listOf(AppInstalada("WA Business", "com.whatsapp.w4b"), AppInstalada("WhatsApp", "com.whatsapp"))
        assertEquals("com.whatsapp", BuscarApp.mejor("whatsapp", las2)?.paquete)
        assertEquals("com.whatsapp.w4b", BuscarApp.mejor("whatsapp business", las2)?.paquete)
        // La misma app en otro perfil (trabajo, Dual Messenger): se prefiere la del perfil principal, en cualquier orden.
        val clon = AppInstalada("WhatsApp", "com.whatsapp", otroPerfil = true)
        val principal = AppInstalada("WhatsApp", "com.whatsapp")
        assertFalse(checkNotNull(BuscarApp.mejor("whatsapp", listOf(clon, principal))).otroPerfil)
        assertFalse(checkNotNull(BuscarApp.mejor("whatsapp", listOf(principal, clon))).otroPerfil)
        // Si solo está en otro perfil, también se encuentra.
        assertTrue(checkNotNull(BuscarApp.mejor("whatsapp", listOf(clon))).otroPerfil)
    }

    @Test fun lasParecidasCuandoNoLaEncuentra() {
        // Solo las que de verdad se parecen (Samsung Wallet, además, es de dinero: nunca se dice).
        assertEquals(listOf("Waze"), BuscarApp.parecidas("wazap", apps, propio = "com.titanskeyboard.app"))
        assertTrue(BuscarApp.parecidas("zzzzqq", apps).isEmpty()) // nada se parece: no se lista nada
        assertFalse("Titans Keyboard" in BuscarApp.parecidas("titans keyboard", apps, propio = "com.titanskeyboard.app"))
        val repetidas = listOf(AppInstalada("WhatsApp", "com.whatsapp"), AppInstalada("WhatsApp", "com.whatsapp", true))
        assertEquals(listOf("WhatsApp"), BuscarApp.parecidas("whatsapo", repetidas))
        // Bancos, salud y citas nunca se dicen en voz alta.
        val delicadas = listOf(AppInstalada("Chase", "com.chase.sig.android"), AppInstalada("Tinder", "com.tinder"),
            AppInstalada("MyChart", "epic.mychart.android"), AppInstalada("Chess", "com.chess"))
        assertEquals(listOf("Chess"), BuscarApp.parecidas("chasse", delicadas).filter { it != "Tinder" && it != "MyChart" })
        assertTrue(BuscarApp.parecidas("chasse", delicadas).none { it == "Chase" || it == "Tinder" || it == "MyChart" })
        assertTrue(BuscarApp.parecidas("tindre", delicadas).none { it == "Tinder" })
        assertTrue(BuscarApp.parecidas("x", apps).isEmpty())
        assertTrue(BuscarApp.parecido("whatsapp", "whatsapp") > BuscarApp.parecido("whatsapp", "waze"))
    }

    @Test fun unEmpateSePregunta() {
        val dos = listOf(AppInstalada("Instagram", "com.instagram.android"), AppInstalada("Instacart", "com.instacart.client"))
        val eleccion = BuscarApp.elegir("insta", dos)
        assertTrue(eleccion is BuscarApp.Eleccion.Empate)
        assertEquals(2, (eleccion as BuscarApp.Eleccion.Empate).apps.size)
        assertNull(BuscarApp.mejor("insta", dos))
        // Con el nombre completo, no hay empate.
        assertEquals("com.instagram.android", BuscarApp.mejor("instagram", dos)?.paquete)
        // La misma app en dos perfiles no es un empate.
        val clon = listOf(AppInstalada("Instagram", "com.instagram.android", true), AppInstalada("Instagram", "com.instagram.android"))
        assertFalse(checkNotNull(BuscarApp.mejor("insta", clon)).otroPerfil)

        val m = MontajeApps()
        m.pantalla.resultado = ResultadoAccion(ResultadoAccion.Estado.NO_ENCONTRADA,
            parecidas = listOf("Instagram", "Instacart"), appsVistas = 50, empate = true)
        m.bucle.empezar("abre insta")
        m.reloj.avanzar(BucleGuia.DEMORA_ACCION_MS)
        assertEquals("«insta» puede ser Instagram o Instacart. ¿Cuál abro? Dime el nombre completo.", m.salida.dichos.last())
        assertTrue(m.nube.pedidos.isEmpty()) // no adivina con la IA
        assertTrue(m.bucle.esperaPersona)
    }

    @Test fun unNombreDudosoDeUnaAppDelicadaPideSi() {
        val chase = AppInstalada("Chase", "com.chase.sig.android")
        val tinder = AppInstalada("Tinder", "com.tinder")
        val lista = listOf(chase, tinder, AppInstalada("Waze", "com.waze"))
        val dudosa = BuscarApp.elegir("chas", lista) as BuscarApp.Eleccion.Una
        assertEquals(chase, dudosa.app)
        assertTrue(dudosa.puntos < BuscarApp.PUNTOS_SEGUROS)
        assertTrue(BuscarApp.pideSi(dudosa.puntos, dudosa.app))
        val exacta = BuscarApp.elegir("Chase", lista) as BuscarApp.Eleccion.Una
        assertFalse(BuscarApp.pideSi(exacta.puntos, exacta.app))
        val citas = BuscarApp.elegir("tindr", lista) as BuscarApp.Eleccion.Una
        assertTrue(BuscarApp.pideSi(citas.puntos, citas.app))
        val waze = BuscarApp.elegir("wazee", lista) as BuscarApp.Eleccion.Una
        assertFalse(BuscarApp.pideSi(waze.puntos, waze.app)) // dudosa pero no delicada

        // En el bucle: el servicio contesta FALTA_SI y la guía pregunta (también con el oído vivo).
        val m = MontajeApps()
        m.pantalla.decidir = { _, si -> if (si) ResultadoAccion(ResultadoAccion.Estado.HECHO, "Chase")
            else ResultadoAccion(ResultadoAccion.Estado.FALTA_SI, "Chase") }
        m.bucle.empezar("abre chas")
        m.reloj.avanzar(BucleGuia.DEMORA_ACCION_MS)
        assertEquals(FaseGuia.ESPERA_SI, m.bucle.fase)
        assertTrue(m.salida.dichos.last().contains("¿La abro?"))
    }

    @Test fun ordenesDeAbrir() {
        assertEquals(OrdenesGuia.Orden.AbrirApp("whatsapp"), OrdenesGuia.de("Entra a WhatsApp"))
        assertEquals(OrdenesGuia.Orden.AbrirApp("whatsapp", sigue = true), OrdenesGuia.de("abre WhatsApp y escríbele hola a Ana"))
        assertEquals(OrdenesGuia.Orden.AbrirApp("youtube", sigue = true), OrdenesGuia.de("entra a YouTube y busca Canal Ejemplo"))
        // Una dirección no es una app.
        assertNull(OrdenesGuia.de("entra a google.com"))
        assertNull(OrdenesGuia.de("ve a www.amazon.com"))
    }

    private inner class MontajeApps {
        val nube = Nube()
        val pantalla = Pantalla(Lectura.Elementos(listOf(boton(1, "Carpeta: Teléfono, Navegador")), ContextoPantalla("com.sec.android.app.launcher")))
        val salida = Salida()
        val reloj = Reloj()
        val bucle = BucleGuia({ pantalla }, { nube }, salida, reloj::programar, { reloj.ahora }, { Idioma.ES }, { null })
    }

    @Test fun siNoLaEncuentraDiceQueVio() {
        val m = MontajeApps()
        m.pantalla.resultado = ResultadoAccion(ResultadoAccion.Estado.NO_ENCONTRADA,
            parecidas = listOf("WhatsApp", "Waze", "Samsung Wallet"), appsVistas = 87)
        m.bucle.empezar("entra a guasapo")
        m.reloj.avanzar(BucleGuia.DEMORA_ACCION_MS)
        val dicho = m.salida.dichos.first { it.startsWith("No encontré") }
        assertEquals("No encontré la app «guasapo». Vi 87 apps; las más parecidas: WhatsApp, Waze y Samsung Wallet. Miro la pantalla.", dicho)
        assertEquals(1, m.nube.pedidos.size) // y sigue con la IA

        val n = MontajeApps()
        n.pantalla.resultado = ResultadoAccion(ResultadoAccion.Estado.NO_ENCONTRADA, appsVistas = 0)
        n.bucle.empezar("abre whatsapp")
        n.reloj.avanzar(BucleGuia.DEMORA_ACCION_MS)
        assertTrue(n.salida.dichos.any { it.contains("Android no me dejó ver ninguna app") })

        // La IA la pide y tampoco está: lo dice con las parecidas (sin datos privados).
        val i = MontajeApps()
        i.pantalla.resultado = ResultadoAccion(ResultadoAccion.Estado.NO_ENCONTRADA,
            parecidas = listOf("Mi banco 4111 1111 1111 1111"), appsVistas = 40)
        i.bucle.empezar("quiero ver mis mensajes de Ana en la app verde")
        i.nube.responder("""{"accion":"abrir_app","app":"Guasapo","dilo":"Abro la app."}""")
        i.reloj.avanzar(BucleGuia.DEMORA_ACCION_MS)
        val aviso = i.salida.dichos.last()
        assertTrue(aviso, aviso.startsWith("No encontré la app «Guasapo». Vi 40 apps; las más parecidas:"))
        assertFalse(aviso, aviso.contains("4111 1111"))
    }

    @Test fun abreYSigueConElRestoDeLaMeta() {
        val m = MontajeApps()
        m.pantalla.resultado = ResultadoAccion(ResultadoAccion.Estado.HECHO, "WhatsApp")
        m.bucle.empezar("abre WhatsApp y escríbele hola a Ana")
        assertTrue(m.nube.pedidos.isEmpty())
        m.reloj.avanzar(BucleGuia.DEMORA_ACCION_MS)
        assertEquals(AccionPantalla.AbrirApp("whatsapp"), m.pantalla.acciones.single().first)
        assertEquals("Abrí WhatsApp.", m.salida.dichos.last())
        assertTrue(m.bucle.activa) // no terminó: falta escribirle a Ana
        m.pantalla.lectura = Lectura.Elementos(listOf(boton(4, "Ana")), ContextoPantalla("com.whatsapp"))
        m.reloj.avanzar(BucleGuia.ESPERA_VERIFICAR_MS)
        assertEquals(1, m.nube.pedidos.size)
        assertTrue(m.nube.pedidos.single().texto.contains("META: abre WhatsApp y escríbele hola a Ana"))
    }

    @Test fun elMensajeParaLaIADiceQueAbraAppsQueNoSeVen() {
        val sistema = PromptGuia.sistema(Idioma.ES)
        assertTrue(sistema.contains("aunque su ícono NO se vea"))
        assertTrue(sistema.contains("presiona «Buscar» o «Ir» sola"))
        assertTrue(sistema.contains("No intentes saltarte eso"))
    }
}
