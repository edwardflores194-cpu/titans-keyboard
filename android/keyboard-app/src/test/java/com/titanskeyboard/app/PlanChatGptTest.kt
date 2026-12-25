package com.titanskeyboard.app

import com.titanskeyboard.keyboard.Idioma
import com.titanskeyboard.keyboard.PedidoNube
import com.titanskeyboard.keyboard.RespuestaNube
import com.titanskeyboard.app.nube.Instrucciones
import com.titanskeyboard.app.nube.AjustesNube
import com.titanskeyboard.app.nube.AlmacenClaves
import com.titanskeyboard.app.nube.AlmacenPlan
import com.titanskeyboard.app.nube.AlmacenPlanCifrado
import com.titanskeyboard.app.nube.CadenaNube
import com.titanskeyboard.app.nube.Cajon
import com.titanskeyboard.app.nube.Cifrador
import com.titanskeyboard.app.nube.ConfigProveedor
import com.titanskeyboard.app.nube.Corte
import com.titanskeyboard.app.nube.FlujoPlan
import com.titanskeyboard.app.nube.GuardadoPlan
import com.titanskeyboard.app.nube.HttpPlan
import com.titanskeyboard.app.nube.Json
import com.titanskeyboard.app.nube.Mensajes
import com.titanskeyboard.app.nube.Motivo
import com.titanskeyboard.app.nube.NubeTeclado
import com.titanskeyboard.app.nube.PeticionHttp
import com.titanskeyboard.app.nube.PlanChatGpt
import com.titanskeyboard.app.nube.PlanError
import com.titanskeyboard.app.nube.PlanOpenAi
import com.titanskeyboard.app.nube.PlanParaCadena
import com.titanskeyboard.app.nube.Pkce
import com.titanskeyboard.app.nube.ProveedorNube
import com.titanskeyboard.app.nube.ResultadoCadena
import com.titanskeyboard.app.nube.RespuestaHttp
import com.titanskeyboard.app.nube.Transporte
import com.titanskeyboard.app.nube.Ventana5h
import java.io.File
import java.net.URI
import java.net.URLDecoder
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** v0.2.6 · Parte C: ChatGPT (plan Plus o Pro) con «Sign in with ChatGPT». Todo con Http falso; sin red real. */
class PlanChatGptTest {
    private class HttpFalso : HttpPlan {
        class Llamada(val metodo: String, val url: String, val cabeceras: Map<String, String>, val cuerpo: String)

        val llamadas = mutableListOf<Llamada>()
        val rutas = mutableMapOf<String, (Llamada) -> RespuestaHttp>()

        private fun responder(l: Llamada): RespuestaHttp {
            llamadas += l
            val u = URI(l.url)
            return rutas[u.host + u.path]?.invoke(l) ?: RespuestaHttp(404, "{}")
        }

        override fun get(url: String, cabeceras: Map<String, String>, corte: Corte) = responder(Llamada("GET", url, cabeceras, ""))
        override fun post(url: String, cabeceras: Map<String, String>, cuerpo: String, corte: Corte) =
            responder(Llamada("POST", url, cabeceras, cuerpo))
    }

    private class AlmacenMemoria(var valor: String? = null) : AlmacenPlan {
        override fun leer() = valor
        override fun escribir(valor: String) {
            this.valor = valor.ifBlank { null }
        }
    }

    private class CajonMemoria : Cajon {
        val datos = linkedMapOf<String, String>()
        override fun leer(nombre: String) = datos[nombre]
        override fun guardar(nombre: String, valor: String?) {
            if (valor == null) datos.remove(nombre) else datos[nombre] = valor
        }
    }

    private class CifradorFalso : Cifrador {
        override fun cifrar(claro: ByteArray) = byteArrayOf(7) + claro.map { (it.toInt() xor 0x5A).toByte() }
        override fun descifrar(datos: ByteArray) = datos.drop(1).map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
    }

    private val b64 = Base64.getUrlEncoder().withoutPadding()

    private inner class Firmador {
        private val par = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.genKeyPair()
        val jwks: String
            get() {
                val pub = par.public as RSAPublicKey
                fun sin0(b: ByteArray) = if (b.size > 1 && b[0] == 0.toByte()) b.copyOfRange(1, b.size) else b
                return """{"keys":[{"kty":"RSA","kid":"k1","n":"${b64.encodeToString(sin0(pub.modulus.toByteArray()))}","e":"${b64.encodeToString(sin0(pub.publicExponent.toByteArray()))}"}]}"""
            }

        fun token(payload: String): String {
            val h = b64.encodeToString("""{"alg":"RS256","kid":"k1","typ":"JWT"}""".toByteArray())
            val p = b64.encodeToString(payload.toByteArray())
            val s = Signature.getInstance("SHA256withRSA").run {
                initSign(par.private)
                update("$h.$p".toByteArray())
                sign()
            }
            return "$h.$p.${b64.encodeToString(s)}"
        }
    }

