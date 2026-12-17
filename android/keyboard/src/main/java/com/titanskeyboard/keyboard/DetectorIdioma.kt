package com.titanskeyboard.keyboard

import java.util.Locale

/** v0.2.3 · C2: adivina si un texto está en español o en inglés para escoger la voz local. Sin red. */
object DetectorIdioma {
    private val palabra = Regex("""\p{L}+""")
    private val espanol = setOf(
        "que", "de", "el", "la", "los", "las", "y", "en", "es", "por", "para", "con", "no", "una", "un", "lo",
        "se", "del", "al", "como", "pero", "más", "mi", "tu", "te", "me", "está", "estoy", "hola", "gracias", "sí",
    )
    private val ingles = setOf(
        "the", "and", "is", "you", "to", "of", "that", "it", "for", "with", "this", "are", "be", "have", "i",
        "my", "your", "on", "at", "we", "was", "will", "can", "hello", "thanks", "yes", "not",
    )

    fun de(texto: String, porDefecto: Idioma = Idioma.ES): Idioma {
        var es = texto.count { it in "ñÑáéíóúÁÉÍÓÚ¿¡" } * 2
        var en = 0
        for (m in palabra.findAll(texto.take(2_000))) {
            val valor = m.value.lowercase(Locale.ROOT)
            if (valor in espanol) es++
            if (valor in ingles) en++
        }
        return when {
            es > en -> Idioma.ES
            en > es -> Idioma.EN
            else -> porDefecto
        }
    }
}
