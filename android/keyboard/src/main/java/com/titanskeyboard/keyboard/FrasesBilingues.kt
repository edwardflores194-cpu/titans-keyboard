package com.titanskeyboard.keyboard

import java.util.Locale

data class ResultadoTraduccion(val texto: String?, val aviso: String)

/** Alternativa sin servicios. Solo se sustituyen grupos de palabras conocidos. */
internal object FrasesBilingues {
    private val pares = listOf(
        "hola" to "hello",
        "buenos días" to "good morning",
        "buenas tardes" to "good afternoon",
        "buenas noches" to "good night",
        "hasta luego" to "see you later",
        "hasta mañana" to "see you tomorrow",
        "adiós" to "goodbye",
        "¿cómo estás?" to "how are you?",
        "¿cómo puedo ayudarte?" to "how can I help you?",
        "¿en qué puedo ayudarle?" to "how can I help you today?",
        "¿me puedes ayudar?" to "can you help me?",
        "muchas gracias" to "thank you very much",
        "gracias" to "thank you",
        "gracias por tu ayuda" to "thank you for your help",
        "gracias por su tiempo" to "thank you for your time",
        "gracias por avisarme" to "thanks for letting me know",
        "gracias por tu mensaje" to "thank you for your message",
        "gracias por la información" to "thank you for the information",
        "de nada" to "you're welcome",
        "por favor" to "please",
        "con gusto" to "my pleasure",
        "lo siento" to "I'm sorry",
        "disculpa la demora" to "sorry for the delay",
        "saludos cordiales" to "best regards",
        "atentamente" to "sincerely",
        "no hay problema" to "no problem",
        "está bien" to "that's fine",
        "sí" to "yes",
        "no" to "no",
        "de acuerdo" to "agreed",
        "no puedo" to "I can't",
        "puedo" to "I can",
        "necesito" to "I need",
        "tengo una pregunta" to "I have a question",
        "no entiendo" to "I don't understand",
        "estoy en camino" to "I'm on my way",
        "ya llegué" to "I'm here",
        "llego en" to "I'll be there in",
        "voy a llegar tarde" to "I'm going to be late",
        "te llamo más tarde" to "I'll call you later",
        "llámame" to "call me",
        "te aviso" to "I'll let you know",
        "te escribo para confirmar" to "I'm writing to confirm",
        "quiero confirmar" to "I want to confirm",
        "¿puedes confirmar" to "can you confirm",
        "¿podrías enviarme" to "could you send me",
        "¿cuánto cuesta?" to "how much does it cost?",
        "¿estás disponible" to "are you available",
        "¿a qué hora es" to "what time is",
        "¿a qué hora" to "what time",
        "¿cuándo podemos hablar?" to "when can we talk?",
        "llamada" to "call",
        "número de teléfono" to "phone number",
        "correo electrónico" to "email",
        "mensaje de texto" to "text message",
        "videollamada" to "video call",
        "esta semana" to "this week",
        "la próxima semana" to "next week",
        "el próximo mes" to "next month",
        "esta tarde" to "this afternoon",
        "esta noche" to "tonight",
        "mañana por la mañana" to "tomorrow morning",
        "mañana por la tarde" to "tomorrow afternoon",
        "hoy" to "today",
        "mañana" to "tomorrow",
        "ayer" to "yesterday",
        "ahora" to "now",
        "más tarde" to "later",
        "el lunes" to "on Monday",
        "el martes" to "on Tuesday",
        "el miércoles" to "on Wednesday",
        "el jueves" to "on Thursday",
        "el viernes" to "on Friday",
        "el sábado" to "on Saturday",
        "el domingo" to "on Sunday",
        "minutos" to "minutes",
        "horas" to "hours",
        "días" to "days",
        "a las" to "at",
        "antes de" to "before",
        "después de" to "after",
        "el horario" to "the schedule",
        "la reunión del proyecto es" to "the project meeting is",
        "la reunión es" to "the meeting is",
        "la cita es" to "the appointment is",
        "la cita" to "the appointment",
        "una cita" to "an appointment",
        "la reunión" to "the meeting",
        "una reunión" to "a meeting",
        "en la oficina" to "at the office",
        "en la oficina principal" to "at the main office",
        "la dirección" to "the address",
        "la dirección de envío" to "the shipping address",
        "la fecha" to "the date",
        "el plazo" to "the deadline",
        "los documentos" to "the documents",
        "el informe" to "the report",
        "el informe del proyecto" to "the project report",
        "el archivo adjunto" to "the attachment",
        "el formulario" to "the form",
        "la información" to "the information",
        "la factura" to "the invoice",
        "el recibo" to "the receipt",
        "el pago" to "the payment",
        "el precio" to "the price",
        "el presupuesto" to "the estimate",
        "el pedido" to "the order",
        "el número de seguimiento" to "the tracking number",
        "servicio al cliente" to "customer service",
        "fecha de entrega" to "delivery date",
        "fecha de vencimiento" to "due date",
        "para mañana" to "for tomorrow",
        "para hoy" to "for today",
        "en persona" to "in person",
        "en línea" to "online",
        "sin conexión" to "offline",
        "voy a revisar" to "I will review",
        "recibí" to "I received",
        "no he recibido" to "I haven't received",
        "te envío" to "I'm sending you",
        "envíame" to "send me",
        "por correo electrónico" to "by email",
        "por teléfono" to "by phone",
        "lo antes posible" to "as soon as possible",
    )

