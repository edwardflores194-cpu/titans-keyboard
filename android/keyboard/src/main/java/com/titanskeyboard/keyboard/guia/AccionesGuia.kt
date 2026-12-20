package com.titanskeyboard.keyboard.guia

import com.titanskeyboard.keyboard.Interfaz
import java.text.Normalizer
import java.util.Locale

/**
 * 1.2.0 · Guía de pantalla que ACTÚA: lo que puede hacer en la pantalla, sin Android (se prueba en AccionesGuiaTest).
 *
 * Solo cinco cosas: abrir una app por su nombre (con el lanzador, sin tocar nada dentro), Atrás, Inicio, desplazar
 * y tocar un elemento que la guía ya leyó y marcó con el círculo (ACTION_CLICK sobre ese nodo, nunca coordenadas
 * ni gestos). Quién decide si se hace: [PoliticaAcciones] (dos llaves: el bucle antes y el servicio otra vez con el
 * nodo fresco), [RitmoAcciones] (1 por segundo, 30 por guía, sin insistir) e [Impedimento] (bloqueado, privado,
 * llamada).
 */
sealed class AccionPantalla {
    /** [porIA]: la pidió la IA (puede venir manipulada por la pantalla), no la voz de la persona. */
    data class AbrirApp(val nombre: String, val porIA: Boolean = false) : AccionPantalla()
    /**
     * [indice]: el de la última lectura DE LA GUÍA (la que se marcó con el círculo). [texto]: lo que se anunció o se
     * confirmó; el servicio exige que el nodo fresco diga exactamente eso (así una lectura intercalada no cambia qué
     * se toca).
     */
    data class Tocar(val indice: Int, val texto: String) : AccionPantalla()
    data object Atras : AccionPantalla()
    data object Inicio : AccionPantalla()
    data class Desplazar(val abajo: Boolean) : AccionPantalla()
    /**
     * 1.3.0 · «Buscar» con la tecla del teclado (ACTION_IME_ENTER) en el campo de dirección o de búsqueda [indice]
     * donde la guía acaba de escribir [texto] (aprobado por [EscrituraWeb]). Nunca en un campo de mensaje. El servicio
     * vuelve a mirarlo con el nodo fresco ([Revalidar.enviar]).
     */
    data class Enviar(val indice: Int, val texto: String) : AccionPantalla()
}

/**
 * Lo que pasó al intentar una acción. [detalle]: el nombre de la app abierta (solo con [Estado.HECHO] al abrir).
 * 1.3.0 · Con [Estado.NO_ENCONTRADA] al abrir: [parecidas] (hasta 3 nombres de apps que sí vio, solo en memoria, para
 * decirlo en voz) y [appsVistas] (cuántas apps vio; 0 = Android no le dejó ver ninguna; -1 = no se sabe).
 */
data class ResultadoAccion(
    val estado: Estado,
    val detalle: String = "",
    val parecidas: List<String> = emptyList(),
    val appsVistas: Int = -1,
    /** 1.3.0 (revisión) · Con [Estado.NO_ENCONTRADA]: varias apps encajan igual («insta»); [parecidas] son esas. */
    val empate: Boolean = false,
) {
    enum class Estado {
        HECHO,
        /** La política no lo deja (segunda llave del servicio). */
        BLOQUEADA,
        /** Falta el «sí» (Modo seguro, algo delicado). */
        FALTA_SI,
        /** No hay app con ese nombre. */
        NO_ENCONTRADA,
        /** El elemento ya no está, cambió o Android no lo hizo. */
        NO_SE_PUDO,
        SIN_SERVICIO,
    }

    companion object {
        val HECHO = ResultadoAccion(Estado.HECHO)
        val BLOQUEADA = ResultadoAccion(Estado.BLOQUEADA)
        val FALTA_SI = ResultadoAccion(Estado.FALTA_SI)
        val NO_ENCONTRADA = ResultadoAccion(Estado.NO_ENCONTRADA)
        val NO_SE_PUDO = ResultadoAccion(Estado.NO_SE_PUDO)
        val SIN_SERVICIO = ResultadoAccion(Estado.SIN_SERVICIO)
    }
}

/** Por qué la guía no actúa en este momento (no hace NADA, ni con «sí»). */
enum class Impedimento { BLOQUEADO, PRIVADO, LLAMADA }

/** Lo que la guía sabe de la pantalla leída además de sus elementos (nunca se manda a la IA). */
data class ContextoPantalla(
    val paquete: String = "",
    val modoAbierto: Boolean = false,
    val extra: Set<String> = emptySet(),
    /**
     * 1.3.0 (revisión) · Sesión del oído vivo: lo delicado (enviar, borrar, llamar, publicar, confirmar, permitir…)
     * SIEMPRE pide «sí», como en Modo seguro, aunque el Modo abierto esté encendido (una voz ajena puede dar órdenes).
     */
    val delicadoPregunta: Boolean = false,
) {
    /** ¿Lo delicado se hace sin preguntar? Solo en Modo abierto y fuera del oído vivo. */
    val delicadoLibre: Boolean get() = modoAbierto && !delicadoPregunta
}

/**
 * Qué se puede tocar. Puro. Tres respuestas: [Permiso.LIBRE] (se hace), [Permiso.PREGUNTAR] (Modo seguro, algo
 * delicado: hace falta el «sí») y [Permiso.BLOQUEADO] (nunca, en ningún modo: lo toca la persona).
 *
 * Siempre bloqueado (también en Modo abierto):
 * - pantallas de contraseña, PIN o código (un campo de contraseña o sensible, o frases como «código de verificación»);
 * - dinero: apps de bancos, pagos, billeteras, inversiones y cripto ([PoliticaPantalla.PAQUETES_FINANZAS], palabras
 *   del paquete y la lista propia), pantallas de pago o compra («Finalizar compra», «Método de pago»…) y botones de
 *   pagar, comprar, transferir, enviar dinero, donar…;
 * - Ajustes de Android (incluidos Seguridad y Accesibilidad), permisos, instalador, administradores de contraseñas
 *   ([PoliticaPantalla.PAQUETES_SISTEMA]) y botones de seguridad o Accesibilidad;
 * - desinstalar;
 * - la propia app del teclado.
 * Delicado (Modo seguro pregunta; Modo abierto lo hace): enviar, eliminar, borrar, confirmar, aceptar, permitir,
 * cerrar sesión, publicar, compartir, llamar.
 */