    private val discovery = """{"issuer":"https://auth.openai.com","authorization_endpoint":"https://auth.openai.com/oauth/authorize",
"token_endpoint":"https://auth.openai.com/oauth/token","jwks_uri":"https://auth.openai.com/.well-known/jwks.json"}"""

    private val ahora = 1_797_000_000_000L
    private val accessFalso = "AT-falso-0123456789"
    private val refreshFalso = "RT-falso-0123456789"

    private fun query(url: String): Map<String, String> = URI(url).rawQuery.split('&').associate {
        val (k, v) = it.split('=', limit = 2)
        URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(v, "UTF-8")
    }

    /** Un plan con discovery, token y JWKS falsos; [azar] fijo para saber el state y el nonce. */
    private inner class Montaje(scope: String = PlanOpenAi.SCOPES) {
        val http = HttpFalso()
        val almacen = AlmacenMemoria()
        val firmador = Firmador()
        var reloj = ahora
        private var n = 0
        val plan = PlanChatGpt(http, almacen, { reloj }, { "azar${++n}" })
        var tokenCuerpo = """{"access_token":"$accessFalso","refresh_token":"$refreshFalso","expires_in":3600,"scope":"$scope",""" +
            """"id_token":"${firmador.token("""{"iss":"https://auth.openai.com","aud":"app_1","exp":${ahora / 1000 + 600},"nonce":"azar2","email":"ana@ejemplo.com"}""")}"}"""

        init {
            http.rutas["auth.openai.com/.well-known/openid-configuration"] = { RespuestaHttp(200, discovery) }
            http.rutas["auth.openai.com/.well-known/jwks.json"] = { RespuestaHttp(200, firmador.jwks) }
            http.rutas["auth.openai.com/oauth/token"] = { RespuestaHttp(200, tokenCuerpo) }
        }

        fun conectar(): String? {
            val inicio = plan.empezar("http://127.0.0.1:5123/auth/callback")
            return plan.terminar(inicio, "code=CODIGO&client_id=app_1&state=azar1")
        }
    }

    // ---------- Inicio de sesión ----------

    @Test fun pkceS256ComoElRfc() {
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", Pkce.reto("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
        val a = Pkce.aleatorio()
        assertEquals(43, a.length)
        assertTrue(a != Pkce.aleatorio())
    }

    @Test fun empezarArmaLaDireccionConPkceStateNonceScopeYResource() {
        val m = Montaje()
        val inicio = m.plan.empezar("http://127.0.0.1:5123/auth/callback")
        assertTrue(inicio.url.startsWith("https://auth.openai.com/oauth/authorize?"))
        val q = query(inicio.url)
        assertEquals("dynamic_agent_client", q["client_id"])
        assertEquals("Titans Keyboard (celular)", q["agent_name_hint"])
        assertEquals("code", q["response_type"])
        assertEquals("http://127.0.0.1:5123/auth/callback", q["redirect_uri"])
        assertEquals("openid profile email offline_access resource.invoke chatgpt.tokens.use.direct", q["scope"])
        assertEquals("https://api.openai.com/v1", q["resource"])
        assertEquals("azar1", q["state"])
        assertEquals("azar2", q["nonce"])
        assertEquals("S256", q["code_challenge_method"])
        assertEquals(Pkce.reto("azar3"), q["code_challenge"])
        assertTrue(q["ext_agent_host_id"]!!.startsWith("urn:uuid:"))
        assertFalse(inicio.url.contains("azar3")) // el verificador nunca va en la dirección
        assertEquals("Inicio", inicio.toString())
    }

    @Test fun regresoValidoGuardaLosTokensYElCorreo() {
        val m = Montaje()
        assertFalse(m.plan.conectado())
        assertEquals("ana@ejemplo.com", m.conectar())
        assertTrue(m.plan.conectado())
        assertEquals("ana@ejemplo.com", m.plan.correo())
        val pedidoToken = m.http.llamadas.single { it.url.endsWith("/oauth/token") }
        val datos = FlujoPlan.leerQuery(pedidoToken.cuerpo)
        assertEquals("authorization_code", datos["grant_type"])
        assertEquals("CODIGO", datos["code"])
        assertEquals("azar3", datos["code_verifier"])
        assertEquals("app_1", datos["client_id"])
        assertEquals(accessFalso, m.plan.token())
    }

