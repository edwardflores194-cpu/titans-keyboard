package com.titanskeyboard.app

import com.titanskeyboard.keyboard.AccionTexto
import com.titanskeyboard.keyboard.Idioma
import com.titanskeyboard.keyboard.PedidoNube
import com.titanskeyboard.keyboard.RespuestaNube
import com.titanskeyboard.keyboard.hablar.PedidoCharla
import com.titanskeyboard.app.nube.*
import java.io.File
import java.util.concurrent.Executor
import org.junit.Assert.*
import org.junit.Test

/** 1.5.0 · «Claude (API de Anthropic)»: formato, orden, crédito agotado y a quién le toca. Sin red; claves y textos inventados. */
class ClaudeTest {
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
    }

    private val clave = "sk-ant-prueba-0000000000-WXYZ"
    private val mensajes = Mensajes("sistema", "Hola \"tú\"")
    private fun config(modelo: String = ProveedorNube.CLAUDE.modeloFabrica) = ConfigProveedor(ProveedorNube.CLAUDE, clave, modelo)
    private fun bien(texto: String, fin: String = "end_turn") = RespuestaHttp(200,
        """{"type":"message","content":[{"type":"thinking","thinking":"","signature":"x"},{"type":"text","text":${Json.texto(texto)}}],"stop_reason":"$fin"}""")
    private fun error(codigo: Int, tipo: String, mensaje: String, extra: String = "") =
        RespuestaHttp(codigo, """{"type":"error","error":{"type":"$tipo","message":"$mensaje"$extra}}""")
    private val sinCredito = error(400, "invalid_request_error",
        "Your credit balance is too low to access the Anthropic API. Please go to Plans & Billing to upgrade or purchase credits.")
    private fun groq(texto: String) = RespuestaHttp(200, """{"choices":[{"message":{"content":"$texto"}}]}""")

    private class Banco(val ajustes: AjustesNube, val claves: AlmacenClaves, val nube: NubeTeclado) {
        fun pedir(pedido: PedidoNube): RespuestaNube {
            var r: RespuestaNube? = null
            nube.pedir(pedido) { r = it }
            return r!!
        }
    }
    private fun montar(red: Red, vararg con: ProveedorNube): Banco {
        val ajustes = AjustesNube(Memoria())
        val claves = AlmacenClaves(AlReves, Memoria())
        con.forEach { claves.guardar(it, clave) }
        return Banco(ajustes, claves, NubeTeclado(ajustes, claves, CadenaNube(red), Executor { it.run() }, { it.run() }))
    }
    private val dictado = PedidoNube("ola como estas", Idioma.ES, traducir = false, corregirDictado = true)

    @Test fun elPedidoVaEnElFormatoDeAnthropic() {
        val p = FormatoChat.peticion(config(), mensajes)!!
        assertEquals("https://api.anthropic.com/v1/messages", p.url)
        assertEquals("POST", p.metodo)
        assertEquals(clave, p.cabeceras["x-api-key"])
        assertEquals("2023-06-01", p.cabeceras["anthropic-version"])
        assertFalse("Authorization" in p.cabeceras)
        val c = Json.leer(p.cuerpo) as Map<*, *>
        assertEquals(setOf("model", "max_tokens", "system", "messages", "output_config"), c.keys)
        assertEquals("claude-haiku-5-5", c["model"])
        assertEquals("sistema", c["system"])
        assertEquals(listOf(mapOf("role" to "user", "content" to "Hola \"tú\"")), c["messages"])
        assertEquals(mapOf("effort" to "low"), c["output_config"])
        assertTrue((c["max_tokens"] as Double) >= 2_000)
        assertFalse("la clave no se ve al imprimir", clave in p.toString() + config())
        for (m in listOf("claude-sonnet-5-6", "claude-opus-5-6")) assertTrue(m, "output_config" in FormatoChat.peticion(config(m), mensajes)!!.cuerpo)
        for (m in listOf("claude-haiku-4-5", "claude-haiku-4-5-20251001")) assertFalse(m, "output_config" in FormatoChat.peticion(config(m), mensajes)!!.cuerpo)
    }

    @Test fun leeLosBloquesDeTextoYNadaAMedias() {
        assertEquals("Hola", FormatoClaude.leer(bien("Hola").cuerpo))
        assertEquals("Hola, Ana", FormatoClaude.leer("""{"content":[{"type":"text","text":"Hola, "},{"type":"text","text":"Ana"}],"stop_reason":"end_turn"}"""))
        assertNull("cortado", FormatoClaude.leer(bien("Hola, An", "max_tokens").cuerpo))
        assertNull("rechazado", FormatoClaude.leer(bien("No", "refusal").cuerpo))
        for (malo in listOf("", "<html>", "[]", """{"content":[]}""", """{"content":[{"type":"thinking","thinking":"x"}],"stop_reason":"end_turn"}""")) assertNull(malo, FormatoClaude.leer(malo))
    }

    @Test fun cadaErrorDiceLoSuyo() {
        fun m(r: RespuestaHttp) = FormatoClaude.motivo(r.codigo, r.cuerpo)
        assertEquals(Motivo.SALDO, m(sinCredito))
        assertEquals(Motivo.SALDO, m(error(402, "billing_error", "x")))
        assertEquals(Motivo.TOPE_GASTO, m(error(400, "invalid_request_error", "You have reached your specified API usage limits. You will regain access on 2027-01-01.")))
        assertEquals(Motivo.TOPE_GASTO, m(error(400, "invalid_request_error", "You have reached your specified workspace API usage limits.")))
        assertEquals(Motivo.TOPE_GASTO, m(error(429, "rate_limit_error", "x", ""","details":{"error_code":"enforced_spend_limit_reached"}""")))
        assertEquals(Motivo.LIMITE, m(error(429, "rate_limit_error", "Too many requests")))
        assertEquals(Motivo.CLAVE, m(error(401, "authentication_error", "invalid x-api-key")))
        assertEquals(Motivo.RECHAZO, m(error(404, "not_found_error", "model: x")))
        assertEquals(Motivo.RECHAZO, m(RespuestaHttp(400, "")))
        assertEquals(Motivo.SERVIDOR, m(error(529, "overloaded_error", "x")))
        for (s in listOf(Motivo.SALDO, Motivo.TOPE_GASTO)) assertFalse("modelo" in s.aviso)
    }

    @Test fun vaDePrimeroTambienConUnOrdenGuardadoYLuegoSeRespeta() {
        val cajon = Memoria()
        cajon.guardar("orden", "TELEFONO,CHATGPT,GROQ,GEMINI,CLOUDFLARE,OPENROUTER,OLLAMA")
        val ajustes = AjustesNube(cajon)
        assertEquals(listOf(ProveedorNube.CLAUDE, ProveedorNube.TELEFONO, ProveedorNube.MODELO_LOCAL, ProveedorNube.CHATGPT, ProveedorNube.GROQ), ajustes.orden.take(5))
        ajustes.mover(ProveedorNube.CLAUDE, 2)
        assertEquals(2, AjustesNube(cajon).orden.indexOf(ProveedorNube.CLAUDE))
        ajustes.mover(ProveedorNube.CLAUDE, 99)
        ajustes.migrarTelefono(true)
        assertEquals(ProveedorNube.CLAUDE, AjustesNube(cajon).orden.last())
        assertEquals(ProveedorNube.ORDEN_FABRICA.toSet(), ajustes.orden.toSet())
        // Mover a otro también fija la lista: Claude no vuelve a saltar al frente.
        val otro = AjustesNube(Memoria().also { it.guardar("orden", "GROQ,GEMINI") })
        otro.mover(ProveedorNube.GROQ, -1)
        assertEquals(ProveedorNube.GROQ, otro.orden.first())
        assertEquals(ProveedorNube.CLAUDE, otro.orden[1])
    }

    @Test fun sinClaveOApagadoNoGastaTurno() {
        val red = Red { groq("Hola, ¿cómo estás?") }
        val b = montar(red, ProveedorNube.GROQ)
        assertEquals("Groq", b.pedir(dictado).proveedor)
        b.claves.guardar(ProveedorNube.CLAUDE, clave)
        b.ajustes.activar(ProveedorNube.CLAUDE, false)
        b.pedir(dictado)
        assertTrue(red.pedidos.none { "anthropic" in it.url })
        b.ajustes.activar(ProveedorNube.CLAUDE, true)
        b.ajustes.usarInternet = false
        val antes = red.pedidos.size
        b.pedir(dictado)
        assertEquals("con «Usar Internet» apagado no sale nada", antes, red.pedidos.size)
    }

    @Test fun sirveParaDictadoIaTraducirYHablarConSuPlazo() {
        val red = Red { bien("Hola, ¿cómo estás?") }
        val b = montar(red, ProveedorNube.CLAUDE, ProveedorNube.GROQ)
        val pedidos = listOf(
            dictado to 8_000,
            PedidoNube("hola", Idioma.ES, traducir = false, accion = AccionTexto.REESCRIBIR) to 15_000,
            PedidoNube("hola", Idioma.ES, traducir = true) to 15_000,
            PedidoNube("hola", Idioma.ES, traducir = false, charla = PedidoCharla("hola", Idioma.ES)) to 20_000,
        )
        for ((p, plazo) in pedidos) {
            val r = b.pedir(p)
            assertEquals("Hola, ¿cómo estás?", r.texto)
            assertEquals("Claude (API de Anthropic)", r.proveedor)
            assertNull(r.aviso)
            assertEquals(plazo, red.plazos.last())
        }
        assertTrue(red.pedidos.all { "anthropic" in it.url })
        // Los filtros de siempre: lo privado no sale tampoco a Claude.
        val antes = red.pedidos.size
        assertNull(b.pedir(dictado.copy(texto = "mi clave es girasol")).texto)
        assertNull(b.pedir(PedidoNube("mi clave es girasol", Idioma.ES, false, charla = PedidoCharla("mi clave es girasol", Idioma.ES))).texto)
        assertEquals(antes, red.pedidos.size)
    }

    @Test fun sinCreditoAvisaUnaVezYContestaElSiguiente() {
        var claude = sinCredito
        val red = Red { if ("anthropic" in it.url) claude else groq("Hola") }
        val b = montar(red, ProveedorNube.CLAUDE, ProveedorNube.GROQ)
        // El corrector de palabras no tiene dónde decirlo: no gasta el aviso.
        b.ajustes.corregirPalabras = true
        assertNull(b.pedir(PedidoNube("ola", Idioma.ES, traducir = false, corregirPalabra = true)).aviso)
        val primera = b.pedir(dictado)
        assertEquals("Hola" to "Groq", primera.texto to primera.proveedor)
        assertEquals("Se acabó el crédito de la API de Claude.", primera.aviso)
        assertNull("no lo repite en cada pedido", b.pedir(dictado).aviso)
        assertEquals("la tarjeta lo sigue diciendo", Motivo.SALDO, b.ajustes.claudeSinSaldo)
        // Revisión: sin crédito, el corrector (hasta 20 por minuto) ya no le manda la oración a Claude.
        val antes = red.pedidos.count { "anthropic" in it.url }
        b.pedir(PedidoNube("ola", Idioma.ES, traducir = false, corregirPalabra = true))
        assertEquals(antes, red.pedidos.count { "anthropic" in it.url })
        claude = bien("Hola")
        b.pedir(dictado)
        assertNull(b.ajustes.claudeSinSaldo)
        claude = sinCredito
        assertNotNull("si vuelve a pasar, vuelve a avisar", b.pedir(dictado).aviso)
        // Sin nadie más, el aviso también llega.
        val solo = montar(Red { sinCredito }, ProveedorNube.CLAUDE)
        val r = solo.pedir(dictado)
        assertNull(r.texto)
        assertNotNull(r.aviso)
        var motivo: Motivo? = null
        solo.nube.probar(ProveedorNube.CLAUDE) { motivo = it }
        assertEquals(Motivo.SALDO, motivo)
    }

    @Test fun pegarLaClavePideSeguroYLosTextosEstanEnLosTresIdiomas() {
        val pantalla = File("src/main/java/com/titanskeyboard/app/InternetActivity.kt").readText()
        assertTrue("proveedor == ProveedorNube.CLAUDE && nueva.isNotBlank()" in pantalla)
        for (c in listOf("values", "values-es", "values-en")) {
            val t = File("src/main/res/$c/internet.xml").readText()
            for (n in listOf("tkn_claude_aviso", "tkn_claude_info", "tkn_seguro_clave_claude")) assertTrue("$c/$n", "name=\"$n\"" in t)
            assertTrue(c, "(Claude, Groq" in t)
        }
        // El cuerpo de un error solo se lee de Anthropic y de OpenAI, para saber si es el crédito o el límite.
        assertTrue("startsWith(FormatoClaude.HOST) -> leerError" in File("src/main/java/com/titanskeyboard/app/nube/TransporteHttps.kt").readText())
    }
}
