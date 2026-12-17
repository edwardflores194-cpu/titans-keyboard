package com.titanskeyboard.keyboard

/**
 * v0.2.7 · Responder un mensaje de punta a punta (solo el estado; se prueba sin teléfono).
 *
 * 1) Al tocar «Responder» en la revisión se mira lo copiado (solo en ese toque, como «Escuchar») y se
 *    dice en voz alta el mensaje si es corto o su resumen local, con «¿Cómo quieres contestar?».
 * 2) El usuario dicta su idea («Dictar respuesta») o la escribe en el panel.
 * 3) El teclado la convierte en una respuesta y la deja en el panel de Revisión. Solo «Insertar» escribe.
 *
 * Privacidad: lo copiado nunca sale a Internet. Aquí solo queda el resumen visible y el idioma del
 * mensaje, en memoria, hasta 10 minutos o hasta cancelar, insertar o cambiar de campo. A Internet solo
 * puede ir la idea del usuario (el texto del panel), con las mismas reglas de «IA» (ReglasNube), y nunca
 * si parece una clave o un código.
 */
internal class AsistenteRespuesta(private val reloj: () -> Long = { System.nanoTime() / 1_000_000 }) {
    enum class Paso { NADA, ESPERA_IDEA, DICTANDO }

    data class Inicio(val mostrar: String, val decir: String, val idioma: Idioma)
    data class Copia(val paso: Paso, val idioma: Idioma, val resumen: String?, val desde: Long)

    var paso = Paso.NADA
        private set
    var idiomaMensaje = Idioma.ES
        private set
    /** Lo que se ve arriba del panel mientras se contesta (el mensaje corto o su resumen). */
    var resumen: String? = null
        private set
    private var desde = 0L

    fun empezar(mensaje: String, idiomaTeclado: Idioma): Inicio {
        val limpio = mensaje.trim()
        val idioma = DetectorIdioma.de(limpio, idiomaTeclado)
        val corto = limpio.length <= CORTO
        val base = if (corto) limpio else RedaccionLocal.procesar(limpio, AccionTexto.RESUMIR, idioma).take(MAXIMO_RESUMEN)
        val pregunta = if (idioma == Idioma.EN) "How would you like to reply?" else "¿Cómo quieres contestar?"
        paso = Paso.ESPERA_IDEA
        idiomaMensaje = idioma
        resumen = (if (corto) Interfaz.t("Mensaje: ", "Message: ") else Interfaz.t("Resumen: ", "Summary: ")) + base
        desde = reloj()
        return Inicio(checkNotNull(resumen), base + " " + pregunta, idioma)
    }

    /** Hay un mensaje esperando la idea del usuario (y no pasaron más de 10 minutos). */
    fun esperandoIdea(): Boolean {
        caducar()
        return paso != Paso.NADA
    }

    /**
     * v0.2.7 (corrección): el resumen visible también caduca a los 10 minutos, aunque la respuesta ya se
     * haya preparado. Devuelve el resumen si sigue vigente.
     */
    fun resumenVigente(): String? {
        caducar()
        return resumen
    }

    private fun caducar() {
        if ((paso != Paso.NADA || resumen != null) && reloj() - desde > VIGENCIA_MS) olvidar()
    }

    /**
     * Se va a dictar la idea con el dictado [dictado] (el que lanzó «Dictar respuesta»). Solo ese dictado
     * podrá preparar la respuesta; cualquier otro dictado posterior es un dictado normal.
     */
    fun alDictar(dictado: Any) {
        if (!esperandoIdea()) return
        paso = Paso.DICTANDO
        this.dictado = dictado
        desde = reloj()
    }

    /** ¿[dictado] es el que lanzó «Dictar respuesta» y todavía se espera? */
    fun esDictadoDe(dictado: Any?): Boolean =
        dictado != null && paso == Paso.DICTANDO && this.dictado === dictado && esperandoIdea()

    /** Lo dictado llegó a la revisión: true una sola vez, y solo si [dictado] es el de «Dictar respuesta». */
    fun tomarDictado(dictado: Any?): Boolean {
        if (!esDictadoDe(dictado)) return false
        paso = Paso.ESPERA_IDEA
        this.dictado = null
        return true
    }

