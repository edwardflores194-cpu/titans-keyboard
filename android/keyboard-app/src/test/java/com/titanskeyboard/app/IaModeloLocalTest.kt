package com.titanskeyboard.app

import com.titanskeyboard.keyboard.AccionTexto
import com.titanskeyboard.keyboard.Idioma
import com.titanskeyboard.keyboard.PedidoNube
import com.titanskeyboard.keyboard.RespuestaNube
import com.titanskeyboard.app.nube.AjustesNube
import com.titanskeyboard.app.nube.AlmacenClaves
import com.titanskeyboard.app.nube.CadenaNube
import com.titanskeyboard.app.nube.Cajon
import com.titanskeyboard.app.nube.CargadorModeloLocal
import com.titanskeyboard.app.nube.Cifrador
import com.titanskeyboard.app.nube.ConfigProveedor
import com.titanskeyboard.app.nube.Mensajes
import com.titanskeyboard.app.nube.Corte
import com.titanskeyboard.app.nube.IaModeloLocal
import com.titanskeyboard.app.nube.MarcaApertura
import com.titanskeyboard.app.nube.MarcaEnMemoria
import com.titanskeyboard.app.nube.Motivo
import com.titanskeyboard.app.nube.NubeTeclado
import com.titanskeyboard.app.nube.PeticionHttp
import com.titanskeyboard.app.nube.PromptLocal
import com.titanskeyboard.app.nube.ProveedorNube
import com.titanskeyboard.app.nube.RespuestaHttp
import com.titanskeyboard.app.nube.ResultadoTelefono
import com.titanskeyboard.app.nube.SesionModeloLocal
import com.titanskeyboard.app.nube.Transporte
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.4.0 · «Modelo propio del teléfono» con un motor falso: orden, caída al siguiente, filtros, memoria y prueba. */
class IaModeloLocalTest {
    private class CajonMemoria : Cajon {
        val datos = linkedMapOf<String, String>()
        override fun leer(nombre: String) = datos[nombre]
        override fun guardar(nombre: String, valor: String?) {
            if (valor == null) datos.remove(nombre) else datos[nombre] = valor
        }
    }

    private class CifradorFalso : Cifrador {
        override fun cifrar(claro: ByteArray) = claro.reversedArray()
        override fun descifrar(datos: ByteArray) = datos.reversedArray()
    }

    private class RedFalsa(val respuesta: (() -> RespuestaHttp)? = null) : Transporte {
        val intentos = mutableListOf<PeticionHttp>()
        override fun enviar(peticion: PeticionHttp, plazoMs: Int, corte: Corte): RespuestaHttp {
            intentos += peticion
            return respuesta?.invoke() ?: throw java.io.IOException("sin red")
        }
    }

    /** El doble de MediaPipe: cuenta cuántas veces se abre y se cierra, y responde lo que diga la prueba. */
    private class Cargador(
        var falla: Throwable? = null,
        var responder: (String, Corte) -> String = { _, _ -> "Hola, ¿cómo estás?" },
    ) : CargadorModeloLocal {
        val abiertas = AtomicInteger()
        val cerradas = AtomicInteger()
        val prompts = mutableListOf<String>()
        override fun cargar(archivo: File): SesionModeloLocal {
            falla?.let { throw it }
            abiertas.incrementAndGet()
            return object : SesionModeloLocal {
                override fun generar(prompt: String, corte: Corte): String {
                    synchronized(prompts) { prompts += prompt }
                    return responder(prompt, corte)
                }
                override fun close() { cerradas.incrementAndGet() }
            }
        }
    }

    private val hilos = mutableListOf<java.util.concurrent.ExecutorService>()
    @After fun cerrar() = hilos.forEach { it.shutdownNow() }

    private val reloj = AtomicLong(1_000_000L)
    private val programados = mutableListOf<Runnable>()
    private val archivo = File("modelo-de-prueba.task")

    private fun ia(
        cargador: Cargador,
        instalado: () -> Boolean = { true },
        memoria: () -> Boolean = { true },
        marca: MarcaApertura = MarcaEnMemoria(),
        /** Desde el teclado no se espera a abrir; de fábrica la prueba lo deja abierto antes. */
        abierto: Boolean = true,
    ): Pair<IaModeloLocal, java.util.concurrent.ExecutorService> {
        val hilo = Executors.newSingleThreadExecutor().also { hilos += it }
        val ia = IaModeloLocal(
            { if (instalado()) archivo else null }, cargador, hilo, memoria, { it.run() }, reloj::get,
            { _, tarea -> synchronized(programados) { programados += tarea } }, marca,
        )
        if (abierto) {
            ia.precargar()
            hilo.submit {}.get(5, TimeUnit.SECONDS)
        }
        return ia to hilo
    }

    private fun esperar(hilo: java.util.concurrent.ExecutorService) = hilo.submit {}.get(5, TimeUnit.SECONDS)

    private val clave = "prueba-clave-falsa-0123456789-ABCD"

    private fun montar(
        cargador: Cargador,
        red: RedFalsa = RedFalsa(),
        instalado: () -> Boolean = { true },
        memoria: () -> Boolean = { true },
        abierto: Boolean = true,
    ): Triple<AjustesNube, AlmacenClaves, NubeTeclado> {
        val ajustes = AjustesNube(CajonMemoria())
        val claves = AlmacenClaves(CifradorFalso(), CajonMemoria())
        val (local, _) = ia(cargador, instalado, memoria, abierto = abierto)
        val nube = NubeTeclado(
            ajustes, claves, CadenaNube(red, null, null, local), { it.run() }, { it.run() }, { false }, null, local,
        )
        return Triple(ajustes, claves, nube)
    }

    private fun pedir(nube: NubeTeclado, pedido: PedidoNube): RespuestaNube? {
        var respuesta: RespuestaNube? = null
        nube.pedir(pedido) { respuesta = it }
        return respuesta
    }

    // ---------- Orden e interruptor ----------