    @Test fun regresosInvalidosNoConectan() {
        for (regreso in listOf(
            "code=CODIGO&client_id=app_1&state=otro", // state distinto
            "error=access_denied&state=azar1", // ChatGPT dijo que no
            "client_id=app_1&state=azar1", // sin code
            "code=CODIGO&state=azar1", // sin client_id
            null,
        )) {
            val m = Montaje()
            val inicio = m.plan.empezar("http://127.0.0.1:5123/auth/callback")
            try {
                m.plan.terminar(inicio, regreso)
                fail("debía fallar: $regreso")
            } catch (_: PlanError) {
            }
            assertFalse(m.plan.conectado())
            assertTrue(m.http.llamadas.none { it.url.endsWith("/oauth/token") })
        }
        val m = Montaje()
        val inicio = m.plan.empezar("http://127.0.0.1:5123/auth/callback")
        assertFalse(m.plan.esDeEsteInicio(inicio, "code=x&state=otro"))
        assertTrue(m.plan.esDeEsteInicio(inicio, "code=x&state=azar1"))
        assertFalse(FlujoPlan.mismoState(null, "azar1"))
    }

    @Test fun sinElScopeDelPlanNoGuardaTokens() {
        val m = Montaje(scope = "openid profile email offline_access")
        try {
            m.conectar()
            fail("debía pedir el permiso del plan")
        } catch (e: PlanError) {
            assertEquals(PlanError.Tipo.RECONECTAR, e.tipo)
            assertTrue(e.message!!.contains("Plus o Pro"))
        }
        assertFalse(m.plan.conectado())
    }

    @Test fun discoveryDeOtroHostSeRechaza() {
        val m = Montaje()
        m.http.rutas["auth.openai.com/.well-known/openid-configuration"] = {
            RespuestaHttp(200, discovery.replace("https://auth.openai.com/oauth/token", "https://malo.example/oauth/token"))
        }
        try {
            m.plan.empezar("http://127.0.0.1:1/auth/callback")
            fail("debía rechazar")
        } catch (e: PlanError) {
            assertEquals(PlanError.Tipo.NO_VERIFICADO, e.tipo)
        }
        assertTrue(FlujoPlan.hostPermitido("https://api.openai.com/v1/responses"))
        assertTrue(FlujoPlan.hostPermitido("https://auth.openai.com/oauth/token"))
        assertFalse(FlujoPlan.hostPermitido("http://api.openai.com/v1/responses"))
        assertFalse(FlujoPlan.hostPermitido("https://api.openai.com.malo.example/v1"))
        assertFalse(FlujoPlan.hostPermitido("https://user@api.openai.com/v1"))
        assertFalse(FlujoPlan.hostPermitido("https://api.openai.com:8443/v1"))
    }

    @Test fun refrescaUnaSolaVezCuandoVence() {
        val m = Montaje()
        m.conectar()
        m.reloj = ahora + 3_600_000
        m.tokenCuerpo = """{"access_token":"AT-nuevo-0123456789","expires_in":3600}"""
        assertEquals("AT-nuevo-0123456789", m.plan.token())
        assertEquals(1, m.plan.refrescos)
        assertEquals("AT-nuevo-0123456789", m.plan.token())
        assertEquals(1, m.plan.refrescos)
        val refresco = m.http.llamadas.last { it.url.endsWith("/oauth/token") }
        assertEquals("refresh_token", FlujoPlan.leerQuery(refresco.cuerpo)["grant_type"])
        assertEquals(refreshFalso, FlujoPlan.leerQuery(refresco.cuerpo)["refresh_token"]) // sigue el de antes
    }

    @Test fun refrescoRechazadoPideReconectar() {
        val m = Montaje()
        m.conectar()
        m.reloj = ahora + 3_600_000
        m.http.rutas["auth.openai.com/oauth/token"] = { RespuestaHttp(400, """{"error":"invalid_grant"}""") }
        try {
            m.plan.token()
            fail("debía pedir reconectar")
        } catch (e: PlanError) {
            assertEquals(PlanError.Tipo.RECONECTAR, e.tipo)
        }
    }

