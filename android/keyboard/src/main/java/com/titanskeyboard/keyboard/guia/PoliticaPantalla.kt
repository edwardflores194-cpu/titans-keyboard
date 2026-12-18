package com.titanskeyboard.keyboard.guia

import com.titanskeyboard.keyboard.PoliticaAprendizaje
import com.titanskeyboard.keyboard.PoliticaEditor
import com.titanskeyboard.keyboard.ReglasVozMejorada

/**
 * v0.2.12 · Guía de pantalla · Qué se puede leer y qué sale hacia la IA, en un solo lugar y sin Android
 * (se prueba en PoliticaPantallaTest).
 *
 * Modo seguro (de fábrica, siempre el predeterminado):
 * - No lee apps de bancos, pagos, billeteras, inversiones ni cripto ([PAQUETES_FINANZAS] + palabras del
 *   nombre del paquete + la lista propia del usuario), ni Ajustes de Android, permisos, la barra del sistema
 *   ni administradores de contraseñas ([PAQUETES_SISTEMA]).
 * - De los campos sensibles (pistas de [PoliticaEditor.esSensible] / [PoliticaAprendizaje.pistaSinAprender])
 *   solo dice que hay un campo privado, nunca su contenido.
 * - Quita del texto lo que parezca clave, SSN, tarjeta o cuenta, códigos de 6 cifras y fechas de nacimiento.
 *
 * Modo abierto (apagado de fábrica): quita las listas de apps y de campos, pero SIEMPRE:
 * - nunca lee el contenido de campos de contraseña (isPassword),
 * - nunca manda lo que [ReglasVozMejorada.pareceClave] detecta (claves de API, fichas, códigos largos),
 * - nunca lee la propia app del teclado (así una pantalla maliciosa no puede guiar a encender el Modo abierto).
 *
 * Android ya impide leer el contenido de lo que él mismo enmascara; FLAG_SECURE NO se puede detectar desde
 * Accesibilidad, por eso en Modo seguro las apps de bancos van por lista.
 */
object PoliticaPantalla {
    /** Bancos, pagos, billeteras, inversiones, cripto y crédito (EE. UU. y Latinoamérica). Ampliable por el usuario. */
    val PAQUETES_FINANZAS: Set<String> = setOf(
        "com.pnc.ecommerce.mobile", // PNC
        "com.chase.sig.android", // Chase
        "com.infonow.bofa", // Bank of America
        "com.wf.wellsfargomobile", // Wells Fargo
        "com.squareup.cash", // Cash App
        "com.venmo", // Venmo
        "com.zellepay.zelle", // Zelle
        "com.paypal.android.p2pmobile", // PayPal
        "com.current.app", // Current
        "com.konylabs.capitalone", // Capital One
        "com.citi.citimobile", // Citi
        "com.coinbase.android", // Coinbase
        "com.robinhood.android", // Robinhood
        "com.discoverfinancial.mobile", // Discover
        "com.americanexpress.android.acctsvcs.us", // American Express
        "com.usbank.mobilebanking", // U.S. Bank
        "com.onedebit.chime", // Chime
        "com.ally.mobilebanking", // Ally
        "com.sofi.mobile", // SoFi
        "com.tdbank", // TD Bank
        "com.truist.mobile", // Truist
        "com.navyfederal.android", // Navy Federal
        "com.creditkarma.mobile", // Credit Karma
        "com.experian.android", // Experian
        "com.google.android.apps.walletnfcrel", // Google Wallet
        "com.samsung.android.spay", // Samsung Wallet
        "com.binance.dev", // Binance
        "co.mona.android", // Crypto.com
        "org.dayup.stocks", // Webull
        "com.fidelity.android", // Fidelity
        "com.schwab.mobile", // Schwab
        "com.etrade.mobilepro.activity", // E*TRADE
        "io.metamask", // MetaMask
        "com.wallet.crypto.trustapp", // Trust Wallet
        "com.intuit.turbo", // TurboTax
        "com.irs2go", // IRS2Go
    )

    /** Ajustes, permisos, barra del sistema, cuentas de Google y administradores de contraseñas. */
    val PAQUETES_SISTEMA: Set<String> = setOf(
        "com.android.settings",
        "com.samsung.android.settings",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.systemui",
        "com.google.android.gms",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.x8bit.bitwarden",
        "com.agilebits.onepassword",
        "com.onepassword.android",
        "com.lastpass.lpandroid",
        "com.dashlane",
        "me.proton.android.pass",
        "proton.android.pass",
        "com.kunzisoft.keepass.free",
        "com.kunzisoft.keepass.libre",
        "keepass2android.keepass2android",
        "com.samsung.android.samsungpassautofill",
    )

    /** Partes del nombre del paquete que delatan una app de dinero (p. ej. «com.mibanco.app», «xyz.wallet»). */
    private val palabrasFinanzas = Regex("""(?:^|[._])[a-z0-9]*(?:bank|banco|bancaria|wallet|billetera|crypto|cripto|brokerage|creditunion)[a-z0-9]*(?:[._]|$)""")

    /** Prefijos del propio teclado (y de Exclusive Atlas, que lo integra). */
    private val prefijosPropios = listOf("com.titanskeyboard.")

    enum class Decision { LEER, APP_SENSIBLE, SISTEMA_O_CLAVES, PROPIA_APP }