    @Test fun deFabricaVaEnElLugarDosYApagado() {
        val ajustes = AjustesNube(CajonMemoria())
        assertEquals(listOf(ProveedorNube.CLAUDE, ProveedorNube.TELEFONO, ProveedorNube.MODELO_LOCAL, ProveedorNube.GROQ), ajustes.orden.take(4)) // 1.5.0: tras Claude
        assertFalse(ajustes.activo(ProveedorNube.MODELO_LOCAL))
        ajustes.activar(ProveedorNube.MODELO_LOCAL, true)
        assertTrue(ajustes.activo(ProveedorNube.MODELO_LOCAL))
        ajustes.activar(ProveedorNube.MODELO_LOCAL, false)
        assertFalse(ajustes.activo(ProveedorNube.MODELO_LOCAL))
        // La IA del teléfono también viene apagada; los de Internet siguen encendidos de fábrica.
        assertFalse(ajustes.activo(ProveedorNube.TELEFONO))
        assertTrue(ajustes.activo(ProveedorNube.GROQ))
    }

    @Test fun conUnOrdenGuardadoEntraJustoDespuesDeLaIADelTelefonoSinTocarLoDemas() {
        val cajon = CajonMemoria()
        cajon.guardar("orden", "TELEFONO,CHATGPT,GROQ,GEMINI,CLOUDFLARE,OPENROUTER,OLLAMA")
        cajon.guardar("activo_groq", "0")
        cajon.guardar("activo_gemini", "0")
        val ajustes = AjustesNube(cajon)
        assertEquals(
            listOf(
                ProveedorNube.CLAUDE, ProveedorNube.TELEFONO, ProveedorNube.MODELO_LOCAL, ProveedorNube.CHATGPT, ProveedorNube.GROQ,
                ProveedorNube.GEMINI, ProveedorNube.CLOUDFLARE, ProveedorNube.OPENROUTER, ProveedorNube.OLLAMA,
                ProveedorNube.OPENAI, // 1.5.0: al final
            ),
            ajustes.orden,
        )
        // Lo guardado no se reescribe al leer, y los interruptores guardados se respetan.
        assertEquals("TELEFONO,CHATGPT,GROQ,GEMINI,CLOUDFLARE,OPENROUTER,OLLAMA", cajon.leer("orden"))
        assertFalse(ajustes.activo(ProveedorNube.GROQ))
        assertFalse(ajustes.activo(ProveedorNube.GEMINI))
        assertTrue(ajustes.activo(ProveedorNube.CHATGPT))
        assertFalse(ajustes.activo(ProveedorNube.MODELO_LOCAL))
        // Si la persona lo mueve, queda guardado donde lo puso.
        ajustes.mover(ProveedorNube.MODELO_LOCAL, 2)
        assertEquals(ProveedorNube.MODELO_LOCAL, ajustes.orden[4])
        assertEquals(ProveedorNube.MODELO_LOCAL, AjustesNube(cajon).orden[4])
    }

    @Test fun conLaIADelTelefonoEnMedioTambienVaDetras() {
        val cajon = CajonMemoria()
        cajon.guardar("orden", "GROQ,TELEFONO,CHATGPT")
        assertEquals(
            listOf(ProveedorNube.CLAUDE, ProveedorNube.GROQ, ProveedorNube.TELEFONO, ProveedorNube.MODELO_LOCAL, ProveedorNube.CHATGPT),
            AjustesNube(cajon).orden.take(5),
        )
    }

    @Test fun quienTieneLaIADelTelefonoAlFinalLoRecibeJustoAntesDeEllaYConLaMigracionVieja() {
        val ajustes = AjustesNube(CajonMemoria())
        ajustes.migrarTelefono(hayClavesOTokens = true)
        val orden = ajustes.orden
        assertEquals(ProveedorNube.TELEFONO, orden.last())
        assertEquals(ProveedorNube.MODELO_LOCAL, orden[orden.lastIndex - 1])
        assertEquals(ProveedorNube.ORDEN_FABRICA.size, orden.size)
    }

    @Test fun noEsDeInternetYNoTieneDireccion() {
        assertFalse(ProveedorNube.MODELO_LOCAL.porInternet)
        assertNull(ProveedorNube.MODELO_LOCAL.direccion(null))
    }

    // ---------- Cadena ----------

    @Test fun respondeSinTocarLaRedAunqueInternetEsteApagado() {
        val cargador = Cargador()
        val red = RedFalsa()
        val (ajustes, _, nube) = montar(cargador, red)
        ajustes.usarInternet = false
        assertFalse(nube.encendida()) // apagado de fábrica
        ajustes.activar(ProveedorNube.MODELO_LOCAL, true)
        assertTrue(nube.encendida())
        val r = pedir(nube, PedidoNube("hola como estas", Idioma.ES, traducir = false, accion = AccionTexto.CORREGIR))
        assertEquals("Hola, ¿cómo estás?", r?.texto)
        assertEquals("Modelo propio del teléfono", r?.proveedor)
        assertTrue(red.intentos.isEmpty())
        assertEquals(1, cargador.abiertas.get())
    }

    @Test fun siFallaCaeAGroq() {
        val cargador = Cargador(responder = { _, _ -> throw IllegalStateException("falló el motor") })
        val red = RedFalsa { RespuestaHttp(200, """{"choices":[{"message":{"content":"Hello"}}]}""") }
        val (ajustes, claves, nube) = montar(cargador, red)
        ajustes.usarInternet = true
        ajustes.activar(ProveedorNube.MODELO_LOCAL, true)
        claves.guardar(ProveedorNube.GROQ, clave)
        val r = pedir(nube, PedidoNube("Hola", Idioma.ES, traducir = true))
        assertEquals("Hello", r?.texto)
        assertEquals("Groq", r?.proveedor)
        assertEquals(1, cargador.prompts.size)
    }

