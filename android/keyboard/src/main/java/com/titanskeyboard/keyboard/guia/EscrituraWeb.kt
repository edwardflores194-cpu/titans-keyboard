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

    /** ¿La etiqueta (texto, pista o descripción) del campo dice que es de dirección web o de búsqueda? */
    fun campoEsWeb(etiqueta: String): Boolean {
        val baja = etiqueta.lowercase(Locale.ROOT)
        return pistasCampoWeb.any { it in baja }
    }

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

    private fun plano(texto: String): String =
        Normalizer.normalize(texto.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(Regex("""\p{M}+"""), "")
}
