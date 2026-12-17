package com.titanskeyboard.app.nube

import com.titanskeyboard.keyboard.Interfaz

/**
 * v0.2.5 · Los cinco proveedores. Todos hablan el formato de chat de OpenAI
 * (POST …/chat/completions con «Authorization: Bearer <clave>»); solo cambia la dirección.
 *
 * Comprobado en la documentación oficial el 16 de diciembre de 2026 (copias guardadas de esas páginas):
 * - Groq: https://api.groq.com/openai/v1 (console.groq.com/docs/openai). Modelos de producción:
 *   openai/gpt-oss-20b y openai/gpt-oss-120b (los Llama ya son solo Enterprise).
 * - Cloudflare Workers AI: https://api.cloudflare.com/client/v4/accounts/{cuenta}/ai/v1/chat/completions
 *   con el token de la API como Bearer (developers.cloudflare.com/workers-ai/configuration/open-ai-compatibility).
 * - OpenRouter: https://openrouter.ai/api/v1/chat/completions; cabecera opcional X-OpenRouter-Title (también
 *   acepta X-Title); respuesta en choices[0].message.content (openrouter.ai/docs/api/reference/overview).
 * - Ollama Cloud: https://ollama.com/v1/chat/completions con la clave como Bearer
 *   (docs.ollama.com/api/openai-compatibility).
 * - Gemini: https://generativelanguage.googleapis.com/v1beta/openai/chat/completions con la clave como Bearer
 *   (ai.google.dev/gemini-api/docs/openai).
 * Los modelos de fábrica son modelos «rápidos» de cada proveedor; se pueden cambiar en la pantalla.
 */
enum class ProveedorNube(
    private val nombre: String,
    private val base: String,
    val modeloFabrica: String,
    /** Dónde se saca la clave (solo se muestra como texto). */
    val dondeClave: String,
    /**
     * Nombre del campo con el tope de largo de la respuesta (null: no se manda). Comprobado el 16 dic. 2026:
     * Groq documenta `max_completion_tokens` (y `max_tokens` como obsoleto); Cloudflare lista `max_tokens`
     * en el esquema de sus modelos; OpenRouter y Ollama Cloud documentan `max_tokens`. Gemini (por su
     * dirección compatible con OpenAI) no lo menciona en su página oficial: no se manda, para no arriesgar
     * que rechace el pedido.
     */
    val campoTope: String?,
) {
    GROQ("Groq", "https://api.groq.com/openai/v1", "openai/gpt-oss-20b", "console.groq.com/keys", "max_completion_tokens"),
    CLOUDFLARE(
        "Cloudflare", "https://api.cloudflare.com/client/v4/accounts/{cuenta}/ai/v1",
        "@cf/zai-org/glm-4.7-flash", "dash.cloudflare.com/profile/api-tokens", "max_tokens",
    ),
    OPENROUTER(
        "OpenRouter", "https://openrouter.ai/api/v1", "google/gemma-4-26b-a4b-it:free", "openrouter.ai/settings/keys",
        "max_tokens",
    ),
    OLLAMA("Ollama Cloud", "https://ollama.com/v1", "gpt-oss:20b", "ollama.com/settings/keys", "max_tokens"),
    /**
     * v0.2.6 · Parte C: «ChatGPT (tu plan Plus o Pro)». Sin clave: con el inicio de sesión oficial y la
     * Responses API (ver [PlanChatGpt]). Modelo rápido de fábrica: «gpt-6-luna»; al
     * conectar se toma el rápido de la lista del plan si no escogiste otro.
     */
    CHATGPT("ChatGPT (tu plan Plus o Pro)", PlanOpenAi.RESOURCE, "gpt-6-luna", "chatgpt.com (plan Plus o Pro)", null),
    GEMINI(
        "Gemini", "https://generativelanguage.googleapis.com/v1beta/openai",
        "gemini-3.5-flash-lite", "aistudio.google.com/apikey", null,
    ),
    ;

    /** Nombre visible (v0.2.10: el de ChatGPT, en el idioma de las pantallas). */
    val visible: String
        get() = if (this == CHATGPT) Interfaz.t(nombre, "ChatGPT (your Plus or Pro plan)") else nombre

    /** La dirección completa del chat, o null si falta la cuenta de Cloudflare o no es válida. */
    fun direccion(cuenta: String?): String? {
        if (this == CHATGPT) return "$base/responses"
        val raiz = if (this == CLOUDFLARE) {
            val limpia = cuenta?.trim()?.lowercase().orEmpty()
            if (!CUENTA_CF.matches(limpia)) return null
            base.replace("{cuenta}", limpia)
        } else base
        return "$raiz/chat/completions"
    }

    companion object {
        /**
         * Orden de fábrica: Gemini al final (en la cuota gratis Google puede usar los textos). ChatGPT (v0.2.6)
         * va antes de Gemini; si ya guardaste un orden, aparece al final y lo subes con «↑ Subir».
         */
        val ORDEN_FABRICA = listOf(GROQ, CLOUDFLARE, OPENROUTER, OLLAMA, CHATGPT, GEMINI)
        val CUENTA_CF = Regex("^[0-9a-f]{32}$")
        /** El nombre de un modelo: letras, cifras y . _ : / @ - (nada de espacios ni comillas). */
        val MODELO = Regex("^[A-Za-z0-9._:/@-]{1,120}$")
    }
}

/** Lo que hace falta para pedirle a un proveedor. La clave vive solo en memoria mientras dura el pedido. */
class ConfigProveedor(
    val proveedor: ProveedorNube,
    val clave: String,
    val modelo: String,
    val cuenta: String? = null,
) {
    // Nunca muestra la clave (por si alguien imprime el objeto).
    override fun toString() = "ConfigProveedor(${proveedor.name}, modelo=$modelo)"
}

