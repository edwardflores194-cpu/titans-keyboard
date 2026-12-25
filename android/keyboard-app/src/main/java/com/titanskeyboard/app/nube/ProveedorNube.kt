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
    /**
     * 1.5.0 · «Claude (API de Anthropic)»: de pago, con la clave de la persona. NO usa el formato de OpenAI sino la Messages
     * API ([FormatoClaude]). Comprobado el 22 dic. 2026 en platform.claude.com/docs (modelos, novedades de Haiku 5.5, effort,
     * errores y créditos de Max).
     */
    CLAUDE(
        "Claude (API de Anthropic)", "https://api.anthropic.com/v1", "claude-haiku-5-5", "platform.claude.com → API keys", "max_tokens",
    ),
    /**
     * 1.5.0 · «OpenAI API»: de pago, con la clave de la persona (no es el plan de ChatGPT). Usa la Responses API
     * ([FormatoOpenAi]). `gpt-6-luna` era el modelo de texto más barato el 22 dic. 2026 (developers.openai.com/api/docs/pricing).
     */
    OPENAI("OpenAI API", "https://api.openai.com/v1", "gpt-6-luna", "platform.openai.com/api-keys", "max_output_tokens"),
    /**
     * 1.4.0 · «IA del teléfono»: Gemini Nano por ML Kit GenAI (AICore). Sin red, sin clave y con su propio
     * interruptor, independiente de «Usar Internet» (ver [IaTelefono]). No tiene dirección ni modelo que escoger.
     */
    TELEFONO("IA del teléfono", "", "gemini-nano", "", null),
    /**
     * 1.4.0 · «Modelo propio del teléfono»: Qwen2.5-1.5B-Instruct que baja el propio teclado y corre MediaPipe (ver
     * [IaModeloLocal]). Sin red ni clave; apagado de fábrica, con su propio interruptor ([AjustesNube.activo]).
     */
    MODELO_LOCAL("Modelo propio del teléfono", "", "qwen2.5-1.5b-instruct", "", null),
    ;

    /** Nombre visible (v0.2.10: el de ChatGPT, en el idioma de las pantallas). */
    val visible: String
        get() = when (this) {
            CHATGPT -> Interfaz.t(nombre, "ChatGPT (your Plus or Pro plan)")
            CLAUDE -> Interfaz.t(nombre, "Claude (Anthropic API)")
            TELEFONO -> Interfaz.t(nombre, "Phone AI")
            MODELO_LOCAL -> Interfaz.t(nombre, "On-device model")
            else -> nombre
        }

    /** 1.4.0: ¿sale por Internet? (todos menos la IA del teléfono). */
    val porInternet: Boolean get() = this != TELEFONO && this != MODELO_LOCAL

    /** La dirección completa del chat, o null si falta la cuenta de Cloudflare o no es válida. */
    fun direccion(cuenta: String?): String? {
        if (this == CHATGPT || this == OPENAI) return "$base/responses"
        if (this == CLAUDE) return "$base/messages"
        if (this == TELEFONO || this == MODELO_LOCAL) return null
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
         * 1.4.0: la IA del teléfono va PRIMERA en una instalación nueva (privada y gratis), pero viene APAGADA; a quien ya tenía un
         * orden guardado no se le cambia nada: aparece al final (ver [AjustesNube.orden]).
         * 1.4.0: el modelo propio va justo después de la IA del teléfono (también en un orden ya guardado).
         * 1.5.0: Claude va DE PRIMERO, también en un orden ya guardado (ver [AjustesNube.orden]). Sin
         * clave se salta.
         * 1.5.0: la OpenAI API va al final, también en un orden ya guardado.
         */
        val ORDEN_FABRICA = listOf(CLAUDE, TELEFONO, MODELO_LOCAL, GROQ, CLOUDFLARE, OPENROUTER, OLLAMA, CHATGPT, GEMINI, OPENAI)
        /** 1.5.0 · «Hablar y buscar»: solo las que pueden buscar en Internet, en su orden de fábrica. */
        val BUSCADORES = listOf(CHATGPT, CLAUDE, OPENAI, OLLAMA, OPENROUTER)
        /** 1.5.0 · Las que pueden llevar una «Clave solo para buscar» (ChatGPT va con el plan, sin clave). */
        val CON_CLAVE_BUSCAR = BUSCADORES - CHATGPT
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
    /** 1.5.0: cuál de sus claves es [clave]. */
    val uso: UsoClave = UsoClave.TEXTO,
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
    /** 1.5.0: tope de lo que se lee de la respuesta, en bytes (0: el de siempre). Los resultados de una búsqueda pesan más. */
    val maximoRespuesta: Int = 0,
) {
    override fun toString() = "PeticionHttp($metodo, ${url.substringBefore('?')})"
}

