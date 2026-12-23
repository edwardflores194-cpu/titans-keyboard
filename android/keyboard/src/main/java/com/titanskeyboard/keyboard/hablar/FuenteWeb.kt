package com.titanskeyboard.keyboard.hablar

import java.net.URI

/** 1.5.0 · ¿Puede buscar en Internet «Hablar con la IA»? */
enum class EstadoBusqueda { LISTA, APAGADA, SIN_IA }

/** 1.5.0 · Una página que trajo una búsqueda hecha por el propio teclado (Ollama Cloud). Todo es dato de Internet. */
data class PaginaWeb(val fuente: FuenteWeb, val texto: String)

/**
 * 1.5.0 · Una página que la IA citó. El título y la dirección vienen de Internet: son datos, así que se muestra siempre el
 * [sitio] de verdad al lado del título, y solo se acepta http(s) sin usuario escondido en la dirección.
 */
data class FuenteWeb(val titulo: String, val url: String, val sitio: String) {
    companion object {
        /** Anthropic pide enseñar la fuente de cada cita: el tope solo evita una lista sin fin (la tarjeta se desliza). */
        const val MAXIMAS = 20
        private const val MAXIMO_TITULO = 120

        private val partes = Regex("""^(https?://[^/?#]*)(.*)$""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val porcentajeSuelto = Regex("%(?![0-9A-Fa-f]{2})")

        /**
         * Muchas páginas de verdad traen «|», espacios o corchetes en la dirección, que [URI] no acepta: se escapan en vez de
         * perder la fuente. Solo después del sitio; el sitio nunca se toca.
         */
        private fun escapar(url: String): String {
            val (sitio, resto) = partes.find(url)?.destructured ?: return url
            return sitio + buildString {
                for (c in porcentajeSuelto.replace(resto, "%25")) if (c in " \"<>[]^`{|}") append("%%%02X".format(c.code)) else append(c)
            }
        }

        fun de(titulo: String?, url: String?): FuenteWeb? {
            val limpia = url?.trim()?.takeIf { it.length <= 2_000 }?.let(::escapar) ?: return null
            val uri = try { URI(limpia) } catch (_: Exception) { return null }
            if (uri.scheme?.lowercase() !in setOf("https", "http") || uri.rawUserInfo != null) return null
            val sitio = uri.host?.lowercase()?.removePrefix("www.")?.takeIf { it.isNotBlank() } ?: return null
            // Sin caracteres invisibles ni los que voltean la dirección del texto.
            val visible = titulo.orEmpty().filter { !it.isISOControl() && it.category != CharCategory.FORMAT }
                .replace(Regex("""\s+"""), " ").trim()
            return FuenteWeb(if (visible.length > MAXIMO_TITULO) visible.take(MAXIMO_TITULO).trimEnd() + "…" else visible.ifEmpty { sitio }, limpia, sitio)
        }
    }
}