    @Test fun responderMandaStoreFalseYLeeElStream() {
        val m = Montaje()
        m.conectar()
        m.http.rutas["api.openai.com/v1/responses"] = {
            RespuestaHttp(200, "data: {\"type\":\"response.output_text.delta\",\"delta\":\"Hola\"}\n\n" +
                "data: {\"type\":\"response.output_text.delta\",\"delta\":\", Ana\"}\n\ndata: {\"type\":\"response.completed\"}\n\n")
        }
        val r = m.plan.responder("gpt-6-luna", Mensajes("Instrucciones fijas", "texto del panel"), Corte())
        assertEquals("Hola, Ana", FlujoPlan.leerStream(r.cuerpo))
        val pedido = m.http.llamadas.last()
        assertEquals("https://api.openai.com/v1/responses", pedido.url)
        assertEquals("Bearer $accessFalso", pedido.cabeceras["Authorization"])
        val cuerpo = Json.leer(pedido.cuerpo) as Map<*, *>
        assertEquals(false, cuerpo["store"])
        assertEquals("Instrucciones fijas", cuerpo["instructions"]) // las instrucciones van aparte
        val entrada = (cuerpo["input"] as List<*>).single() as Map<*, *>
        assertEquals("user", entrada["role"])
        assertEquals("texto del panel", entrada["content"])
    }

    // ---------- 1.6.0 · Pensar poco en la charla ----------

    private val charla = Mensajes("s", "u", pensarPoco = true)
    private fun Montaje.respuestas() = http.llamadas.filter { it.url.endsWith("/responses") }.map { Json.leer(it.cuerpo) as Map<*, *> }
    private fun Montaje.contesta(regla: (Map<*, *>) -> RespuestaHttp) {
        conectar()
        http.rutas["api.openai.com/v1/responses"] = { regla(Json.leer(http.llamadas.last().cuerpo) as Map<*, *>) }
    }

    @Test fun soloLaCharlaPideQuePiensePoco() {
        val m = Montaje()
        m.contesta { stream("ok") }
        m.plan.responder("gpt-6-luna", charla, Corte())
        m.plan.buscar("gpt-6-luna", charla, 45_000, Corte())
        m.plan.responder("gpt-6-luna", Mensajes("s", "u"), Corte()) // IA, Traducir, dictado
        m.plan.responder("gpt-4.1", charla, Corte()) // no lo admite
        assertEquals(listOf(mapOf("effort" to "low"), mapOf("effort" to "low"), null, null), m.respuestas().map { it["reasoning"] })
        assertEquals(listOf(false, true, false, false), m.respuestas().map { "tools" in it })
        // Y quién lo pide: la charla y su búsqueda, nadie más.
        val hablar = com.titanskeyboard.keyboard.hablar.PedidoCharla("hola", Idioma.ES, emptyList(), null, null, "")
        assertTrue(Instrucciones.de(PedidoNube("hola", Idioma.ES, traducir = false, charla = hablar)).pensarPoco)
        assertTrue(Instrucciones.paraBuscar(hablar).mensajes.pensarPoco)
        assertFalse(Instrucciones.de(PedidoNube("hola", Idioma.ES, traducir = true)).pensarPoco)
        assertFalse(Instrucciones.de(PedidoNube("hola", Idioma.ES, traducir = false, corregirDictado = true)).pensarPoco)
        assertFalse(Instrucciones.de(PedidoNube("hola", Idioma.ES, traducir = false)).pensarPoco)
    }

    @Test fun siElPlanNoLoAceptaSeRepiteUnaVezYSeRecuerda() {
        for (error in listOf("""{"error":{"param":"reasoning.effort","message":"x"}}""", """{"detail":"Unsupported parameter: reasoning"}""", "")) {
            val m = Montaje()
            m.contesta { if ("reasoning" in it) RespuestaHttp(400, error) else stream("ok") }
            assertEquals(200, m.plan.responder("gpt-6-luna", charla, Corte()).codigo)
            assertEquals(listOf(true, false), m.respuestas().map { "reasoning" in it })
            m.plan.responder("gpt-6-luna", charla, Corte())
            m.plan.buscar("gpt-6-luna", charla, 45_000, Corte())
            assertEquals("ya no lo intenta", 4, m.respuestas().size)
            m.plan.responder("gpt-6-sol", charla, Corte()) // cada modelo por su lado
            assertEquals(6, m.respuestas().size)
        }
    }