class RespuestaHttp(val codigo: Int, val cuerpo: String)

/** [plazoMs]: cuánto se espera a cada proveedor de Internet. */
data class Mensajes(
    val sistema: String, val usuario: String, val plazoMs: Int = FormatoChat.PLAZO_MS,
    /** 1.5.0 · Lo que se espera a Claude: va de primero y es de pago, así que en IA y Traducir se le da más tiempo. */
    val plazoClaudeMs: Int = plazoMs,
    /** 1.6.0 · «Hablar con la IA»: el plan de ChatGPT piensa poco para contestar antes. IA, Traducir y el dictado, como siempre. */
    val pensarPoco: Boolean = false,
)

/** Por qué un proveedor no sirvió. Nunca lleva el texto de la persona ni la clave. */
enum class Motivo(private val es: String, private val en: String) {
    SIN_CLAVE("Falta la clave", "Missing key"),
    SIN_CUENTA("Falta el Account ID de Cloudflare", "Missing Cloudflare Account ID"),
    /** 1.5.0 · Claude: se acabó el crédito, o llegó al tope de gasto que la persona puso en su cuenta. */
    SALDO("Se acabó el crédito de la API de Claude", "The Claude API credit ran out"),
    TOPE_GASTO("Claude llegó a su tope de gasto", "Claude reached its spending limit"),
    /** 1.5.0 · Claude: la búsqueda web está apagada en la cuenta de Anthropic, falló, o contestó sin buscar. */
    BUSQUEDA_CUENTA("La búsqueda web está apagada en tu cuenta de Anthropic", "Web search is turned off in your Anthropic account"),
    BUSQUEDA_FALLO("La búsqueda falló", "The search failed"),
    SIN_BUSCAR("La IA contestó sin buscar", "The AI answered without searching"),
    /** 1.5.0 · El plan de ChatGPT rechazó la búsqueda (depende del modelo y de la política de la cuenta). No es un problema de conexión. */
    BUSQUEDA_PLAN("Tu plan de ChatGPT no dejó buscar", "Your ChatGPT plan didn’t allow searching"),
    /** 1.5.0 · La API de OpenAI, igual que Claude: sin crédito o en el tope de gasto de la cuenta. */
    OPENAI_SALDO("Se acabó el crédito de la API de OpenAI", "The OpenAI API credit ran out"),
    OPENAI_TOPE("La API de OpenAI llegó a su tope de gasto", "The OpenAI API reached its spending limit"),
    /** 1.5.0 · 402: el proveedor dice que no hay saldo (p. ej. OpenRouter, que cobra la búsqueda aunque el modelo sea gratis). */
    SIN_CREDITO("No queda crédito en esa cuenta", "No credit left in that account"),
    /** 1.5.0 · OpenRouter: la clave llegó al tope que la persona le puso (responde 403, igual que una clave mala). */
    TOPE_CLAVE("Llegó a su tope de gasto", "It reached its spending limit"),
    RED("Sin conexión a Internet", "No internet connection"),
    TIEMPO("No respondió a tiempo", "Didn’t respond in time"),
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
    // 1.4.0 · IA del teléfono (nunca llevan texto de la persona).
    TELEFONO_NO_DISPONIBLE("Este teléfono no tiene la IA del teléfono", "This phone doesn’t have Phone AI"),
    TELEFONO_DESCARGAR("Falta descargar la IA del teléfono", "Phone AI still needs to be downloaded"),
    TELEFONO_SEGUNDO_PLANO("Android no la dejó usar desde el teclado", "Android blocked it from the keyboard"),
    TELEFONO_OCUPADO("La IA del teléfono estaba ocupada", "Phone AI was busy"),
    TELEFONO_CUOTA("Android pausó la IA del teléfono un rato para cuidar la batería", "Android paused Phone AI for a while to save battery"),
    TELEFONO_LARGO("Texto muy largo para la IA del teléfono", "Text too long for Phone AI"),
    TELEFONO_TIEMPO("La IA del teléfono no respondió a tiempo (25 s)", "Phone AI didn’t respond in time (25 s)"),
    TELEFONO_RARA("La respuesta no se parecía al texto", "The reply didn’t match the text"),
    TELEFONO_ACTUALIZAR("Hay que actualizar el sistema del teléfono", "The phone’s system needs an update"),
    TELEFONO_ESPACIO("No hay espacio libre para la IA del teléfono", "Not enough free space for Phone AI"),
    TELEFONO_APAGADA("La IA del teléfono está apagada", "Phone AI is turned off"),
    TELEFONO_FALLO("La IA del teléfono falló", "Phone AI failed"),
    // 1.4.0 · Modelo propio del teléfono (nunca llevan texto de la persona).
    LOCAL_FALTA("Falta descargar el modelo propio", "The on-device model still needs to be downloaded"),
    LOCAL_MEMORIA("No había memoria libre para el modelo propio", "Not enough free memory for the on-device model"),
    LOCAL_ABRIR("El modelo propio no abrió (prueba «Borrar» y descargarlo de nuevo)", "The on-device model didn’t open (try “Delete” and download it again)"),
    LOCAL_TIEMPO("El modelo propio no respondió a tiempo", "The on-device model didn’t respond in time"),
    // 1.4.0: también cuando se está abriendo en segundo plano (ese pedido lo atiende el siguiente).
    LOCAL_OCUPADO("El modelo propio estaba ocupado o abriéndose", "The on-device model was busy or still opening"),
    LOCAL_LARGO("Texto muy largo para el modelo propio", "Text too long for the on-device model"),
    LOCAL_APAGADO("El modelo propio está apagado", "The on-device model is turned off"),
    LOCAL_FALLO("El modelo propio falló", "The on-device model failed"),
    /** 1.4.0: la marca «abriendo» sobrevivió a un reinicio. */
    LOCAL_CERRO("El modelo cerró el teclado al abrir; se pausó 10 minutos", "The model closed the keyboard while opening; paused for 10 minutes"),
    /**
     * 1.4.0 · La respuesta traía letras rotas («usÃ³» en vez de «usó») que no se pudieron reparar con seguridad: no se
     * inserta y se pasa al siguiente de la lista. No pausa el modelo (el siguiente pedido lo vuelve a intentar).
     */
    LOCAL_TEXTO_ROTO("El modelo propio devolvió letras rotas; se pasó al siguiente", "The on-device model returned garbled letters; skipped"),
    /** 1.4.0 · Lo mismo para cualquier otro proveedor (defensa; no se ha visto fuera del modelo propio). */
    TEXTO_ROTO("Devolvió letras rotas; se pasó al siguiente", "Returned garbled letters; skipped"),
    ;