object PoliticaAcciones {
    enum class Permiso { LIBRE, PREGUNTAR, BLOQUEADO }
    enum class Motivo { NINGUNO, DELICADO, CLAVE, DINERO, SISTEMA, DESINSTALAR, PROPIA_APP, SIN_NOMBRE }
    data class Veredicto(val permiso: Permiso, val motivo: Motivo)

    private val libre = Veredicto(Permiso.LIBRE, Motivo.NINGUNO)

    /** Hasta este largo un texto se trata como el rótulo de un botón (más largo: es contenido, como una fila de chat). */
    const val ROTULO_CORTO = 60
    /** Hasta este largo un texto cuenta para reconocer una pantalla de claves o de pago. */
    const val TEXTO_PANTALLA = 80

    private fun frases(vararg lista: String): Regex {
        val cuerpo = lista.joinToString("|") { Regex.escape(it).replace(" ", "\\E\\s+\\Q") }
        return Regex("""(?<![\p{L}\p{N}])(?:$cuerpo)(?![\p{L}\p{N}])""")
    }

    /** Botones que mueven dinero (siempre bloqueados, se miran en el texto entero). */
    private val dinero = frases(
        "pagar", "paga", "pago", "pagos", "pay", "pay now", "payment", "payments", "comprar", "compra ahora",
        "comprar ahora", "buy", "buy now", "transferir", "transfiere", "transferencia", "transfer", "enviar dinero",
        "send money", "request money", "pedir dinero", "solicitar dinero", "checkout", "check out", "finalizar compra",
        "realizar pedido", "hacer pedido", "place order", "place your order", "confirmar pedido", "confirmar pago",
        "confirm payment", "donar", "donate", "agregar fondos", "add funds", "add money", "agregar dinero",
        "cash out", "retirar", "withdraw", "depositar", "deposit", "apostar", "bet", "suscribirme", "subscribe",
        "upgrade", "mejorar plan", "prueba gratis", "free trial", "cvv", "cvc", "numero de tarjeta", "card number",
        "propina", "agregar propina", "add tip", "tip", "recargar", "recarga", "top up", "renovar", "renew",
        "order now", "ordenar ahora", "pedir ahora", "pide ahora", "reservar y pagar", "book and pay", "rent", "alquilar",
    )

    /** Rótulos de una pantalla de pago o compra (cortos). */
    private val pantallaDinero = frases(
        "checkout", "finalizar compra", "realizar pedido", "place order", "place your order", "metodo de pago",
        "metodos de pago", "payment method", "payment methods", "total a pagar", "order total", "total del pedido",
        "confirmar pago", "confirm payment", "enviar dinero", "send money", "numero de tarjeta", "card number",
        "fecha de vencimiento", "expiration date", "cvv", "cvc", "pagar ahora", "pay now",
    )

    /** Frases de una pantalla de contraseña, PIN o código. */
    private val pantallaClave = frases(
        "contrasena", "contrasenas", "password", "passwords", "passcode", "tu clave", "clave de acceso", "ingresa tu clave",
        "introduce tu clave", "tu pin", "your pin", "enter pin", "enter your pin", "ingresa tu pin", "introduce tu pin",
        "pin code", "codigo pin", "nip", "codigo de verificacion", "codigo de seguridad", "codigo de acceso",
        "codigo que te enviamos", "codigo que enviamos", "ingresa el codigo", "introduce el codigo", "escribe el codigo",
        "verification code", "security code", "enter the code", "enter code", "one time", "one time code",
        "one time password", "otp", "2fa", "autenticacion de dos", "verificacion en dos", "two factor", "two step",
        "patron de desbloqueo", "unlock pattern", "huella digital", "fingerprint",
    )

    /** Botones delicados (se miran solo en rótulos cortos). */
    private val delicado = frases(
        "mover a la papelera", "move to trash", "papelera", "trash", "reenviar", "reenvia", "reenvialo", "forward",
        "submit", "enviar formulario", "descartar", "discard", "salir del grupo", "leave group", "exit group", "leave",
        "salir", "instalar", "install", "desactivar", "desactiva", "turn off", "deactivate", "disable", "unsubscribe",
        "darse de baja", "cancelar suscripcion", "cancel subscription",
        "enviar", "envia", "envialo", "send", "eliminar", "elimina", "delete", "borrar", "borra", "remove", "quitar",
        "confirmar", "confirma", "confirm", "aceptar", "acepto", "accept", "agree", "i agree", "estoy de acuerdo",
        "permitir", "permite", "allow", "while using the app", "only this time", "cerrar sesion", "salir de la cuenta",
        "log out", "logout", "sign out", "publicar", "publica", "post", "compartir", "share", "llamar", "llamada",
        "videollamada", "call", "video call", "voice call", "marcar", "dial", "reportar", "report", "bloquear", "block",
        "restablecer", "reset", "vaciar", "empty", "archivar", "archive", "responder a todos", "reply all",
    )

    /** Botones afirmativos genéricos: delicados si el diálogo (un texto corto de la pantalla) lo es. */
    private val afirmativo = frases(
        "ok", "okay", "si", "yes", "continuar", "continue", "listo", "done", "siguiente", "next", "aceptar", "accept",
        "entendido", "got it", "de acuerdo", "agree", "confirmar", "confirm", "proceder", "proceed", "hecho",
    )

