package com.titanskeyboard.keyboard

import java.util.Locale

enum class ModoEscritura { NATURAL, INTELIGENTE, PROFESIONAL }
/** v0.2.7: PREPARAR_RESPUESTA convierte la idea dictada del usuario en la respuesta a un mensaje («Responder»). */
enum class AccionTexto { CORREGIR, REESCRIBIR, RESUMIR, RESPONDER, EXPLICAR, PREPARAR_RESPUESTA }

/** Edición determinista. Las acciones de asistencia producen borradores para revisar. */
object RedaccionLocal {
    private val palabra = Regex("""\p{L}[\p{L}\p{M}]*""")
    private val frases = Regex("""(?<=[.!?…])\s+|\r?\n+""")
    private val espacios = Regex("""[ \t]+""")
    private val antesDeSigno = Regex("""(?<=\p{L}) +(?=[,.!?])""")
    private val inicioOracion = Regex("""(^|[.!?…] +)([¿¡]*)(\p{Ll}[\p{L}\p{M}]*)""")
    private val corregible = Regex("""(?<![\p{L}\p{M}])\p{Ll}+(?![\p{L}\p{M}])""")
    private val protegido = Regex("""«[^»]*»|“[^”]*”|["][^"]*["]|(?:https?://|www\.)\S+|\S*[\d@#/\\_]\S*|\S+\.\p{L}{2,}\S*""")
    private val preguntaEs = Regex(
        """^(?:qué hora|cuánto cuesta|cómo estás|cómo está usted|cómo te llamas|cuándo podemos|dónde queda|a qué hora|me puedes confirmar|puedes confirmar|podrías confirmar)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val preguntaEn = Regex(
        """^(?:what time|where is|how are you|how much|could you|would you|can you|when can|when is|do you|did you|are you)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val erratas = mapOf(
        "gracais" to "gracias", "graicas" to "gracias", "grcias" to "gracias",
        "porfavor" to "por favor", "tambien" to "también", "dias" to "días",
        "reunion" to "reunión", "informacion" to "información", "confirmacion" to "confirmación",
        "direccion" to "dirección", "telefono" to "teléfono", "recivido" to "recibido",
        "recivir" to "recibir", "nesecito" to "necesito", "mañna" to "mañana",
        "teh" to "the", "recieve" to "receive", "recieved" to "received",
        "adress" to "address", "tomorow" to "tomorrow", "tommorrow" to "tomorrow",
        "pleaes" to "please", "thnaks" to "thanks", "thankyou" to "thank you",
        "mesage" to "message", "metting" to "meeting", "appoinment" to "appointment",
    )
    private val repetida = Regex("""(?<!\p{L})(el|los|las|un|una|de|para|con|por|the|an|and|for|with)(?: +\1)+(?!\p{L})""")

    fun aplicar(texto: String, modo: ModoEscritura, idioma: Idioma): String = when (modo) {
        ModoEscritura.NATURAL -> texto
        ModoEscritura.INTELIGENTE -> editar(texto, idioma, corregir = true)
        ModoEscritura.PROFESIONAL -> presentar(editar(texto, idioma, corregir = true), idioma)
    }

    fun puntuar(texto: String, idioma: Idioma): String = editar(texto, idioma, corregir = false)

    fun procesar(texto: String, accion: AccionTexto, idioma: Idioma): String {
        if (texto.isBlank()) return ""
        return when (accion) {
            AccionTexto.CORREGIR -> aplicar(texto, ModoEscritura.INTELIGENTE, idioma)
            AccionTexto.REESCRIBIR -> aplicar(texto, ModoEscritura.PROFESIONAL, idioma)
            AccionTexto.RESUMIR -> resumir(texto)
            AccionTexto.RESPONDER -> responder(texto, idioma)
            AccionTexto.EXPLICAR -> explicar(texto, idioma)
            AccionTexto.PREPARAR_RESPUESTA -> aplicar(texto, ModoEscritura.INTELIGENTE, idioma)
        }
    }

    /** Mantiene fechas, importes, enlaces y citas fuera de las reglas de sustitución. */
    private fun editar(texto: String, idioma: Idioma, corregir: Boolean): String =
        texto.lineSequence().joinToString("\n") { original ->
            val linea = original.trim()
            if (linea.isEmpty()) return@joinToString ""
            var desde = 0
            val limpia = buildString {
                for (parte in protegido.findAll(linea)) {
                    append(ajustar(linea.substring(desde, parte.range.first), corregir, desde == 0))
                    append(parte.value)
                    desde = parte.range.last + 1
                }
                append(ajustar(linea.substring(desde), corregir, desde == 0))
            }
            val es = idioma == Idioma.ES
            val pregunta = limpia.startsWith('¿') || (if (es) preguntaEs else preguntaEn).containsMatchIn(limpia)
            val signo = when {
                limpia.last() in ".!?…,:;”»\"'()]" -> ""
                desde == linea.length && !limpia.last().isDigit() -> ""
                pregunta -> "?"
                limpia.startsWith('¡') -> "!"
                limpia.any(Char::isLetter) && limpia.last().isLetterOrDigit() -> "."
                else -> ""
            }
            val abrir = es && (limpia.endsWith('?') || signo == "?") && '¿' !in limpia &&
                limpia.first().isLetter() && !limpia.contains(Regex("""[.!?]\s"""))
            (if (abrir) "¿" else "") + limpia + signo
        }

    private fun ajustar(fragmento: String, corregir: Boolean, inicio: Boolean): String {
        var salida = fragmento.replace(espacios, " ").replace(antesDeSigno, "")
        if (corregir) {
            salida = corregible.replace(salida) { erratas[it.value] ?: it.value }
            salida = repetida.replace(salida) { it.groupValues[1] }
        }
        return inicioOracion.replace(salida) { coincidencia ->
            val (prefijo, signo, termino) = coincidencia.destructured
            if ((prefijo.isEmpty() && !inicio) || termino.any(Char::isUpperCase)) coincidencia.value
            else prefijo + signo + termino.replaceFirstChar { it.titlecase(Locale.ROOT) }
        }
    }

    private fun presentar(texto: String, idioma: Idioma): String {
        val es = idioma == Idioma.ES
        val aperturas = if (es) mapOf(
            "Te escribo para informarte que " to "Te informo que ",
            "Le escribo para informarle que " to "Le informo que ",
            "Por medio de la presente le informo que " to "Le informo que ",
            "Porfa " to "Por favor, ",
            "Por favor " to "Por favor, ",
            "Quería saber si " to "Quisiera saber si ",
        ) else mapOf(
            "I am writing to let you know that " to "Please note that ",
            "I just wanted to ask if " to "I would like to ask whether ",
            "I'd like to know if " to "I would like to know whether ",
            "Thanks for " to "Thank you for ",
        )
        val saludo = if (es) Regex("""^(Hola|Buenos días|Buenas tardes|Buenas noches)[,.!] +""")
            else Regex("""^(Hello|Good morning|Good afternoon|Good evening)[,.!] +""")
        val cierre = if (es) Regex("""(?<=[.!?]) +(?=(?:Gracias|Muchas gracias|Saludos cordiales|Atentamente)[!,.]?$)""")
            else Regex("""(?<=[.!?]) +(?=(?:Thanks|Thank you|Best regards|Sincerely)[!,.]?$)""")
        return texto.lineSequence().joinToString("\n") { linea ->
            val entrada = saludo.find(linea)
            val cuerpo = linea.removePrefix(entrada?.value.orEmpty())
            val normal = if (entrada != null && cuerpo.takeWhile(Char::isLetter).none(Char::isUpperCase) &&
                protegido.find(cuerpo)?.range?.first != 0
            ) cuerpo.replaceFirstChar { it.titlecase(Locale.ROOT) } else cuerpo
            val cambio = aperturas.entries.firstOrNull { normal.startsWith(it.key) }
            val formal = if (cambio != null) cambio.value + normal.removePrefix(cambio.key) else normal
            val cabecera = entrada?.let { it.value.trimEnd() + "\n\n" }.orEmpty()
            cabecera + formal.replace(cierre, "\n\n")
        }
    }

    private val relevante = Regex(
        """\d|[?¿]|\b(?:no|nunca|excepto|antes|plazo|necesito|adjunto|confirma|pendiente|debe|urgente|mañana|hoy|not|never|except|before|deadline|need|attached|confirm|pending|must|urgent|tomorrow|today)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val saludoBreve = Regex(
        """^(?:hola|buenos días|muchas gracias|gracias|saludos|hello|good morning|thank you|thanks|best regards)[!.]?$""",
        RegexOption.IGNORE_CASE,
    )

    /** Extrae oraciones completas en el orden original y evita truncar cifras. */
    private fun resumir(texto: String): String {
        val partes = texto.trim().split(frases).filter { it.isNotBlank() }
        if (partes.size < 2) return texto.trim()
        val unicas = partes.filterNot(saludoBreve::matches).ifEmpty { partes }.distinct()
        val elegidas = unicas.indices.filter { relevante.containsMatchIn(unicas[it]) }.toMutableSet()
        elegidas.add(0)
        if (elegidas.size == 1) elegidas.add(unicas.lastIndex)
        return unicas.filterIndexed { indice, _ -> indice in elegidas }.joinToString(" ")
    }

    private enum class Tema(val indicios: Regex, val respuestaEs: String, val respuestaEn: String) {
        HORARIO(
            Regex("""\b(?:hora|horario|cita|reunión|reunion|meeting|appointment|schedule|time)\b"""),
            "Gracias por el aviso. ¿Qué horarios hay disponibles?",
            "Thank you for the update. What times are available?",
        ),
        DOCUMENTO(
            Regex("""\b(?:documentos?|formularios?|archivos?|comprobantes?|facturas?|documents?|forms?|files?|invoices?)\b"""),
            "Gracias por la información. ¿Hay algún requisito de formato para los documentos?",
            "Thank you for the information. Are there any formatting requirements for the documents?",
        ),
        PRECIO(
            Regex("""\b(?:precio|presupuesto|costo|importe|cotización|price|quote|estimate|cost)\b"""),
            "Gracias por tu mensaje. ¿Podrías detallar qué incluye el importe?",
            "Thank you for your message. Could you clarify what the amount includes?",
        ),
    }

    private fun responder(texto: String, idioma: Idioma): String {
        val es = idioma == Idioma.ES
        val limpio = texto.trim().lowercase(Locale.ROOT)
        val tema = Tema.entries.firstOrNull { it.indicios.containsMatchIn(limpio) }
        return when {
            tema != null -> if (es) tema.respuestaEs else tema.respuestaEn
            limpio.trimEnd('!', '.') in setOf("gracias", "muchas gracias", "thanks", "thank you") ->
                if (es) "¡Con gusto!" else "You're welcome!"
            limpio.endsWith('?') -> if (es) "Gracias por la pregunta. ¿Podrías darme un poco más de contexto?"
                else "Thanks for asking. Could you share a little more context?"
            else -> if (es) "Gracias por tu mensaje. ¿Hay algo que necesites de mi parte?"
                else "Thank you for your message. Is there anything you need from me?"
        }
    }

    private fun explicar(texto: String, idioma: Idioma): String {
        val es = idioma == Idioma.ES
        val entradas = palabra.findAll(texto).map { it.value }.distinct().mapNotNull { sigla ->
            val significado = glosario[sigla] ?: return@mapNotNull null
            sigla + " — " + if (es) significado.first else significado.second
        }.toList()
        val oraciones = texto.split(frases).filter(String::isNotBlank)
        val preguntas = oraciones.filter { it.endsWith('?') }
        val datos = oraciones.filter { it.any(Char::isDigit) && !it.endsWith('?') }
        return buildList {
            addAll(entradas)
            if (preguntas.isNotEmpty()) add((if (es) "Preguntas" else "Questions") + "\n" + preguntas.joinToString("\n"))
            if (datos.isNotEmpty()) add((if (es) "Datos con cifras" else "Figures") + "\n" + datos.joinToString("\n"))
            if (isEmpty()) add((if (es) "Ideas principales" else "Main points") + "\n" + resumir(texto))
        }.joinToString("\n\n")
    }

    private val glosario = mapOf(
        "PDF" to ("Formato de documento portátil" to "Portable document format"),
        "ETA" to ("Hora estimada de llegada" to "Estimated time of arrival"),
        "FYI" to ("Para tu información" to "For your information"),
        "ASAP" to ("Lo antes posible" to "As soon as possible"),
        "RSVP" to ("Se solicita confirmar asistencia" to "Please confirm attendance"),
        "TBD" to ("Por definir" to "To be determined"),
        "FAQ" to ("Preguntas frecuentes" to "Frequently asked questions"),
        "EOD" to ("Al final del día" to "End of day"),
    )
}
