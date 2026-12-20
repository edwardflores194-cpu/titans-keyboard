package com.titanskeyboard.keyboard.guia

import java.text.Normalizer
import java.util.Locale

/**
 * 0.2.12 · Guía de pantalla: lo ÚNICO que la app puede escribir por sí misma es una dirección web o una búsqueda,
 * en el campo de dirección o de búsqueda (el del navegador o una caja de «Buscar»). Todo lo demás (mensajes,
 * redacciones, datos de la persona) va al panel con «Copiar» e «Insertar» y la persona decide. Puro.
 *
 * Además, contra páginas que intenten engañar a la IA: solo se escribe lo que la persona DIJO en su meta (el
 * nombre del sitio o las palabras de la búsqueda tienen que estar en lo que pidió). Escribir no envía. Desde la 1.2.0,
 * Ir o Buscar los puede tocar la guía en el paso siguiente si [PoliticaAcciones] lo deja (no son delicados); si no, la
 * persona.
 */
object EscrituraWeb {
    enum class Destino { ESCRIBIR, PANEL }

    const val MAXIMO_URL = 300
    const val MAXIMO_BUSQUEDA = 100
    const val MAXIMO_PALABRAS = 12

    private val esquemaPermitido = Regex("""^https?://""", RegexOption.IGNORE_CASE)
    private val conEsquema = Regex("""^[a-z][a-z0-9+.\-]*:""", RegexOption.IGNORE_CASE)
    private val anfitrion = Regex("""^(?:[a-z0-9](?:[a-z0-9\-]{0,61}[a-z0-9])?\.)+[a-z]{2,24}$""")
    private val pistasCampoWeb = listOf(
        "buscar", "busca", "búsqueda", "busqueda", "search", "url", "dirección web", "direccion web",
        "address", "escribe una dirección", "escribe la dirección", "type url", "type web address", "go to",
        "search or type", "busca o escribe", "omnibox", "location bar",
    )
    private val telefono = Regex("""(?:\d[ \-.()]?){7,}""")
    private val correo = Regex("""[^\s@]+@[^\s@]+\.[^\s@]+""")

    /**
     * ¿La pista o la descripción del campo dice que es de dirección web o de búsqueda? 1.3.0 (revisión): se mira SOLO
     * el rótulo ([rotuloDeCampo]), nunca lo que el campo ya tiene escrito (un borrador que dice «buscar» en un chat no
     * vuelve el chat un campo de búsqueda). Las cajas de asistentes («Pregunta a Meta AI o busca») no son web.
     */
    fun campoEsWeb(etiqueta: String): Boolean {
        val rotulo = rotuloDeCampo(etiqueta)
        val baja = rotulo.lowercase(Locale.ROOT)
        return pistasCampoWeb.any { it in baja } && !campoDeAsistente(rotulo)
    }

    /**
     * El rótulo de un campo tal como lo lee la guía («[campo] Buscar en YouTube = lo escrito»): solo la pista y la
     * descripción, sin « = » y lo que el campo ya tiene escrito.
     */
    fun rotuloDeCampo(etiqueta: String): String = etiqueta.substringBefore(" = ")

    /** Cajas para hablarle a una IA (Meta AI, Gemini, ChatGPT…): lo escrito ahí es un mensaje, no una búsqueda. */
    private val asistente = Regex(
        """(?<![\p{L}\p{N}])(?:meta ai|ask|ask anything|pregunta|preguntale|preguntar|gemini|chatgpt|chat gpt|copilot|""" +
            """asistente|assistant|bixby|alexa|siri|claude|perplexity|grok|ia|ai)(?![\p{L}\p{N}])""",
    )

    /** ¿El rótulo es de una caja para preguntarle a una IA o a un asistente? */
    fun campoDeAsistente(etiqueta: String): Boolean = asistente.containsMatchIn(plano(rotuloDeCampo(etiqueta)))

    /** El anfitrión de una dirección web segura de escribir, o null si no lo es. */
    fun anfitrionDe(texto: String): String? {
        val t = texto.trim()
        if (t.isEmpty() || t.length > MAXIMO_URL || t.any { it.isWhitespace() || it.isISOControl() }) return null
        if (conEsquema.containsMatchIn(t) && !esquemaPermitido.containsMatchIn(t)) return null // javascript:, file:, intent:…
        val sinEsquema = t.replaceFirst(esquemaPermitido, "")
        val host = sinEsquema.substringBefore('/').substringBefore('?').substringBefore('#').lowercase(Locale.ROOT)
        if ('@' in sinEsquema.substringBefore('/')) return null // usuario:clave@sitio
        if (':' in host) return null // puertos raros
        if (!anfitrion.matches(host)) return null
        val resto = sinEsquema.removePrefix(host)
        if (OcultarDatos.pareceClave(resto) || OcultarDatos.limpiar(resto) != resto) return null
        return host
    }

    fun esUrl(texto: String): Boolean = anfitrionDe(texto) != null

    /** Una búsqueda corta, de una línea, sin datos privados, teléfonos ni correos. */
    fun esBusqueda(texto: String): Boolean {
        val t = texto.trim()
        if (t.isEmpty() || t.length > MAXIMO_BUSQUEDA || '\n' in t) return false
        if (t.split(Regex("""\s+""")).size > MAXIMO_PALABRAS) return false
        if (OcultarDatos.pareceClave(t) || OcultarDatos.limpiar(t) != t) return false
        if (telefono.containsMatchIn(t) || correo.containsMatchIn(t)) return false
        return true
    }