    /** Pedir algo que cuesta (viajes, comida, reservas): con un precio en pantalla es dinero. */
    private val pedir = frases(
        "pedir", "pide", "ordenar", "ordena", "order", "request", "solicitar", "solicita", "reservar", "reserva",
        "book", "book now", "confirmar", "confirm", "elegir", "choose", "select", "seleccionar", "go", "ir",
    )

    /** Un precio en texto: $12, US$ 12, 12.50 USD, 12 dólares, € 3. Se mira en el texto original (con signos). */
    private val precio = Regex(
        """(?i)(?:US\$|\$|€|£|MX\$|USD|EUR)\s?\d|\d(?:[\d.,]*\d)?\s?(?:USD|EUR|d[oó]lares|dollars|pesos)(?![\p{L}])""",
    )

    /** Apps de viajes, comida y compras: un botón afirmativo o de pedir ahí puede costar dinero aunque no se vea el precio. */
    val PAQUETES_PEDIDOS: Set<String> = setOf(
        "com.ubercab", "com.ubercab.eats", "me.lyft.android", "com.dd.doordash", "com.grubhub.android",
        "com.instacart.client", "com.amazon.mShop.android.shopping", "com.walmart.android", "com.ebay.mobile",
        "com.einnovation.temu", "com.zzkko", "com.alibaba.aliexpresshd", "com.mercadolibre", "com.booking",
        "com.airbnb.android", "com.expedia.bookings", "com.target.ui", "com.contextlogic.wish",
    )

    private val desinstalar = frases("desinstalar", "desinstala", "uninstall", "eliminar app", "eliminar aplicacion",
        "delete app", "remove app", "forzar detencion", "force stop", "borrar datos", "clear data", "clear storage")

    /** Rótulos de seguridad del teléfono o de Accesibilidad (cortos). */
    private val seguridad = frases(
        "accesibilidad", "accessibility", "seguridad", "security", "privacidad", "privacy", "administrador del dispositivo",
        "administradores del dispositivo", "device admin", "device admin apps", "bloqueo de pantalla", "screen lock",
        "fuentes desconocidas", "unknown sources", "instalar apps desconocidas", "install unknown apps",
        "acceso especial", "special app access", "permisos", "permissions", "biometria", "biometrics",
        "titans keyboard", "modo abierto", "guia de pantalla", "screen guide",
    )

    private val sinTexto = setOf("boton sin texto", "unlabeled button")