    /** ¿Se puede leer la ventana de [paquete]? [propio]: el paquete de esta app. [extra]: lista propia del usuario. */
    fun ventana(paquete: String?, modoAbierto: Boolean, propio: String = "", extra: Set<String> = emptySet()): Decision {
        val p = paquete?.trim()?.lowercase().orEmpty()
        if (p.isEmpty()) return if (modoAbierto) Decision.LEER else Decision.SISTEMA_O_CLAVES
        if ((propio.isNotEmpty() && p == propio.lowercase()) || prefijosPropios.any { p.startsWith(it) }) return Decision.PROPIA_APP
        if (modoAbierto) return Decision.LEER
        if (p in PAQUETES_SISTEMA) return Decision.SISTEMA_O_CLAVES
        if (p in PAQUETES_FINANZAS || extra.any { it.trim().lowercase() == p } || palabrasFinanzas.containsMatchIn(p)) {
            return Decision.APP_SENSIBLE
        }
        return Decision.LEER
    }

    /** Cómo se trata un campo de texto. */
    enum class Campo { NORMAL, PRIVADO, CONTRASENA }

    /**
     * [contrasena]: Android dice que es de contraseña (isPassword) → nunca se lee su contenido, en ningún modo.
     * [pistas]: la pista, la etiqueta y la descripción del campo juntas. Modo seguro: si suenan sensibles
     * (clave, PIN, SSN, tarjeta, fecha de nacimiento, cuenta, respuesta de seguridad…) → [Campo.PRIVADO].
     */
    fun campo(contrasena: Boolean, pistas: String, modoAbierto: Boolean): Campo = when {
        contrasena -> Campo.CONTRASENA
        modoAbierto -> Campo.NORMAL
        pistas.isNotBlank() && (PoliticaEditor.esSensible(pistas) || PoliticaAprendizaje.pistaSinAprender(pistas)) -> Campo.PRIVADO
        else -> Campo.NORMAL
    }

    /** ¿Un texto que no es campo (etiqueta, botón) suena a dato privado? En Modo seguro se oculta entero. */
    fun textoSensible(texto: String, modoAbierto: Boolean): Boolean = !modoAbierto && dichoSecreto.containsMatchIn(texto)

    private val dichoSecreto = Regex(
        """(?<![\p{L}\d])(clave|contraseña|contrasena|password|passcode|pin|nip|cvv|cvc|código|codigo|code)(?![\p{L}\d])\s*(es(?!\p{L})|is(?!\p{L})|:|=)\s*\S+""",
        RegexOption.IGNORE_CASE,
    )

    // Lo que se tapa dentro del texto (Modo seguro). Mismos criterios que DatosPrivados.
    private val numeroLargo = Regex("""(?<!\d)(?:\d[ \-.]?){12,}\d(?!\d)""")
    private val seguroSocial = Regex("""(?<!\d)\d{3}[ \-.]?\d{2}[ \-.]?\d{4}(?!\d)""")
    private val seisCifras = Regex("""(?<!\d)\d{6,}(?!\d)""")
    private val nacimiento = Regex(
        """(?i)(fecha de nacimiento|nacimiento|nacido|nació|date of birth|birth ?date|birthday|born|\bdob\b)\W{0,4}""" +
            """(\d{1,4}[/\-.]\d{1,2}[/\-.]\d{1,4}|\d{1,2} de \p{L}+ de \d{4}|\p{L}+ \d{1,2},? \d{4})""",
    )
    private val fragmento = Regex("""\S+""")

    const val OCULTO_CLAVE = "[clave oculta]"
    const val OCULTO_DATO = "[dato privado]"

    /**
     * Limpia el texto que va a la IA. Siempre (los dos modos): cada «palabra» que parece clave o ficha
     * ([ReglasVozMejorada.pareceClave]) se cambia por [OCULTO_CLAVE]. Modo seguro además: tarjetas y cuentas
     * (13+ cifras), SSN, series de 6+ cifras (códigos) y fechas de nacimiento → [OCULTO_DATO].
     */
    fun limpiar(texto: String, modoAbierto: Boolean): String {
        var limpio = fragmento.replace(texto) { m -> if (ReglasVozMejorada.pareceClave(m.value)) OCULTO_CLAVE else m.value }
        if (ReglasVozMejorada.pareceClave(limpio)) limpio = OCULTO_CLAVE // p. ej. una clave partida con espacios raros
        if (modoAbierto) return limpio
        limpio = nacimiento.replace(limpio) { m -> m.groupValues[1] + " " + OCULTO_DATO }
        limpio = numeroLargo.replace(limpio, OCULTO_DATO)
        limpio = seguroSocial.replace(limpio, OCULTO_DATO)
        limpio = seisCifras.replace(limpio, OCULTO_DATO)
        return limpio
    }

    /**
     * Revisión final antes de escribir una dirección o búsqueda en un campo ([FuentePantalla.escribirDireccion]).
     * Constructor 2 decide antes con EscrituraWeb; esto es la segunda llave del servicio.
     */
    fun escrituraPermitida(texto: String, campo: Campo, editable: Boolean): Boolean {
        if (!editable || campo != Campo.NORMAL) return false
        val t = texto.trim()
        if (t.isEmpty() || t.length > 2_000 || '\n' in t || '\r' in t) return false
        if (ReglasVozMejorada.pareceClave(t)) return false
        if (numeroLargo.containsMatchIn(t) || seguroSocial.containsMatchIn(t) || dichoSecreto.containsMatchIn(t)) return false
        return true
    }
}