    /**
     * ¿Lo que se va a escribir salió de la persona? Para una dirección: el nombre del sitio (p. ej. «amazon» de
     * «www.amazon.com») aparece en la meta. Para una búsqueda: todas sus palabras de 4 letras o más aparecen en
     * la meta (sin acentos ni mayúsculas).
     */
    fun dichoPorLaPersona(texto: String, meta: String): Boolean {
        val metaPlana = plano(meta)
        val palabrasMeta = metaPlana.split(Regex("""[^\p{L}\p{N}.\-]+""")).filter { it.isNotEmpty() }.toSet()
        val host = anfitrionDe(texto)
        if (host != null) {
            if (plano(host) in metaPlana) return true
            val partes = host.removePrefix("www.").split('.')
            val nombre = partes.dropLast(1).lastOrNull() ?: return false
            return nombre.length >= 3 && palabrasMeta.any { it == nombre || it.removeSuffix(".") == nombre }
        }
        val palabras = plano(texto).split(Regex("""[^\p{L}\p{N}]+""")).filter { it.length >= 4 }
        if (palabras.isEmpty()) return false
        val metaPalabras = metaPlana.split(Regex("""[^\p{L}\p{N}]+""")).toSet()
        return palabras.all { it in metaPalabras }
    }

    /**
     * Dónde va [texto]: se ESCRIBE solo si el campo es de dirección o búsqueda, el texto es una dirección o una
     * búsqueda segura y lo dijo la persona en [meta]. Cualquier otra cosa → PANEL.
     */
    fun decidir(texto: String, etiquetaCampo: String, meta: String): Destino =
        if (campoEsWeb(etiquetaCampo) && (esUrl(texto) || esBusqueda(texto)) && dichoPorLaPersona(texto, meta)) Destino.ESCRIBIR
        else Destino.PANEL

    // ---------------- 1.3.0 · Presionar «Buscar» o «Ir» tras escribir ----------------

    /** Verbos de buscar (sin acentos ni mayúsculas). «Buscador» o «búsqueda» solos NO piden buscar. */
    private val verboBuscar = Regex(
        """(?<![\p{L}\p{N}])(?:busca|buscar|buscalo|buscala|buscalos|buscalas|buscame|busque|busques|buscas|buscando|""" +
            """search|searching|find|look up|lookup|googlea|googlealo|googlear|encuentra|encuentrame|encontrar)(?![\p{L}\p{N}])""",
    )

    /** Ir a una dirección («ve a amazon.com», «go to google.com»): solo cuenta si lo escrito es una dirección. */
    private val verboIr = Regex(
        """(?<![\p{L}\p{N}])(?:ve a|ve al|vete a|ir a|ir al|entra a|entra al|entra en|entrar a|abre|abreme|abrir|visita|""" +
            """navega a|llevame a|go to|open|visit|navigate to|take me to)(?![\p{L}\p{N}])""",
    )

    /**
     * Rótulos de un campo de mensaje, comentario o publicación: ahí NUNCA se presiona nada (aunque diga «buscar»). Con
     * dudas («Buscar mensajes»), también: mejor no enviar que enviar algo que no era una búsqueda.
     */
    private val pistasMensaje = listOf(
        "meta ai", "pregunta", "gemini", "chatgpt", "copilot", "asistente", "assistant",
        "mensaje", "message", "chat", "responder", "reply", "comentario", "comment", "publica", "post", "tweet",
        "escribe algo", "write something", "que estas pensando", "on your mind", "caption", "descripcion", "description",
        "nota", "note", "correo", "email", "asunto", "subject", "para:", "to:",
    )

    /** ¿El rótulo del campo dice que es de un mensaje, comentario o publicación? */
    fun campoEsMensaje(etiqueta: String): Boolean {
        val baja = plano(etiqueta)
        return pistasMensaje.any { it in baja } || campoDeAsistente(etiqueta)
    }

    /**
     * ¿La [meta] de la persona pide BUSCAR (o IR a una dirección) lo que se escribió ([texto])? Buscar: un verbo de
     * buscar en la meta. Ir: un verbo de ir o abrir, y solo si [texto] es una dirección web.
     */
    fun pideEnviar(texto: String, meta: String): Boolean {
        val m = plano(meta).replace(Regex("""[^\p{L}\p{N}.]+"""), " ")
        if (verboBuscar.containsMatchIn(m)) return true
        return esUrl(texto.trim()) && verboIr.containsMatchIn(m)
    }

    /**
     * Tras escribir [texto] en el campo [etiquetaCampo]: ¿la guía presiona «Buscar» o «Ir» sola? Solo si se escribió
     * de verdad (el campo es de dirección o búsqueda y [decidir] dijo ESCRIBIR), el campo no es de un mensaje y la
     * meta lo pidió. Lo de los chats y borradores sigue yendo al teclado, nunca se envía.
     */
    fun enviarTrasEscribir(texto: String, etiquetaCampo: String, meta: String): Boolean =
        decidir(texto, etiquetaCampo, meta) == Destino.ESCRIBIR && !campoEsMensaje(etiquetaCampo) && pideEnviar(texto, meta)

    private fun plano(texto: String): String =
        Normalizer.normalize(texto.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(Regex("""\p{M}+"""), "")
}