    /** Minúsculas, sin acentos ni signos (para comparar en español e inglés). */
    fun normal(texto: String): String = Normalizer.normalize(texto.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(Regex("""\p{M}+"""), "")
        .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
        .trim()

    /** La pantalla entera: ¿se puede tocar algo en ella? [Motivo.NINGUNO] = sí (luego se mira el elemento). */
    fun pantalla(contexto: ContextoPantalla, elementos: List<Visible>): Motivo {
        when (PoliticaPantalla.ventana(contexto.paquete, modoAbierto = false, extra = contexto.extra)) {
            PoliticaPantalla.Decision.PROPIA_APP -> return Motivo.PROPIA_APP
            PoliticaPantalla.Decision.APP_SENSIBLE -> return Motivo.DINERO
            PoliticaPantalla.Decision.SISTEMA_O_CLAVES -> return Motivo.SISTEMA // también sin paquete conocido
            PoliticaPantalla.Decision.LEER -> Unit
        }
        if (elementos.any { it.sensible }) return Motivo.CLAVE
        for (e in elementos) {
            val t = normal(e.texto)
            if (t.isEmpty()) continue
            if ((e.esCampo || t.length <= TEXTO_PANTALLA) && pantallaClave.containsMatchIn(t)) return Motivo.CLAVE
        }
        for (e in elementos) {
            val t = normal(e.texto)
            if (t.isNotEmpty() && t.length <= TEXTO_PANTALLA && pantallaDinero.containsMatchIn(t)) return Motivo.DINERO
        }
        return Motivo.NINGUNO
    }

    /** ¿Se puede tocar [elemento] (de [elementos], la misma lectura)? */
    fun tocar(elemento: Visible, elementos: List<Visible>, contexto: ContextoPantalla): Veredicto {
        val enPantalla = pantalla(contexto, elementos)
        if (enPantalla != Motivo.NINGUNO) return Veredicto(Permiso.BLOQUEADO, enPantalla)
        if (!elemento.tocable && !elemento.esCampo) return Veredicto(Permiso.BLOQUEADO, Motivo.NINGUNO)
        val propio = porRotulo(elemento.texto, elemento.sensible, contexto.modoAbierto, contexto.delicadoLibre)
        if (propio.permiso == Permiso.BLOQUEADO || elemento.esCampo) return propio
        val t = normal(elemento.texto)
        if (t.length > ROTULO_CORTO) return propio
        val esAfirmativo = afirmativo.containsMatchIn(t)
        val esDelicado = delicado.containsMatchIn(t)
        val otros = elementos.filter { it.indice != elemento.indice && it.texto.length <= TEXTO_PANTALLA }
        // Con un precio a la vista, pedir, confirmar o cualquier afirmativo o delicado es gastar dinero.
        val conPrecio = otros.any { precio.containsMatchIn(it.texto) } || precio.containsMatchIn(elemento.texto)
        val tienda = contexto.paquete.trim().lowercase() in PAQUETES_PEDIDOS_MINUSCULAS
        if ((conPrecio || tienda) && (esAfirmativo || esDelicado || pedir.containsMatchIn(t))) {
            return Veredicto(Permiso.BLOQUEADO, Motivo.DINERO)
        }
        // «OK» en un diálogo «¿Eliminar 3 conversaciones?» es tan delicado como «Eliminar».
        if (esAfirmativo && propio.permiso == Permiso.LIBRE && otros.any { delicado.containsMatchIn(normal(it.texto)) }) {
            return Veredicto(if (contexto.delicadoLibre) Permiso.LIBRE else Permiso.PREGUNTAR, Motivo.DELICADO)
        }
        return propio
    }

    private val PAQUETES_PEDIDOS_MINUSCULAS by lazy { PAQUETES_PEDIDOS.map { it.lowercase() }.toSet() }

    /**
     * ¿Se puede abrir la app [paquete]? Con la voz de la persona, sí. Si lo pidió la IA (que pudo leer una pantalla
     * maliciosa) y es de dinero, del sistema, un administrador de contraseñas o la propia app del teclado: pide el «sí» (en los
     * dos modos).
     */
    fun abrir(paquete: String, porIA: Boolean, extra: Set<String> = emptySet()): Veredicto {
        if (!porIA) return libre
        return when (PoliticaPantalla.ventana(paquete, modoAbierto = false, extra = extra)) {
            PoliticaPantalla.Decision.LEER -> libre
            PoliticaPantalla.Decision.APP_SENSIBLE -> Veredicto(Permiso.PREGUNTAR, Motivo.DINERO)
            PoliticaPantalla.Decision.SISTEMA_O_CLAVES -> Veredicto(Permiso.PREGUNTAR, Motivo.SISTEMA)
            PoliticaPantalla.Decision.PROPIA_APP -> Veredicto(Permiso.PREGUNTAR, Motivo.PROPIA_APP)
        }
    }

    /** El más grave de dos veredictos (BLOQUEADO > PREGUNTAR > LIBRE). */
    fun peor(a: Veredicto, b: Veredicto): Veredicto = if (b.permiso.ordinal > a.permiso.ordinal) b else a

    /** Solo por el texto del elemento (la segunda llave del servicio lo vuelve a mirar con el nodo fresco). */
    fun porRotulo(texto: String, sensible: Boolean, modoAbierto: Boolean, delicadoLibre: Boolean = modoAbierto): Veredicto {
        if (sensible) return Veredicto(Permiso.BLOQUEADO, Motivo.CLAVE)
        val t = normal(texto)
        // Sin nombre («➤», «✓», un ícono, «[botón sin texto]»): en Modo seguro no se adivina qué hace.
        if (!modoAbierto && (t.count { it.isLetter() } < 2 || t in sinTexto)) return Veredicto(Permiso.BLOQUEADO, Motivo.SIN_NOMBRE)
        if (dinero.containsMatchIn(t)) return Veredicto(Permiso.BLOQUEADO, Motivo.DINERO)
        if (desinstalar.containsMatchIn(t)) return Veredicto(Permiso.BLOQUEADO, Motivo.DESINSTALAR)
        if (t.length <= ROTULO_CORTO) {
            if (pantallaClave.containsMatchIn(t)) return Veredicto(Permiso.BLOQUEADO, Motivo.CLAVE)
            if (seguridad.containsMatchIn(t)) return Veredicto(Permiso.BLOQUEADO, Motivo.SISTEMA)
            if (delicado.containsMatchIn(t)) {
                return Veredicto(if (delicadoLibre) Permiso.LIBRE else Permiso.PREGUNTAR, Motivo.DELICADO)
            }
        }
        return libre
    }

    /** Desplazar no toca nada, pero en pantallas de dinero, del sistema o del teclado tampoco se hace. */
    fun desplazar(contexto: ContextoPantalla): Veredicto =
        when (PoliticaPantalla.ventana(contexto.paquete, modoAbierto = false, extra = contexto.extra)) {
            PoliticaPantalla.Decision.LEER -> libre
            PoliticaPantalla.Decision.APP_SENSIBLE -> Veredicto(Permiso.BLOQUEADO, Motivo.DINERO)
            PoliticaPantalla.Decision.SISTEMA_O_CLAVES -> Veredicto(Permiso.BLOQUEADO, Motivo.SISTEMA)
            PoliticaPantalla.Decision.PROPIA_APP -> Veredicto(Permiso.BLOQUEADO, Motivo.PROPIA_APP)
        }

    /** Lo que se dice cuando algo no se toca por seguridad. */
    fun explicacion(motivo: Motivo): String = when (motivo) {
        Motivo.CLAVE -> Interfaz.t("Por tu seguridad, en pantallas de contraseña, PIN o código no toco nada: tócalo tú.",
            "For your safety I don’t tap anything on password, PIN or code screens: please tap it yourself.")
        Motivo.DINERO -> Interfaz.t("Por tu seguridad no toco nada que tenga que ver con dinero, pagos o compras: tócalo tú.",
            "For your safety I don’t tap anything involving money, payments or purchases: please tap it yourself.")
        Motivo.SISTEMA -> Interfaz.t("Por tu seguridad no toco los ajustes del teléfono, la seguridad ni la Accesibilidad: tócalo tú.",
            "For your safety I don’t tap phone settings, security or Accessibility: please tap it yourself.")
        Motivo.DESINSTALAR -> Interfaz.t("Desinstalar o borrar datos de una app lo haces tú.",
            "Uninstalling or clearing an app’s data is up to you.")
        Motivo.PROPIA_APP -> Interfaz.t("En las pantallas de Titans Keyboard no toco nada.",
            "I don’t tap anything on Titans Keyboard’s own screens.")
        Motivo.SIN_NOMBRE -> Interfaz.t("Ese botón no tiene nombre y no sé qué hace: está donde marca el círculo, tócalo tú.",
            "That button has no name and I don’t know what it does: it’s where the circle is, please tap it yourself.")
        Motivo.DELICADO, Motivo.NINGUNO -> Interfaz.t("Esto lo tocas tú.", "Please tap this yourself.")
    }
}

/**
 * Una app del lanzador (lo que devuelve PackageManager o LauncherApps; aquí sin Android). [otroPerfil]: está en otro
 * perfil de la persona (trabajo, Dual Messenger…); con el mismo nombre se prefiere la del perfil principal.
 */
data class AppInstalada(val etiqueta: String, val paquete: String, val otroPerfil: Boolean = false)

/** «Abre WhatsApp», «entra a Mensajes»: qué app del lanzador es. Puro. */
object BuscarApp {
    const val MAXIMO_NOMBRE = 40
    /** 1.3.0 · Cuántas apps parecidas se dicen cuando no se encuentra una. */
    const val PARECIDAS = 3

