package com.titanskeyboard.app.nube

import com.titanskeyboard.keyboard.hablar.FuenteWeb
import com.titanskeyboard.keyboard.hablar.PaginaWeb

/** 1.5.0 · Lo que devolvió una búsqueda, venga del proveedor que venga. [fallo]: lo intentó y no pudo. */
internal class Hallado(val texto: String, val busco: Boolean, val fallo: Boolean, val fuentes: List<FuenteWeb>)

/**
 * 1.5.0 · Todo lo que hace falta para buscar con cualquiera de «Hablar y buscar», ya sin teléfonos ni correos ajenos.
 * [consulta], [paraConsulta] y [conPaginas] solo los usa Ollama Cloud, que busca pero no contesta.
 */
internal class PedidoBusqueda(
    val mensajes: Mensajes,
    /** La consulta, si lo que dijo la persona basta; null: la escribe el modelo con [paraConsulta]. */
    val consulta: String?,
    val paraConsulta: Mensajes,
    val conPaginas: (List<PaginaWeb>) -> Mensajes,
)

/** Los resultados pesan mucho más que una respuesta. */
internal const val MAXIMO_RESPUESTA_BUSQUEDA = 4 * 1024 * 1024

private fun mapa(valor: Any?): Map<*, *>? = valor as? Map<*, *>
private fun mapas(valor: Any?): List<Map<*, *>> = (valor as? List<*>).orEmpty().mapNotNull { it as? Map<*, *> }
private fun objeto(cuerpo: String): Map<*, *>? = try { mapa(Json.leer(cuerpo)) } catch (_: RuntimeException) { null }

private val citaEnTexto = Regex("""[ \t]*\((?:\[[^\]\n]*]\(https?://[^\s)]*\)[;,]?[ \t]*)+\)""")
private val citaInterna = Regex("\uE200[^\uE201]*\uE201")

/** «según [reuters.com](https://…)», sin paréntesis: así pide citar OpenRouter. Se queda el nombre. */
private val citaSuelta = Regex("""\[([^\]\n]{1,200})]\(https?://[^\s)]*\)""")

/** «([reuters.com](https://…))» dentro de la frase: esas páginas ya salen debajo, tocables (y no deben entrar en la tarjeta). */
internal fun sinCitasEnTexto(texto: String): String =
    texto.replace(citaInterna, "").replace(citaEnTexto, "").replace(citaSuelta, "$1").trim()

/**
 * 1.5.0 · La Responses API de OpenAI: con clave («OpenAI API») y, para leer la búsqueda, también con el plan de ChatGPT.
 *
 * Comprobado el 22 dic. 2026 en developers.openai.com/api/docs (web search, gpt-6-luna, precios, errores, límites de gasto):
 * - `tools:[{"type":"web_search"}]`; las citas llegan como `url_citation` (url y title) en `output_text.annotations`.
 * - `max_tool_calls` limita las búsquedas del pedido. $10 / 1.000 más el texto leído.
 * - Modelo más barato de la lista: `gpt-6-luna`. Piensa «medium» si no se dice nada: se pide `low`.
 * - Sin crédito o en el tope de gasto: 429 con su `error.code`.
 */
internal object FormatoOpenAi {
    const val MAXIMO_BUSQUEDAS = 3
    /** También cuenta lo que piensa. Solo se paga lo usado. */
    private const val TOPE = 4_096
    private const val TOPE_BUSQUEDA = 8_192
    private val conEsfuerzo = Regex("""^gpt-([5-9]|\d{2})([.-].*)?$""")

    /** Los que admiten `reasoning`. */
    fun piensa(modelo: String) = conEsfuerzo.matches(modelo)
    const val POCO = ",\"reasoning\":{\"effort\":\"low\"}"

    const val HERRAMIENTA = "{\"type\":\"web_search\",\"search_context_size\":\"low\"}"

    fun peticion(config: ConfigProveedor, mensajes: Mensajes, buscar: Boolean = false): PeticionHttp {
        val cuerpo = buildString {
            append("{\"model\":").append(Json.texto(config.modelo))
            append(",\"instructions\":").append(Json.texto(mensajes.sistema))
            append(",\"input\":[{\"role\":\"user\",\"content\":").append(Json.texto(mensajes.usuario)).append("}]")
            append(",\"max_output_tokens\":").append(if (buscar) TOPE_BUSQUEDA else TOPE)
            if (piensa(config.modelo)) append(POCO)
            if (buscar) append(",\"tools\":[").append(HERRAMIENTA).append("],\"max_tool_calls\":").append(MAXIMO_BUSQUEDAS)
            append(",\"store\":false}")
        }
        return PeticionHttp(
            checkNotNull(ProveedorNube.OPENAI.direccion(null)),
            linkedMapOf("Authorization" to "Bearer " + config.clave, "Content-Type" to "application/json", "Accept" to "application/json"),
            cuerpo,
            maximoRespuesta = if (buscar) MAXIMO_RESPUESTA_BUSQUEDA else 0,
        )
    }

