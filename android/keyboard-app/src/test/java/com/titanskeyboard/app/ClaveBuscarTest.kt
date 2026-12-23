package com.titanskeyboard.app

import com.titanskeyboard.keyboard.AccionTexto
import com.titanskeyboard.keyboard.Idioma
import com.titanskeyboard.keyboard.PedidoNube
import com.titanskeyboard.keyboard.RespuestaNube
import com.titanskeyboard.keyboard.hablar.EstadoBusqueda
import com.titanskeyboard.keyboard.hablar.PedidoCharla
import com.titanskeyboard.app.nube.*
import com.titanskeyboard.app.nube.ProveedorNube.*
import java.io.File
import java.io.IOException
import java.util.concurrent.Executor
import org.junit.Assert.*
import org.junit.Test

/** 1.5.0 · «Clave solo para buscar»: dos claves del mismo proveedor que nunca se mezclan. Sin red; todas las claves son inventadas. */
class ClaveBuscarTest {
    private class Memoria : Cajon {
        val datos = HashMap<String, String>()
        override fun leer(nombre: String) = datos[nombre]
        override fun guardar(nombre: String, valor: String?) { if (valor == null) datos.remove(nombre) else datos[nombre] = valor }
    }
    private object AlReves : Cifrador {
        override fun cifrar(claro: ByteArray) = claro.reversedArray()
        override fun descifrar(datos: ByteArray) = datos.reversedArray()
    }
    private class Red(val responde: (PeticionHttp) -> RespuestaHttp) : Transporte {
        val pedidos = mutableListOf<PeticionHttp>()
        val plazos = mutableListOf<Int>()
        override fun enviar(peticion: PeticionHttp, plazoMs: Int, corte: Corte): RespuestaHttp {
            pedidos += peticion
            plazos += plazoMs
            return responde(peticion)
        }
        val sitios get() = pedidos.map { java.net.URI(it.url).host }
    }
    private class Banco(val ajustes: AjustesNube, val claves: AlmacenClaves, val nube: NubeTeclado) {
        fun pedir(pedido: PedidoNube): RespuestaNube {
            var r: RespuestaNube? = null
            nube.pedir(pedido) { r = it }
            return r!!
        }
    }


    private val deTexto = "sk-prueba-texto-0000-TTTT"
    private val deBuscar = "sk-prueba-buscar-000-BBBB"
    private val cajonClaves = Memoria()
    private fun montar(red: Red, texto: List<ProveedorNube> = emptyList(), buscar: List<ProveedorNube> = emptyList(), conBusqueda: Boolean = true): Banco {
        val ajustes = AjustesNube(Memoria()).also { it.buscarInternet = conBusqueda }
        cajonClaves.datos.clear()
        val claves = AlmacenClaves(AlReves, cajonClaves)
        texto.forEach { assertTrue(claves.guardar(it, deTexto)) }
        buscar.forEach { assertTrue(claves.guardar(it, deBuscar, UsoClave.BUSCAR)) }
        return Banco(ajustes, claves, NubeTeclado(ajustes, claves, CadenaNube(red), Executor { it.run() }, { it.run() }))
    }
    private fun charla(buscar: Boolean = true, pantalla: String? = null) =
        PedidoNube("investiga los aranceles", Idioma.ES, false, charla = PedidoCharla("investiga los aranceles", Idioma.ES, pantalla = pantalla, buscar = buscar))
    private val corregir = PedidoNube("ola", Idioma.ES, false, accion = AccionTexto.CORREGIR)
    private val clavesUsadas = { p: PeticionHttp -> (p.cabeceras["Authorization"] ?: p.cabeceras["x-api-key"]).orEmpty().removePrefix("Bearer ") }
    /** «sitio:T» o «sitio:B», según con qué clave salió cada pedido. */
    private fun Red.rastro() = pedidos.map { java.net.URI(it.url).host + ":" + when (clavesUsadas(it)) { deTexto -> "T"; deBuscar -> "B"; else -> "?" } }
    private fun esB(p: PeticionHttp) = clavesUsadas(p) == deBuscar
    private fun chat(t: String) = RespuestaHttp(200, """{"choices":[{"finish_reason":"stop","message":{"content":${Json.texto(t)}}}]}""")
    private fun mensaje(t: String) = """{"type":"message","status":"completed","role":"assistant","content":[{"type":"output_text","text":${Json.texto(t)},"annotations":[]}]}"""
    private fun openAi(t: String, busco: Boolean) = RespuestaHttp(200, """{"status":"completed","output":[${if (busco) """{"type":"web_search_call","id":"w","status":"completed","action":{"type":"search","query":"x"}},""" else ""}${mensaje(t)}]}""")
    private fun claude(t: String) = RespuestaHttp(200, """{"type":"message","role":"assistant","stop_reason":"end_turn","content":[{"type":"text","text":${Json.texto(t)}}]}""")
    private val topeOpenAi = RespuestaHttp(429, """{"error":{"type":"insufficient_quota","code":"api_key_spend_limit_exceeded","message":"x"}}""")
    private val paginas = RespuestaHttp(200, """{"results":[{"title":"Suben","url":"https://reuters.com/a","content":"Subieron."}]}""")