    /** Nombres de siempre en los dos idiomas (lo que dice la persona → cómo se llama la app), del más al menos probable. */
    private val sinonimos: Map<String, List<String>> = mapOf(
        "mensajes" to listOf("mensajes", "messages", "samsung messages", "mensajes de google"),
        "mensaje" to listOf("mensajes", "messages"),
        "messages" to listOf("messages", "mensajes"),
        "sms" to listOf("mensajes", "messages"),
        // 1.3.0 · WhatsApp como lo escribe el dictado («whats app» pierde el «app» al limpiar, «guasa», «wasa»…). Si
        // solo está WhatsApp Business (en Samsung se llama «WA Business»), también vale; la normal va primero.
        "whatsapp" to listOf("whatsapp", "wa business", "whatsapp business"),
        "guasap" to listOf("whatsapp", "wa business"),
        "guassap" to listOf("whatsapp", "wa business"),
        "guasa" to listOf("whatsapp", "wa business"),
        "guasapp" to listOf("whatsapp", "wa business"),
        "wasap" to listOf("whatsapp", "wa business"),
        "wassap" to listOf("whatsapp", "wa business"),
        "wasa" to listOf("whatsapp", "wa business"),
        "whatsap" to listOf("whatsapp", "wa business"),
        "watsap" to listOf("whatsapp", "wa business"),
        "watsapp" to listOf("whatsapp", "wa business"),
        "whats" to listOf("whatsapp", "wa business"),
        "wats" to listOf("whatsapp", "wa business"),
        "uasap" to listOf("whatsapp", "wa business"),
        "what s up" to listOf("whatsapp", "wa business"),
        "whatsapp business" to listOf("whatsapp business", "wa business"),
        "whats business" to listOf("whatsapp business", "wa business"),
        "wa business" to listOf("wa business", "whatsapp business"),
        "whatsapp negocios" to listOf("whatsapp business", "wa business"),
        "correo" to listOf("gmail", "correo", "email", "outlook", "proton mail"),
        "email" to listOf("gmail", "email", "correo", "outlook"),
        "mail" to listOf("gmail", "email", "correo"),
        "camara" to listOf("camara", "camera"),
        "camera" to listOf("camera", "camara"),
        "fotos" to listOf("galeria", "gallery", "google fotos", "photos", "fotos"),
        "galeria" to listOf("galeria", "gallery", "google fotos", "photos"),
        "photos" to listOf("photos", "google photos", "gallery", "galeria"),
        "ajustes" to listOf("ajustes", "configuracion", "settings"),
        "configuracion" to listOf("configuracion", "ajustes", "settings"),
        "settings" to listOf("settings", "ajustes", "configuracion"),
        "telefono" to listOf("telefono", "phone"),
        "llamadas" to listOf("telefono", "phone"),
        "phone" to listOf("phone", "telefono"),
        "contactos" to listOf("contactos", "contacts"),
        "navegador" to listOf("chrome", "samsung internet", "internet", "firefox"),
        "internet" to listOf("internet", "samsung internet", "chrome"),
        "mapas" to listOf("maps", "mapas", "google maps"),
        "calendario" to listOf("calendario", "calendar", "google calendar"),
        "reloj" to listOf("reloj", "clock"),
        "alarma" to listOf("reloj", "clock"),
        "calculadora" to listOf("calculadora", "calculator"),
        "tienda" to listOf("play store", "google play store", "galaxy store"),
        "play store" to listOf("play store", "google play store"),
        "musica" to listOf("youtube music", "spotify", "musica", "music"),
        "notas" to listOf("samsung notes", "notas", "keep notes", "notes"),
        "telegrama" to listOf("telegram"),
        "yutub" to listOf("youtube"),
        "youtub" to listOf("youtube"),
    )

    private val articulos = Regex("""^(?:(?:la|el|los|las|mi|mis|the|my|app|aplicacion|application|de|del|a|al|en)\s+)+""")
    private val alFinal = Regex("""\s+(?:app|aplicacion)$""")

    fun limpiarNombre(nombre: String): String =
        PoliticaAcciones.normal(nombre).replace(articulos, "").replace(alFinal, "").trim()

    /** Sin espacios: «whats app» y «WhatsApp» quedan iguales. */
    private fun junto(texto: String) = texto.replace(" ", "")

    /**
     * Las formas de buscar [pedido], de la más fiel a la menos (el índice resta un poco al desempatar): lo dicho, lo
     * dicho todo junto (sin quitar «app»: «whats app» → «whatsapp») y sus sinónimos.
     */
    private fun variantes(pedido: String): List<String> {
        val buscado = limpiarNombre(pedido).take(MAXIMO_NOMBRE)
        if (buscado.length < 2) return emptyList()
        val juntoConApp = junto(PoliticaAcciones.normal(pedido).replace(articulos, "")).take(MAXIMO_NOMBRE)
        return LinkedHashSet<String>().apply {
            add(buscado)
            add(junto(buscado))
            if (juntoConApp.length >= 2) add(juntoConApp)
            for (clave in listOf(buscado, junto(buscado), juntoConApp)) sinonimos[clave]?.let(::addAll)
        }.toList()
    }