    @Test fun siPasaElPlazoCortaLaGeneracionYCaeAlSiguiente() {
        val cortada = CountDownLatch(1)
        val cargador = Cargador(responder = { _, corte ->
            // Un modelo lento: solo se detiene cuando le cortan.
            while (!corte.activo) Thread.sleep(5)
            cortada.countDown()
            "tarde"
        })
        val (local, hilo) = ia(cargador)
        val base = PromptLocal.de(PedidoNube("hola como estas", Idioma.ES, traducir = false, accion = AccionTexto.CORREGIR, corregirDictado = true))!!
        assertEquals(PromptLocal.PLAZO_DICTADO_MS, base.plazoMs)
        val corto = com.titanskeyboard.app.nube.PedidoTelefono(base.prompt, base.original, base.tipo, base.maxTokens, 150)
        val inicio = System.nanoTime()
        val r = local.responder(corto, Corte())
        assertEquals(ResultadoTelefono.Mal(Motivo.LOCAL_TIEMPO), r)
        assertTrue((System.nanoTime() - inicio) / 1_000_000 < 3_000)
        assertTrue(cortada.await(5, TimeUnit.SECONDS)) // la generación se detuvo
        esperar(hilo)
        assertTrue(local.cargado()) // el modelo sigue abierto para la próxima vez
        assertEquals(Motivo.LOCAL_TIEMPO, local.ultimoMotivoTeclado)
    }

    @Test fun cancelarCortaLaGeneracion() {
        val empezo = CountDownLatch(1)
        val cargador = Cargador(responder = { _, corte ->
            empezo.countDown()
            while (!corte.activo) Thread.sleep(5)
            "nada"
        })
        val (local, _) = ia(cargador)
        val corte = Corte()
        val pedido = PromptLocal.de(PedidoNube("hola", Idioma.ES, traducir = true))!!
        Thread { empezo.await(5, TimeUnit.SECONDS); corte.cortar() }.start()
        assertEquals(ResultadoTelefono.Mal(Motivo.CANCELADO), local.responder(pedido, corte))
        assertNull(local.ultimoMotivoTeclado) // cancelar no cuenta como fallo
    }

    // ---------- Filtros de privacidad ----------

    @Test fun nadaQueParezcaDatoPrivadoLlegaAlModelo() {
        val cargador = Cargador()
        val (ajustes, _, nube) = montar(cargador, abierto = false)
        ajustes.activar(ProveedorNube.MODELO_LOCAL, true)
        val r = pedir(nube, PedidoNube("mi número es 4 5 6 7 8 9 1 2", Idioma.ES, traducir = false, corregirDictado = true))
        assertNull(r?.texto)
        assertTrue(cargador.prompts.isEmpty())
        assertEquals(0, cargador.abiertas.get())
    }

    @Test fun elCorrectorDePalabrasYLaGuiaNoLoUsan() {
        val cargador = Cargador()
        val (ajustes, _, nube) = montar(cargador)
        ajustes.activar(ProveedorNube.MODELO_LOCAL, true)
        pedir(nube, PedidoNube("hola", Idioma.ES, traducir = false, corregirPalabra = true))
        pedir(nube, PedidoNube("abre ajustes", Idioma.ES, traducir = false, guiarPantalla = true))
        assertTrue(cargador.prompts.isEmpty())
    }

    @Test fun conCorregirElDictadoApagadoNoCorrigeElDictado() {
        val cargador = Cargador()
        val (ajustes, _, nube) = montar(cargador)
        ajustes.activar(ProveedorNube.MODELO_LOCAL, true)
        ajustes.corregirDictado = false
        assertNull(pedir(nube, PedidoNube("hola como estas", Idioma.ES, traducir = false, corregirDictado = true))?.texto)
        assertTrue(cargador.prompts.isEmpty())
    }

    @Test fun sinDescargarNoSeUsaNiCuentaComoListo() {
        val cargador = Cargador()
        val (ajustes, _, nube) = montar(cargador, instalado = { false })
        ajustes.activar(ProveedorNube.MODELO_LOCAL, true)
        assertFalse(nube.localListo())
        assertFalse(nube.encendida())
        assertNull(pedir(nube, PedidoNube("hola", Idioma.ES, traducir = true))?.texto)
        assertEquals(0, cargador.abiertas.get())
    }

    @Test fun textoMuyLargoSeSaltaSinAbrirElModelo() {
        val cargador = Cargador()
        val red = RedFalsa { RespuestaHttp(200, """{"choices":[{"message":{"content":"ok"}}]}""") }
        val (ajustes, claves, nube) = montar(cargador, red, abierto = false)
        ajustes.activar(ProveedorNube.MODELO_LOCAL, true)
        claves.guardar(ProveedorNube.GROQ, clave)
        assertNull(PromptLocal.de(PedidoNube("a".repeat(PromptLocal.MAXIMO + 1), Idioma.ES, traducir = true)))
        val r = pedir(nube, PedidoNube("palabra ".repeat(200), Idioma.ES, traducir = true))
        assertEquals("Groq", r?.proveedor)
        assertEquals(0, cargador.abiertas.get())
    }

    // ---------- Memoria ----------

    @Test fun sinMemoriaLibreNoLoAbreYCae() {
        val cargador = Cargador()
        val (local, _) = ia(cargador, memoria = { false })
        val pedido = PromptLocal.de(PedidoNube("hola", Idioma.ES, traducir = true))!!
        assertEquals(ResultadoTelefono.Mal(Motivo.LOCAL_MEMORIA), local.responder(pedido, Corte()))
        assertEquals(0, cargador.abiertas.get())
    }

    @Test fun siNoAbrePorFaltaDeMemoriaSePausaYProbarLoVuelveAIntentar() {
        val cargador = Cargador(falla = OutOfMemoryError("sin memoria"))
        val (local, _) = ia(cargador)
        val pedido = PromptLocal.de(PedidoNube("hola", Idioma.ES, traducir = true))!!
        assertEquals(ResultadoTelefono.Mal(Motivo.LOCAL_MEMORIA), local.responder(pedido, Corte()))
        assertEquals(Motivo.LOCAL_MEMORIA, local.ultimoFalloCarga)
        assertFalse(local.disponible())
        // Mientras dura la pausa no se vuelve a intentar abrir.
        cargador.falla = null
        assertEquals(ResultadoTelefono.Mal(Motivo.LOCAL_MEMORIA), local.responder(pedido, Corte()))
        assertEquals(0, cargador.abiertas.get())
        // «Probar» quita la pausa y lo vuelve a intentar.
        val listo = CountDownLatch(1)
        var informe: IaModeloLocal.Informe? = null
        local.probar { informe = it; listo.countDown() }
        assertTrue(listo.await(5, TimeUnit.SECONDS))
        assertEquals(1, cargador.abiertas.get())
        assertNull(local.ultimoFalloCarga)
        assertNotNull(informe!!.cargaMs)
    }

