package com.titanskeyboard.keyboard.hablar

import java.text.Normalizer

/**
 * 1.5.0 · Qué quiere la persona cuando pide escribir algo. Puro, en español e inglés; se prueba sin teléfono.
 *
 * - LITERAL («escribe…», «anota…», «pon…»): va a la tarjeta exactamente lo dicho después de la orden, sin ninguna IA.
 * - REDACTAR («genera/redacta/necesito un mensaje…», o con un tono): lo redacta la IA solo con lo que la persona dijo.
 */
internal object OrdenEscribir {
    /** [texto] vacío: la orden vino sola y el texto es la siguiente frase. */
    data class Literal(val texto: String)

    /** Sin acentos ni mayúsculas y con el MISMO largo: lo que se halla aquí se recorta del texto original. */
    internal fun plegar(texto: String): String = buildString(texto.length) {
        for (c in texto) append(Normalizer.normalize(c.toString(), Normalizer.Form.NFD)[0].lowercaseChar())
    }

    private const val ANTES =
        """^[\s¡¿"«“]*(?:(?:ok|okay|oye|mira|bueno|hola|hey|por favor|porfa|a ver|ahora|pues|entonces|please|now)[\s,.:;!]+)*"""
    private const val GENERO =
        """(?:mensajes?|mensajito|correo|email|e-?mail|mail|texto|carta|respuesta|contestacion|publicacion|nota|borrador|post|saludo|felicitacion|""" +
            """invitacion|disculpa|agradecimiento|recordatorio|whatsapp|comentario|descripcion|message|text|letter|reply|note|draft|greeting|""" +
            """invitation|apology)"""
    /** Solo tras «escribe un/una…»: cosas que alguien tiene que inventar. */
    private const val OBRA =
        """(?:poema|cuento|historia|chiste|frase|parrafo|resumen|lista|anuncio|titulo|biografia|propuesta|resena|cancion|oracion|discurso|""" +
            """poem|story|joke|paragraph|summary|list|title|proposal|speech|song|bio)"""
    private const val TONO =
        """(?:profesional|formal|informal|casual|amable|cordial|elegante|seri[oa]|respetuos[oa]|cortes|educad[oa]|carinos[oa]|bonit[oa]|""" +
            """professional|polite|friendly)"""
    private const val INFINITIVO = """(?!que\b|decir|\w+(?:ar|er|ir)(?:les?|me|se|l[ao]s?)?\b)"""
    private const val QUIEN = """(?:mi |mis |la |el |los |las |un |una |su |my |the )?\w+"""