    /**
     * 1.3.0 · Qué app encaja con lo dicho. [Una]: la elegida y sus [Una.puntos] (100 = el nombre exacto; menos de
     * [PUNTOS_SEGUROS] = parecido, no exacto). [Empate]: dos o más apps distintas encajan igual de poco («insta» →
     * Instagram e Instacart): se pregunta cuál. [Ninguna]: nada encaja de verdad.
     */
    sealed class Eleccion {
        data class Una(val app: AppInstalada, val puntos: Int) : Eleccion()
        data class Empate(val apps: List<AppInstalada>) : Eleccion()
        data object Ninguna : Eleccion()
    }

    /** Desde este puntaje el nombre encaja de verdad (exacto, todo junto, al comienzo o como palabra). */
    const val PUNTOS_SEGUROS = 60
    /** Por debajo de este puntaje un empate entre apps distintas se pregunta. */
    private const val PUNTOS_EMPATE = 80

    fun elegir(pedido: String, apps: List<AppInstalada>, propio: String = ""): Eleccion {
        val variantes = variantes(pedido)
        if (variantes.isEmpty()) return Eleccion.Ninguna
        data class Candidata(val app: AppInstalada, val puntos: Int, val orden: Int)
        val candidatas = ArrayList<Candidata>()
        for (app in apps) {
            if (app.paquete.isBlank() || (propio.isNotEmpty() && app.paquete == propio)) continue
            val etiqueta = PoliticaAcciones.normal(app.etiqueta)
            if (etiqueta.isEmpty()) continue
            var p = 0
            var o = Int.MIN_VALUE
            variantes.forEachIndexed { i, v ->
                val crudo = puntaje(v, etiqueta)
                if (crudo > 0 && crudo * 100 - i > o) { o = crudo * 100 - i; p = crudo }
            }
            if (p >= MINIMO) candidatas += Candidata(app, p, o)
        }
        if (candidatas.isEmpty()) return Eleccion.Ninguna
        val mejorOrden = candidatas.maxOf { it.orden }
        val arriba = candidatas.filter { it.orden == mejorOrden }
        var elegida = arriba.first()
        for (c in arriba.drop(1)) if (desempate(c.app, elegida.app)) elegida = c
        val distintas = arriba.distinctBy { it.app.paquete }
        if (elegida.puntos < PUNTOS_EMPATE && distintas.size > 1) {
            // Por paquete, la del perfil principal (la que se abriría).
            return Eleccion.Empate(distintas.map { d -> arriba.filter { it.app.paquete == d.app.paquete }
                .reduce { x, y -> if (desempate(y.app, x.app)) y else x }.app })
        }
        return Eleccion.Una(elegida.app, elegida.puntos)
    }

    /** La app que mejor encaja con [pedido], sin la propia ([propio]). null si nada encaja de verdad o hay empate. */
    fun mejor(pedido: String, apps: List<AppInstalada>, propio: String = ""): AppInstalada? =
        (elegir(pedido, apps, propio) as? Eleccion.Una)?.app

    /** Salud, citas y parejas: no se dicen en voz alta ni se abren por un nombre solo parecido sin «sí». */
    private val intimas = Regex(
        """(?<![\p{L}\p{N}])(?:salud|health|medic\w*|clinic\w*|clinica|hospital|farmacia|pharmacy|doctor|terapia|therapy|""" +
            """mychart|tinder|bumble|hinge|grindr|okcupid|badoo|match|citas|dating)(?![\p{L}\p{N}])""",
    )
    private val paquetesIntimos = listOf("tinder", "bumble", "hinge", "grindr", "okcupid", "badoo", "match.android",
        "mychart", "epic.mychart", "health", "salud", "pharmacy", "cvs", "walgreens", "goodrx", "teladoc")

    /** ¿Es una app de salud o de citas (por su nombre o su paquete)? */
    fun esIntima(app: AppInstalada): Boolean =
        intimas.containsMatchIn(PoliticaAcciones.normal(app.etiqueta)) ||
            paquetesIntimos.any { it in app.paquete.lowercase() }

    /** ¿Es delicada para decirla en voz alta o abrirla con un nombre dudoso? (Dinero, sistema, claves, la propia, salud, citas.) */
    fun delicada(app: AppInstalada, extra: Set<String> = emptySet()): Boolean =
        PoliticaAcciones.abrir(app.paquete, porIA = true, extra = extra).permiso != PoliticaAcciones.Permiso.LIBRE || esIntima(app)

    /**
     * 1.3.0 (revisión) · Un nombre solo PARECIDO (menos de [PUNTOS_SEGUROS]) que cae en una app delicada pide el «sí»
     * aunque lo haya dicho la persona (también con el oído vivo): «Chaste» no debe abrir el banco sin preguntar.
     */
    fun pideSi(puntos: Int, app: AppInstalada, extra: Set<String> = emptySet()): Boolean =
        puntos < PUNTOS_SEGUROS && delicada(app, extra)

    /** Con el mismo puntaje: la del perfil principal antes que la de otro perfil; luego el nombre más corto. */
    private fun desempate(nueva: AppInstalada, actual: AppInstalada): Boolean {
        if (nueva.otroPerfil != actual.otroPerfil) return !nueva.otroPerfil
        return PoliticaAcciones.normal(nueva.etiqueta).length < PoliticaAcciones.normal(actual.etiqueta).length
    }

    /** Por debajo de este parecido (0 a 1) una app no se nombra como «parecida». */
    const val PARECIDO_MINIMO = 0.35