    // ---------- Vacía: todo igual ----------

    @Test fun sinClaveDeBuscarTodoSigueIgual() {
        val red = Red { if ("api.openai.com" in it.url) topeOpenAi else chat("Hola") }
        val b = montar(red, texto = listOf(OPENAI, GROQ))
        val r = b.pedir(charla())
        assertEquals("el proveedor no se repite", listOf("api.openai.com:T", "api.groq.com:T"), red.rastro())
        assertEquals("La API de OpenAI llegó a su tope de gasto.", r.aviso)
        assertEquals("La API de OpenAI llegó a su tope de gasto", r.falloBusqueda)
        val lista = b.ajustes.listosCharla(b.claves)
        assertEquals(listOf(OPENAI, GROQ), lista.map { it.proveedor })
        assertTrue(lista.all { it.uso == UsoClave.TEXTO })
    }

    // ---------- Cada lista, su clave ----------

    @Test fun hablarYBuscarUsaLaSuyaYTextoLaDeLaTarjeta() {
        for (p in ProveedorNube.CON_CLAVE_BUSCAR) {
            for (conBusqueda in listOf(true, false)) {
                val red = Red {
                    when {
                        "web_search" in it.url -> paginas
                        p == OPENAI -> openAi("Hola.", busco = "tools" in it.cuerpo)
                        p == CLAUDE -> claude("Hola.")
                        else -> chat("Hola.")
                    }
                }
                val b = montar(red, texto = listOf(p), buscar = listOf(p), conBusqueda = conBusqueda)
                b.pedir(charla())
                assertTrue("$p", red.pedidos.isNotEmpty() && red.pedidos.all(::esB))
                red.pedidos.clear()
                assertEquals("Hola.", b.pedir(corregir).texto)
                assertTrue("$p texto", red.pedidos.single().let { clavesUsadas(it) == deTexto })
            }
        }
    }

    @Test fun ollamaUsaLaSuyaEnSusTresPedidos() {
        val red = Red { if ("web_search" in it.url) paginas else chat(if ("consulta para un buscador" in it.cuerpo) "aranceles 2026" else "Subieron [1].") }
        assertTrue(montar(red, texto = listOf(OLLAMA), buscar = listOf(OLLAMA)).pedir(charla(pantalla = "Suben los aranceles")).busco)
        assertEquals(List(3) { "ollama.com:B" }, red.rastro())
    }

    @Test fun conSoloLaDeBuscarSirveParaHablarYNoParaTexto() {
        val red = Red { chat("Hola.") }
        val b = montar(red, buscar = listOf(OPENROUTER), conBusqueda = false)
        assertTrue(b.nube.charlaLista())
        assertFalse("ni IA, ni Traducir, ni el dictado", b.nube.encendida() || b.nube.internetListo())
        assertNull(b.pedir(corregir).texto)
        assertTrue(red.pedidos.isEmpty())
        assertEquals("Hola.", b.pedir(charla()).texto)
        assertEquals(EstadoBusqueda.APAGADA, b.nube.busqueda())
        b.ajustes.buscarInternet = true
        assertEquals(EstadoBusqueda.LISTA, b.nube.busqueda())
        b.ajustes.activar(OPENROUTER, false)
        assertFalse("apagada en su tarjeta", b.nube.charlaLista())
        b.ajustes.activar(OPENROUTER, true)
        b.ajustes.usarInternet = false
        assertFalse(b.nube.charlaLista())
    }

    // ---------- Si falla la de buscar ----------