    private val orden = Regex(
        ANTES + """(?:(?:quiero|necesito|quisiera) que (?:me )?(?:escribas|anotes|apuntes|pongas|transcribas)|i (?:want|need) you to (?:write|type)|""" +
            """(escribe(?:me)?|escriba(?:me)?|anota(?:me)?|apunta(?:me)?|pon(?:me)?|transcribe(?:me)?|teclea|write down|write|type|put)|""" +
            """((?:me )?(?:puedes|podrias) (?:escribir(?:me)?|anotar(?:me)?|poner(?:me)?)|(?:can|could) you (?:write|type)))\b""",
    )
    private val separa = Regex("""^[\s,.:;…"«“]+""")
    private val cortesia = Regex("""^[\s,]*(?:por favor|please)(?:[,.:;]+|\s*$)""")
    /** «Escribe exactamente: …», «escribe esto tal cual: …»: ahí nada de lo que siga cuenta como una orden. */
    private val exacto = Regex(
        """^(?:(?:esto|lo siguiente|this) )?(?:exactamente|tal cual|literalmente|palabra por palabra|exactly|literally|word for word)""" +
            """(?:\s+(?:esto|lo siguiente|lo que (?:te )?(?:voy a decir|diga|digo)|this|the following)\b[\s,.:;…"«“]*|\s*[,.:;…]+[\s"«“]*|\s*$)""",
    )
    /** «Escribe un mensaje: ya voy»: lo que sigue a la pausa es el texto, salvo que siga describiendo el mensaje. */
    private val tituloYTexto = Regex(
        """^(?:(?:un|una|el|la|otro|otra|a|an|the|another) )?$GENERO\s*[,.:;…]+[\s"«“]*(?=\S)""" +
            """(?!(?:que|de|del|para|con|en|sobre|pero|muy|mas|bien|cort[oa]|larg[oa]|breve|y|a|diciendo\w*|dile|diles|avisa\w*|informa\w*|pid\w*|$TONO|that|saying|for|to|about|with|in|but|and|short|tell|ask)\b)""",
    )
    private val introduce = Regex(
        """^(?:exactamente |tal cual |literalmente )?(?:lo siguiente|el siguiente (?:mensaje|texto)|the following|lo que (?:te )?voy a decir)\b[\s,.:;…"«“]*|""" +
            """^(?:exactamente )?(?:esto|est[ea] (?:mensaje|texto|nota)|ahi|aqui|lo que (?:te )?(?:voy a decir|diga|digo)|this)(?:\s*[,.:;…]+\s*["«“]?|\s*$)""",
    )
    private val otraCosa = Regex("""^(?:on )?(?:un |una |la |el |las |the |an |a |some )?(?:alarma|musica|cancion|temporizador|despertador|volumen|brillo|modo avion|modo oscuro|noticias|radio|timer|alarm|music|volume|news)\b""")
    private val redacta = Regex(
        """^(?:un|una|otro|otra|unos|unas|a|an|another|some) (?:\w+ ){0,2}(?:$GENERO|$OBRA)\b|""" +
            """^(?:el|la|the) (?:\w+ )?$GENERO (?:para|a|de|diciendo|que diga|for|to|saying|$TONO)\b|^$GENERO (?:para|a|for|to|diciendo|saying|$TONO)\b|""" +
            """^(?:algo (?:\w+ )?(?:para|sobre|de|que)|algo $TONO|sobre|acerca de|something|about)\b|^(?:me|him|her|them) (?:a|an|another) |""" +
            """^(?:a|to) (?!la |las |el |los |the )$QUIEN(?: \w+)? (?:que|diciendo\w*|that|saying)\b|^(?:en|in) (?:ingles|espanol|english|spanish)\b""",
    )
    private val tono = Regex(
        """^(?:mas |muy )?(?:profesionalmente|formalmente|amablemente|professionally|politely)\b|""" +
            """^(?:de (?:una )?(?:manera|forma)|(?:en|con) (?:un )?tono|in a) (?:mas |muy )?$TONO\b|""" +
            """\b(?:de (?:una )?(?:manera|forma)|(?:en|con) (?:un )?tono|que suene|hazlo|in a|make it(?: sound)?) (?:mas |muy |more )?$TONO(?: (?:y|and|pero) \w+)?(?: way| tone)?\W*$|""" +
            """\b(?:profesionalmente|professionally)\W*$|""" +
            // Solo al empezar: en «escribe gracias por tu respuesta amable» eso es parte del texto.
            """^(?:(?:me|him|her|them) )?(?:(?:un|una|otro|otra|el|la|a|an|the|another) (?:\w+ )?)?(?:$GENERO (?:mas |muy |bien )?$TONO|$TONO $GENERO)\b""",
    )
    /** «Escribe un mensaje que diga ya voy»: el texto viene dado. Con «que diga que…» hay que darle la vuelta a la frase: IA. */
    private val queDiga = Regex(
        """^(?:(?:un|una|el|la|a|the) (?:\w+ )?$GENERO (?:(?:para|a|for|to) $QUIEN(?: \w+)? )?)?(?:que digan?|that says)\b(?![\s,:]*(?:que|that)\b)(?: lo siguiente\b)?[\s,.:;…"«“]*""",
    )
    private val cambio = Regex(
        """^(?:mas|menos|otra version|lo mismo|en ingles|en espanol|tambien|al (?:final|principio|comienzo|inicio)|more|less|another version|the same|it|also|at the (?:end|beginning|start))\b|\b(?:en (?:vez|lugar) de|instead of)\b|^(?:el|la|ese|esa|eso|lo)\b.{0,30}\b(?:campo|mas|menos)\b""",
    )