    /**
     * 1.3.0 · Cuando no se encuentra: los nombres (como se ven) de las [cuantas] apps que de verdad se parecen a
     * [pedido] (al menos [PARECIDO_MINIMO]), sin la propia, sin repetidos y NUNCA las delicadas ([delicada]: dinero,
     * sistema, claves, salud, citas), tapados con [OcultarDatos] y cortos. Se dicen en voz y quedan en la memoria del
     * teléfono mientras dura la guía.
     */
    fun parecidas(pedido: String, apps: List<AppInstalada>, propio: String = "", cuantas: Int = PARECIDAS,
        extra: Set<String> = emptySet()): List<String> {
        val variantes = variantes(pedido).map(::junto).filter { it.length >= 2 }
        if (variantes.isEmpty()) return emptyList()
        return apps.asSequence()
            .filter { it.paquete.isNotBlank() && (propio.isEmpty() || it.paquete != propio) && !delicada(it, extra) }
            .map { it to junto(PoliticaAcciones.normal(it.etiqueta)) }
            .filter { it.second.isNotEmpty() }
            .map { (app, etiqueta) -> app to variantes.maxOf { parecido(it, etiqueta) } }
            .filter { it.second >= PARECIDO_MINIMO }
            .sortedByDescending { it.second }
            .map { OcultarDatos.limpiar(it.first.etiqueta.replace(Regex("""\s+"""), " ").trim()).take(MAXIMO_NOMBRE).trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(cuantas)
            .toList()
    }

    /** Parecido de 0 a 1 entre dos nombres sin espacios (pares de letras en común, coeficiente de Dice). */
    internal fun parecido(a: String, b: String): Double {
        if (a == b) return 1.0
        if (a.length < 2 || b.length < 2) return if (a.isNotEmpty() && b.startsWith(a)) 0.5 else 0.0
        val pares = HashMap<String, Int>()
        for (i in 0 until a.length - 1) pares.merge(a.substring(i, i + 2), 1, Int::plus)
        var comunes = 0
        for (i in 0 until b.length - 1) {
            val par = b.substring(i, i + 2)
            val n = pares[par] ?: 0
            if (n > 0) { comunes++; pares[par] = n - 1 }
        }
        return 2.0 * comunes / (a.length - 1 + b.length - 1)
    }

    private const val MINIMO = 40

    private fun puntaje(buscado: String, etiqueta: String): Int {
        val juntoB = junto(buscado)
        val juntoE = junto(etiqueta)
        return when {
            etiqueta == buscado -> 100
            juntoE == juntoB && juntoB.length >= 3 -> 95 // «Whats App» o «You Tube»
            etiqueta.startsWith("$buscado ") -> 80
            Regex("""(?<![\p{L}\p{N}])${Regex.escape(buscado)}(?![\p{L}\p{N}])""").containsMatchIn(etiqueta) -> 60
            // «insta» → «Instagram»: el comienzo, todo junto (4 letras o más).
            juntoB.length >= 4 && juntoE.startsWith(juntoB) -> 50
            // Una letra de más o de menos («whatsap», «telegran»); dos en nombres largos.
            juntoB.length >= 5 && distancia(juntoB, juntoE) <= (if (juntoB.length >= 8) 2 else 1) -> 45
            buscado.length >= 4 && Regex("""(?<![\p{L}\p{N}])${Regex.escape(etiqueta)}(?![\p{L}\p{N}])""").containsMatchIn(buscado) -> 40
            else -> 0
        }
    }

    /** Distancia de edición (Levenshtein), cortada: solo importa si es pequeña. */
    internal fun distancia(a: String, b: String): Int {
        if (kotlin.math.abs(a.length - b.length) > 2) return 3
        var previa = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val actual = IntArray(b.length + 1)
            actual[0] = i
            for (j in 1..b.length) {
                val costo = if (a[i - 1] == b[j - 1]) 0 else 1
                actual[j] = minOf(previa[j] + 1, actual[j - 1] + 1, previa[j - 1] + costo)
            }
            previa = actual
        }
        return previa[b.length]
    }
}

/**
 * El ritmo de las acciones de una guía: como mucho una por [MINIMO_MS] y [MAXIMO_POR_GUIA] por guía. Si la pantalla
 * no cambió tras una acción, se cuenta por [clave]: se permite UN intento más y luego ya no.
 */
class RitmoAcciones(private val reloj: () -> Long) {
    var hechas = 0
        private set
    private var ultima: Long? = null
    private val sinCambio = HashMap<String, Int>()

    /** Cuánto falta (ms) para poder hacer la siguiente; 0 = ya. */
    fun esperaMs(): Long {
        val antes = ultima ?: return 0
        return (MINIMO_MS - (reloj() - antes)).coerceAtLeast(0)
    }

    val agotado: Boolean get() = hechas >= MAXIMO_POR_GUIA

    fun puedeIntentar(clave: String): Boolean = (sinCambio[clave] ?: 0) < MAXIMO_SIN_CAMBIO

    fun registrar() {
        hechas++
        ultima = reloj()
    }

    /** La pantalla no cambió tras [clave]: devuelve cuántas veces van. */
    fun noCambio(clave: String): Int = (sinCambio[clave] ?: 0).plus(1).also { sinCambio[clave] = it }

    /** Guía nueva: se reinician el tope de 30 y los «no cambió», pero NO el ritmo de 1 por segundo. */
    fun reiniciar() {
        hechas = 0
        sinCambio.clear()
    }

