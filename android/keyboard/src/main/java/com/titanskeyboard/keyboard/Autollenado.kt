package com.titanskeyboard.keyboard

import android.content.SharedPreferences
import android.text.InputType

/**
 * 1.2.0 · Ajuste «Autocompletar de contraseñas y códigos» (encendido de fábrica). Lo leen el teclado y la
 * pantalla de Ajustes. Apagado: ni sugerencias del gestor de contraseñas en la barra ni chip «Pegar código».
 */
object AjustesAutollenado {
    const val CLAVE = "autocompletar_claves_codigos"

    fun encendido(preferencias: SharedPreferences): Boolean = preferencias.getBoolean(CLAVE, true)

    fun guardar(preferencias: SharedPreferences, valor: Boolean) {
        preferencias.edit().putBoolean(CLAVE, valor).apply()
    }
}

/**
 * 1.2.0 · Decide dónde se muestran las sugerencias del gestor de contraseñas (Google, Samsung Pass, Proton Pass…)
 * y el chip «Pegar código». Lógica pura, probada en JUnit; la capa Android solo le pasa datos del campo.
 *
 * Las sugerencias del gestor las dibuja el propio gestor dentro de la barra: el teclado nunca recibe el usuario
 * ni la contraseña. Por eso sí pueden salir en un campo de contraseña. El chip del código sí lo lee el teclado
 * del portapapeles, así que tiene reglas más estrictas (nunca en contraseñas ni en campos sensibles que no
 * piden un código).
 */
internal object ReglasAutollenado {
    /** Estado del teclado y del ajuste en este momento (nunca el texto del campo). */
    data class Estado(
        val encendido: Boolean,
        val privado: Boolean,
        val visible: Boolean,
        val bloqueado: Boolean,
    ) {
        val apto: Boolean get() = encendido && !privado && visible && !bloqueado
    }

    /** Pistas de un campo que pide un código de verificación (en inglés y español, sin acentos). */
    private val pistasCodigo = Regex(
        """\b(?:otp|otp ?code|one ?time (?:code|password|passcode)|sms ?otp ?code|sms code|verification|verify|""" +
            """verificacion|verificar|code|codigo|2fa|mfa|two factor|dos pasos|auth code|""" +
            """confirmation code|codigo de confirmacion|token)\b""",
    )

    /**
     * Revisión 1.2.0: campos donde el chip NUNCA sale, aunque la pista diga «code» o «verify»: datos de tarjeta,
     * SSN, cuentas bancarias, impuestos y fecha de nacimiento («Security code» de una tarjeta es el CVV).
     */
    private val nuncaChip = Regex(
        """\b(?:cvv\d*|cvc|csc|cid|card|cards|tarjeta|tarjetas|ssn|seguro social|social security|""" +
            """account number|account no|acct|numero de cuenta|cuenta bancaria|bank account|routing|""" +
            """tax ?id|itin|ein|dob|nacimiento|birth|birthday|security code|codigo de seguridad|""" +
            """pin)\b""",
    )

    /**
     * Revisión 1.2.0: «code» que no es un código de verificación (postal, de área, de país, promoción, cupón,
     * descuento, referido, regalo). Estos campos no cuentan como de código y tampoco llevan chip.
     */
    private val otrosCodigos = Regex(
        """\b(?:zip|postal|post|promo|promotional|coupon|cupon|area|country|discount|referral|gift|invite|""" +
            """invitation|voucher)\s*codes?\b|\bcodigo (?:postal|de area|de pais|promocional|de descuento|""" +
            """de cupon|de regalo|de referido)\b|\b(?:coupon|cupon|promo|zip|zipcode|postcode|cupones)\b""",
    )

    /** Revisión 1.2.0: montos (una app podría sembrar «500000» en el portapapeles para que se pegue como monto). */
    private val pistasMonto = Regex("""\b(?:amount|monto|importe|cantidad|precio|price|total|pago|payment|tip|propina)\b""")

    /** ¿El campo pide un monto o acepta decimales o signo? */
    fun esCampoMonto(tipo: Int, pistas: String): Boolean {
        if (tipo and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_NUMBER &&
            tipo and (InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED) != 0
        ) return true
        return '$' in pistas || pistasMonto.containsMatchIn(PoliticaEditor.normalizarPista(pistas))
    }

    /** Pista de un campo donde el chip nunca sale (tarjeta, SSN, cuenta…) o que pide otro tipo de «código». */
    fun pistaSinChip(pistas: String): Boolean {
        if (pistas.isBlank()) return false
        val normal = PoliticaEditor.normalizarPista(pistas)
        return nuncaChip.containsMatchIn(normal) || otrosCodigos.containsMatchIn(normal)
    }