    @Test fun unArchivoDanadoNoAbreYCaeAlSiguiente() {
        val cargador = Cargador(falla = RuntimeException("archivo dañado"))
        val red = RedFalsa { RespuestaHttp(200, """{"choices":[{"message":{"content":"Hello"}}]}""") }
        val cajon = CajonMemoria()
        val ajustes = AjustesNube(cajon)
        val claves = AlmacenClaves(CifradorFalso(), CajonMemoria())
        val (local, _) = ia(cargador)
        val nube = NubeTeclado(ajustes, claves, CadenaNube(red, null, null, local), { it.run() }, { it.run() }, { false }, null, local)
        ajustes.activar(ProveedorNube.MODELO_LOCAL, true)
        claves.guardar(ProveedorNube.GROQ, clave)
        assertEquals("Groq", pedir(nube, PedidoNube("Hola", Idioma.ES, traducir = true))?.proveedor)
        assertEquals(Motivo.LOCAL_ABRIR, local.ultimoFalloCarga)
        assertFalse(nube.localListo()) // en pausa: el teclado ya no espera por él
        reloj.addAndGet(IaModeloLocal.PAUSA_FALLO_MS)
        assertTrue(nube.localListo())
    }

    @Test fun seSueltaTrasDiezMinutosSinUsoYSeVuelveAAbrirAlPedir() {
        val cargador = Cargador()
        val (local, hilo) = ia(cargador)
        val pedido = PromptLocal.de(PedidoNube("hola como estas", Idioma.ES, traducir = false, accion = AccionTexto.CORREGIR))!!
        assertTrue(local.responder(pedido, Corte()) is ResultadoTelefono.Bien)
        assertTrue(local.cargado())
        assertTrue(synchronized(programados) { programados.isNotEmpty() })
        // Antes de los 10 minutos, la revisión no lo suelta.
        reloj.addAndGet(IaModeloLocal.LIBERAR_MS - 1)
        synchronized(programados) { programados.toList() }.forEach { it.run() }
        esperar(hilo)
        assertTrue(local.cargado())
        // A los 10 minutos sí.
        reloj.addAndGet(1)
        synchronized(programados) { programados.toList() }.forEach { it.run() }
        esperar(hilo)
        assertFalse(local.cargado())
        assertEquals(1, cargador.cerradas.get())
        // El siguiente pedido no espera (lo atiende el siguiente de la lista) y el modelo se vuelve a abrir aparte.
        assertEquals(ResultadoTelefono.Mal(Motivo.LOCAL_OCUPADO), local.responder(pedido, Corte()))
        esperar(hilo)
        assertEquals(2, cargador.abiertas.get())
        assertTrue(local.cargado())
        assertTrue(local.responder(pedido, Corte()) is ResultadoTelefono.Bien)
    }

    @Test fun retirarLoSueltaAntesDeBorrar() {
        val cargador = Cargador()
        val (local, _) = ia(cargador)
        local.responder(PromptLocal.de(PedidoNube("hola", Idioma.ES, traducir = true))!!, Corte())
        assertTrue(local.retirar())
        assertFalse(local.cargado())
        assertEquals(1, cargador.cerradas.get())
    }

    // ---------- 1.4.0 ----------

    // ---------- 1.5.0 · Hablar con la IA ----------

    private fun hablar(texto: String, pantalla: String? = null) = PedidoNube(texto, Idioma.ES, traducir = false,
        charla = com.titanskeyboard.keyboard.hablar.PedidoCharla(texto, Idioma.ES, pantalla = pantalla))

    private fun groq(texto: String) = RedFalsa { RespuestaHttp(200, """{"choices":[{"message":{"content":"$texto"}}]}""") }

    @Test fun charlaUsaLaCadenaDeSiempreYDiceSiSalioPorInternet() {
        val red = groq("Es un astro.")
        val (ajustes, claves, nube) = montar(Cargador(responder = { _, _ -> "Respuesta del teléfono. ".repeat(40) }), red)
        claves.guardar(ProveedorNube.GROQ, clave)
        val porRed = pedir(nube, hablar("¿qué es la Luna?"))!!
        assertEquals("Es un astro.", porRed.texto)
        assertTrue(porRed.porInternet)
        val cuerpo = red.intentos.single().cuerpo
        assertTrue("LA PERSONA DICE" in cuerpo && "[TEXTO]" in cuerpo)
        // Con el modelo propio encendido y primero en la lista, contesta él; una respuesta larga a algo corto vale.
        ajustes.activar(ProveedorNube.MODELO_LOCAL, true)
        val local = pedir(nube, hablar("¿qué es la Luna?"))!!
        assertFalse(local.porInternet)
        assertTrue(local.texto!!.length > 800)
        assertEquals(1, red.intentos.size)
    }

    /** 1.5.0: el modelo propio (1.5B) se inventa cosas al redactar: solo si no hay nadie más. */
    @Test fun alRedactarElModeloPropioVaElUltimo() {
        val cargador = Cargador(responder = { _, _ -> "[TEXTO]propio[/TEXTO]" })
        val red = RedFalsa { RespuestaHttp(200, """{"choices":[{"message":{"content":"[TEXTO]de Groq[/TEXTO]"}}]}""") }
        val (ajustes, claves, nube) = montar(cargador, red)
        ajustes.activar(ProveedorNube.MODELO_LOCAL, true)
        val pregunta = hablar("¿qué es un eclipse?")
        val redactar = hablar("genera un mensaje que diga hola").let { it.copy(charla = it.charla!!.copy(redactar = true)) }
        assertEquals("sin nadie más, contesta él", false, pedir(nube, redactar)?.porInternet)
        claves.guardar(ProveedorNube.GROQ, clave)
        assertEquals("[TEXTO]de Groq[/TEXTO]", pedir(nube, redactar)?.texto)
        assertEquals("para preguntas se respeta el orden de siempre", false, pedir(nube, pregunta)?.porInternet)
    }

