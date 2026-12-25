package com.titanskeyboard.keyboard

/** Lo que parece una clave no sale del teléfono, en un solo lugar y comprobable sin teléfono. */
object ReglasClave {
    /** Prefijos conocidos de claves y fichas (OpenAI, Groq, Google, GitHub, Slack, AWS, Hugging Face, JWT…). */
    private val prefijoClave = Regex(
        """(?<![A-Za-z0-9])(sk-|sk_|rk_|pk_|gsk_|AIza|ghp_|gho_|ghu_|ghs_|github_pat_|xox[abposr]-|AKIA|ASIA|hf_|glpat-|eyJ[A-Za-z0-9_-]{8,}\.)[A-Za-z0-9_\-]{4,}""",
    )
    /** Un «código» largo sin espacios, con letras y cifras (32 o más caracteres de los que usan las claves). */
    private val codigoLargo = Regex("""[A-Za-z0-9_\-+/=.:]{32,}""")

    /** v0.2.6: ¿el texto parece una clave, una ficha o una contraseña? Prefiere equivocarse a favor de no enviar. */
    fun pareceClave(texto: String): Boolean {
        if (prefijoClave.containsMatchIn(texto)) return true
        return codigoLargo.findAll(texto).any { m ->
            val v = m.value
            !v.startsWith("http") && v.any { it.isDigit() } && v.any { it.isLetter() }
        }
    }
}
