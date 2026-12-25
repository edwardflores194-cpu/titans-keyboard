package com.titanskeyboard.app.nube

import com.titanskeyboard.keyboard.Interfaz

import java.io.IOException
import java.math.BigInteger
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.RSAPublicKeySpec
import java.util.Base64
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * v0.2.6 · Parte C: «ChatGPT (tu plan Plus o Pro)» con el inicio de sesión oficial «Sign in with ChatGPT»
 * (OAuth 2 + OIDC con PKCE).
 *
 * Lógica pura (sin Android) del inicio de sesión; la APK del teclado no tiene kotlinx-serialization: usa
 * el [Json] propio. El nombre de la app que ve OpenAI es «Titans Keyboard (celular)» y los tokens son
 * solo de esta app.
 * Los tokens nunca salen en mensajes, errores, `toString` ni registros.
 */
object PlanOpenAi {
    const val ISSUER = "https://auth.openai.com"
    const val RESOURCE = "https://api.openai.com/v1"
    const val SCOPES = "openid profile email offline_access resource.invoke chatgpt.tokens.use.direct"
    const val PLAN_SCOPE = "chatgpt.tokens.use.direct"
    const val CALLBACK_PATH = "/auth/callback"
    const val CLIENTE_REGISTRO = "dynamic_agent_client"
    const val NOMBRE_APP = "Titans Keyboard (celular)"
    const val ESPERA_MS = 5 * 60 * 1000L

    /** Hosts permitidos: solo el inicio de sesión y las respuestas de OpenAI. */
    val HOSTS = setOf("auth.openai.com", "api.openai.com")

    val RECONECTAR get() = Interfaz.t("ChatGPT pide que vuelvas a conectar tu cuenta (Ajustes → Internet y claves).", "ChatGPT asks you to reconnect your account (Settings → Internet and keys).")
    val NO_VERIFICADO get() = Interfaz.t("No se pudo verificar el inicio de sesión de ChatGPT.", "Couldn’t verify the ChatGPT sign-in.")
    val SIN_PERMISO_PLAN get() = Interfaz.t(
        "ChatGPT no dio permiso para usar tu plan. Vuelve a conectar y acepta «usar mi plan de ChatGPT». Recuerda que hace falta Plus o Pro.",
        "ChatGPT didn’t allow using your plan. Reconnect and accept “use my ChatGPT plan”. Remember you need Plus or Pro.",
    )
    val INCOMPLETA get() = Interfaz.t("ChatGPT devolvió una conexión incompleta. Intenta conectar otra vez.", "ChatGPT returned an incomplete connection. Try connecting again.")
    val LIMITE get() = Interfaz.t("Tu plan de ChatGPT llegó a su límite por ahora; contesta el siguiente de tu lista.", "Your ChatGPT plan hit its limit for now; the next one on your list will answer.")
}

/** Un problema del plan. [tipo] decide qué hace la cadena; el mensaje es para la pantalla (sin tokens). */
class PlanError(val tipo: Tipo, mensaje: String) : Exception(mensaje) {
    enum class Tipo { RECONECTAR, OCUPADO, LIMITE, RED, NO_VERIFICADO, CANCELADO }
}

/** Lo que se guarda cifrado en el teléfono (Android Keystore). */
data class GuardadoPlan(
    val hostId: String = "",
    val clientId: String? = null,
    val access: String? = null,
    val refresh: String? = null,
    val expiresAt: Long = 0,
    val email: String? = null,
) {
    override fun toString(): String = "GuardadoPlan(conectado=${access != null})"

    fun aJson(): String = buildString {
        append("{\"hostId\":").append(Json.texto(hostId))
        clientId?.let { append(",\"clientId\":").append(Json.texto(it)) }
        access?.let { append(",\"access\":").append(Json.texto(it)) }
        refresh?.let { append(",\"refresh\":").append(Json.texto(it)) }
        append(",\"expiresAt\":").append(expiresAt)
        email?.let { append(",\"email\":").append(Json.texto(it)) }
        append("}")
    }

    companion object {
        fun deJson(texto: String): GuardadoPlan? {
            val o = try { Json.leer(texto) as? Map<*, *> } catch (_: RuntimeException) { null } ?: return null
            return GuardadoPlan(
                hostId = o["hostId"] as? String ?: "",
                clientId = o["clientId"] as? String,
                access = o["access"] as? String,
                refresh = o["refresh"] as? String,
                expiresAt = (o["expiresAt"] as? Double)?.toLong() ?: 0,
                email = o["email"] as? String,
            )
        }
    }
}