    /** El texto, o null si no sirve (vacío, rechazado o cortado a la mitad). */
    fun leer(cuerpo: String): String? = hallado(cuerpo)?.texto

    fun hallado(cuerpo: String): Hallado? {
        val raiz = objeto(cuerpo) ?: return null
        if (raiz["status"] != "completed") return null
        return deBloques(mapas(raiz["output"]))
    }

    /** Lo mismo desde el stream del plan de ChatGPT. null si falló, se cortó o no trajo texto. */
    fun halladoEnStream(crudo: String): Hallado? {
        val bloques = ArrayList<Map<*, *>>()
        val suelto = StringBuilder()
        var buscando = false
        var termino = false
        for (linea in crudo.lineSequence()) {
            if (!linea.startsWith("data:")) continue
            val evento = objeto(linea.substring(5).trim()) ?: continue
            val tipo = evento["type"] as? String ?: continue
            when {
                tipo == "response.output_text.delta" -> (evento["delta"] as? String)?.let(suelto::append)
                tipo == "response.output_item.done" -> mapa(evento["item"])?.let(bloques::add)
                tipo.startsWith("response.web_search_call.") -> {
                    buscando = true
                    if (tipo.endsWith(".completed")) termino = true // empezar a buscar no es haber buscado
                }
                tipo == "response.failed" || tipo == "response.incomplete" || tipo == "error" -> return null
                tipo == "response.completed" -> {
                    deBloques(bloques)?.let { return it }
                    deBloques(mapas(mapa(evento["response"])?.get("output")))?.let { return it }
                    // Sin los bloques completos no hay citas: la charla avisará de que no trae fuentes.
                    val texto = sinCitasEnTexto(FormatoChat.sinPensamiento(suelto.toString()))
                    return if (texto.isEmpty()) null else Hallado(texto, termino || bloques.any { it["type"] == BUSQUEDA && it["status"] != "failed" }, buscando, emptyList())
                }
            }
        }
        return null
    }

    private const val BUSQUEDA = "web_search_call"

    /** El texto que viene después de la última búsqueda (antes solo hay «voy a buscar…») y las páginas que cita. */
    private fun deBloques(bloques: List<Map<*, *>>): Hallado? {
        val busquedas = bloques.filter { it["type"] == BUSQUEDA }
        val partes = bloques.drop(bloques.indexOfLast { it["type"] == BUSQUEDA } + 1).filter { it["type"] == "message" }
            .flatMap { mapas(it["content"]) }
        if (partes.any { it["type"] == "refusal" }) return null
        val textos = partes.filter { it["type"] == "output_text" }
        val texto = sinCitasEnTexto(FormatoChat.sinPensamiento(textos.mapNotNull { it["text"] as? String }.joinToString("")))
        if (texto.isEmpty()) return null
        val fuentes = textos.flatMap { mapas(it["annotations"]) }.filter { it["type"] == "url_citation" }
            .mapNotNull { FuenteWeb.de(it["title"] as? String, it["url"] as? String) }.distinctBy { it.url }.take(FuenteWeb.MAXIMAS)
        return Hallado(texto, fuentes.isNotEmpty() || busquedas.any { it["status"] != "failed" }, busquedas.isNotEmpty(), fuentes)
    }

    /** El cuerpo solo se mira aquí: no se muestra ni se guarda. */
    fun motivo(codigo: Int, cuerpo: String): Motivo {
        if (codigo != 429) return Motivo.deCodigo(codigo)
        val error = mapa(objeto(cuerpo)?.get("error"))
        val cual = error?.get("code") as? String
        return when {
            cual == "credit_balance_exhausted" -> Motivo.OPENAI_SALDO
            cual != null && (cual.endsWith("_spend_limit_exceeded") || cual == "organization_usage_limit_exceeded") -> Motivo.OPENAI_TOPE
            cual == "insufficient_quota" || error?.get("type") == "insufficient_quota" -> Motivo.OPENAI_SALDO
            else -> Motivo.LIMITE
        }
    }
}