    @Test fun otroErrorNoSeRepiteNiSeRecuerda() {
        for (r in listOf(RespuestaHttp(400, """{"error":{"param":"tools","message":"x"}}"""), RespuestaHttp(429, ""), RespuestaHttp(503, ""), RespuestaHttp(401, ""))) {
            val m = Montaje()
            m.contesta { r }
            assertEquals(r.codigo, m.plan.buscar("gpt-6-luna", charla, 45_000, Corte()).codigo)
            assertEquals(1, m.respuestas().size)
            m.plan.buscar("gpt-6-luna", charla, 45_000, Corte())
            assertTrue("reasoning" in m.respuestas().last())
        }
        // Un 400 que no dice por qué y que tampoco pasa sin el campo: no era por eso.
        val m = Montaje()
        m.contesta { RespuestaHttp(400, "") }
        m.plan.responder("gpt-6-luna", charla, Corte())
        m.plan.responder("gpt-6-luna", charla, Corte())
        assertEquals(listOf(true, false, true, false), m.respuestas().map { "reasoning" in it })
        // Que el error repita la palabra (venía en lo que dijo la persona) no lo hace culpable.
        val eco = Montaje()
        eco.contesta { RespuestaHttp(400, """{"error":{"param":"input","message":"… reasoning …"}}""") }
        eco.plan.responder("gpt-6-luna", charla, Corte())
        assertEquals(1, eco.respuestas().size)
        eco.plan.responder("gpt-6-luna", charla, Corte())
        assertTrue("reasoning" in eco.respuestas().last())
    }

    @Test fun elModeloQueEscogioLaPersonaNoSeCambiaSolo() {
        val ajustes = AjustesNube(CajonMemoria())
        assertTrue(ajustes.fijarModelo(ProveedorNube.CHATGPT, "gpt-6-sol"))
        assertEquals("gpt-6-sol", ajustes.modelo(ProveedorNube.CHATGPT))
        // Al conectar solo se escoge uno rápido si sigue el de fábrica.
        val codigo = File("src/main/java/com/titanskeyboard/app/nube/PlanTeclado.kt").readText()
        assertTrue(codigo.indexOf("!= ProveedorNube.CHATGPT.modeloFabrica) return") in 1 until codigo.indexOf("ajustes.fijarModelo("))
    }

    @Test fun desconectarBorraTodo() {
        val m = Montaje()
        m.conectar()
        m.plan.desconectar()
        assertNull(m.almacen.valor)
        assertFalse(m.plan.conectado())
        try {
            m.plan.token()
            fail("sin tokens no hay token")
        } catch (e: PlanError) {
            assertEquals(PlanError.Tipo.RECONECTAR, e.tipo)
        }
    }

    @Test fun losTokensNoSeMuestranYSeGuardanCifrados() {
        val m = Montaje()
        m.conectar()
        val guardado = GuardadoPlan.deJson(m.almacen.valor!!)!!
        assertFalse(guardado.toString().contains(accessFalso))
        assertFalse(guardado.toString().contains(refreshFalso))
        val cajon = CajonMemoria()
        val cifrado = AlmacenPlanCifrado(CifradorFalso(), cajon)
        cifrado.escribir(m.almacen.valor!!)
        assertFalse(cajon.datos.values.any { it.contains(accessFalso) || it.contains(refreshFalso) })
        assertFalse(cajon.datos.values.any { String(Base64.getDecoder().decode(it)).contains(accessFalso) })
        assertEquals(m.almacen.valor, cifrado.leer())
        cifrado.escribir("")
        assertTrue(cajon.datos.isEmpty())
        // El código del plan no escribe registros ni toca el portapapeles.
        for (nombre in listOf("PlanChatGpt.kt", "PlanTeclado.kt")) {
            val codigo = File("src/main/java/com/titanskeyboard/app/nube/$nombre").readText()
            assertFalse(nombre, Regex("""\bLog\.|println|printStackTrace|Toast|primaryClip|onSaveInstanceState""").containsMatchIn(codigo))
        }
        // Las preferencias del plan también quedan fuera de las copias (todas las preferencias lo están).
        val reglas = File("src/main/res/xml/exclusion_privacidad.xml").readText()
        assertTrue("""<exclude domain="sharedpref" path="." />""" in reglas)
    }

    @Test fun ventanaDeCincoHoras() {
        var lista = emptyList<Long>()
        lista = Ventana5h.agregar(lista, ahora)
        lista = Ventana5h.agregar(lista, ahora + 1000)
        assertEquals(2, Ventana5h.contar(lista, ahora + 2000))
        assertEquals(0, Ventana5h.contar(lista, ahora + Ventana5h.MS + 2000))
    }

    // ---------- En la cadena ----------

    private class PlanFalso(var conectado: Boolean = true, var respuesta: () -> RespuestaHttp) : PlanParaCadena {
        var llamadas = 0
        var limites = 0
        var reconectar = 0
        var contestadas = 0
        override fun conectado() = conectado
        override fun responder(modelo: String, mensajes: Mensajes, corte: Corte): RespuestaHttp {
            llamadas++
            return respuesta()
        }
        override fun contesto() { contestadas++ }
        override fun alLimite() { limites++ }
        override fun pideReconectar() { reconectar++ }
    }