/** Donde vive lo guardado (en la app: cifrado con el Android Keystore, ver [AlmacenPlanCifrado]). */
interface AlmacenPlan {
    fun leer(): String?
    fun escribir(valor: String)
}

/** GET y POST por HTTPS al plan. Lanza IOException sin red, plazo vencido o corte. */
interface HttpPlan {
    fun get(url: String, cabeceras: Map<String, String>, corte: Corte): RespuestaHttp
    fun post(url: String, cabeceras: Map<String, String>, cuerpo: String, corte: Corte): RespuestaHttp

    /** 1.5.0 · Con búsqueda: puede pasar un rato sin mandar nada y pesa más. [plazoMs] es para todo. */
    fun postLargo(url: String, cabeceras: Map<String, String>, cuerpo: String, plazoMs: Int, corte: Corte): RespuestaHttp =
        post(url, cabeceras, cuerpo, corte)
}

class Discovery(val authorization: String, val token: String, val jwks: String)

/** Lo que hace falta para terminar el inicio de sesión. Nunca se guarda ni sale en registros. */
class Inicio(
    val url: String,
    val redirectUri: String,
    internal val state: String,
    internal val nonce: String,
    internal val verifier: String,
    internal val discovery: Discovery,
) {
    override fun toString(): String = "Inicio"
}

class ModeloPlan(val slug: String, val nombre: String)

object Pkce {
    private val b64 = Base64.getUrlEncoder().withoutPadding()

    fun aleatorio(rnd: SecureRandom = SecureRandom()): String = ByteArray(32).also { rnd.nextBytes(it) }.let { b64.encodeToString(it) }

    fun reto(verifier: String): String =
        b64.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
}

object FlujoPlan {
    private fun texto(o: Map<*, *>, k: String) = o[k] as? String

    /** HTTPS, sin usuario, puerto 443 y host exacto. */
    fun mismoOrigen(url: String?, host: String = "auth.openai.com"): Boolean {
        if (url == null) return false
        val u = try { URI(url) } catch (_: Exception) { return false }
        return "https".equals(u.scheme, true) && u.rawUserInfo == null &&
            (u.port == -1 || u.port == 443) && u.host?.lowercase() == host
    }

    /** Solo auth.openai.com o api.openai.com por HTTPS (lo usa el transporte del plan). */
    fun hostPermitido(url: String): Boolean = PlanOpenAi.HOSTS.any { mismoOrigen(url, it) }

    fun leerDiscovery(code: Int, body: String): Discovery {
        if (code !in 200..299) throw PlanError(PlanError.Tipo.NO_VERIFICADO, PlanOpenAi.NO_VERIFICADO)
        val o = try { Json.leer(body) as? Map<*, *> } catch (_: RuntimeException) { null }
            ?: throw PlanError(PlanError.Tipo.NO_VERIFICADO, PlanOpenAi.NO_VERIFICADO)
        if (texto(o, "issuer") != PlanOpenAi.ISSUER) throw PlanError(PlanError.Tipo.NO_VERIFICADO, PlanOpenAi.NO_VERIFICADO)
        val a = texto(o, "authorization_endpoint")
        val t = texto(o, "token_endpoint")
        val j = texto(o, "jwks_uri")
        if (!mismoOrigen(a) || !mismoOrigen(t) || !mismoOrigen(j)) throw PlanError(PlanError.Tipo.NO_VERIFICADO, PlanOpenAi.NO_VERIFICADO)
        return Discovery(a!!, t!!, j!!)
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    fun formulario(datos: Map<String, String>) = datos.entries.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }

    /** La dirección del inicio de sesión (PKCE S256, state y nonce al azar). */
    fun urlAutorizacion(
        d: Discovery,
        guardado: GuardadoPlan,
        redirectUri: String,
        state: String,
        nonce: String,
        verifier: String,
        appName: String = PlanOpenAi.NOMBRE_APP,
    ): String {
        val q = linkedMapOf(
            "client_id" to (guardado.clientId ?: PlanOpenAi.CLIENTE_REGISTRO),
            "response_type" to "code",
            "redirect_uri" to redirectUri,
            "scope" to PlanOpenAi.SCOPES,
            "resource" to PlanOpenAi.RESOURCE,
            "state" to state,
            "nonce" to nonce,
            "code_challenge_method" to "S256",
            "code_challenge" to Pkce.reto(verifier),
            "ext_agent_host_id" to guardado.hostId,
        )
        if (guardado.clientId == null) q["agent_name_hint"] = appName
        guardado.email?.let { q["login_hint"] = it }
        val sep = if ('?' in d.authorization) "&" else "?"
        return d.authorization + sep + formulario(q)
    }

    fun leerQuery(query: String?): Map<String, String> =
        query.orEmpty().split('&').filter { it.isNotEmpty() }.associate { par ->
            val i = par.indexOf('=')
            val k = if (i < 0) par else par.substring(0, i)
            val v = if (i < 0) "" else par.substring(i + 1)
            URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(v, "UTF-8")
        }

    /** Compara en tiempo constante. */
    fun mismoState(recibido: String?, esperado: String): Boolean =
        MessageDigest.isEqual((recibido ?: "").toByteArray(Charsets.UTF_8), esperado.toByteArray(Charsets.UTF_8))

    /** Revisa lo que trajo el navegador a /auth/callback. Devuelve (code, client_id). */
    fun revisarRegreso(query: String?, state: String): Pair<String, String> {
        val q = try { leerQuery(query) } catch (_: Exception) { emptyMap() }
        if (!mismoState(q["state"], state)) throw PlanError(PlanError.Tipo.NO_VERIFICADO, Interfaz.t("La respuesta del navegador no coincide. Intenta conectar otra vez.", "The browser’s response doesn’t match. Try connecting again."))
        if (q["error"] != null) throw PlanError(PlanError.Tipo.CANCELADO, Interfaz.t("ChatGPT no completó la conexión.", "ChatGPT didn’t complete the connection."))
        val code = q["code"]
        val clientId = q["client_id"]
        if (code.isNullOrBlank() || clientId.isNullOrBlank()) throw PlanError(PlanError.Tipo.NO_VERIFICADO, Interfaz.t("Faltan datos en la respuesta de ChatGPT.", "ChatGPT’s response is missing data."))
        return code to clientId
    }

    /** Guarda los tokens: exige el scope del plan, access, refresh y expires_in. */
    fun conservar(g: GuardadoPlan, body: String, ahora: Long, esRefresco: Boolean = false): GuardadoPlan {
        val o = try { Json.leer(body) as? Map<*, *> } catch (_: RuntimeException) { null }
            ?: throw PlanError(PlanError.Tipo.RED, PlanOpenAi.INCOMPLETA)
        val scope = texto(o, "scope") ?: if (esRefresco) PlanOpenAi.PLAN_SCOPE else ""
        if (PlanOpenAi.PLAN_SCOPE !in scope.split(Regex("\\s+"))) throw PlanError(PlanError.Tipo.RECONECTAR, PlanOpenAi.SIN_PERMISO_PLAN)
        val access = texto(o, "access_token")
        val refresh = texto(o, "refresh_token") ?: if (esRefresco) g.refresh else null
        val vence = (o["expires_in"] as? Double) ?: 0.0
        if (access.isNullOrBlank() || refresh.isNullOrBlank() || vence <= 0) throw PlanError(PlanError.Tipo.RED, PlanOpenAi.INCOMPLETA)
        return g.copy(access = access, refresh = refresh, expiresAt = ahora + (vence * 1000).toLong())
    }