class PeticionHttp(
    val url: String,
    val cabeceras: Map<String, String>,
    val cuerpo: String,
    /** v0.2.6: «GET» solo para el plan de ChatGPT (discovery, llaves y modelos). */
    val metodo: String = "POST",
) {
    override fun toString() = "PeticionHttp($metodo, ${url.substringBefore('?')})"
}

class RespuestaHttp(val codigo: Int, val cuerpo: String)

data class Mensajes(val sistema: String, val usuario: String)

/** Por qué un proveedor no sirvió. Nunca lleva el texto de la persona ni la clave. */
enum class Motivo(private val es: String, private val en: String) {
    SIN_CLAVE("Falta la clave", "Missing key"),
    SIN_CUENTA("Falta el Account ID de Cloudflare", "Missing Cloudflare Account ID"),
    RED("Sin conexión a Internet", "No internet connection"),
    TIEMPO("No respondió a tiempo (8 s)", "Didn’t respond in time (8 s)"),
    CLAVE("La clave no sirve o no tiene permiso", "The key doesn’t work or lacks permission"),
    LIMITE("Llegó a su límite por ahora", "Hit its limit for now"),
    SERVIDOR("Falla del proveedor", "Provider error"),
    RECHAZO("Rechazó el pedido (revisa el nombre del modelo)", "Rejected the request (check the model name)"),
    VACIA("Respondió vacío", "Returned an empty reply"),
    CANCELADO("Cancelado", "Canceled"),
    CLAVE_PERDIDA("No se pudo leer la clave guardada (vuelve a pegarla)", "Couldn’t read the saved key (paste it again)"),
    /** v0.2.6 · ChatGPT pide volver a conectar (401/403, permiso del plan o tokens que ya no sirven). */
    RECONECTAR("ChatGPT pide que vuelvas a conectar tu cuenta", "ChatGPT asks you to reconnect your account"),
    SIN_CONECTAR("ChatGPT no está conectado", "ChatGPT isn’t connected"),
    ;

    /** v0.2.10: el aviso en el idioma de las pantallas. */
    val aviso: String get() = Interfaz.t(es, en)

    companion object {
        fun deCodigo(codigo: Int): Motivo = when (codigo) {
            401, 403 -> CLAVE
            429 -> LIMITE
            in 500..599 -> SERVIDOR
            else -> RECHAZO
        }
    }
}

/** Arma el pedido y lee la respuesta. Sin red: se puede probar sin teléfono. */
object FormatoChat {
    const val PLAZO_MS = 8_000

    /** Tope de largo de la respuesta (tokens), para que un modelo no se alargue ni gaste de más. */
    const val TOPE_RESPUESTA = 2_000

    fun peticion(config: ConfigProveedor, mensajes: Mensajes): PeticionHttp? {
        // ChatGPT no usa clave ni este formato: va por [PlanChatGpt].
        if (config.proveedor == ProveedorNube.CHATGPT) return null
        val url = config.proveedor.direccion(config.cuenta) ?: return null
        check(url.startsWith("https://")) { "Solo HTTPS" }
        val cabeceras = linkedMapOf(
            "Authorization" to "Bearer " + config.clave,
            "Content-Type" to "application/json",
            "Accept" to "application/json",
        )
        if (config.proveedor == ProveedorNube.OPENROUTER) cabeceras["X-OpenRouter-Title"] = "Titans Keyboard"
        val cuerpo = buildString {
            append("{\"model\":").append(Json.texto(config.modelo))
            append(",\"messages\":[")
            append("{\"role\":\"system\",\"content\":").append(Json.texto(mensajes.sistema)).append("},")
            append("{\"role\":\"user\",\"content\":").append(Json.texto(mensajes.usuario)).append("}")
            append("],\"temperature\":0.2,\"stream\":false")
            config.proveedor.campoTope?.let { append(",").append(Json.texto(it)).append(":").append(TOPE_RESPUESTA) }
            append("}")
        }
        return PeticionHttp(url, cabeceras, cuerpo)
    }

    private val pensamiento = Regex("(?is)<think>.*?</think>")
    private val cierrePensamiento = Regex("(?i)</think>")
    private val aperturaPensamiento = Regex("(?i)<think>")

    /**
     * Quita el «pensamiento» del modelo: los bloques <think>…</think>, lo que haya antes de un </think>
     * suelto y, si quedó un <think> sin cerrar, todo desde ahí hasta el final. Sin distinguir mayúsculas.
     */
    fun sinPensamiento(texto: String): String {
        var limpio = texto.replace(pensamiento, "")
        cierrePensamiento.findAll(limpio).lastOrNull()?.let { limpio = limpio.substring(it.range.last + 1) }
        aperturaPensamiento.find(limpio)?.let { limpio = limpio.substring(0, it.range.first) }
        return limpio.trim()
    }

    /** El texto que devolvió el modelo, o null si la respuesta no sirve (vacía también tras limpiar). */
    fun leer(cuerpo: String): String? {
        val leido = try { Json.leer(cuerpo) } catch (_: RuntimeException) { return null }
        val raiz = leido as? Map<*, *> ?: return null
        val opcion = (raiz["choices"] as? List<*>)?.firstOrNull() as? Map<*, *> ?: return null
        val contenido = (opcion["message"] as? Map<*, *>)?.get("content") as? String ?: return null
        return sinPensamiento(contenido).ifEmpty { null }
    }
}