    companion object {
        const val MINIMO_MS = 1_000L
        const val MAXIMO_POR_GUIA = 30
        /** Primer intento + uno más. */
        const val MAXIMO_SIN_CAMBIO = 2
    }
}

/**
 * La segunda llave del servicio, pura (se prueba sin teléfono). El servicio lee el nodo FRESCO, la pantalla FRESCA
 * y el nodo que de verdad recibirá el clic (puede ser un padre), y esto decide.
 */
object Revalidar {
    /**
     * [esperado]: el texto anunciado o confirmado. [anterior]: el texto que tenía ese índice en la lectura de la guía.
     * [fresco]: el elemento tal como está ahora (null = ya no está). [limitesAntes]/[limitesAhora]: dónde estaba y
     * dónde está. [destino]: el texto del nodo que recibirá el clic (si no es el mismo). [contrasena]: el nodo o el
     * destino es de contraseña.
     */
    fun tocar(
        esperado: String,
        anterior: String?,
        fresco: Visible?,
        limitesAntes: Limites?,
        limitesAhora: Limites?,
        destino: String?,
        contrasena: Boolean,
        pantallaFresca: List<Visible>,
        contexto: ContextoPantalla,
        confirmado: Boolean,
    ): ResultadoAccion.Estado {
        if (fresco == null || anterior != esperado || fresco.texto != esperado) return ResultadoAccion.Estado.NO_SE_PUDO
        if (!mismoLugar(limitesAntes, limitesAhora)) return ResultadoAccion.Estado.NO_SE_PUDO
        if (contrasena) return ResultadoAccion.Estado.BLOQUEADA
        var veredicto = PoliticaAcciones.tocar(fresco, pantallaFresca, contexto)
        if (destino != null && destino != fresco.texto) {
            veredicto = PoliticaAcciones.peor(veredicto, PoliticaAcciones.porRotulo(destino, false, contexto.modoAbierto, contexto.delicadoLibre)
                .let { if (it.motivo == PoliticaAcciones.Motivo.SIN_NOMBRE) PoliticaAcciones.Veredicto(PoliticaAcciones.Permiso.LIBRE, it.motivo) else it })
        }
        return when (veredicto.permiso) {
            PoliticaAcciones.Permiso.BLOQUEADO -> ResultadoAccion.Estado.BLOQUEADA
            PoliticaAcciones.Permiso.PREGUNTAR -> if (confirmado) ResultadoAccion.Estado.HECHO else ResultadoAccion.Estado.FALTA_SI
            PoliticaAcciones.Permiso.LIBRE -> ResultadoAccion.Estado.HECHO
        }
    }

    /**
     * 1.3.0 · La segunda llave para «Buscar» con la tecla del teclado ([AccionPantalla.Enviar]). [enCampo]: lo que el
     * campo fresco dice ahora; [esperado]: lo que escribió la guía. [pistas]: rótulo, pista y descripción del campo.
     * Solo se envía si es el mismo campo de dirección o búsqueda, con lo mismo escrito, editable, sin contraseña, sin
     * rótulo de mensaje, en una ventana que se puede tocar y sin pantalla de claves o de dinero.
     */
    fun enviar(
        esperado: String,
        enCampo: String?,
        editable: Boolean,
        contrasena: Boolean,
        pistas: String,
        ventana: PoliticaPantalla.Decision,
        pantallaFresca: List<Visible>,
        contexto: ContextoPantalla,
    ): ResultadoAccion.Estado {
        if (contrasena) return ResultadoAccion.Estado.BLOQUEADA
        if (ventana != PoliticaPantalla.Decision.LEER) return ResultadoAccion.Estado.BLOQUEADA
        if (!EscrituraWeb.campoEsWeb(pistas) || EscrituraWeb.campoEsMensaje(pistas)) return ResultadoAccion.Estado.BLOQUEADA
        if (PoliticaAcciones.pantalla(contexto, pantallaFresca) != PoliticaAcciones.Motivo.NINGUNO) return ResultadoAccion.Estado.BLOQUEADA
        if (!editable || enCampo == null || enCampo.trim() != esperado.trim()) return ResultadoAccion.Estado.NO_SE_PUDO
        return ResultadoAccion.Estado.HECHO
    }

    /** El centro de uno cae dentro del otro (tolera que la pantalla se movió un poquito, no que sea otra fila). */
    fun mismoLugar(antes: Limites?, ahora: Limites?): Boolean {
        if (antes == null || ahora == null || antes.isEmpty || ahora.isEmpty) return false
        fun dentro(x: Int, y: Int, l: Limites) = x >= l.left && x < l.right && y >= l.top && y < l.bottom
        return dentro(ahora.centerX(), ahora.centerY(), antes) && dentro(antes.centerX(), antes.centerY(), ahora)
    }
}

/**
 * 1.3.0 · Si la tecla «Buscar» del teclado no sirvió: el botón visible de buscar («Buscar», «Search» o la lupa con su
 * descripción) junto al campo [campo] (como mucho [DISTANCIA] elementos antes o después: nunca un botón lejano de otra
 * parte de la pantalla). «Ir», «Go» o «Enter» solo en navegadores conocidos ([NAVEGADORES]), donde ese botón es el de la
 * barra de direcciones (en otras apps un «GO» puede significar otra cosa). Solo botones, con el rótulo
 * exacto. Tocarlo pasa por [PoliticaAcciones] como cualquier toque. Puro.
 */
object BotonBuscar {
    const val DISTANCIA = 3

    val NAVEGADORES: Set<String> = setOf(
        "com.android.chrome", "com.chrome.beta", "com.chrome.dev", "com.sec.android.app.sbrowser",
        "com.sec.android.app.sbrowser.beta", "org.mozilla.firefox", "org.mozilla.firefox_beta", "com.brave.browser",
        "com.microsoft.emmx", "com.opera.browser", "com.duckduckgo.mobile.android", "com.google.android.googlequicksearchbox",
    )

    private val buscar = setOf(
        "buscar", "busca", "search", "lupa", "buscar en google", "search google", "google search", "iniciar busqueda",
        "start search", "submit search", "buscar ahora", "search now",
    )
    private val ir = setOf("ir", "go", "enter", "intro", "ir a la pagina", "go to page")

    fun de(elementos: List<Visible>, campo: Int, paquete: String = ""): Visible? {
        val navegador = paquete.trim().lowercase() in NAVEGADORES
        return elementos.filter {
            it.tocable && !it.esCampo && !it.sensible && kotlin.math.abs(it.indice - campo) <= DISTANCIA &&
                PoliticaAcciones.normal(it.texto).let { t -> t in buscar || (navegador && t in ir) }
        }.minByOrNull { (if (it.indice > campo) it.indice - campo else (campo - it.indice) * 2 + 1) }
    }
}