    // Conservar la posición inicial de signos en una traducción ES. Los signos de
    // cierre y la puntuación interna proceden del mensaje, nunca de una suposición.
    private fun clave(valor: String): String = valor.trim('¿', '?').lowercase(Locale.ROOT)
        .replace('’', '\'')

    private val desdeEs = pares.associate { clave(it.first) to it.second.trimEnd('?') }
    private val desdeEn = pares.associate { clave(it.second) to it.first.trimEnd('?') } +
        mapOf("thanks" to "gracias", "hi" to "hola", "good evening" to "buenas noches")
    private val maximo = (desdeEs.keys + desdeEn.keys).maxOf { frase -> frase.count { it == ' ' } + 1 }
    private val tokens = Regex(
        """(?:https?://|www\.)\S+|[\w.+-]+@[\w.-]+|[#@]\S+|\S*[\d_/\\]\S*|[\p{L}\p{M}]+(?:['’][\p{L}\p{M}]+)*"""
    )

    fun traducir(texto: String, origen: Idioma): ResultadoTraduccion {
        val vocabulario = if (origen == Idioma.ES) desdeEs else desdeEn
        val palabras = tokens.findAll(texto).toList()
        val salida = StringBuilder()
        var sinTraducir = 0
        var grupos = 0
        var desde = 0
        var i = 0
        while (i < palabras.size) {
            val actual = palabras[i]
            var fin = i
            var traduccion: String? = null
            for (j in i until minOf(i + maximo, palabras.size)) {
                if (j > i) {
                    val intermedio = texto.substring(palabras[j - 1].range.last + 1, palabras[j].range.first)
                    if (!intermedio.all { it == ' ' || it == '\t' }) break
                }
                val frase = (i..j).joinToString(" ") { clave(palabras[it].value) }
                val equivalente = vocabulario[frase] ?: continue
                traduccion = equivalente
                fin = j
            }
            if (traduccion == null) {
                if (actual.value.any(Char::isLetter)) sinTraducir++
                i++
                continue
            }
            val inicio = actual.range.first
            val separador = texto.substring(desde, inicio)
            val interrogacion = traduccion.startsWith('¿') && '?' in texto.substring(inicio)
            val palabrasDestino = traduccion.removePrefix("¿")
            salida.append(if (origen == Idioma.ES) separador.removeSuffix("¿").removeSuffix("¡") else separador)
            if (interrogacion) salida.append('¿')
            salida.append(
                if (actual.value.first().isUpperCase() && (inicio == 0 || separador.lastOrNull() in listOf('¿', '¡', '\n'))) {
                    palabrasDestino.replaceFirstChar { it.titlecase(Locale.ROOT) }
                } else palabrasDestino
            )
            grupos++
            desde = palabras[fin].range.last + 1
            i = fin + 1
        }
        if (grupos == 0) return ResultadoTraduccion(null, "El diccionario local no reconoce esta frase.")
        salida.append(texto.substring(desde))
        val aviso = if (sinTraducir == 0) "Diccionario local ES/EN · Revisa el resultado."
            else "Traducción parcial · Se conservaron $sinTraducir términos del original."
        return ResultadoTraduccion(salida.toString(), aviso)
    }
}