    /** Qué hacer con un error HTTP del plan. */
    fun error(code: Int, body: String): PlanError = when {
        code == 401 || code == 403 -> PlanError(PlanError.Tipo.RECONECTAR, PlanOpenAi.RECONECTAR)
        code == 400 && "invalid_grant" in body -> PlanError(PlanError.Tipo.RECONECTAR, PlanOpenAi.RECONECTAR)
        esLimite(code, body) -> PlanError(PlanError.Tipo.LIMITE, PlanOpenAi.LIMITE)
        code == 429 || code >= 500 -> PlanError(PlanError.Tipo.OCUPADO, Interfaz.t("ChatGPT está ocupado ($code).", "ChatGPT is busy ($code)."))
        else -> PlanError(PlanError.Tipo.RED, Interfaz.t("ChatGPT no contestó bien ($code).", "ChatGPT didn’t answer properly ($code)."))
    }

    /** OpenAI avisa que se acabó el límite del plan (`…usage_limit_exceeded`). */
    fun esLimite(code: Int, body: String): Boolean = code == 429 && "usage_limit_exceeded" in body

    /**
     * El cuerpo para /v1/responses: las instrucciones fijas en `instructions` (el mensaje de sistema) y el
     * texto del panel aparte, como mensaje del usuario. `store:false` (OpenAI no lo guarda) y stream.
     * 1.5.0 · [buscar]: con la búsqueda web, que el plan admite según el modelo y la cuenta. El plan no acepta `max_tool_calls`
     * (developers.openai.com/siwc, preview limitations, 22 dic. 2026): el tope de búsquedas va solo en las instrucciones.
     * 1.6.0 · [poco]: `reasoning` en «low» (sin decirlo, gpt-6-luna piensa «medium»). Los límites publicados del plan no dicen si
     * lo admite: ver [PlanChatGpt.enviar].
     */
    fun cuerpoRespuesta(modelo: String, mensajes: Mensajes, buscar: Boolean = false, poco: Boolean = false): String = buildString {
        append("{\"model\":").append(Json.texto(modelo))
        append(",\"instructions\":").append(Json.texto(mensajes.sistema))
        append(",\"input\":[{\"role\":\"user\",\"content\":").append(Json.texto(mensajes.usuario)).append("}]")
        if (buscar) append(",\"tools\":[").append(FormatoOpenAi.HERRAMIENTA).append("]")
        if (poco) append(FormatoOpenAi.POCO)
        append(",\"store\":false,\"stream\":true}")
    }

    /**
     * 1.6.0 · ¿Este 400 puede ser por `reasoning`? Verdadero: señala ese campo. Falso: señala otro. null: no dice cuál (que la
     * palabra salga en el mensaje no basta: el error puede repetir lo que se envió). El cuerpo solo se mira aquí.
     */
    fun rechazaPensar(codigo: Int, cuerpo: String): Boolean? {
        if (codigo != 400) return false
        val error = try { (Json.leer(cuerpo) as? Map<*, *>)?.get("error") as? Map<*, *> } catch (_: RuntimeException) { null }
        return (error?.get("param") as? String)?.startsWith("reasoning")
    }

    /** Junta los `response.output_text.delta` del stream SSE hasta `response.completed`. */
    fun leerStream(raw: String): String {
        val texto = StringBuilder()
        for (bloque in raw.split(Regex("\\r?\\n\\r?\\n"))) {
            val data = bloque.split(Regex("\\r?\\n")).filter { it.startsWith("data:") }.joinToString("") { it.substring(5).trim() }
            if (data.isEmpty() || data == "[DONE]") continue
            val ev = try { Json.leer(data) as? Map<*, *> } catch (_: RuntimeException) { null } ?: continue
            when (ev["type"] as? String) {
                "response.output_text.delta" -> (ev["delta"] as? String)?.let { texto.append(it) }
                "response.failed", "error" -> throw PlanError(PlanError.Tipo.OCUPADO, Interfaz.t("ChatGPT no pudo terminar la respuesta.", "ChatGPT couldn’t finish the reply."))
                "response.completed" -> return texto.toString()
            }
        }
        throw PlanError(PlanError.Tipo.RED, Interfaz.t("La respuesta de ChatGPT se cortó antes de terminar.", "ChatGPT’s reply was cut off before it finished."))
    }