    /** v0.2.10: el aviso en el idioma de las pantallas. */
    val aviso: String get() = Interfaz.t(es, en)

    companion object {
        /**
         * 1.5.0 · Fallos de esa clave y no del proveedor: con otra clave del mismo proveedor sí puede funcionar. RECHAZO no: suele
         * ser el nombre del modelo, que es el mismo para las dos.
         */
        val DE_LA_CLAVE = setOf(CLAVE, SALDO, TOPE_GASTO, OPENAI_SALDO, OPENAI_TOPE, SIN_CREDITO, TOPE_CLAVE, LIMITE)
        /** 1.5.0 · Lo que se anota de una «Clave solo para buscar» y su fila sigue diciendo hasta que vuelva a contestar. */
        val ANOTA_BUSCAR = DE_LA_CLAVE + RECHAZO

        fun deCodigo(codigo: Int): Motivo = when (codigo) {
            401, 403 -> CLAVE
            402 -> SIN_CREDITO
            429 -> LIMITE
            in 500..599 -> SERVIDOR
            else -> RECHAZO
        }

        /** 1.5.0 · Igual, y distingue el tope de gasto de OpenRouter de una clave mala (openrouter.ai/docs, errores, nov. 2026). */
        fun de(proveedor: ProveedorNube, r: RespuestaHttp): Motivo {
            if (proveedor == ProveedorNube.OPENROUTER && (r.codigo == 402 || r.codigo == 403)) {
                val raiz = try { Json.leer(r.cuerpo) as? Map<*, *> } catch (_: RuntimeException) { null }
                val datos = (raiz?.get("error") as? Map<*, *>)?.get("metadata") as? Map<*, *>
                if (datos?.get("limit_source") in TOPES_OPENROUTER) return TOPE_CLAVE
            }
            return deCodigo(r.codigo)
        }

        private val TOPES_OPENROUTER = setOf("openrouter_key_limit", "openrouter_guardrail_budget", "openrouter_workspace_budget")

        /**
         * 1.4.0 · El código de `GenAiException.ErrorCode` de ML Kit (genai-common 1.0.0, comprobado con javap):
         * BUSY 9, NOT_AVAILABLE 8, CANCELLED 7, REQUEST_TOO_LARGE 12, NOT_SUPPORTED 16, PER_APP_BATTERY_USE_QUOTA_EXCEEDED 27,
         * BACKGROUND_USE_BLOCKED 30, NOT_ENOUGH_DISK_SPACE 501, NEEDS_SYSTEM_UPDATE 604, FEATURE_NOT_FOUND 606,
         * AICORE_INCOMPATIBLE -101.
         */
        fun deTelefono(codigo: Int): Motivo = when (codigo) {
            30 -> TELEFONO_SEGUNDO_PLANO
            9 -> TELEFONO_OCUPADO
            27 -> TELEFONO_CUOTA
            12 -> TELEFONO_LARGO
            7 -> CANCELADO
            8, 16, 606, -101 -> TELEFONO_NO_DISPONIBLE
            604 -> TELEFONO_ACTUALIZAR
            501 -> TELEFONO_ESPACIO
            else -> TELEFONO_FALLO
        }
    }
}

