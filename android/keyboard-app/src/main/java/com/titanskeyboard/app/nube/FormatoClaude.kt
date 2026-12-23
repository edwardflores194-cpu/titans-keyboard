package com.titanskeyboard.app.nube

import com.titanskeyboard.keyboard.hablar.FuenteWeb

/**
 * 1.5.0 · La Messages API de Anthropic, en su formato propio. Sin red: se prueba sin teléfono.
 *
 * Comprobado el 22 dic. 2026 en platform.claude.com/docs:
 * - `temperature`, `top_p` y `top_k` pueden dar error en Haiku 5.5: no se mandan.
 * - Los Claude 5 «piensan» solos y ese pensamiento cuenta en `max_tokens`. Para que sea rápido y barato se pide el esfuerzo
 *   más bajo (`output_config.effort`). Apagarlo (`thinking: disabled`) da 400 en Sonnet 5.6 y Opus 5.6, así que no se usa.
 * - 1.5.0 · Búsqueda web: herramienta de servidor `web_search_20250305` (la sencilla: vale en todos los modelos, sin ejecutar
 *   código; las de 2026 filtran con código y no hacen falta aquí). Cada búsqueda cuesta $10 / 1.000 más el texto de los
 *   resultados. Un fallo llega con HTTP 200 (`web_search_tool_result_error`). Con `pause_turn` se devuelve lo recibido tal cual,
 *   como mensaje `assistant`, y con la misma herramienta.
 * - La respuesta puede empezar con bloques `thinking`: se escogen los de tipo `text`, no el primero.
 */
internal object FormatoClaude {
    const val HOST = "https://api.anthropic.com/"
    const val VERSION = "2023-06-01"
    /** Más que a los demás ([FormatoChat.TOPE_RESPUESTA]): aquí también cuenta lo que piensa. Solo se paga lo usado. */
    const val TOPE = 4_096
    /** Los que aceptan `effort`; en uno más viejo (Haiku 4.5) no está documentado y no se manda. */
    private val conEsfuerzo = Regex("""^claude-[a-z]+-([5-9]|\d{2})(-.*)?$""")

    const val MAXIMO_BUSQUEDAS = 3
    /** Al buscar, también cuentan las consultas y lo que piensa entre una y otra. */
    private const val TOPE_BUSQUEDA = 8_192

    fun peticion(config: ConfigProveedor, mensajes: Mensajes): PeticionHttp = armar(config, mensajes, null, emptyList())

    /**
     * 1.5.0 · [previos]: el `content` crudo de cada respuesta en pausa, en orden. `max_uses` va siempre igual: al continuar una
     * pausa la API ya cuenta las búsquedas anteriores del mismo turno (restarlas aquí las contaría dos veces).
     */
    fun peticionBusqueda(config: ConfigProveedor, mensajes: Mensajes, previos: List<String> = emptyList()): PeticionHttp =
        armar(config, mensajes, MAXIMO_BUSQUEDAS, previos)

    private fun armar(config: ConfigProveedor, mensajes: Mensajes, busquedas: Int?, previos: List<String>): PeticionHttp {
        val cuerpo = buildString {
            append("{\"model\":").append(Json.texto(config.modelo))
            append(",\"max_tokens\":").append(if (busquedas == null) TOPE else TOPE_BUSQUEDA)
            append(",\"system\":").append(Json.texto(mensajes.sistema))
            append(",\"messages\":[{\"role\":\"user\",\"content\":").append(Json.texto(mensajes.usuario)).append("}")
            for (p in previos) append(",{\"role\":\"assistant\",\"content\":").append(p).append("}")
            append("]")
            if (busquedas != null) append(",\"tools\":[{\"type\":\"web_search_20250305\",\"name\":\"web_search\",\"max_uses\":").append(busquedas).append("}]")
            if (conEsfuerzo.matches(config.modelo)) append(",\"output_config\":{\"effort\":\"low\"}")
            append("}")
        }
        return PeticionHttp(
            checkNotNull(ProveedorNube.CLAUDE.direccion(null)),
            linkedMapOf(
                "x-api-key" to config.clave,
                "anthropic-version" to VERSION,
                "Content-Type" to "application/json",
                "Accept" to "application/json",
            ),
            cuerpo,
            maximoRespuesta = if (busquedas == null) 0 else MAXIMO_RESPUESTA_BUSQUEDA,
        )
    }