    /** La lista de /v1/models (forma del plan: `models` con `visibility: list`; o la normal, `data`). */
    fun leerModelos(body: String): List<ModeloPlan> {
        val o = try { Json.leer(body) as? Map<*, *> } catch (_: RuntimeException) { null } ?: return emptyList()
        (o["models"] as? List<*>)?.let { arr ->
            return arr.mapNotNull { it as? Map<*, *> }
                .filter { it["visibility"] == "list" }
                .mapNotNull { m ->
                    val slug = m["slug"] as? String ?: return@mapNotNull null
                    ModeloPlan(slug, m["display_name"] as? String ?: slug)
                }
        }
        return (o["data"] as? List<*>).orEmpty().mapNotNull { (it as? Map<*, *>)?.get("id") as? String }.map { ModeloPlan(it, it) }
    }

    /** El modelo rápido de la lista (para el teclado): uno «mini/nano/luna/fast/instant» si hay; si no, el primero. */
    fun modeloRapido(lista: List<ModeloPlan>): String? {
        if (lista.isEmpty()) return null
        return lista.firstOrNull { m -> listOf("mini", "nano", "luna", "fast", "instant").any { it in m.slug.lowercase() } }?.slug
            ?: lista.first().slug
    }
}

/** Revisa el ID token: firma RS256 con el JWKS, issuer, audience, vencimiento y nonce. Devuelve el correo. */
object IdToken {
    private val dec = Base64.getUrlDecoder()

    private fun malo(): Nothing = throw PlanError(PlanError.Tipo.NO_VERIFICADO, Interfaz.t("ChatGPT no confirmó quién eres. Intenta otra vez.", "ChatGPT didn’t confirm who you are. Try again."))

    private fun objeto(b64: String): Map<*, *> =
        try { Json.leer(String(dec.decode(b64), Charsets.UTF_8)) as? Map<*, *> } catch (_: Exception) { null } ?: malo()

    fun verificar(token: String, jwks: String, clientId: String, nonce: String, ahoraSeg: Long): String? {
        val partes = token.split('.')
        if (partes.size != 3) malo()
        val (h, p, f) = partes
        val cab = objeto(h)
        // Solo RS256 (nunca «none» ni HS256 con una llave pública).
        if (cab["alg"] != "RS256") malo()
        val kid = cab["kid"] as? String
        val llaves = try {
            ((Json.leer(jwks) as? Map<*, *>)?.get("keys") as? List<*>).orEmpty().mapNotNull { it as? Map<*, *> }.filter { it["kty"] == "RSA" }
        } catch (_: Exception) { malo() }
        val llave = (if (kid != null) llaves.firstOrNull { it["kid"] == kid } else llaves.singleOrNull()) ?: malo()
        val publica = try {
            val n = BigInteger(1, dec.decode(llave["n"] as String))
            val e = BigInteger(1, dec.decode(llave["e"] as String))
            KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(n, e))
        } catch (_: Exception) { malo() }
        val ok = try {
            Signature.getInstance("SHA256withRSA").run {
                initVerify(publica)
                update("$h.$p".toByteArray(Charsets.US_ASCII))
                verify(dec.decode(f))
            }
        } catch (_: Exception) { false }
        if (!ok) malo()
        val datos = objeto(p)
        if (datos["iss"] != PlanOpenAi.ISSUER) malo()
        val audOk = when (val aud = datos["aud"]) {
            is String -> aud == clientId
            is List<*> -> aud.any { it == clientId }
            else -> false
        }
        if (!audOk) malo()
        val exp = (datos["exp"] as? Double)?.toLong() ?: malo()
        if (exp + 60 < ahoraSeg) malo()
        if (!FlujoPlan.mismoState(datos["nonce"] as? String, nonce)) malo()
        return datos["email"] as? String
    }
}

/** El contador propio: respuestas del plan en las últimas 5 horas (OpenAI no deja leer el porcentaje). */
object Ventana5h {
    const val MS = 5 * 60 * 60 * 1000L

    fun agregar(lista: List<Long>, ahora: Long): List<Long> = (lista.filter { ahora - it < MS } + ahora).takeLast(500)

    fun contar(lista: List<Long>, ahora: Long): Int = lista.count { ahora - it in 0 until MS }
}