    @Test fun charlaConUnaPantallaGrandeNoVaRecortadaAlModeloPropio() {
        val cargador = Cargador()
        val red = groq("Dice hola.")
        val (ajustes, claves, nube) = montar(cargador, red)
        claves.guardar(ProveedorNube.GROQ, clave)
        ajustes.activar(ProveedorNube.MODELO_LOCAL, true)
        assertEquals("Groq", pedir(nube, hablar("¿qué dice la pantalla?", "palabra ".repeat(400)))!!.proveedor)
        assertTrue(cargador.prompts.isEmpty())
    }

    @Test fun charlaSinInternetEsperaAQueAbraElModeloPropio() {
        val cargador = Cargador(responder = { _, _ -> "Hola." })
        val (ajustes, claves, nube) = montar(cargador, RedFalsa(), abierto = false)
        claves.guardar(ProveedorNube.GROQ, clave) // hay clave, pero no hay red
        ajustes.activar(ProveedorNube.MODELO_LOCAL, true)
        val r = pedir(nube, hablar("hola"))!!
        assertEquals("Hola.", r.texto)
        assertFalse(r.porInternet)
        assertEquals("se abre una sola vez", 1, cargador.abiertas.get())
    }

    @Test fun charlaConAlgoPrivadoNoSaleANingunLado() {
        val cargador = Cargador()
        val red = groq("x")
        val (ajustes, claves, nube) = montar(cargador, red)
        claves.guardar(ProveedorNube.GROQ, clave)
        ajustes.activar(ProveedorNube.MODELO_LOCAL, true)
        assertNull(pedir(nube, hablar("mi clave es girasol"))!!.texto)
        assertTrue(red.intentos.isEmpty() && cargador.prompts.isEmpty())
    }

    @Test fun abrirLaCharlaPreparaElModeloSoloSiLeTocaContestar() {
        val p = Precarga()
        p.ajustes.corregirDictado = false // no depende de ese ajuste
        p.nube.prepararCharla()
        p.local.let { while (!it.cargado()) Thread.sleep(5) }
        val otro = Precarga()
        otro.ajustes.usarInternet = true
        otro.claves.guardar(ProveedorNube.GROQ, clave)
        otro.ajustes.mover(ProveedorNube.GROQ, -8)
        otro.nube.prepararCharla()
        assertEquals("con Groq delante no gasta memoria", 0, otro.empezarDictado())
    }

    @Test fun enFrioNoSeComeElTiempoDeInternetYLuegoRespondeElModelo() {
        val soltar = CountDownLatch(1)
        val cargador = object : CargadorModeloLocal {
            val base = Cargador()
            override fun cargar(archivo: File): SesionModeloLocal {
                soltar.await(5, TimeUnit.SECONDS) // abrir tarda (lo suelta la prueba)
                return base.cargar(archivo)
            }
        }
        val red = RedFalsa { RespuestaHttp(200, """{"choices":[{"message":{"content":"Hello"}}]}""") }
        val ajustes = AjustesNube(CajonMemoria())
        val claves = AlmacenClaves(CifradorFalso(), CajonMemoria())
        val hilo = Executors.newSingleThreadExecutor().also { hilos += it }
        val local = IaModeloLocal({ archivo }, cargador, hilo, { true }, { it.run() }, reloj::get)
        val nube = NubeTeclado(ajustes, claves, CadenaNube(red, null, null, local), { it.run() }, { it.run() }, { false }, null, local)
        ajustes.activar(ProveedorNube.MODELO_LOCAL, true)
        claves.guardar(ProveedorNube.GROQ, clave)
        val inicio = System.nanoTime()
        val r = pedir(nube, PedidoNube("hola como estas", Idioma.ES, traducir = false, corregirDictado = true))
        assertTrue((System.nanoTime() - inicio) / 1_000_000 < 2_000) // no esperó a que abriera
        assertEquals("Groq", r?.proveedor)
        assertEquals(Motivo.LOCAL_OCUPADO, local.ultimoMotivoTeclado)
        assertFalse(local.cargado())
        // Un segundo pedido mientras abre tampoco espera ni abre dos veces.
        assertEquals("Groq", pedir(nube, PedidoNube("Hola", Idioma.ES, traducir = true))?.proveedor)
        soltar.countDown()
        esperar(hilo)
        assertTrue(local.cargado())
        assertEquals(1, cargador.base.abiertas.get())
        assertEquals("Modelo propio del teléfono", pedir(nube, PedidoNube("hola como estas", Idioma.ES, traducir = false, corregirDictado = true))?.proveedor)
        assertEquals(2, red.intentos.size) // dos a Groq, ninguno más
        assertEquals(10_000L, PromptLocal.PLAZO_DICTADO_MS)
    }

    @Test fun laMarcaAbriendoSePoneAlAbrirYSeQuitaSiAbreBien() {
        val marca = MarcaEnMemoria()
        val cargador = object : CargadorModeloLocal {
            var vista = false
            override fun cargar(archivo: File): SesionModeloLocal {
                vista = marca.existe()
                return Cargador().cargar(archivo)
            }
        }
        val hilo = Executors.newSingleThreadExecutor().also { hilos += it }
        val local = IaModeloLocal({ archivo }, cargador, hilo, { true }, { it.run() }, reloj::get, marca = marca)
        local.precargar()
        esperar(hilo)
        assertTrue(cargador.vista) // puesta mientras abría
        assertFalse(marca.existe()) // quitada al abrir bien
        assertTrue(local.disponible())
    }