    @Test fun siFallaLaDeBuscarNoSeBuscaConLaDeTextoSinoConLaProxima() {
        for (codigo in listOf(401, 402, 403, 429)) {
            val red = Red { if ("api.openai.com" in it.url) RespuestaHttp(codigo, "") else if ("web_search" in it.url) paginas else chat("Subieron [1].") }
            val r = montar(red, texto = listOf(OPENAI, OLLAMA), buscar = listOf(OPENAI)).pedir(charla())
            assertEquals("Ollama Cloud" to true, r.proveedor to r.busco)
            assertEquals("$codigo", listOf("api.openai.com:B", "ollama.com:T", "ollama.com:T"), red.rastro())
        }
    }

    @Test fun siFallanTodasSigueTextoConSuClaveYSinBuscar() {
        val red = Red { if (esB(it)) topeOpenAi else openAi("Creo que sí.", busco = false) }
        val b = montar(red, texto = listOf(OPENAI), buscar = listOf(OPENAI))
        val r = b.pedir(charla())
        assertEquals("Creo que sí." to false, r.texto to r.busco)
        assertEquals(listOf("api.openai.com:B", "api.openai.com:T"), red.rastro())
        assertTrue("con la de buscar se buscaba", "web_search" in red.pedidos[0].cuerpo)
        assertFalse("con la de texto ya no", "web_search" in red.pedidos[1].cuerpo)
        assertEquals("La API de OpenAI llegó a su tope de gasto (clave solo para buscar)", r.falloBusqueda)
        // Lo mismo en una charla normal.
        red.pedidos.clear()
        assertEquals("Creo que sí.", b.pedir(charla(buscar = false)).texto)
        assertEquals(listOf("api.openai.com:B", "api.openai.com:T"), red.rastro())
    }

    @Test fun siElFalloNoEsDeLaClaveNoSeRepiteElProveedor() {
        for (buscar in listOf(true, false)) {
            val red = Red { if ("api.openai.com" in it.url) throw IOException() else chat("Hola") }
            assertEquals("Groq", montar(red, texto = listOf(OPENAI, GROQ), buscar = listOf(OPENAI)).pedir(charla(buscar)).proveedor)
            assertEquals(listOf("api.openai.com:B", "api.groq.com:T"), red.rastro())
        }
    }

    @Test fun laMismaClaveEnLosDosSitiosNoSePruebaDosVeces() {
        val red = Red { if ("api.openai.com" in it.url) RespuestaHttp(401, "") else chat("Hola") }
        val b = montar(red, texto = listOf(OPENAI, GROQ))
        b.claves.guardar(OPENAI, deTexto, UsoClave.BUSCAR)
        b.pedir(charla(buscar = false))
        assertEquals(listOf("api.openai.com:T", "api.groq.com:T"), red.rastro())
    }

    // ---------- Sin crédito: cada una su cuenta y su aviso ----------

    @Test fun elAvisoDiceCualClaveYUnaNoApagaALaOtra() {
        var topeB = true
        var topeT = false
        val red = Red {
            when {
                "api.openai.com" !in it.url -> chat("Hola")
                if (esB(it)) topeB else topeT -> topeOpenAi
                else -> openAi("OpenAI", busco = false)
            }
        }
        val b = montar(red, texto = listOf(OPENAI, GROQ), buscar = listOf(OPENAI))
        b.ajustes.mover(OPENAI, -20) // de primera también en «Texto»
        val normal = charla(buscar = false)
        val r = b.pedir(normal)
        val nota = "La clave solo para buscar de OpenAI API falló: La API de OpenAI llegó a su tope de gasto. Contestó OpenAI API con la clave de su tarjeta."
        assertEquals(nota, r.claveCaida)
        assertNull("no se dice dos veces", r.aviso)
        assertEquals("contestó la de texto, y eso no borra lo de la otra", Motivo.OPENAI_TOPE, b.ajustes.sinSaldo(OPENAI, UsoClave.BUSCAR))
        assertNull(b.ajustes.sinSaldo(OPENAI))
        assertEquals("sigue gastando de la tarjeta: se sigue diciendo", nota, b.pedir(normal).claveCaida)
        // El corrector y la guía dejan de usar un proveedor sin crédito: aquí el de «Texto» sí tiene.
        val palabra = PedidoNube("ola", Idioma.ES, false, corregirPalabra = true)
        assertEquals("OpenAI API", b.pedir(palabra).proveedor)

        topeB = false
        topeT = true
        assertEquals("OpenAI API", b.pedir(normal).proveedor)
        assertNull("volvió", b.ajustes.sinSaldo(OPENAI, UsoClave.BUSCAR))
        assertEquals("La API de OpenAI llegó a su tope de gasto (clave de «Texto»).", b.pedir(corregir).aviso)
        assertEquals("la de buscar sigue sirviendo", "OpenAI API", b.pedir(normal).proveedor)
        assertEquals("y no borra lo de la de texto", Motivo.OPENAI_TOPE, b.ajustes.sinSaldo(OPENAI))
        assertEquals("Groq", b.pedir(palabra).proveedor)
    }