    /** Una respuesta de la búsqueda, entera o en pausa. */
    class Parte(val bloques: List<Map<*, *>>, val fin: String?, val crudo: String) {
        val enPausa get() = fin == "pause_turn"
    }

    private const val RESULTADO = "web_search_tool_result"

    fun leerParte(cuerpo: String): Parte? {
        val raiz = objeto(cuerpo) ?: return null
        val bloques = (raiz["content"] as? List<*>)?.mapNotNull { it as? Map<*, *> } ?: return null
        return Parte(bloques, raiz["stop_reason"] as? String, Json.crudo(cuerpo, "content") ?: return null)
    }

    /**
     * La respuesta final: el texto que viene después de la última búsqueda (antes solo hay «voy a buscar…») y las páginas que
     * ese texto cita. Las que encontró y no citó no se muestran: no serían la fuente de nada. null si no sirve.
     */
    fun hallado(partes: List<Parte>): Hallado? {
        if (partes.lastOrNull()?.fin.let { it != "end_turn" && it != "stop_sequence" }) return null
        val bloques = partes.flatMap { it.bloques }
        val resultados = bloques.filter { it["type"] == RESULTADO }
        val finales = bloques.drop(bloques.indexOfLast { it["type"] == RESULTADO } + 1).filter { it["type"] == "text" }
        val texto = FormatoChat.sinPensamiento(finales.mapNotNull { it["text"] as? String }.joinToString(""))
        if (texto.isEmpty()) return null
        val fuentes = finales.flatMap { (it["citations"] as? List<*>).orEmpty() }.mapNotNull { it as? Map<*, *> }
            .mapNotNull { FuenteWeb.de(it["title"] as? String, it["url"] as? String) }.distinctBy { it.url }.take(FuenteWeb.MAXIMAS)
        // Una lista (aunque venga vacía) es una búsqueda hecha; un objeto es un error.
        return Hallado(texto, resultados.any { it["content"] is List<*> }, resultados.isNotEmpty(), fuentes)
    }

    /** El texto, o null si no sirve: vacío, rechazado (`refusal`) o cortado a la mitad (`max_tokens`): responde el siguiente. */
    fun leer(cuerpo: String): String? {
        val raiz = objeto(cuerpo) ?: return null
        val fin = raiz["stop_reason"]
        if (fin == "refusal" || fin == "max_tokens" || fin == "model_context_window_exceeded") return null
        val texto = (raiz["content"] as? List<*>).orEmpty().mapNotNull { it as? Map<*, *> }
            .filter { it["type"] == "text" }.mapNotNull { it["text"] as? String }.joinToString("")
        return FormatoChat.sinPensamiento(texto).ifEmpty { null }
    }

    /**
     * Por qué falló. El crédito agotado llega como 400 `invalid_request_error` («Your credit balance is too low…»; también
     * hay un 402 `billing_error`), y el tope de gasto que pone la persona, como otro 400 («You have reached your specified
     * … usage limits»). El cuerpo solo se mira aquí: no se muestra ni se guarda.
     */
    fun motivo(codigo: Int, cuerpo: String): Motivo {
        val error = objeto(cuerpo)?.get("error") as? Map<*, *>
        val dice = (error?.get("message") as? String).orEmpty().lowercase()
        val detalle = (error?.get("details") as? Map<*, *>)?.get("error_code")
        return when {
            codigo == 402 || error?.get("type") == "billing_error" || "credit balance is too low" in dice -> Motivo.SALDO
            detalle == "enforced_spend_limit_reached" || codigo == 400 && "usage limits" in dice -> Motivo.TOPE_GASTO
            codigo == 400 && ("web search" in dice || "web_search" in dice) -> Motivo.BUSQUEDA_CUENTA
            else -> Motivo.deCodigo(codigo)
        }
    }

    private fun objeto(cuerpo: String): Map<*, *>? = try { Json.leer(cuerpo) as? Map<*, *> } catch (_: RuntimeException) { null }
}