    private fun stream(texto: String) = RespuestaHttp(
        200, "data: {\"type\":\"response.output_text.delta\",\"delta\":${Json.texto(texto)}}\n\ndata: {\"type\":\"response.completed\"}\n\n",
    )

    private class RedFalsa(val respuestas: Map<String, () -> RespuestaHttp>) : Transporte {
        val intentos = mutableListOf<PeticionHttp>()
        override fun enviar(peticion: PeticionHttp, plazoMs: Int, corte: Corte): RespuestaHttp {
            intentos += peticion
            return respuestas.entries.first { peticion.url.contains(it.key) }.value()
        }
    }

    private val ollama = ConfigProveedor(ProveedorNube.OLLAMA, "prueba-clave-falsa-0123456789-ABCD", "gpt-oss:20b")
    private val chatgpt = ConfigProveedor(ProveedorNube.CHATGPT, "", "gpt-6-luna")
    private val groq = ConfigProveedor(ProveedorNube.GROQ, "prueba-clave-falsa-0123456789-ABCD", "openai/gpt-oss-20b")
    private val mensajes = Mensajes("sistema", "Hola")

    private fun okChat(t: String) = RespuestaHttp(200, """{"choices":[{"message":{"content":${Json.texto(t)}}}]}""")

    @Test fun chatGptSegundoDetrasDeOtro() {
        val plan = PlanFalso { stream("de ChatGPT") }
        val red = RedFalsa(mapOf("ollama.com" to { RespuestaHttp(500, "") }, "groq.com" to { okChat("de Groq") }))
        val r = CadenaNube(red, plan).pedir(listOf(ollama, chatgpt, groq), mensajes)
        assertEquals(ResultadoCadena.Respondio(ProveedorNube.CHATGPT, "de ChatGPT"), r)
        assertEquals(1, red.intentos.size) // Ollama falló, ChatGPT respondió, Groq ni se llamó
        assertEquals(1, plan.contestadas)
    }

    @Test fun limiteDelPlanPasaAlSiguiente() {
        val plan = PlanFalso { RespuestaHttp(429, """{"error":{"code":"subscription_sharing_usage_limit_exceeded"}}""") }
        val red = RedFalsa(mapOf("groq.com" to { okChat("de Groq") }))
        val r = CadenaNube(red, plan).pedir(listOf(chatgpt, groq), mensajes)
        assertEquals(ResultadoCadena.Respondio(ProveedorNube.GROQ, "de Groq"), r)
        assertEquals(1, plan.limites)
    }

    @Test fun cuatroCientosUnoYCuatroCientosTresPidenReconectarYPasanAlSiguiente() {
        for (codigo in listOf(401, 403)) {
            val plan = PlanFalso { RespuestaHttp(codigo, "") }
            val red = RedFalsa(mapOf("groq.com" to { okChat("de Groq") }))
            val cadena = CadenaNube(red, plan)
            assertEquals(ResultadoCadena.Respondio(ProveedorNube.GROQ, "de Groq"), cadena.pedir(listOf(chatgpt, groq), mensajes))
            assertEquals(1, plan.reconectar)
            assertEquals(Motivo.RECONECTAR, cadena.probar(chatgpt, mensajes))
        }
        // También si el refresco dice que hay que reconectar, y 5xx o sin red pasan al siguiente.
        val casos = mapOf<() -> RespuestaHttp, Motivo>(
            { throw PlanError(PlanError.Tipo.RECONECTAR, PlanOpenAi.RECONECTAR) } to Motivo.RECONECTAR,
            { RespuestaHttp(503, "") } to Motivo.SERVIDOR,
            { throw java.io.IOException("sin red") } to Motivo.RED,
            { throw java.net.SocketTimeoutException("8 s") } to Motivo.TIEMPO,
            { RespuestaHttp(200, "data: {\"type\":\"response.failed\"}\n\n") } to Motivo.VACIA,
        )
        for ((respuesta, motivo) in casos) {
            assertEquals(motivo, CadenaNube(RedFalsa(emptyMap()), PlanFalso(respuesta = respuesta)).probar(chatgpt, mensajes))
        }
    }