    /** La orden literal, o null si no lo es. [conBorrador]: hay un texto en la tarjeta («pon más corto» habla de él). */
    fun literal(dicho: String, conBorrador: Boolean = false): Literal? {
        val f = plegar(dicho)
        val m = orden.find(f) ?: return null
        var i = trasLaOrden(f, m)
        fun saltar(r: Regex): Boolean = r.find(f.substring(i))?.let { i += it.range.last + 1 } != null
        // Una pregunta («¿puedes escribir en árabe?») no es un dictado.
        if (m.groupValues[2].isNotEmpty() && dicho.trimEnd().endsWith('?')) return null
        val pon = m.groupValues[1].startsWith("pon") || m.groupValues[1] == "put"
        val resto = f.substring(i)
        if (saltar(exacto)) return Literal(seguro(dicho.substring(i)))
        if (pon && otraCosa.containsMatchIn(resto)) return null
        if (conBorrador && (cambio.containsMatchIn(resto) || pon && ReglasHablar.pideCambio(resto))) return null
        if (tono.containsMatchIn(resto)) return null
        val dado = queDiga.find(resto)
        if (dado != null) i += dado.range.last + 1
        else if (!saltar(tituloYTexto)) {
            // «Escribe lo siguiente de manera profesional: …» también pide redactar.
            if (saltar(introduce) && tono.containsMatchIn(f.substring(i))) return null
            if (algo.matches(f.substring(i))) return Literal("")
            if (redacta.containsMatchIn(f.substring(i))) return null
        }
        return Literal(seguro(dicho.substring(i)))
    }

    /** Dónde empieza lo que viene después de la orden (sin «por favor» ni la pausa). */
    private fun trasLaOrden(f: String, m: MatchResult): Int {
        var i = m.range.last + 1
        for (r in listOf(cortesia, separa)) r.find(f.substring(i))?.let { i += it.range.last + 1 }
        return i
    }

    private val algo = Regex("""(?:algo|something)\W*""")

    /** Solo lo seguro: sin espacios de más y con mayúscula al empezar. Ni una palabra cambia. */
    fun seguro(texto: String): String {
        val t = texto.trim().replace(Regex("""[ \t]+"""), " ")
        val primera = t.takeWhile { !it.isWhitespace() }
        val nombre = primera.any { it.isUpperCase() || it == '@' || it == '/' } || '.' in primera.dropLast(1)
        val i = t.indexOfFirst { it.isLetterOrDigit() }
        return if (nombre || i < 0) t else t.replaceRange(i, i + 1, t[i].uppercase())
    }

    private const val PIDE =
        """(?:haz(?:me|le)?|hacer(?:me|le)?|ha(?:gas|ga|game|ces)|prepara(?:me|r)?|dame|arma(?:me)?|genera(?:me|r)?|generes|crea(?:me|r)?|crees|elabora(?:me)?|""" +
            """manda(?:me|le|r)?|mandes|envia(?:me|le|r)?|envies|redact\w*|escrib\w*|quiero|necesito|quisiera|ocupo|""" +
            """write|draft|compose|generate|create|make|prepare|give|send|need|want)"""
    private const val DETALLE = """(?:$TONO|bien|muy|mas|cort[oa]|larg[oa]|nuev[oa]|y|de (?:manera|forma|trabajo|texto|whatsapp)|en (?:tono|ingles|espanol)|short|nice|new)"""
    /** Sin «saludo», «felicitación»…: esos ya dicen de qué van. */
    private const val VACIO = """(?:mensajes?|mensajito|correo|email|mail|texto|carta|publicacion|nota|post|whatsapp|message|text|letter|note)"""
    private val soloOrden = Regex(
        """^.{0,40}?\b$PIDE(?: (?:me|him|her|them))?(?: (?:un|una|otro|otra|el|la|a|an|another))?(?: (?!est[ea]\b|es[ea]\b|this\b|that\b)\w+){0,2}? $VACIO(?: $DETALLE)*""" +
            """(?: (?:para|a|to|for) $INFINITIVO$QUIEN(?: \w+)?)?(?: $DETALLE)*(?: por favor| please)?$|""" +
            """^(?:\w+ )?(?:redact\w*|draft|compose)(?: (?:algo|something)(?: $TONO)?)?(?: por favor| please)?$""",
    )

    /**
     * Pidió un texto y no dijo qué debe decir («hazme un mensaje profesional para Ana»). Antes salía así a la IA, que se lo
     * inventaba (pasa también si la persona hace una pausa y el micrófono se cierra): ahora se le pregunta.
     */
    fun faltaQueDecir(dicho: String): Boolean = soloOrden.matches(ReglasHablar.plano(dicho))

    /** «Escribe un mensaje» sin tono: lo que diga después va tal cual. Con «genera», «redacta»… o un tono, lo redacta la IA. */
    fun ordenLiteral(dicho: String): Boolean = plegar(dicho).let { f ->
        orden.find(f)?.let { !tono.containsMatchIn(f.substring(trasLaOrden(f, it))) } ?: false
    }