    @Test fun siLaMarcaSobreviveAlReinicioSePausaYLoDice() {
        val marca = MarcaEnMemoria(puesta = true) // el arranque anterior se cayó abriendo
        val cargador = Cargador()
        val (local, _) = ia(cargador, marca = marca)
        assertEquals(Motivo.LOCAL_CERRO, local.ultimoFalloCarga)
        assertFalse(local.disponible())
        assertFalse(marca.existe())
        assertEquals(0, cargador.abiertas.get()) // ni la precarga lo abrió
        val pedido = PromptLocal.de(PedidoNube("hola", Idioma.ES, traducir = true))!!
        assertEquals(ResultadoTelefono.Mal(Motivo.LOCAL_CERRO), local.responder(pedido, Corte()))
        // Terminar una descarga o un borrado olvida la pausa.
        local.olvidarFallo()
        assertTrue(local.disponible())
        assertNull(local.ultimoFalloCarga)
    }

    @Test fun siFallaAlAbrirLaMarcaTambienSeQuita() {
        val marca = MarcaEnMemoria()
        val (local, _) = ia(Cargador(falla = RuntimeException("dañado")), marca = marca)
        assertEquals(Motivo.LOCAL_ABRIR, local.ultimoFalloCarga)
        assertFalse(marca.existe())
    }

    @Test fun laMarcaEnArchivoFunciona() {
        val carpeta = java.nio.file.Files.createTempDirectory("marca").toFile()
        val marca = com.titanskeyboard.app.nube.MarcaEnArchivo(File(carpeta, "sub/abriendo.marca"))
        assertFalse(marca.existe())
        marca.poner()
        assertTrue(marca.existe())
        marca.quitar()
        assertFalse(marca.existe())
        carpeta.deleteRecursively()
    }

    // ---------- Limpieza y prueba ----------

    @Test fun limpiaPensamientoYMarcasDeQwen() {
        assertEquals("Hola, ¿cómo estás?", PromptLocal.limpiar("<think>pienso</think>Hola, ¿cómo estás?<|im_end|>\n<|im_start|>user", "hola como estas"))
        assertEquals("Hola", PromptLocal.limpiar("Hola<|endoftext|>basura", "hola"))
        assertNull(PromptLocal.limpiar("<|im_end|>", "hola"))
    }

    @Test fun probarUsaSoloFrasesFijasYMideElTiempo() {
        val cargador = Cargador(responder = { prompt, _ ->
            when {
                "bemos" in prompt -> "Hola, ¿cómo estás? Mañana nos vemos en la tarde."
                "store" in prompt -> "I don't know where the store is."
                else -> "Tomorrow I have a meeting with the bank at ten."
            }
        })
        val (local, _) = ia(cargador)
        val listo = CountDownLatch(1)
        var informe: IaModeloLocal.Informe? = null
        local.probar { informe = it; listo.countDown() }
        assertTrue(listo.await(5, TimeUnit.SECONDS))
        assertEquals(true, informe!!.corrigioEspanol)
        assertEquals(true, informe!!.corrigioIngles)
        assertEquals(true, informe!!.tradujo)
        assertFalse(informe!!.huboPedidoTeclado)
        assertEquals(3, cargador.prompts.size)
    }

    @Test fun probarSinDescargarLoDice() {
        val (local, _) = ia(Cargador(), instalado = { false })
        val listo = CountDownLatch(1)
        var informe: IaModeloLocal.Informe? = null
        local.probar { informe = it; listo.countDown() }
        assertTrue(listo.await(5, TimeUnit.SECONDS))
        assertFalse(informe!!.instalado)
        assertEquals(Motivo.LOCAL_FALTA, informe!!.motivo)
    }

    @Test fun sinPermisosNuevosNiRedEnElCodigoDelModelo() {
        val codigo = File("src/main/java/com/titanskeyboard/app/nube/IaModeloLocal.kt").readText() +
            File("src/main/java/com/titanskeyboard/app/nube/MotorMediaPipe.kt").readText()
        assertFalse("HttpURLConnection" in codigo || "java.net" in codigo || "Transporte" in codigo)
        val manifiesto = File("src/main/AndroidManifest.xml").readText()
        assertEquals(1, manifiesto.split("android.permission.INTERNET\"").size - 1)
    }

    // ---------- 1.4.0 · Abrirlo al empezar a dictar ----------

    /** Monta el teclado con el modelo cerrado; devuelve lo necesario para mirar si «empezar a dictar» lo abre. */
    private inner class Precarga(instalado: Boolean = true, memoria: Boolean = true) {
        val cargador = Cargador()
        val ajustes = AjustesNube(CajonMemoria()).also { it.activar(ProveedorNube.MODELO_LOCAL, true) }
        val claves = AlmacenClaves(CifradorFalso(), CajonMemoria())
        private val par = ia(cargador, { instalado }, { memoria }, abierto = false)
        val local = par.first
        val red = RedFalsa()
        val nube = NubeTeclado(
            ajustes, claves, CadenaNube(red, null, null, local), { it.run() }, { it.run() }, { false }, null, local,
        )
        fun empezarDictado(): Int {
            nube.prepararCorreccionDictado()
            esperar(par.second)
            return cargador.abiertas.get()
        }
    }

    @Test fun alEmpezarADictarSeAbreElModeloYElPrimerDictadoYaLoResponde() {
        val p = Precarga()
        p.claves.guardar(ProveedorNube.GROQ, clave) // detrás del modelo propio
        assertEquals(1, p.empezarDictado())
        assertEquals(1, p.empezarDictado()) // el segundo no lo abre otra vez
        val r = pedir(p.nube, PedidoNube("hola como estas", Idioma.ES, traducir = false, corregirDictado = true))
        assertEquals("Modelo propio del teléfono", r?.proveedor)
        assertTrue(p.red.intentos.isEmpty())
        assertTrue(p.cargador.prompts.size == 1) // abrir no manda ningún texto
    }

    @Test fun noSeAbreSiNoVaACorregirElDictado() {
        assertEquals(0, Precarga().also { it.ajustes.activar(ProveedorNube.MODELO_LOCAL, false) }.empezarDictado())
        assertEquals(0, Precarga().also { it.ajustes.corregirDictado = false }.empezarDictado())
        assertEquals(0, Precarga(instalado = false).empezarDictado())
        assertEquals(0, Precarga(memoria = false).empezarDictado())
    }