    @Test fun lasCuatroAnotanElFalloYDicenQueClaveContesto() {
        val topeRouter = RespuestaHttp(403, """{"error":{"code":403,"message":"Key limit exceeded","metadata":{"limit_source":"openrouter_key_limit","scope":"api_key"}}}""")
        assertEquals("sin ese dato, 403 es una clave mala", Motivo.CLAVE, Motivo.de(OPENROUTER, RespuestaHttp(403, "no es json")))
        assertEquals(Motivo.CLAVE, Motivo.de(OLLAMA, topeRouter))
        val casos = listOf(
            Triple(OPENROUTER, topeRouter, Motivo.TOPE_CLAVE), Triple(OPENROUTER, RespuestaHttp(402, topeRouter.cuerpo), Motivo.TOPE_CLAVE),
            Triple(OPENROUTER, RespuestaHttp(402, ""), Motivo.SIN_CREDITO), Triple(OLLAMA, RespuestaHttp(402, ""), Motivo.SIN_CREDITO),
            Triple(OLLAMA, RespuestaHttp(429, ""), Motivo.LIMITE), Triple(CLAUDE, RespuestaHttp(401, ""), Motivo.CLAVE), Triple(OPENAI, topeOpenAi, Motivo.OPENAI_TOPE),
        )
        for ((p, mala, motivo) in casos) for (buscar in listOf(true, false)) {
            var falla = true
            val red = Red { if (esB(it) && falla) mala else if (p == OPENAI) openAi("Hola", false) else if (p == CLAUDE) claude("Hola") else chat("Hola") }
            val b = montar(red, texto = listOf(p), buscar = listOf(p))
            repeat(2) {
                val r = b.pedir(charla(buscar))
                assertEquals("$p $motivo", "Hola", r.texto)
                assertTrue("$p $motivo", motivo.aviso in r.claveCaida!! && r.claveCaida!!.endsWith("Contestó ${p.visible} con la clave de su tarjeta."))
            }
            assertEquals("$p $motivo $buscar", motivo, b.ajustes.sinSaldo(p, UsoClave.BUSCAR))
            assertNull("la de la tarjeta está bien", b.ajustes.sinSaldo(p))
            falla = false
            assertNull(b.pedir(charla(buscar = false)).claveCaida)
            assertNull("$p volvió", b.ajustes.sinSaldo(p, UsoClave.BUSCAR))
        }
    }

    @Test fun siContestaLaProximaConLaClaveDeSuTarjetaTambienSeDice() {
        val red = Red { if ("api.openai.com" in it.url) topeOpenAi else if ("web_search" in it.url) paginas else chat("Subieron [1].") }
        val r = montar(red, texto = listOf(OLLAMA), buscar = listOf(OPENAI)).pedir(charla())
        assertTrue(r.busco)
        assertTrue(r.claveCaida!!.endsWith("Contestó Ollama Cloud con la clave de su tarjeta."))
        // Con su propia clave de buscar no se gasta de «Texto»: solo el aviso de una vez.
        val b = montar(red, buscar = listOf(OPENAI, OLLAMA))
        val s = b.pedir(charla())
        assertEquals("La clave solo para buscar de OpenAI API falló: La API de OpenAI llegó a su tope de gasto.", s.claveCaida)
        assertNull(s.aviso)
        assertNull(b.pedir(charla()).claveCaida)
    }

    @Test fun unPedidoRechazadoNoSeRepiteConLaDeLaTarjeta() {
        val red = Red { if ("openrouter" in it.url) RespuestaHttp(400, "") else chat("Hola") }
        val b = montar(red, texto = listOf(OPENROUTER, GROQ), buscar = listOf(OPENROUTER))
        assertEquals("Groq", b.pedir(charla(buscar = false)).proveedor)
        assertEquals(listOf("openrouter.ai:B", "api.groq.com:T"), red.rastro())
        assertEquals(Motivo.RECHAZO, b.ajustes.sinSaldo(OPENROUTER, UsoClave.BUSCAR))
        red.pedidos.clear()
        b.pedir(charla())
        assertTrue(red.rastro().none { it == "openrouter.ai:T" })
    }