/**
 * 1.5.0 · La búsqueda de OpenRouter: su herramienta de servidor `openrouter:web_search` en el chat de siempre.
 *
 * Comprobado el 22 dic. 2026 en openrouter.ai/docs (web search, server tools, chat): vale para cualquier modelo que admita
 * herramientas (el de fábrica las admite), se cobra de los créditos también con los «:free», y las páginas llegan en
 * `message.annotations[].url_citation`. `max_total_results` y `stop_server_tools_when` limitan lo que puede gastar.
 * 1.5.0: `engine` va fijo en `exa` ($0.007 cada una). Con `auto`, un modelo de OpenAI, Anthropic, Google o xAI usa la
 * búsqueda de su proveedor: otro precio, y no hace caso de `max_results`.
 */
internal object BusquedaOpenRouter {
    const val RESULTADOS = 3
    private const val TOPE = 4_096
    private const val EXTRA = ",\"tools\":[{\"type\":\"openrouter:web_search\",\"parameters\":{\"engine\":\"exa\",\"max_results\":$RESULTADOS," +
        "\"max_total_results\":${RESULTADOS * 3}}}],\"stop_server_tools_when\":[{\"type\":\"step_count_is\",\"step_count\":6}]"

    fun peticion(config: ConfigProveedor, mensajes: Mensajes): PeticionHttp? =
        FormatoChat.peticion(config, mensajes, EXTRA, TOPE, MAXIMO_RESPUESTA_BUSQUEDA)

    fun hallado(cuerpo: String): Hallado? {
        val raiz = objeto(cuerpo) ?: return null
        val opcion = mapas(raiz["choices"]).firstOrNull() ?: return null
        if (opcion["finish_reason"] == "length") return null
        val mensaje = mapa(opcion["message"]) ?: return null
        val texto = sinCitasEnTexto(FormatoChat.sinPensamiento(mensaje["content"] as? String ?: return null)).ifEmpty { return null }
        val fuentes = mapas(mensaje["annotations"]).filter { it["type"] == "url_citation" }.mapNotNull { mapa(it["url_citation"]) }
            .mapNotNull { FuenteWeb.de(it["title"] as? String, it["url"] as? String) }.distinctBy { it.url }.take(FuenteWeb.MAXIMAS)
        val hechas = mapa(mapa(raiz["usage"])?.get("server_tool_use_details"))?.get("web_search_requests") as? Double ?: 0.0
        return Hallado(texto, fuentes.isNotEmpty() || hechas > 0, false, fuentes)
    }
}

/**
 * 1.5.0 · La búsqueda de Ollama Cloud: `POST /api/web_search` devuelve páginas (título, dirección y un trozo de texto), no una
 * respuesta. El teclado se las pasa al modelo como datos. Comprobado el 22 dic. 2026 en docs.ollama.com/capabilities/web-search.
 */
internal object BusquedaOllama {
    const val URL = "https://ollama.com/api/web_search"
    const val RESULTADOS = 3

    fun peticion(clave: String, consulta: String) = PeticionHttp(
        URL,
        linkedMapOf("Authorization" to "Bearer $clave", "Content-Type" to "application/json", "Accept" to "application/json"),
        "{\"query\":${Json.texto(consulta)},\"max_results\":$RESULTADOS}",
        maximoRespuesta = MAXIMO_RESPUESTA_BUSQUEDA,
    )

    /** null: la respuesta no tiene la forma esperada. Vacía: buscó y no encontró nada. */
    fun paginas(cuerpo: String): List<PaginaWeb>? {
        val lista = objeto(cuerpo)?.get("results") as? List<*> ?: return null
        return mapas(lista).mapNotNull { r ->
            FuenteWeb.de(r["title"] as? String, r["url"] as? String)?.let { PaginaWeb(it, (r["content"] as? String).orEmpty()) }
        }.take(RESULTADOS)
    }

    private val cita = Regex("""[ \t]*(?:\[(\d{1,2}(?:\s*,\s*\d{1,2})*)]|【(\d{1,2})[^】\n]*】)""")

    /** Quita los «[1]» (la voz los leería) y deja como fuentes solo las páginas que la respuesta citó. */
    fun hallado(texto: String, paginas: List<PaginaWeb>): Hallado? {
        val citadas = cita.findAll(texto).flatMap { m -> (m.groupValues[1] + m.groupValues[2]).split(',').mapNotNull { it.trim().toIntOrNull() } }
            .mapNotNull { paginas.getOrNull(it - 1)?.fuente }.distinctBy { it.url }.toList()
        val limpio = sinCitasEnTexto(cita.replace(texto, "")).ifEmpty { return null }
        return Hallado(limpio, true, false, citadas)
    }
}