    @Test fun noSeAbreSiOtroProveedorListoVaDelante() {
        val p = Precarga()
        p.claves.guardar(ProveedorNube.GROQ, clave)
        while (p.ajustes.orden.indexOf(ProveedorNube.GROQ) > p.ajustes.orden.indexOf(ProveedorNube.MODELO_LOCAL)) {
            p.ajustes.mover(ProveedorNube.GROQ, -1)
        }
        assertEquals(0, p.empezarDictado())
        // Sin «Usar Internet», Groq no cuenta: le toca al modelo propio.
        p.ajustes.usarInternet = false
        assertEquals(1, p.empezarDictado())
    }

    @Test fun empezarADictarRenuevaLosDiezMinutos() {
        assertEquals(10 * 60 * 1000L, IaModeloLocal.LIBERAR_MS)
        val cargador = Cargador()
        val (local, hilo) = ia(cargador)
        reloj.addAndGet(IaModeloLocal.LIBERAR_MS - 1)
        local.precargar()
        reloj.addAndGet(1)
        synchronized(programados) { programados.toList() }.forEach { it.run() }
        esperar(hilo)
        assertTrue(local.cargado()) // no se suelta en medio del dictado
        assertEquals(1, cargador.abiertas.get())
    }

    @Test fun seSueltaSiFaltaMemoriaAunqueNoPasenLosDiezMinutos() {
        val cargador = Cargador()
        val hilo = Executors.newSingleThreadExecutor().also { hilos += it }
        val revisiones = java.util.concurrent.LinkedBlockingQueue<Runnable>()
        var falta = false
        val local = IaModeloLocal(
            { archivo }, cargador, hilo, { true }, { it.run() }, reloj::get,
            memoriaCritica = { falta }, vigilar = { _, tarea -> revisiones += tarea },
        )
        local.precargar(); esperar(hilo)
        assertEquals(1, revisiones.size)
        revisiones.remove().run(); esperar(hilo)
        assertTrue(local.cargado()) // hay memoria: sigue abierto y se vuelve a mirar luego
        falta = true
        revisiones.remove().run(); esperar(hilo)
        assertFalse(local.cargado())
        revisiones.remove().run()
        assertTrue(revisiones.isEmpty()) // cerrado: no se sigue mirando
        falta = false
        local.precargar(); esperar(hilo)
        assertEquals(1, revisiones.size) // al volver a abrir, otra vez una sola cadena
        assertEquals(2, cargador.abiertas.get())
    }

    @Test fun laRevisionDeCadaVeinteSegundosTambienSueltaTrasDiezMinutos() {
        val generando = CountDownLatch(1)
        val soltar = CountDownLatch(1)
        val cargador = Cargador { _, _ -> generando.countDown(); soltar.await(5, TimeUnit.SECONDS); "Hola, ¿cómo estás?" }
        val hilo = Executors.newSingleThreadExecutor().also { hilos += it }
        val revisiones = java.util.concurrent.LinkedBlockingQueue<Runnable>()
        // Sin [programar]: como si el aviso de los 10 minutos se hubiera perdido con el teléfono dormido.
        val local = IaModeloLocal(
            { archivo }, cargador, hilo, { true }, { it.run() }, reloj::get, vigilar = { _, tarea -> revisiones += tarea },
        )
        local.precargar(); esperar(hilo)
        reloj.addAndGet(IaModeloLocal.LIBERAR_MS - 1)
        revisiones.remove().run(); esperar(hilo)
        assertTrue(local.cargado()) // usado hace menos de 10 minutos
        reloj.addAndGet(1)
        val pedido = PromptLocal.de(PedidoNube("hola como estas", Idioma.ES, traducir = false, accion = AccionTexto.CORREGIR))!!
        val hiloPedido = Thread { local.responder(pedido, Corte()) }.apply { start() }
        assertTrue(generando.await(5, TimeUnit.SECONDS))
        revisiones.remove().run() // pasaron los 10 minutos, pero está ocupado
        soltar.countDown(); hiloPedido.join(5_000); esperar(hilo)
        assertTrue(local.cargado())
        reloj.addAndGet(IaModeloLocal.LIBERAR_MS)
        revisiones.remove().run(); esperar(hilo)
        assertFalse(local.cargado())
    }

    @Test fun elPlazoDelDictadoLeDejaTiempoAInternetEnLaRevision() {
        // Si el modelo propio agota su plazo, a Internet le queda el suyo completo.
        assertTrue(PromptLocal.PLAZO_DICTADO_MS + com.titanskeyboard.app.nube.FormatoChat.PLAZO_MS <=
            com.titanskeyboard.keyboard.CorreccionDictado.ESPERA_MS)
        val dictado = PromptLocal.de(PedidoNube("hola", Idioma.ES, traducir = false, corregirDictado = true))!!
        assertEquals(10_000L, PromptLocal.ajustarPlazo(dictado, 0).plazoMs)
        assertEquals(10_000L, PromptLocal.ajustarPlazo(dictado, 3_000).plazoMs)
        assertEquals(7_000L, PromptLocal.ajustarPlazo(dictado, 6_000).plazoMs) // la IA del teléfono agotó su plazo
        assertEquals(1_000L, PromptLocal.ajustarPlazo(dictado, 60_000).plazoMs)
        assertTrue(PromptLocal.PRESUPUESTO_DICTADO_MS < com.titanskeyboard.keyboard.CorreccionDictado.ESPERA_MS)
        val traducir = PromptLocal.de(PedidoNube("hola", Idioma.ES, traducir = true))!!
        assertEquals(PromptLocal.PLAZO_MS, PromptLocal.ajustarPlazo(traducir, 6_000).plazoMs)
    }

    // ---------- 1.4.0 · Letras rotas ----------

    @Test fun reparaLasLetrasRotasDelModeloAntesDeDevolverlas() {
        val cargador = Cargador(responder = { _, _ -> "Mañana usÃ³ el día; que estÃ© bonito." })
        val (ajustes, _, nube) = montar(cargador)
        ajustes.usarInternet = false
        ajustes.activar(ProveedorNube.MODELO_LOCAL, true)
        val r = pedir(nube, PedidoNube("mañana uso el dia que este bonito", Idioma.ES, traducir = false, corregirDictado = true))
        assertEquals("Mañana usó el día; que esté bonito.", r?.texto)
        assertEquals("Modelo propio del teléfono", r?.proveedor)
    }