    // ---------- Guardar, borrar y no poder leer ----------

    @Test fun seGuardaCifradaAparteYSeBorraSola() {
        val b = montar(Red { chat("x") }, texto = listOf(CLAUDE), buscar = listOf(CLAUDE))
        assertEquals(setOf("clave_claude", "clave_buscar_claude"), cajonClaves.datos.keys)
        assertTrue(cajonClaves.datos.values.none { deBuscar in it || deTexto in it })
        assertEquals("•••• BBBB", b.claves.mascara(CLAUDE, UsoClave.BUSCAR))
        assertEquals("•••• TTTT", b.claves.mascara(CLAUDE))
        assertTrue(b.ajustes.listosCharla(b.claves).none { deBuscar in it.toString() })
        b.claves.borrar(CLAUDE, UsoClave.BUSCAR)
        assertNull(b.claves.leer(CLAUDE, UsoClave.BUSCAR))
        assertEquals(deTexto, b.claves.leer(CLAUDE))
        assertEquals("vuelve la de su tarjeta", UsoClave.TEXTO, b.claves.usoHablar(CLAUDE))
        b.claves.guardar(CLAUDE, deBuscar, UsoClave.BUSCAR)
        b.claves.borrar(CLAUDE)
        assertTrue(b.claves.hayAlguna() && b.claves.hay(CLAUDE, UsoClave.BUSCAR) && !b.claves.hay(CLAUDE))
        for (p in ProveedorNube.entries - ProveedorNube.CON_CLAVE_BUSCAR.toSet()) assertFalse(p.name, b.claves.guardar(p, deBuscar, UsoClave.BUSCAR))
        assertEquals(AlmacenClaves.Guardado.MALA, b.claves.guardarClave(CLAUDE, "con espacio 123", UsoClave.BUSCAR))
        assertEquals(setOf(CLAUDE, OPENAI, OLLAMA, OPENROUTER), ProveedorNube.CON_CLAVE_BUSCAR.toSet())
    }

    @Test fun siYaNoSePuedeLeerNoSeGastaDeLaOtra() {
        val red = Red { if ("web_search" in it.url) paginas else if ("api.openai.com" in it.url) openAi("Creo.", busco = false) else chat("Subieron [1].") }
        val b = montar(red, texto = listOf(OPENAI, OLLAMA), buscar = listOf(OPENAI))
        cajonClaves.datos["clave_buscar_openai"] = "no es base64 !!"
        assertTrue(b.claves.ilegible(OPENAI, UsoClave.BUSCAR))
        assertFalse(b.claves.ilegible(OPENAI))
        assertFalse(b.ajustes.listoHablar(OPENAI, b.claves, false))
        assertEquals("Ollama Cloud", b.pedir(charla()).proveedor)
        assertTrue(red.rastro().none { "openai" in it })
        assertFalse("«Texto» sigue lista", b.nube.clavesIlegibles())
        b.claves.borrar(OPENAI)
        b.claves.borrar(OLLAMA)
        assertFalse("los paneles de «Texto» no la piden: no les sirve", b.nube.clavesIlegibles())
        assertTrue("OpenAI API" in b.nube.avisoCharla()!! && "vuelve a pegarla" in b.nube.avisoCharla()!!)
        b.claves.borrar(OPENAI, UsoClave.BUSCAR)
        assertNull("sin claves, el aviso de siempre", b.nube.avisoCharla())
    }

    @Test fun conUnSoloProveedorSeDiceQueLaClaveSePerdio() {
        for (buscar in listOf(true, false)) {
            val red = Red { openAi("Creo.", busco = false) }
            val b = montar(red, texto = listOf(OPENAI), buscar = listOf(OPENAI))
            cajonClaves.datos["clave_buscar_openai"] = "no es base64 !!"
            val r = b.pedir(charla(buscar))
            assertEquals("Creo.", r.texto)
            assertEquals("con la de la tarjeta no se busca", listOf("api.openai.com:T"), red.rastro())
            assertFalse("web_search" in red.pedidos[0].cuerpo)
            assertEquals("La clave solo para buscar de OpenAI API falló: No se pudo leer la clave guardada (vuelve a pegarla). Contestó OpenAI API con la clave de su tarjeta.", r.claveCaida)
            assertEquals(if (buscar) "No se pudo leer la clave guardada (vuelve a pegarla) (clave solo para buscar)" else null, r.falloBusqueda)
        }
    }