/**
 * El plan conectado: inicio de sesión en dos pasos ([empezar] y [terminar], el navegador va en medio),
 * tokens con un solo refresco a la vez, respuestas y lista de modelos.
 */
class PlanChatGpt(
    private val http: HttpPlan,
    private val almacen: AlmacenPlan,
    private val reloj: () -> Long = System::currentTimeMillis,
    private val azar: () -> String = { Pkce.aleatorio() },
) {
    @Volatile private var discoveryCache: Discovery? = null
    private val candado = ReentrantLock()
    private val guardar = Any()

    /**
     * v0.2.6 · Sube con cada «Desconectar»: un refresco o un inicio de sesión que ya estaba en la red no
     * puede volver a escribir tokens después de desconectar.
     */
    private var generacion = 0L

    /** v0.2.6 · «Conectado» en memoria, para no descifrar con el Keystore en cada pregunta del teclado. */
    @Volatile private var conectadoCache: Boolean? = null

    /** Cuántas veces se refrescó el token (para las pruebas). */
    @Volatile var refrescos = 0
        private set

    private fun cargar(): GuardadoPlan = synchronized(guardar) {
        val g = almacen.leer()?.let { GuardadoPlan.deJson(it) } ?: GuardadoPlan()
        if (g.hostId.isNotBlank()) return g
        val nuevo = g.copy(hostId = "urn:uuid:${java.util.UUID.randomUUID()}")
        escribir(nuevo)
        nuevo
    }

    private fun leerSinCrear(): GuardadoPlan = synchronized(guardar) {
        almacen.leer()?.let { GuardadoPlan.deJson(it) } ?: GuardadoPlan()
    }

    private fun escribir(g: GuardadoPlan) = synchronized(guardar) {
        almacen.escribir(g.aJson())
        conectadoCache = g.access != null && g.refresh != null && g.clientId != null
    }

    /** Escribe solo si nadie desconectó desde [desde]; si no, avisa que hay que volver a conectar. */
    private fun escribirSiSigue(g: GuardadoPlan, desde: Long) = synchronized(guardar) {
        if (generacion != desde) throw PlanError(PlanError.Tipo.CANCELADO, Interfaz.t("Se desconectó ChatGPT mientras tanto.", "ChatGPT was disconnected in the meantime."))
        escribir(g)
    }

    private fun generacionActual(): Long = synchronized(guardar) { generacion }

    private fun discovery(corte: Corte): Discovery {
        discoveryCache?.let { return it }
        val r = http.get("${PlanOpenAi.ISSUER}/.well-known/openid-configuration", mapOf("Accept" to "application/json"), corte)
        return FlujoPlan.leerDiscovery(r.codigo, r.cuerpo).also { discoveryCache = it }
    }

    private fun pedirToken(datos: Map<String, String>, corte: Corte): String {
        val d = discovery(corte)
        val r = http.post(
            d.token,
            mapOf("Content-Type" to "application/x-www-form-urlencoded", "Accept" to "application/json"),
            FlujoPlan.formulario(datos),
            corte,
        )
        if (r.codigo !in 200..299) throw FlujoPlan.error(r.codigo, r.cuerpo)
        return r.cuerpo
    }

    /** Paso 1: arma la dirección del inicio de sesión para [redirectUri] (el servidor de un solo uso). */
    fun empezar(redirectUri: String, corte: Corte = Corte()): Inicio {
        val g = cargar()
        val d = discovery(corte)
        val state = azar()
        val nonce = azar()
        val verifier = azar()
        return Inicio(FlujoPlan.urlAutorizacion(d, g, redirectUri, state, nonce, verifier), redirectUri, state, nonce, verifier, d)
    }

    /** ¿El regreso trae el state de este inicio? (si no, el servidor contesta 404 y sigue esperando). */
    fun esDeEsteInicio(inicio: Inicio, query: String?): Boolean {
        val q = try { FlujoPlan.leerQuery(query) } catch (_: Exception) { emptyMap() }
        return FlujoPlan.mismoState(q["state"], inicio.state)
    }

    /** Paso 2: cambia el código por tokens y revisa el ID token. Devuelve el correo. */
    fun terminar(inicio: Inicio, query: String?, corte: Corte = Corte(), seguir: () -> Boolean = { true }): String? = candado.withLock {
        val (code, clientId) = FlujoPlan.revisarRegreso(query, inicio.state)
        val desde = generacionActual()
        var g = cargar().copy(clientId = clientId)
        escribir(g)
        val body = pedirToken(
            mapOf(
                "grant_type" to "authorization_code",
                "client_id" to clientId,
                "code" to code,
                "code_verifier" to inicio.verifier,
                "redirect_uri" to inicio.redirectUri,
                "resource" to PlanOpenAi.RESOURCE,
            ),
            corte,
        )
        val idToken = try { (Json.leer(body) as? Map<*, *>)?.get("id_token") as? String } catch (_: RuntimeException) { null }
            ?: throw PlanError(PlanError.Tipo.NO_VERIFICADO, Interfaz.t("ChatGPT no confirmó quién eres. Intenta otra vez.", "ChatGPT didn’t confirm who you are. Try again."))
        val jwks = http.get(inicio.discovery.jwks, mapOf("Accept" to "application/json"), corte)
        if (jwks.codigo !in 200..299) throw PlanError(PlanError.Tipo.NO_VERIFICADO, PlanOpenAi.NO_VERIFICADO)
        val email = IdToken.verificar(idToken, jwks.cuerpo, clientId, inicio.nonce, reloj() / 1000)
        g = FlujoPlan.conservar(g, body, reloj()).copy(email = email)
        // v0.2.6: si cancelaste mientras tanto, los tokens no se guardan.
        if (!seguir() || corte.activo) throw PlanError(PlanError.Tipo.CANCELADO, Interfaz.t("Cancelaste la conexión con ChatGPT.", "You canceled the ChatGPT connection."))
        escribirSiSigue(g, desde)
        email
    }

    /** El access token al día. Un solo refresco a la vez. */
    fun token(corte: Corte = Corte()): String {
        leerSinCrear().let { g ->
            if (g.access == null || g.refresh == null || g.clientId == null) throw PlanError(PlanError.Tipo.RECONECTAR, PlanOpenAi.RECONECTAR)
            if (g.expiresAt - 60_000 > reloj()) return g.access
        }
        candado.withLock {
            val g = leerSinCrear()
            if (g.access == null || g.refresh == null || g.clientId == null) throw PlanError(PlanError.Tipo.RECONECTAR, PlanOpenAi.RECONECTAR)
            if (g.expiresAt - 60_000 > reloj()) return g.access
            refrescos++
            val desde = generacionActual()
            val body = try {
                pedirToken(
                    mapOf("grant_type" to "refresh_token", "client_id" to g.clientId, "refresh_token" to g.refresh, "resource" to PlanOpenAi.RESOURCE),
                    corte,
                )
            } catch (e: PlanError) {
                // v0.2.6: invalid_grant (o 401/403): los tokens ya no sirven, se borran y hay que volver a conectar.
                if (e.tipo == PlanError.Tipo.RECONECTAR) olvidarTokens(desde)
                throw e
            }
            val actual = leerSinCrear()
            if (actual.refresh == null) throw PlanError(PlanError.Tipo.RECONECTAR, PlanOpenAi.RECONECTAR)
            val nuevo = FlujoPlan.conservar(actual, body, reloj(), esRefresco = true)
            escribirSiSigue(nuevo, desde)
            return nuevo.access!!
        }
    }

    /** Hay tokens guardados (sin tokens el proveedor se salta y no se conecta jamás). */
    fun conectado(): Boolean = conectadoCache
        ?: leerSinCrear().let { it.access != null && it.refresh != null && it.clientId != null }.also { conectadoCache = it }

    fun correo(): String? = leerSinCrear().email

    /** Llama a /v1/responses (stream). Lanza [PlanError] si hay que volver a conectar, o IOException sin red. */
    fun responder(modelo: String, mensajes: Mensajes, corte: Corte): RespuestaHttp =
        enviar(modelo, mensajes, buscar = false) { cuerpo -> http.post("${PlanOpenAi.RESOURCE}/responses", cabeceras(token(corte)), cuerpo, corte) }

    /** 1.5.0 · Lo mismo con la búsqueda web. */
    fun buscar(modelo: String, mensajes: Mensajes, plazoMs: Int, corte: Corte): RespuestaHttp {
        val inicio = System.nanoTime()
        return enviar(modelo, mensajes, buscar = true) { cuerpo ->
            val queda = plazoMs - ((System.nanoTime() - inicio) / 1_000_000).toInt() // el plazo es para los dos intentos juntos
            http.postLargo("${PlanOpenAi.RESOURCE}/responses", cabeceras(token(corte)), cuerpo, queda.coerceAtLeast(1_000), corte)
        }
    }

    /** 1.6.0 · Modelos a los que el plan no les aceptó `reasoning`. Dura lo que la app abierta: si OpenAI lo admite después, se usa. */
    private val sinPensar: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** 1.6.0 · Si el plan rechaza el pedido por `reasoning`, se repite una sola vez sin él y ese modelo ya no lo vuelve a llevar. */
    private fun enviar(modelo: String, mensajes: Mensajes, buscar: Boolean, mandar: (cuerpo: String) -> RespuestaHttp): RespuestaHttp {
        val poco = mensajes.pensarPoco && modelo !in sinPensar && FormatoOpenAi.piensa(modelo)
        val r = mandar(FlujoPlan.cuerpoRespuesta(modelo, mensajes, buscar, poco))
        val culpable = if (poco) FlujoPlan.rechazaPensar(r.codigo, r.cuerpo) else false
        if (culpable == false) return r
        if (culpable == true) sinPensar += modelo
        // Si no decía por qué, solo se sabe que era por eso cuando sin él pasa.
        return mandar(FlujoPlan.cuerpoRespuesta(modelo, mensajes, buscar)).also { if (it.codigo in 200..299) sinPensar += modelo }
    }

    private fun cabeceras(token: String) =
        mapOf("Authorization" to "Bearer $token", "Content-Type" to "application/json", "Accept" to "text/event-stream")

    fun modelos(corte: Corte = Corte()): List<ModeloPlan> {
        val at = token(corte)
        val r = http.get("${PlanOpenAi.RESOURCE}/models", mapOf("Authorization" to "Bearer $at", "Accept" to "application/json"), corte)
        if (r.codigo !in 200..299) throw FlujoPlan.error(r.codigo, r.cuerpo)
        return FlujoPlan.leerModelos(r.cuerpo)
    }

    /** «Desconectar»: borra todo (tokens, correo y el registro de la app). Conectar otra vez empieza de cero. */
    fun desconectar() {
        // v0.2.6: sin esperar el candado de la red (un pedido lento no retrasa el borrado); la generación nueva
        // impide que un refresco o un inicio en curso vuelva a escribir tokens.
        synchronized(guardar) {
            generacion++
            almacen.escribir("")
            conectadoCache = false
        }
    }

    /** Borra solo los tokens (se quedan el registro y el correo, para volver a conectar más fácil). */
    private fun olvidarTokens(desde: Long) = synchronized(guardar) {
        if (generacion != desde) return
        val g = leerSinCrear()
        escribir(g.copy(access = null, refresh = null, expiresAt = 0))
    }
}

/** Lo guardado del plan, cifrado con el mismo [Cifrador] de las claves (Android Keystore, AES-GCM). */
class AlmacenPlanCifrado(private val cifrador: Cifrador, private val cajon: Cajon) : AlmacenPlan {
    /** v0.2.6: ¿hay algo guardado? Solo mira si existe; no descifra nada. */
    fun hayGuardado(): Boolean = cajon.leer("plan") != null

    override fun leer(): String? {
        val guardado = cajon.leer("plan") ?: return null
        return try {
            String(cifrador.descifrar(Base64.getDecoder().decode(guardado)), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    override fun escribir(valor: String) {
        if (valor.isBlank()) {
            cajon.guardar("plan", null)
            return
        }
        val cifrado = try { cifrador.cifrar(valor.toByteArray(Charsets.UTF_8)) } catch (_: Exception) {
            throw IOException("No se pudo guardar la conexión")
        }
        cajon.guardar("plan", Base64.getEncoder().encodeToString(cifrado))
    }

    override fun toString() = "AlmacenPlanCifrado"
}