    @Test fun siLasLetrasSiguenRotasNoSeInsertanYRespondeElSiguienteSinPausarElModelo() {
        var respuesta = "Hola, est\uFFFD bien"
        val cargador = Cargador(responder = { _, _ -> respuesta })
        val red = RedFalsa { RespuestaHttp(200, """{"choices":[{"message":{"content":"Hola, está bien"}}]}""") }
        val ajustes = AjustesNube(CajonMemoria())
        val claves = AlmacenClaves(CifradorFalso(), CajonMemoria())
        val (local, _) = ia(cargador)
        val nube = NubeTeclado(ajustes, claves, CadenaNube(red, null, null, local), { it.run() }, { it.run() }, { false }, null, local)
        ajustes.usarInternet = true
        ajustes.activar(ProveedorNube.MODELO_LOCAL, true)
        claves.guardar(ProveedorNube.GROQ, clave)
        // En el dictado, en IA y en Traducir: siempre responde el siguiente (Groq) y nunca el texto roto.
        val pedidos = listOf(
            PedidoNube("hola esta bien", Idioma.ES, traducir = false, corregirDictado = true),
            PedidoNube("hola esta bien", Idioma.ES, traducir = false, accion = AccionTexto.CORREGIR),
            PedidoNube("hola esta bien", Idioma.ES, traducir = true),
        )
        for (p in pedidos) {
            val r = pedir(nube, p)
            assertEquals("Hola, está bien", r?.texto)
            assertEquals("Groq", r?.proveedor)
        }
        assertEquals(3, cargador.prompts.size)
        assertEquals(3, red.intentos.size)
        assertEquals(Motivo.LOCAL_TEXTO_ROTO, local.ultimoMotivoTeclado)
        // No pausa el modelo: sigue disponible y abierto, y el siguiente pedido lo vuelve a intentar.
        assertTrue(local.disponible())
        assertTrue(local.cargado())
        assertNull(local.ultimoFalloCarga)
        respuesta = "Hola, ¿está bien?"
        val bien = pedir(nube, PedidoNube("hola esta bien", Idioma.ES, traducir = false, accion = AccionTexto.CORREGIR))
        assertEquals("Hola, ¿está bien?", bien?.texto)
        assertEquals("Modelo propio del teléfono", bien?.proveedor)
        assertEquals(4, cargador.prompts.size)
        assertNull(local.ultimoMotivoTeclado)
    }

    @Test fun elMotivoNuevoTieneTextoEnEspanolEIngles() {
        assertTrue(Motivo.LOCAL_TEXTO_ROTO.aviso.isNotBlank())
        assertTrue(Motivo.TEXTO_ROTO.aviso.isNotBlank())
        assertTrue(Motivo.LOCAL_TEXTO_ROTO.aviso != Motivo.LOCAL_OCUPADO.aviso)
    }

    @Test fun laCadenaDescartaLetrasRotasDeCualquierProveedorYPasaAlSiguiente() {
        // Defensa para los de Internet: Groq devuelve algo irreparable → responde OpenRouter.
        var llamada = 0
        val red = RedFalsa {
            llamada++
            if (llamada == 1) RespuestaHttp(200, """{"choices":[{"message":{"content":"dijo \u00e2\u20ac hola"}}]}""")
            else RespuestaHttp(200, """{"choices":[{"message":{"content":"Dijo hola"}}]}""")
        }
        val ajustes = AjustesNube(CajonMemoria())
        val claves = AlmacenClaves(CifradorFalso(), CajonMemoria())
        val nube = NubeTeclado(ajustes, claves, CadenaNube(red), { it.run() }, { it.run() }, { false }, null, null)
        ajustes.usarInternet = true
        claves.guardar(ProveedorNube.GROQ, clave)
        claves.guardar(ProveedorNube.OPENROUTER, clave)
        val r = pedir(nube, PedidoNube("dijo hola", Idioma.ES, traducir = false, accion = AccionTexto.CORREGIR))
        assertEquals("Dijo hola", r?.texto)
        assertEquals("OpenRouter", r?.proveedor)
        assertEquals(2, red.intentos.size)
    }

    @Test fun laCadenaReparaLetrasRotasReparablesDeInternet() {
        val red = RedFalsa { RespuestaHttp(200, """{"choices":[{"message":{"content":"Ma\u00c3\u00b1ana"}}]}""") }
        val ajustes = AjustesNube(CajonMemoria())
        val claves = AlmacenClaves(CifradorFalso(), CajonMemoria())
        val nube = NubeTeclado(ajustes, claves, CadenaNube(red), { it.run() }, { it.run() }, { false }, null, null)
        ajustes.usarInternet = true
        claves.guardar(ProveedorNube.GROQ, clave)
        val r = pedir(nube, PedidoNube("manana", Idioma.ES, traducir = false, accion = AccionTexto.CORREGIR))
        assertEquals("Mañana", r?.texto)
        assertEquals("Groq", r?.proveedor)
    }

    @Test fun probarDeInternetTambienDescartaLetrasRotas() {
        // «Probar» muestra lo mismo que el teclado.
        val roto = RedFalsa { RespuestaHttp(200, """{"choices":[{"message":{"content":"Hola \u00c3nimo"}}]}""") }
        val bien = RedFalsa { RespuestaHttp(200, """{"choices":[{"message":{"content":"Hola, est\u00c3\u00a9 bien"}}]}""") }
        val config = ConfigProveedor(ProveedorNube.GROQ, clave, ProveedorNube.GROQ.modeloFabrica)
        val mensajes = Mensajes("Corrige", "hola esta bien")
        assertEquals(Motivo.TEXTO_ROTO, CadenaNube(roto).probar(config, mensajes))
        assertNull(CadenaNube(bien).probar(config, mensajes))
    }
}