    private val anuncia = Regex(
        """\b(?:(?:que|donde) (?:le |les )?(?:digas?|digan|ponga)|diciendo(?:les?)?|para (?:decir|avisar|informar|comentar|contar|recordar|explicar)(?:les?)?|""" +
            """that says|saying|(?:dile|diles|avisale|avisales|informale|recuerdale)(?: a $QUIEN(?: \w+)?(?= que\b))?|(?:tell|text) (?:him|her|them))\b(?: mas o menos(?: (?:esto|asi))?\b)?(?: lo siguiente\b)?""",
    )
    private val encabeza = Regex(
        """$ANTES(?:\w+ ){0,4}?$PIDE(?: (?:me|him|her|them))?(?: (?:un|una|otro|otra|el|la|a|an|another))?(?: \w+){0,2}? $GENERO\b(?: $DETALLE\b)*(?: (?:para|a|to|for) $INFINITIVO$QUIEN)?""",
    )
    private val tonoFinal = Regex(
        """[\s,.]*\b(?:de (?:una )?(?:manera|forma)|(?:en|con) (?:un )?tono|in a) (?:mas |muy |more )?$TONO(?: (?:y|and|pero) \w+)?(?: way| tone)?\W*$""",
    )
    /** El «que» que sobra. No el de «que tengas buen día» o «que te vaya bien» (un deseo), ni “that is fine”. */
    private val que = Regex(
        """^(?:que (?!(?:te|le|les|lo|la|los|las|se|nos) (?:vaya|vayan|mejores?|mejoren|bendiga|pases?|pasen|cuides?|cuiden|diviertas?|diviertan|recuperes?|recuperen)\b|""" +
            """(?:tengas?|tengan|tengamos|pases?|pasen|cumplas?|cumplan|descanses?|descansen|disfrutes?|disfruten|duermas?|duerman|viva|vivan|dios|todo (?:salga|te salga|vaya|les?))\b)|""" +
            """that (?!(?:is|was|will|would|s|sounds|works|looks|makes|day|one|time)\b|['’]))""",
    )

    /** Lo que la persona dijo que debe decir el texto, sin la orden: el botón «Usar mis palabras». Si no se distingue, todo. */
    fun misPalabras(dicho: String): String {
        val f = plegar(dicho)
        val corte = (anuncia.find(f) ?: encabeza.find(f))?.let { it.range.last + 1 } ?: 0
        val fin = tonoFinal.find(f, corte)?.range?.first ?: dicho.length
        return sinQue(dicho.substring(corte, fin)).ifBlank { seguro(dicho) }
    }

    /** «(diciendo) que llego tarde» → «Llego tarde». */
    fun sinQue(texto: String): String {
        val t = texto.replace(separa, "")
        // «Qué bueno verte» lleva acento: no es el «que» de «diciendo que…».
        return seguro(que.find(plegar(t))?.takeIf { t[2] != 'é' && t[2] != 'É' }?.let { t.substring(it.range.last + 1) } ?: t)
    }

    private val contenido = Regex("""\b(?:que (?:le |les )?dig\w*|diciendo\w*|para (?:decir|avisar|informar)\w*|that says|saying)\b""")

    /** La orden sin lo que debe decir el texto: «un mensaje que diga que la pantalla se rompió» no pide leer la pantalla. */
    fun soloLaOrden(plano: String): String = contenido.find(plano)?.let { plano.substring(0, it.range.first) } ?: plano

    private val nuevo = Regex("""\b$PIDE(?: \w+)? (?:un|una|a|an) (?:\w+ ){0,2}$GENERO\b""")

    /** Pide un texto nuevo (no otro parecido): el borrador de antes no va a la IA, para que no se mezclen. */
    fun textoNuevo(dicho: String): Boolean = nuevo.containsMatchIn(ReglasHablar.plano(dicho))

    private val olvida = setOf("cancela", "cancelar", "cancelalo", "olvidalo", "dejalo", "ya no", "nada", "cancel", "never mind", "nevermind", "forget it")

    /** Mientras se espera el texto, solo esto lo cancela: todo lo demás es el texto. */
    fun cancela(dicho: String): Boolean = ReglasHablar.plano(dicho) in olvida
}
