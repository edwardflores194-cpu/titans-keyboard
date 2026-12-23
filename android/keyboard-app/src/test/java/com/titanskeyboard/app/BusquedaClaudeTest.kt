package com.titanskeyboard.app

import com.titanskeyboard.keyboard.Idioma
import com.titanskeyboard.keyboard.PedidoNube
import com.titanskeyboard.keyboard.RespuestaNube
import com.titanskeyboard.keyboard.hablar.EstadoBusqueda
import com.titanskeyboard.keyboard.hablar.PedidoCharla
import com.titanskeyboard.app.nube.*
import java.io.File
import java.net.SocketTimeoutException
import java.util.concurrent.Executor
import org.junit.Assert.*
import org.junit.Test

/** 1.5.0 · «Buscar en Internet» con la herramienta web_search de Claude. Sin red; respuestas con la forma de la documentación. */
class BusquedaClaudeTest {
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
        val claude get() = pedidos.filter { "anthropic" in it.url }
        override fun enviar(peticion: PeticionHttp, plazoMs: Int, corte: Corte): RespuestaHttp {
            pedidos += peticion
            plazos += plazoMs
            return responde(peticion)
        }
    }
    private class Banco(val ajustes: AjustesNube, val claves: AlmacenClaves, val nube: NubeTeclado) {
        fun pedir(pedido: PedidoNube): RespuestaNube {
            var r: RespuestaNube? = null
            nube.pedir(pedido) { r = it }
            return r!!
        }
    }
    private var ahora = 0L
    private fun montar(red: Red, vararg con: ProveedorNube, buscar: Boolean = true): Banco {
        val ajustes = AjustesNube(Memoria()).also { it.buscarInternet = buscar }
        val claves = AlmacenClaves(AlReves, Memoria())
        con.forEach { claves.guardar(it, "sk-ant-prueba-0000000000-WXYZ") }
        return Banco(ajustes, claves, NubeTeclado(ajustes, claves, CadenaNube(red, ahora = { ahora }), Executor { it.run() }, { it.run() }))
    }

    private fun charla(buscar: Boolean = true) = PedidoNube("¿esta noticia es real?", Idioma.ES, traducir = false,
        charla = PedidoCharla("¿esta noticia es real?", Idioma.ES, pantalla = "Suben los precios", buscar = buscar))
    private val consulta = """{"type":"server_tool_use","id":"srvtoolu_1","name":"web_search","input":{"query":"suben precios"}}"""
    private val resultado = """{"type":"web_search_tool_result","tool_use_id":"srvtoolu_1","content":[{"type":"web_search_result","url":"https://www.reuters.com/a","title":"Suben","encrypted_content":"Eq\\u00e1/+=","page_age":"1"},{"type":"web_search_result","url":"https://otra.com/b","title":"Otra","encrypted_content":"x"}]}"""
    private val malResultado = """{"type":"web_search_tool_result","tool_use_id":"srvtoolu_1","content":{"type":"web_search_tool_result_error","error_code":"unavailable"}}"""
    private val cita = """[{"type":"web_search_result_location","url":"https://www.reuters.com/a","title":"Suben","encrypted_index":"E","cited_text":"x"}]"""
    private fun texto(t: String, citas: String? = null) = """{"type":"text","text":"$t"${if (citas == null) "" else ",\"citations\":$citas"}}"""
    private fun r(fin: String, vararg bloques: String) = RespuestaHttp(200, """{"id":"m","content":[${bloques.joinToString(", ")}],"stop_reason":"$fin","usage":{"server_tool_use":{"web_search_requests":1}}}""")
    private val buena get() = r("end_turn", texto("Voy a buscar."), consulta, resultado, texto("Sí: "), texto("lo confirma Reuters", cita), texto("."))
    private fun groq(t: String) = RespuestaHttp(200, """{"choices":[{"message":{"content":"$t"}}]}""")
    private fun cuerpo(p: PeticionHttp) = Json.leer(p.cuerpo) as Map<*, *>

    @Test fun buscaConLaHerramientaYDevuelveSoloLoCitado() {
        val red = Red { buena }
        val r = montar(red, ProveedorNube.CLAUDE).pedir(charla())
        assertEquals("Sí: lo confirma Reuters.", r.texto)
        assertTrue(r.busco)
        assertEquals(listOf("reuters.com"), r.fuentes.map { it.sitio })
        assertNull(r.falloBusqueda)
        val c = cuerpo(red.pedidos.single())
        assertEquals(listOf(mapOf("type" to "web_search_20250305", "name" to "web_search", "max_uses" to 3.0)), c["tools"])
        assertTrue("web_search" in c["system"] as String)
        assertEquals(45_000, red.plazos.single())
        assertTrue("los resultados pesan más de 256 KB", red.pedidos.single().maximoRespuesta > 1_000_000)
    }

    @Test fun nadaMasLlevaLaHerramienta() {
        val red = Red { RespuestaHttp(200, """{"content":[{"type":"text","text":"Hola"}],"stop_reason":"end_turn"}""") }
        val b = montar(red, ProveedorNube.CLAUDE)
        b.ajustes.corregirPalabras = true
        val otros = listOf(charla(buscar = false), PedidoNube("ola", Idioma.ES, false, corregirDictado = true), PedidoNube("ola", Idioma.ES, false, corregirPalabra = true),
            PedidoNube("abre", Idioma.ES, false, guiarPantalla = true), PedidoNube("busca esto", Idioma.ES, traducir = true))
        otros.forEach { b.pedir(it) }
        b.ajustes.buscarInternet = false
        val r = b.pedir(charla())
        assertFalse("apagado no busca ni finge", r.busco)
        assertEquals(otros.size + 1, red.pedidos.size)
        assertTrue(red.pedidos.none { "tools" in cuerpo(it) || it.maximoRespuesta != 0 })
        assertTrue("no digas que buscaste" in cuerpo(red.pedidos.last())["system"] as String)
    }

    @Test fun laPausaDevuelveLoRecibidoSinTocarlo() {
        var vez = 0
        val red = Red { ahora += 10_000; if (vez++ == 0) r("pause_turn", texto("Voy."), consulta, resultado) else r("end_turn", texto("Listo", cita)) }
        val r = montar(red, ProveedorNube.CLAUDE).pedir(charla())
        assertEquals("Listo", r.texto)
        assertTrue(r.busco)
        assertEquals(1, r.fuentes.size)
        assertTrue("letra por letra", "{\"role\":\"assistant\",\"content\":[${listOf(texto("Voy."), consulta, resultado).joinToString(", ")}]}" in red.pedidos[1].cuerpo)
        assertEquals(2, (cuerpo(red.pedidos[1])["messages"] as List<*>).size)
        assertEquals("la API ya cuenta las anteriores del turno", 3.0, ((cuerpo(red.pedidos[1])["tools"] as List<*>).single() as Map<*, *>)["max_uses"])
        assertEquals("un solo plazo para todo", listOf(45_000, 35_000), red.plazos)
        // Si nunca termina, para.
        val siempre = Red { r("pause_turn", consulta) }
        val s = montar(siempre, ProveedorNube.CLAUDE).pedir(charla())
        assertNull(s.texto)
        assertNotNull(s.falloBusqueda)
        assertEquals(3, siempre.pedidos.size)
    }

    @Test fun enElPedidoDeBusquedaNoVanTelefonosDeLaPantalla() {
        val red = Red { buena }
        montar(red, ProveedorNube.CLAUDE).pedir(charla().let { it.copy(charla = it.charla!!.copy(pantalla = "Ana 302-555-0147 ana@correo.com")) })
        assertFalse("0147" in red.pedidos.single().cuerpo || "ana@" in red.pedidos.single().cuerpo)
    }

    @Test fun siNoPudoBuscarNoLoFinge() {
        val error = montar(Red { r("end_turn", consulta, malResultado, texto("No pude buscar.")) }, ProveedorNube.CLAUDE).pedir(charla())
        assertFalse(error.busco)
        assertEquals("La búsqueda falló", error.falloBusqueda)
        val sin = montar(Red { r("end_turn", texto("Es real.")) }, ProveedorNube.CLAUDE).pedir(charla())
        assertFalse(sin.busco)
        assertEquals("La IA contestó sin buscar", sin.falloBusqueda)
        val nada = montar(Red { r("end_turn", consulta, """{"type":"web_search_tool_result","tool_use_id":"a","content":[]}""", texto("No hallé nada.")) }, ProveedorNube.CLAUDE).pedir(charla())
        assertTrue(nada.busco)
        assertTrue(nada.fuentes.isEmpty())
    }

    @Test fun siFallaContestaElSiguienteYSeSabe() {
        val red = Red { if ("anthropic" in it.url) throw SocketTimeoutException() else groq("No sé.") }
        val r = montar(red, ProveedorNube.CLAUDE, ProveedorNube.GROQ).pedir(charla())
        assertEquals("No sé." to false, r.texto to r.busco)
        assertEquals("No respondió a tiempo", r.falloBusqueda)
        assertEquals("a Claude no se le vuelve a pagar", 1, red.claude.size)
        // La búsqueda apagada en la cuenta: Claude sí contesta, sin buscar.
        val cuenta = Red {
            if ("tools" in cuerpo(it)) RespuestaHttp(400, """{"type":"error","error":{"type":"invalid_request_error","message":"Web search is not enabled for this organization"}}""")
            else RespuestaHttp(200, """{"content":[{"type":"text","text":"Sin verificar."}],"stop_reason":"end_turn"}""")
        }
        val c = montar(cuenta, ProveedorNube.CLAUDE).pedir(charla())
        assertEquals("Sin verificar.", c.texto)
        assertTrue("apagada en tu cuenta" in c.falloBusqueda!!)
        // Sin crédito también se avisa por aquí.
        val saldo = montar(Red { if ("anthropic" in it.url) RespuestaHttp(402, "") else groq("Hola") }, ProveedorNube.CLAUDE, ProveedorNube.GROQ)
        assertNotNull(saldo.pedir(charla()).aviso)
        assertEquals(Motivo.SALDO, saldo.ajustes.claudeSinSaldo)
    }

    @Test fun cancelarNoSigueBuscando() {
        val ajustes = AjustesNube(Memoria()).also { it.buscarInternet = true }
        val claves = AlmacenClaves(AlReves, Memoria())
        for (p in listOf(ProveedorNube.CLAUDE, ProveedorNube.GROQ)) claves.guardar(p, "sk-ant-prueba-0000000000-WXYZ")
        lateinit var tarea: Runnable
        lateinit var cancelar: () -> Unit
        val red = Red { cancelar(); r("pause_turn", consulta, resultado) }
        val nube = NubeTeclado(ajustes, claves, CadenaNube(red), Executor { tarea = it }, { it.run() })
        val c = nube.pedir(charla()) { fail("cancelado") }
        cancelar = { c.cancelar() }
        tarea.run()
        assertEquals("ni continúa ni pasa a otro", 1, red.pedidos.size)
    }

    @Test fun vieneApagadoYDiceQuienPuede() {
        assertFalse(AjustesNube(Memoria()).buscarInternet)
        val b = montar(Red { buena }, ProveedorNube.GROQ, buscar = false)
        assertEquals(EstadoBusqueda.SIN_IA, b.nube.busqueda())
        b.claves.guardar(ProveedorNube.CLAUDE, "sk-ant-prueba-0000000000-WXYZ")
        assertEquals(EstadoBusqueda.APAGADA, b.nube.busqueda())
        b.ajustes.buscarInternet = true
        assertEquals(EstadoBusqueda.LISTA, b.nube.busqueda())
        b.ajustes.mover(ProveedorNube.CLAUDE, 99)
        assertEquals("en cualquier lugar de la lista", "Claude (API de Anthropic)", b.pedir(charla()).proveedor)
        b.ajustes.activar(ProveedorNube.CLAUDE, false)
        assertEquals(EstadoBusqueda.SIN_IA, b.nube.busqueda())
        b.ajustes.activar(ProveedorNube.CLAUDE, true)
        b.ajustes.usarInternet = false
        assertEquals(EstadoBusqueda.SIN_IA, b.nube.busqueda())
        for (c in listOf("values", "values-es", "values-en")) assertTrue(c, "1,000" in Regex("""name="tkn_buscar_riesgo">([^<]+)<""").find(File("src/main/res/$c/internet.xml").readText())!!.groupValues[1])
        assertTrue("la app le presta la búsqueda al teclado", "override fun busqueda()" in File("src/main/java/com/titanskeyboard/app/MotoresAplicacion.kt").readText())
    }
}