    @Test fun sinTokensNoSeConectaJamas() {
        val plan = PlanFalso(conectado = false) { error("no debía llamarse") }
        val red = RedFalsa(mapOf("groq.com" to { okChat("de Groq") }))
        assertEquals(ResultadoCadena.Respondio(ProveedorNube.GROQ, "de Groq"), CadenaNube(red, plan).pedir(listOf(chatgpt, groq), mensajes))
        assertEquals(0, plan.llamadas)
        red.intentos.clear()
        // Y en la app: sin tokens ChatGPT no entra en la lista (no gasta turno) ni enciende Internet.
        val ajustes = AjustesNube(CajonMemoria())
        val claves = AlmacenClaves(CifradorFalso(), CajonMemoria())
        assertTrue(ajustes.listos(claves, planConectado = false).isEmpty())
        assertEquals(listOf(ProveedorNube.CHATGPT), ajustes.listos(claves, planConectado = true).map { it.proveedor })
        val nube = NubeTeclado(ajustes, claves, CadenaNube(red, plan), { it.run() }, { it.run() }, { false })
        assertFalse(nube.encendida())
        var respuesta: RespuestaNube? = null
        nube.pedir(PedidoNube("Hola", Idioma.ES, traducir = true)) { respuesta = it }
        assertEquals(RespuestaNube(null, null), respuesta)
        assertEquals(0, plan.llamadas)
        assertTrue(red.intentos.isEmpty())
        var motivo: Motivo? = null
        nube.probar(ProveedorNube.CHATGPT) { motivo = it }
        assertEquals(Motivo.SIN_CONECTAR, motivo)
        assertEquals(0, plan.llamadas)
    }

    @Test fun conectadoYSegundoEnLaListaDeLaApp() {
        val ajustes = AjustesNube(CajonMemoria())
        val claves = AlmacenClaves(CifradorFalso(), CajonMemoria())
        claves.guardar(ProveedorNube.OLLAMA, "prueba-clave-falsa-0123456789-ABCD")
        ajustes.mover(ProveedorNube.OLLAMA, -10)
        ajustes.mover(ProveedorNube.CHATGPT, -10)
        ajustes.mover(ProveedorNube.CHATGPT, 1)
        assertEquals(listOf(ProveedorNube.OLLAMA, ProveedorNube.CHATGPT), ajustes.orden.take(2))
        val plan = PlanFalso { stream("de ChatGPT") }
        val red = RedFalsa(mapOf("ollama.com" to { RespuestaHttp(429, "") }))
        val nube = NubeTeclado(ajustes, claves, CadenaNube(red, plan), { it.run() }, { it.run() }, { plan.conectado() })
        assertTrue(nube.encendida())
        var respuesta: RespuestaNube? = null
        nube.pedir(PedidoNube("Hola", Idioma.ES, traducir = true)) { respuesta = it }
        assertEquals(RespuestaNube("de ChatGPT", "ChatGPT (tu plan Plus o Pro)"), respuesta)
        assertEquals(1, red.intentos.size)
        // Más de 4.000 caracteres: no sale nada, tampoco a ChatGPT.
        nube.pedir(PedidoNube("a".repeat(4_001), Idioma.ES, traducir = true)) { respuesta = it }
        assertEquals(RespuestaNube(null, null), respuesta)
        assertEquals(1, plan.llamadas)
    }