/** Arma el pedido y lee la respuesta. Sin red: se puede probar sin teléfono. */
object FormatoChat {
    const val PLAZO_MS = 8_000

    /** Tope de largo de la respuesta (tokens), para que un modelo no se alargue ni gaste de más. */
    const val TOPE_RESPUESTA = 2_000

    /** [extra]: campos de más, ya en JSON y con su coma delante (la búsqueda de OpenRouter). */
    fun peticion(
        config: ConfigProveedor, mensajes: Mensajes, extra: String = "", tope: Int = TOPE_RESPUESTA, maximoRespuesta: Int = 0,
    ): PeticionHttp? {
        // ChatGPT no usa clave ni este formato: va por [PlanChatGpt].
        if (config.proveedor == ProveedorNube.CHATGPT) return null
        if (config.proveedor == ProveedorNube.CLAUDE) return FormatoClaude.peticion(config, mensajes)
        if (config.proveedor == ProveedorNube.OPENAI) return FormatoOpenAi.peticion(config, mensajes)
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
            config.proveedor.campoTope?.let { append(",").append(Json.texto(it)).append(":").append(tope) }
            append(extra)
            append("}")
        }
        return PeticionHttp(url, cabeceras, cuerpo, maximoRespuesta = maximoRespuesta)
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
