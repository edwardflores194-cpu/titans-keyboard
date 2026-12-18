package com.titanskeyboard.keyboard.guia

import com.titanskeyboard.keyboard.Interfaz
import com.titanskeyboard.keyboard.ReglasVozMejorada

/**
 * 0.2.12 · Guía de pantalla: tapa lo privado de un texto ANTES de mandarlo a la IA o de decirlo en voz alta.
 * Pura (se prueba sin teléfono). Prefiere equivocarse a favor de tapar: claves y fichas, el Seguro Social,
 * números de tarjeta o de cuenta, códigos de 6 cifras o más y fechas de nacimiento. Se aplica además de lo que
 * ya filtra la lectura de la pantalla (PoliticaPantalla), también en el Modo abierto: las claves nunca salen.
 */
object OcultarDatos {
    val NUMERO get() = Interfaz.t("[número oculto]", "[hidden number]")
    val CLAVE get() = Interfaz.t("[clave oculta]", "[hidden key]")
    val FECHA get() = Interfaz.t("[fecha oculta]", "[hidden date]")

    /** Prefijos conocidos de claves (los mismos que mira ReglasVozMejorada.pareceClave). */
    private val prefijoClave = Regex(
        """(?<![A-Za-z0-9])(sk-|sk_|rk_|pk_|gsk_|xai-|AIza|ghp_|gho_|ghu_|ghs_|github_pat_|xox[abposr]-|AKIA|ASIA|hf_|glpat-|eyJ[A-Za-z0-9_-]{8,}\.)[A-Za-z0-9_\-.]{4,}""",
    )
    /** Un código largo sin espacios con letras y cifras (32 o más). */
    private val codigoLargo = Regex("""[A-Za-z0-9_\-+/=.:]{32,}""")
    private val seguroSocial = Regex("""(?<![\d\-])\d{3}[ \-.]\d{2}[ \-.]\d{4}(?![\d\-])""")
    /** 13 cifras o más con espacios, guiones o puntos (tarjeta, cuenta). */
    private val numeroLargo = Regex("""(?<!\d)(?:\d[ \-.]?){12,}\d(?!\d)""")
    /** 6 cifras seguidas o más (código, cuenta, PIN largo, Seguro Social sin guiones). */
    private val seisCifras = Regex("""\d{6,}""")
    /** Cuenta enmascarada que deja ver los últimos dígitos (****1234, xxxx-1234, ••••1234). */
    private val cuentaParcial = Regex("""(?:[*xX•●]{2,}[ \-]?)+\d{2,}""")
    private val fecha = Regex("""(?<!\d)(?:\d{1,2}[/\-.]\d{1,2}[/\-.](?:\d{4}|\d{2})|\d{4}-\d{1,2}-\d{1,2})(?!\d)""")
    private val pistaNacimiento = Regex(
        """nacimiento|nacido|nacida|birth|\bdob\b|\bd\.o\.b\b|born|fecha de nac""",
        RegexOption.IGNORE_CASE,
    )

    /** ¿El texto trae una clave o ficha? Entonces el elemento entero se tapa. */
    fun pareceClave(texto: String): Boolean =
        ReglasVozMejorada.pareceClave(texto) || prefijoClave.containsMatchIn(texto)

    /**
     * Tapa lo privado de [texto]. [nacimiento]: el elemento (o su vecino) habla de la fecha de nacimiento, así que
     * cualquier fecha se tapa.
     */
    fun limpiar(texto: String, nacimiento: Boolean = false): String {
        var t = texto
        t = prefijoClave.replace(t, CLAVE)
        t = codigoLargo.replace(t) { m ->
            val v = m.value
            if (!v.startsWith("http") && v.any { it.isDigit() } && v.any { it.isLetter() }) CLAVE else v
        }
        t = seguroSocial.replace(t, NUMERO)
        t = numeroLargo.replace(t, NUMERO)
        t = cuentaParcial.replace(t, NUMERO)
        t = seisCifras.replace(t, NUMERO)
        if (nacimiento || pistaNacimiento.containsMatchIn(t)) t = fecha.replace(t, FECHA)
        return t
    }

    /**
     * Limpia una lista de textos en orden; un texto que menciona el nacimiento tapa también las fechas del
     * siguiente (la etiqueta «Fecha de nacimiento» suele venir antes del valor).
     */
    fun limpiarLista(textos: List<String>): List<String> {
        var anteriorNacimiento = false
        return textos.map { texto ->
            val limpio = limpiar(texto, anteriorNacimiento)
            anteriorNacimiento = pistaNacimiento.containsMatchIn(texto)
            limpio
        }
    }
}