    /** La respuesta ya se preparó: no se vuelve a preparar sola (el resumen sigue a la vista). */
    fun preparada() {
        paso = Paso.NADA
        dictado = null
    }

    fun olvidar() {
        paso = Paso.NADA
        idiomaMensaje = Idioma.ES
        resumen = null
        desde = 0L
        dictado = null
    }

    /** El dictado que lanzó «Dictar respuesta» (se compara por identidad; nunca guarda texto). */
    private var dictado: Any? = null

    fun copiar() = Copia(paso, idiomaMensaje, resumen, desde)

    /** Restaura el mensaje; el dictado nunca se restaura (hay que volver a tocar «Dictar respuesta»). */
    fun restaurar(copia: Copia) {
        paso = if (copia.paso == Paso.DICTANDO) Paso.ESPERA_IDEA else copia.paso
        idiomaMensaje = copia.idioma
        resumen = copia.resumen
        desde = copia.desde
        dictado = null
    }

    /** Lo único que puede salir a Internet: la idea del usuario (nunca el mensaje copiado). */
    fun pedido(idea: String): PedidoNube =
        PedidoNube(idea, idiomaMensaje, traducir = false, accion = AccionTexto.PREPARAR_RESPUESTA)

    /** Sin Internet: la idea con mayúsculas, signos y acentos arreglados. */
    fun local(idea: String): String =
        RedaccionLocal.procesar(idea, AccionTexto.PREPARAR_RESPUESTA, DetectorIdioma.de(idea, idiomaMensaje))

    /**
     * Una idea que parece una clave, una ficha, un código o un dato privado (tarjeta, cuenta, Seguro
     * Social, código de verificación) no sale del teléfono.
     */
    fun puedeEnviar(idea: String): Boolean = !ReglasVozMejorada.pareceClave(idea) && !DatosPrivados.contiene(idea)

    companion object {
        /** Hasta este largo se lee el mensaje completo; más largo, su resumen. */
        const val CORTO = 280
        const val MAXIMO_RESUMEN = 600
        const val VIGENCIA_MS = 10 * 60 * 1000L
    }
}

/**
 * v0.2.7 (corrección del revisor): datos que nunca salen a Internet con «Responder», aunque se hayan
 * dictado sin revisar. Prefiere equivocarse a favor de no enviar (entonces la respuesta se prepara en el
 * teléfono). Cubre: números de 13 cifras o más (tarjeta, cuenta; con espacios, guiones o puntos), el
 * Seguro Social (3-2-4, con o sin guiones o espacios), cualquier serie de 6 cifras seguidas (códigos de
 * verificación, PIN largos, cuentas), palabras que mezclan letras y cifras («Perro2024») y «la clave /
 * contraseña / PIN / código es …».
 */
internal object DatosPrivados {
    private val numeroLargo = Regex("""(?:\d[ \-.]?){12,}\d""")
    private val seguroSocial = Regex("""(?<!\d)\d{3}[ \-.]?\d{2}[ \-.]?\d{4}(?!\d)""")
    private val seisCifras = Regex("""\d{6,}""")
    /**
     * Una «palabra» de 6 o más caracteres con letras y cifras juntas (Perro2024, ab12cd, 2024Perro). Desde
     * 6 para no frenar «10am», «3ra» o «mp3».
     */
    private val letrasYCifras = Regex("""(?<![\p{L}\d])(?=[\p{L}\d]*\p{L})(?=[\p{L}\d]*\d)[\p{L}\d]{6,}(?![\p{L}\d])""")
    private val dichoSecreto = Regex(
        """(?<![\p{L}\d])(clave|contraseña|contrasena|password|passcode|pin|nip|cvv|cvc|código|codigo|code)(?![\p{L}\d])\s*(es(?!\p{L})|is(?!\p{L})|:|=)\s*\S+""",
        RegexOption.IGNORE_CASE,
    )

    fun contiene(texto: String): Boolean =
        numeroLargo.containsMatchIn(texto) || seguroSocial.containsMatchIn(texto) || seisCifras.containsMatchIn(texto) ||
            letrasYCifras.containsMatchIn(texto) || dichoSecreto.containsMatchIn(texto)
}