    /** Campo de contraseña (texto, web, visible) o PIN numérico oculto. */
    fun esClave(tipo: Int): Boolean {
        val clase = tipo and InputType.TYPE_MASK_CLASS
        val variacion = tipo and InputType.TYPE_MASK_VARIATION
        return when (clase) {
            InputType.TYPE_CLASS_TEXT -> variacion == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variacion == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variacion == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variacion == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    /** ¿El campo pide un código? Por sus pistas (texto de ayuda, etiqueta o nombre: p. ej. «smsOTPCode»). */
    fun esCampoCodigo(pistas: String): Boolean {
        if (pistas.isBlank()) return false
        val normal = PoliticaEditor.normalizarPista(pistas)
        if (otrosCodigos.containsMatchIn(normal)) return false
        return pistasCodigo.containsMatchIn(normal)
    }

    /** Sugerencias del gestor de contraseñas en la barra: en cualquier campo donde se escribe, también contraseñas. */
    fun sugerenciasGestor(estado: Estado, tipo: Int): Boolean =
        estado.apto && tipo and InputType.TYPE_MASK_CLASS != 0

    /**
     * Chip «Pegar código»: nunca en contraseñas ni PIN; sí en un campo que pide un código, y en los demás
     * campos de texto o número solo si no son sensibles (tarjeta, SSN, cuenta…).
     */
    fun chipCodigo(estado: Estado, tipo: Int, pistas: String): Boolean {
        if (!estado.apto || esClave(tipo)) return false
        val clase = tipo and InputType.TYPE_MASK_CLASS
        if (clase == 0) return false
        // Lista dura antes que todo: tarjeta, SSN, cuentas, fecha de nacimiento, postal, cupón…
        if (pistaSinChip(pistas)) return false
        val codigo = esCampoCodigo(pistas)
        if (codigo) return clase == InputType.TYPE_CLASS_TEXT || clase == InputType.TYPE_CLASS_NUMBER ||
            clase == InputType.TYPE_CLASS_PHONE
        val texto = clase == InputType.TYPE_CLASS_TEXT || clase == InputType.TYPE_CLASS_NUMBER
        return texto && !PoliticaEditor.esSensible(pistas) && !esCampoMonto(tipo, pistas)
    }
}

/**
 * 1.2.0 · Código de verificación copiado. Solo vale un texto que es SOLO un código de 4 a 8 dígitos: «123456»,
 * «123 456» o «123-456» (guion o espacio justo en el medio) o «G-123456». Copiado hace 2 minutos o menos según
 * la hora del propio portapapeles (reloj de pared o de arranque); sin hora, no se muestra. Nunca si el portapapeles lo marcó como privado.
 * No se guarda en ningún lado: vive solo en el chip hasta pegarlo, cambiar de campo o que pasen los 2 minutos.
 */
internal object CodigoCopiado {
    const val VIGENCIA_MS = 2 * 60 * 1000L
    /** Holgura por si el reloj del portapapeles va un poco adelante. */
    private const val ADELANTO_MS = 5_000L
    private const val MAXIMO_TEXTO = 16

    private val solo = Regex("""[0-9]{4,8}""")
    private val partido = Regex("""([0-9]{2,4})[ \-]([0-9]{2,4})""")
    private val conLetra = Regex("""[A-Z]-([0-9]{4,8})""")

    /**
     * Milisegundos que le quedan al chip, o null si no vale. Revisión 1.2.0: Android pone la hora del portapapeles
     * con el reloj de pared (`System.currentTimeMillis`, ≈ 1.7e12) y algunas versiones podrían usar el tiempo desde
     * el arranque (`SystemClock.elapsedRealtime`). Las dos bases están separadas por décadas, así que se acepta si
     * cae en la ventana de 2 minutos (con 5 s de holgura hacia adelante) en cualquiera de las dos, y lo que queda se
     * cuenta con la base que coincidió.
     */
    fun restante(copiadoEn: Long?, ahoraPared: Long, ahoraArranque: Long): Long? {
        if (copiadoEn == null || copiadoEn <= 0L) return null
        for (ahora in longArrayOf(ahoraPared, ahoraArranque)) {
            val edad = ahora - copiadoEn
            if (edad in -ADELANTO_MS..VIGENCIA_MS) return VIGENCIA_MS - edad.coerceAtLeast(0L)
        }
        return null
    }

    fun vigente(copiadoEn: Long?, ahoraPared: Long, ahoraArranque: Long): Boolean =
        restante(copiadoEn, ahoraPared, ahoraArranque) != null

    /** Solo los dígitos del código, o null si el texto no es SOLO un código. */
    fun formato(texto: CharSequence?): String? {
        val limpio = texto?.toString()?.trim() ?: return null
        if (limpio.isEmpty() || limpio.length > MAXIMO_TEXTO) return null
        if (solo.matches(limpio)) return limpio
        partido.matchEntire(limpio)?.let { m ->
            val (a, b) = m.destructured
            // Separador central: las dos mitades iguales (12 34, 123-456, 1234 5678). Así «555-1234» (teléfono) no vale.
            return if (a.length == b.length) a + b else null
        }
        conLetra.matchEntire(limpio)?.let { return it.groupValues[1] }
        return null
    }

    /** El código a ofrecer, o null. Sensible o sin hora o vencido: null, sin mirar el texto. */
    fun extraer(texto: CharSequence?, sensible: Boolean, copiadoEn: Long?, ahoraPared: Long, ahoraArranque: Long): String? {
        if (sensible || !vigente(copiadoEn, ahoraPared, ahoraArranque)) return null
        return formato(texto)
    }
}

/**
 * 1.2.0 · Estilo de las sugerencias del gestor sin la biblioteca androidx.autofill (no está disponible sin
 * conexión). Son las mismas claves que escribe `UiVersions.newStylesBuilder()` de androidx.autofill 1.1.0, así el
 * gestor reconoce la versión 1 de la interfaz y dibuja sus sugerencias dentro de la barra.
 */
internal object EstiloAutollenado {
    const val CLAVE_VERSIONES = "androidx.autofill.inline.ui.version:key"
    const val VERSION_1 = "androidx.autofill.inline.ui.version:v1"
    const val ESTILO_V1 = "style_v1"
    const val ESTILO_CHIP = "chip_style"
    const val ESTILO_TITULO = "title_style"
    const val ESTILO_SUBTITULO = "subtitle_style"
    const val VISTA = "view_style"
    const val TEXTO = "text_view_style"
    const val FONDO = "background_color"
    const val COLOR_TEXTO = "text_color"
    const val RELLENO = "padding"

    /** Máximo de sugerencias que se piden al gestor (la fila se desplaza). */
    const val MAXIMO = 6
}