    @Test fun laVozMejoradaNoUsaLaDeBuscar() {
        val b = montar(Red { chat("x") }, buscar = listOf(OPENROUTER))
        b.ajustes.vozMejorada = true
        val salieron = ArrayList<PeticionHttp>()
        val red = TransporteAudio { p, _, _ -> salieron += p; throw IOException() }
        val voz = VozOpenRouter(b.ajustes, b.claves, red, { it.run() }, { it.run() })
        assertFalse(voz.vozMejoradaLista())
        voz.pedirVoz("Hola, confirmo la cita.") {}
        assertTrue(salieron.isEmpty())
        b.claves.guardar(OPENROUTER, deTexto)
        voz.pedirVoz("Hola, confirmo la cita.") {}
        assertEquals(deTexto, clavesUsadas(salieron.single()))
    }

    /** MotoresAplicacion es la Application y no se puede crear aquí: sin estas líneas valdría lo de fábrica de AyudaNube. */
    @Test fun laAppLePasaAlTecladoLoDeHablar() {
        val app = File("src/main/java/com/titanskeyboard/app/MotoresAplicacion.kt").readText()
        assertTrue("override fun charlaLista(): Boolean = nube.charlaLista()" in app)
        assertTrue("override fun avisoCharla(): String? = nube.avisoCharla()" in app)
        assertTrue("para que el modelo propio se abra al empezar", "override fun prepararCharla() = nube.prepararCharla()" in app)
        assertTrue("busqueda(): com.titanskeyboard.keyboard.hablar.EstadoBusqueda = nube.busqueda()" in app)
    }

    @Test fun probarUsaLaClaveQueSePrueba() {
        val red = Red { if (esB(it)) topeOpenAi else openAi("Hola", busco = false) }
        val b = montar(red, texto = listOf(OPENAI), buscar = listOf(OPENAI))
        val motivos = ArrayList<Motivo?>()
        b.nube.probar(OPENAI, UsoClave.BUSCAR) { motivos += it }
        b.nube.probar(OPENAI) { motivos += it }
        assertEquals(listOf(Motivo.OPENAI_TOPE, null), motivos)
        assertEquals(listOf("api.openai.com:B", "api.openai.com:T"), red.rastro())
        assertEquals(Motivo.OPENAI_TOPE, b.ajustes.sinSaldo(OPENAI, UsoClave.BUSCAR))
        assertNull(b.ajustes.sinSaldo(OPENAI))
    }

    // ---------- La pantalla ----------

    @Test fun laPantallaLaPidePlegadaYConSeguro() {
        val pantalla = File("src/main/java/com/titanskeyboard/app/InternetActivity.kt").readText()
        val trozo = pantalla.substringAfter("private fun claveSoloParaBuscar(").substringBefore("private fun campoClave()")
        assertTrue("plegada", "marco.seccion(" in trozo)
        assertFalse("nada de párrafos fijos", "textoFijo(" in trozo)
        val guardar = trozo.substringAfter("caja.accion(R.string.tkn_guardar").substringBefore("caja.accion(R.string.tkn_borrar_clave")
        assertTrue(guardar.indexOf("confirmarActivacion(") in 0 until guardar.indexOf("claves.guardarClave("))
        assertTrue("campoClave()" in trozo)
        val campo = pantalla.substringAfter("private fun campoClave()").substringBefore("private fun campo(")
        assertTrue("TYPE_TEXT_VARIATION_PASSWORD" in campo && "IMPORTANT_FOR_AUTOFILL_NO" in campo)
        val nombres = listOf("tkn_buscar_clave", "tkn_buscar_clave_info", "tkn_buscar_clave_misma", "tkn_buscar_clave_aviso", "tkn_buscar_clave_borrada", "tkn_buscar_clave_ninguna", "tkn_clave_falta_texto", "tkn_seguro_clave_buscar")
        for (c in listOf("values", "values-es", "values-en")) {
            val t = File("src/main/res/$c/internet.xml").readText()
            for (n in nombres) assertTrue("$c/$n", "name=\"$n\">" in t)
        }
        assertTrue(">Key only for search<" in File("src/main/res/values-en/internet.xml").readText())
    }
}