    @Test fun losTextosDeChatGptSonExactos() {
        val textos = File("src/main/res/values/internet.xml").readText()
        assertTrue("va a OpenAI bajo tu plan" in textos)
        assertTrue("Plus o Pro" in textos)
        assertTrue("límite de tu plan" in textos)
        val manifiesto = File("src/main/AndroidManifest.xml").readText()
        val teclado = File("../keyboard/src/main/AndroidManifest.xml").readText()
        val permisos = Regex("""uses-permission android:name="([^"]+)"""").findAll(manifiesto + teclado).map { it.groupValues[1] }.toSet()
        // Sin permisos nuevos: el servidor local de ChatGPT solo usa INTERNET, que ya estaba.
        // 1.3.0: los únicos nuevos son los del oído vivo de la guía (servicio en primer plano de micrófono y su aviso).
        assertEquals(setOf("android.permission.RECORD_AUDIO", "android.permission.INTERNET", "android.permission.VIBRATE",
            "android.permission.FOREGROUND_SERVICE", "android.permission.FOREGROUND_SERVICE_MICROPHONE", "android.permission.POST_NOTIFICATIONS",
            // 1.4.0: ya lo traía ML Kit; ahora también lo usa la app (red de uso medido) y se declara a la vista.
            "android.permission.ACCESS_NETWORK_STATE"), permisos)
        assertTrue("""android:usesCleartextTraffic="false"""" in manifiesto)
    }

    // ---------- v0.2.6 · arreglos de la revisión ----------

    @Test fun invalidGrantBorraLosTokensYPideReconectar() {
        val m = Montaje()
        m.conectar()
        m.reloj = ahora + 3_600_000
        m.http.rutas["auth.openai.com/oauth/token"] = { RespuestaHttp(400, """{"error":"invalid_grant"}""") }
        try {
            m.plan.token()
            fail("debía pedir reconectar")
        } catch (e: PlanError) {
            assertEquals(PlanError.Tipo.RECONECTAR, e.tipo)
        }
        assertFalse(m.plan.conectado())
        val g = GuardadoPlan.deJson(m.almacen.valor!!)!!
        assertNull(g.access)
        assertNull(g.refresh)
        assertEquals("app_1", g.clientId) // el registro se queda para volver a conectar fácil
        val textos = File("src/main/res/values/internet.xml").readText()
        assertTrue("Vuelve a conectar ChatGPT" in textos)
    }

    @Test fun desconectarNoEsperaLaRedYUnRefrescoEnCursoNoReescribe() {
        val m = Montaje()
        m.conectar()
        m.reloj = ahora + 3_600_000
        val dentro = java.util.concurrent.CountDownLatch(1)
        val sigue = java.util.concurrent.CountDownLatch(1)
        m.http.rutas["auth.openai.com/oauth/token"] = {
            dentro.countDown()
            sigue.await(5, java.util.concurrent.TimeUnit.SECONDS)
            RespuestaHttp(200, """{"access_token":"AT-tarde-0123456789","expires_in":3600}""")
        }
        var error: Throwable? = null
        val hilo = Thread { try { m.plan.token() } catch (e: Throwable) { error = e } }
        hilo.start()
        assertTrue(dentro.await(5, java.util.concurrent.TimeUnit.SECONDS))
        // El refresco tiene el candado de la red; desconectar no lo espera.
        val antes = System.nanoTime()
        m.plan.desconectar()
        assertTrue((System.nanoTime() - antes) < 2_000_000_000L)
        assertNull(m.almacen.valor)
        assertFalse(m.plan.conectado())
        sigue.countDown()
        hilo.join(5_000)
        assertTrue(error is PlanError)
        assertNull(m.almacen.valor) // el refresco que llegó tarde no volvió a escribir tokens
    }

    @Test fun cancelarAntesDeGuardarNoGuardaTokens() {
        val m = Montaje()
        val inicio = m.plan.empezar("http://127.0.0.1:5123/auth/callback")
        try {
            m.plan.terminar(inicio, "code=CODIGO&client_id=app_1&state=azar1", seguir = { false })
            fail("debía cancelarse")
        } catch (e: PlanError) {
            assertEquals(PlanError.Tipo.CANCELADO, e.tipo)
        }
        assertFalse(m.plan.conectado())
        val pantalla = File("src/main/java/com/titanskeyboard/app/nube/PlanTeclado.kt").readText()
        // La marca de «cancelado» se revisa antes de abrir el navegador y antes de guardar tokens, y el
        // servidor se cierra aunque aún se esté registrando.
        val espera = pantalla.substringAfter("private fun esperarInicio")
        assertTrue(espera.indexOf("revisarCancelado()") in 0 until espera.indexOf("abrirNavegador(actividad"))
        assertTrue("seguir = { !cancelado.get() }" in espera)
        assertTrue(espera.substringBefore("val regreso").contains("if (cancelado.get())"))
    }

    @Test fun conectadoSeRecuerdaEnMemoria() {
        var lecturas = 0
        val almacen = object : AlmacenPlan {
            var valor: String? = null
            override fun leer(): String? { lecturas++; return valor }
            override fun escribir(valor: String) { this.valor = valor.ifBlank { null } }
        }
        val plan = PlanChatGpt(HttpFalso(), almacen)
        assertFalse(plan.conectado())
        val n = lecturas
        repeat(50) { plan.conectado() }
        assertEquals(n, lecturas) // no se vuelve a leer (ni a descifrar) en cada pregunta
        plan.desconectar()
        assertFalse(plan.conectado())
    }

    @Test fun textosHonestosDeChatGpt() {
        val textos = File("src/main/res/values/internet.xml").readText()
        assertTrue("Experimental: puede que OpenAI no acepte la conexión desde el teléfono" in textos)
        assertTrue("hasta 45 segundos" in textos)
        assertTrue("De fábrica, de las gratis Gemini es la última" in textos)
        assertTrue("Internet para IA y Traducir" in textos)
        assertFalse("Por eso Gemini va al final" in textos)
        val ajustes = File("src/main/res/values/strings.xml").readText()
        assertTrue("ChatGPT conectado" in ajustes.substringAfter("tka_inicio_info").substringBefore("</string>"))
    }
}
