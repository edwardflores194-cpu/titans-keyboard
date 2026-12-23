package com.titanskeyboard.keyboard.hablar

import com.titanskeyboard.keyboard.CorreccionDictado
import com.titanskeyboard.keyboard.guia.OcultarDatos
import com.titanskeyboard.keyboard.guia.PoliticaPantalla
import java.text.Normalizer
import java.util.Locale

/** 1.5.0 · Qué quiso decir la persona y qué no puede salir. Puro, en español e inglés; se prueba sin teléfono. */
object ReglasHablar {
    /** Sin mayúsculas, acentos ni signos: «¡No, gracias!» → «no gracias». */
    internal fun plano(texto: String): String =
        Normalizer.normalize(texto.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(Regex("""\p{M}+"""), "")
            .replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()

    private val cerrar = setOf(
        "cierra", "cierralo", "cerrar", "callate", "adios", "eso es todo", "nada mas", "terminamos", "termine", "ya termine",
        "close", "close it", "shut up", "goodbye", "bye", "that s all", "that is all", "thats all", "nothing else",
        "i m done", "im done",
    )
    private val no = setOf(
        "no", "no no", "no gracias", "no muchas gracias", "nada", "nada gracias", "no nada", "no nada mas", "no eso es todo",
        "no gracias eso es todo", "no gracias nada mas", "no gracias asi esta bien", "no ya", "no ya esta", "ya", "ya no", "asi esta bien", "no asi esta bien", "ninguna", "por ahora no", "no por ahora",
        "nope", "no thanks", "no thank you", "no that s all", "no thats all", "not now", "i m good", "im good", "no i m good",
    )
    private val si = setOf(
        "si", "si por favor", "si claro", "claro", "claro que si", "si otra cosa", "si una cosa mas", "otra cosa", "una cosa mas",
        "yes", "yes please", "yeah", "yep", "sure", "one more thing",
    )
    private val inserta = setOf(
        "insertalo", "inserta", "insertar", "insertala", "ponlo", "si insertalo", "insertalo por favor", "inserta eso",
        "insert", "insert it", "put it in", "yes insert it",
    )

    fun quiereCerrar(texto: String): Boolean = plano(texto) in cerrar
    /** Solo cuenta justo después de «¿Algo más?». */
    fun esNo(texto: String): Boolean = plano(texto) in no
    fun esSi(texto: String): Boolean = plano(texto) in si
    fun quiereInsertar(texto: String): Boolean = plano(texto) in inserta

    private val pantalla = Regex(
        """\b(pantalla|lo que (veo|ves|se ve|dice (aqui|ahi)|esta (aqui|abierto))|que (ves|se ve|dice (aqui|ahi|este|esta|el mensaje|la pagina))|""" +
            """(este|ese|esta|esa) (mensaje|correo|email|chat|conversacion|texto|pagina|articulo|publicacion|carta|anuncio|formulario)|""" +
            """(respondele|contestale|respondelo|contestalo)|lee(me)? (esto|eso|aqui)|(explicame|resume|resumeme|traduceme|traduce) (esto|eso|aqui)|""" +
            """screen|what (do )?you see|what does (this|it|that) say|(this|that) (message|email|chat|conversation|text|page|article|post|letter|form|ad)|""" +
            """(reply|respond|answer) to (this|that|him|her|them)|(read|explain|summarize|translate) (this|that))\b""",
    )

    // 1.5.0 · Formas de hablar de todos los días: «mira lo que me escribió», «esta noticia», «lo que estoy viendo»…
    private const val COSA = """(noticias?|titular|oferta|producto|post|comentario|tuit|tweet|reel|video|foto|imagen|aviso|sitio|web|perfil|captura|""" +
        """parrafo|factura|recibo|contrato|documento|promocion|invitacion|resena|news|story|headline|offer|product|comment|picture|photo|image|website|site|""" +
        """document|ad|review)"""
    private const val HIZO = """(escribi\w*|mand(o|aron)|envi(o|aron)|contest(o|aron)|respondi\w*|pus(o|ieron)|lleg(o|aron)|comento)"""
    private const val MIRA = """(mira|mire|mires|mirame|veas|analiza(me)?|echa(le|me)? (un ojo|un vistazo|una mirada) a|fijate( en)?|chequea|checa|revisa|ve|lee|leas|leeme|look at|check( out)?|read|see)"""
    private val natural = Regex(
        """\b($MIRA (esto|eso|this|that)\b(?! (es (lo que|para|que)|is what))|""" +
            """$MIRA (bien )?(a ver )?lo que (me |nos |le |ahi |aqui )?(dic\w*|dij\w*|sale|aparece|hay|pone|pregunt\w*|public\w*|$HIZO)|""" +
            """mira (a ver )?que (dice|pone) (aqui|ahi|(la|el|este|esta) (noticia|pagina|articulo|mensaje|texto|correo|publicacion))|""" +
            """mira (aqui|aca)(?= (y|que|a ver)\b|$)|lo que (me|nos) (acaba\w* de (escribir|mandar|enviar|poner)|$HIZO)|""" +
            """(contesta\w*|respond\w*) (a )?lo que (me|nos) (dijo|dijeron|pregunt\w*)|(este|esta|estos|estas|this|these) $COSA|""" +
            """lo que (yo )?(estoy|estas) (viendo|leyendo|mirando)|lo que tengo (aqui|abierto|en frente|enfrente|delante)|""" +
            """(estoy|ando) (aqui )?(en|viendo|leyendo|mirando) (esta|este|una|un) (pagina|articulo|app|aplicacion|publicacion|chat|conversacion|$COSA)|""" +
            """me (llego|salio|aparecio|aparece|sale) (esta|este|esto)|""" +
            """what (i m|im|i am) (looking at|seeing|reading|watching)|what (he|she|they) (just )?(wrote|sent|texted|posted)|look at what|i (just )?got this)\b""",
    )

    private const val CIERTO = """(real(es)?|verdad|ciert[oa]s?|verdader[oa]s?|fals[oa]s?|mentiras?|fake|(una |un )?(estafa|fraude|bulo|engano)|legitim[oa]|confiables?|""" +
        """true|legit|legitimate|(a )?(scam|hoax|lie))"""

    /** Hablan de lo que se ve solo si todavía no hay charla: después, «este tema» o «eso» es lo que venían hablando. */
    private val suelto = Regex(
        """\b((este|ese) (tema|asunto)\b(?! (de|del|sobre|es)\b)|this (topic|subject)\b(?! (of|is))|(esa|ese|that) $COSA|""" +
            """(esa|esta|this|that) (informacion|information|info|empresa|compania|tienda|company|store|shop|business)|(ayudame|help me) (con|with) (esto|eso|this|that)|""" +
            """^que (me|nos) (escribi\w*|mand(o|aron)|puso)|""" +
            """(opinas|opinion|piensas|crees|parece|think) ((de|sobre|of|about) )?(esto|eso|this|that)|(revisa|chequea|checa) si (esto|eso)|""" +
            """(contest\w*|respond\w*) (a )?(esto|eso)|(que|como) (le|les) (contesto|respondo|digo)|what (should|do) i (say|reply|answer)|(research|investigacion|busqueda) (de|on) (esto|eso|this|that)|""" +
            """(esto|eso|this|that) (es|sea|sera|is) (algo )?$CIERTO|(es|sera|is) (algo )?($CIERTO )?(esto|eso|this|that)( $CIERTO)?$|""" +
            """que (es|significa|quiere decir) (esto|eso)|de que (trata|se trata) (esto|eso)|what is this|what s this|what does this mean|""" +
            """(sobre|acerca de|about) (esto|eso|this|that))\b""",
    )

    /** «Se me rompió la pantalla» habla del aparato, no de lo que se ve. */
    private val aparato = Regex(
        """\b((romp|quebr|raj|arregl|repar|cambi|limpi)\w* (la |mi |una |de )*pantalla|se (me |le )?(romp|quebr|raj)\w* la pantalla|pantalla (rota|quebrada|rajada|nueva|negra|de (cine|repuesto)|del? (carro|tele\w*|computador\w*|laptop))|""" +
            """protector de pantalla|(broke|fix|replace|crack|cracked|clean) (my|the|a) screen|(broken|cracked|new) screen|screen protector|se (me |le )?(rompio|quebro|rajo) (la |mi )pantalla)\b""",
    )

    // Sin comas no se distingue «no, mira…» de «no mira»: cuentan solo las formas que de verdad prohíben («no mires», «sin mirar»).
    private const val NO_HAGAS = """(no|nunca|tampoco)( (quiero|necesito|hace falta|me|lo|la|le|que)){0,4}"""
    private const val SIN_HACER = """(sin|no (hace falta|necesitas|tienes que))"""
    private const val DO_NOT = """(don t|dont|do not|without|never)( (need to|want you to|you|have to)){0,2}"""

    /** «No mires la pantalla», “don't look at my screen”: ni se lee ni se manda la de hace un momento. */
    private val noMires = Regex(
        """\b($NO_HAGAS (mires|leas|veas|revises|uses)|$SIN_HACER (mirar|leer|ver|revisar|usar)|$DO_NOT (look|looking|read|reading|see|use|using|check|checking))( \w+){0,2} (pantalla|screen)\b""",
    )
    /** El pedido sin lo que va dentro de un mensaje («dile que no mires…» no es para el teclado). */
    private fun sinMensaje(texto: String): String = OrdenEscribir.soloLaOrden(plano(texto)).let { t ->
        loQueDice.find(t)?.let { t.substring(0, it.range.first) } ?: t
    }

    fun prohibePantalla(texto: String): Boolean = noMires.containsMatchIn(sinMensaje(texto))

    /**
     * ¿Pregunta por lo que está viendo? Solo entonces se lee la pantalla (nunca por iniciativa de la IA). «Mira» a secas no
     * cuenta: es una muletilla. [conCharla]: ya venían hablando de algo.
     */
    fun pideVerPantalla(texto: String, conBorrador: Boolean = false, conCharla: Boolean = false): Boolean {
        if (prohibePantalla(texto)) return false
        val t = aparato.replace(plano(texto), " ")
        // Con un borrador en la tarjeta, «haz este mensaje más corto» o «traduce esto» hablan del borrador, no de la pantalla.
        if (conBorrador && cambiar.containsMatchIn(t)) return pantallaClara.containsMatchIn(t)
        // 1.5.0: «un mensaje que diga que la pantalla se rompió» no pregunta por la pantalla: solo cuenta la orden.
        val orden = if (pideRedactar(texto)) OrdenEscribir.soloLaOrden(t) else t
        if (pantalla.containsMatchIn(orden)) return true
        val pedido = loQueDice.find(orden)?.let { orden.substring(0, it.range.first) } ?: orden // «dile que esta noticia es falsa»
        return natural.containsMatchIn(pedido) || !conCharla && suelto.containsMatchIn(pedido)
    }

    private val pantallaClara = Regex("""\b(pantalla|screen|lo que (veo|ves|se ve|estoy viendo)|que ves|mira (esto|lo que (me|nos|dice))|what (do )?you see|look at (this|what))\b""")

    // ---------- 1.5.0 · Buscar en Internet ----------

    private val clausulas = Regex("""[.,;:¿?¡!\n]+|\s(?:y|e|pero|luego|despues|entonces|and|then|but)\s""")
    /** Lo que va antes de la orden: «ok, por favor», «quiero que», «puedes», “can you”. */
    private val antesDeBuscar = Regex(
        """^((ok|okay|oye|mira|bueno|hola|hey|por favor|porfa|a ver|ahora|pues|tambien|please|now|also|me|(quiero|necesito|quisiera|me gustaria) que|(quiero|necesito) |""" +
            """(me )?(puedes|podrias|puede)|ayudame a|vamos a|i (want|need) you to|(can|could|would) you|let s|help me) ?\b *)+""",
    )
    private val ordenBuscar = Regex(
        """^(busca(me|lo|la|le)?|buscar(me|lo|la)?|busques|investiga(me|lo|la)?|investigar(lo|la)?|investigues|averigua(me|lo|la)?|averiguar|averigues|""" +
            """verifica(me|lo|la)?|verificar(lo|la)?|verifiques|comprueba(me|lo|la)?|comprobar(lo|la)?|compruebes|confirma(me)? si|googlea\w*|""" +
            """(haz|hazme|hacer|hagas|dame) (un |una |algo de |mas )?(research|investigacion|busqueda)|research|search|look (it |this |that )?up|look for|""" +
            """corrobora(me|lo|la)?|corroborar(lo|la)?|(chequea|checa|chequeame|confirma|confirmame|confirmar) (est[ae]|es[ae]) (informacion|dato|$COSA)|""" +
            """investigate|verify|fact check|google|find out|(check|confirm) (if|whether))\b""",
    )
    /** Con «lo/la» pegado no puede ser otra cosa que un pedido, aunque el dictado no ponga comas. */
    private val buscarSeguro = Regex("""\b(investiga(l[oa]|me)|averigua(l[oa]|me)|verifical[oa]|compruebal[oa]|buscam[el]\w*|buscal[oa] en|haz(me)? (un |una |algo de )?(research|busqueda)|fact check|en (internet|google|la web|la red)\b.{0,12}\bbusca\w*|busca\w* (\w+ ){0,3}en (internet|google|la web|la red|linea))\b""")
    /** Buscar palabras, revisar ortografía o buscar algo en la misma pantalla no es Internet. */
    private val noEsInternet = Regex(
        """\b(ortografia|gramatica|acentos|puntuacion|redaccion|spelling|grammar|punctuation|bien escrito|sinonimos?|synonyms?|(otra|una|la|another|a|a better|a different) (palabra|frase|forma|manera|word|phrase|way)|como (decir|escribir)\w*|""" +
            """(si )?(me (escuchas|oyes|entiendes|entendiste)|entendiste)|(you )?(can )?(hear|understand) me|""" +
            """en (mi|la|esta|este|el) (pantalla|pagina|mensaje|texto|correo|chat|borrador|contactos?|galeria|telefono|calendario)|(on|in) (my|the|this) (screen|page|message|text|email|chat|draft|phone|contacts|calendar))\b""",
    )
    private val enInternet = Regex("""\b(internet|google|la web|la red|online|en linea|the web)\b""")
    private val dudaDirecta = Regex(
        """\b((saber|dime|decirme|digas|diga|ver|confirmar\w*|confirmame|chequea|checa|revisa|know|tell me|see|check) (si|if|whether) (\w+ ){0,6}?(es|son|sea|sera|fue|is|are|was) (\w+ )?$CIERTO|""" +
            """(crees|piensas|think) (que |that )?(\w+ ){0,4}?(es|sea|sera|is) (\w+ )?$CIERTO|""" +
            """(est[ae]|es[ae]|this|that) $COSA (es|sera|is) (\w+ )?$CIERTO|$CIERTO o (no\b|es )?$CIERTO?|es $CIERTO o no|^(es|sera|is) $CIERTO ((est[ae]|es[ae]|this|that) $COSA|lo que (dice\w*|me (llego|mandaron)))|(real|true|legit) or (not|fake|false)|que tan (cierto|real|verdad\w*|confiable) es)\b""",
    )
    private val dudaPregunta = Regex("""^(y |and |pero )?((esto|eso|sera que|lo que dice\w*|est[ae] \w+|es[ae] \w+|this|that) )?(es|son|sera|fue|is|are|was) (que )?((esto|eso|it|this|that|est[ae] \w+|es[ae] \w+|this \w+|that \w+) )?$CIERTO\b""")
    /** Desde aquí es lo que debe decir un mensaje, no un pedido: «dile que investigue», «un mensaje que diga que es verdad». */
    private val loQueDice = Regex(
        """\b(que (le |les )?dig(a|an|amos)|diciendo\w*|para (decir|avisar|informar)\w*|(dile|diles|avisale|avisales|informale|recuerdale|contestale|respondele|preguntale|escribele|escribeles|mandale|enviale)( a (\w+ ){1,3}?)? ?(que|si)|""" +
            """that says|saying|(tell|text|ask) (him|her|them) (that|if|to|i|we)|let (him|her|them) know)\b""",
    )

    /**
     * 1.5.0 · ¿Pide verificar, investigar o buscar algo? Solo entonces la IA puede buscar en Internet (si además está
     * encendido). Una pregunta normal o hablar de un tema no cuenta.
     */
    fun pideBuscar(texto: String): Boolean {
        if (noBusques.containsMatchIn(sinMensaje(texto))) return false
        val f = OrdenEscribir.plegar(texto)
        val pedido = loQueDice.find(f)?.let { f.substring(0, it.range.first) } ?: f
        val t = plano(pedido)
        if (noEsInternet.containsMatchIn(t) && !enInternet.containsMatchIn(t)) return dudaDirecta.containsMatchIn(t)
        if (buscarSeguro.containsMatchIn(t) || dudaDirecta.containsMatchIn(t)) return true
        val partes = clausulas.split(pedido).map(::plano)
        return partes.any { ordenBuscar.containsMatchIn(antesDeBuscar.replace(it, "")) } ||
            '?' in texto && partes.any { dudaPregunta.containsMatchIn(it) }
    }

    /** «No busques en Internet», «sin buscar»: buscar cuesta y nadie lo pidió. */
    private val noBusques = Regex(
        """\b($NO_HAGAS (busques|investigues|verifiques|averigues|googlees)|$SIN_HACER (buscar|investigar|verificar|averiguar)\w*|""" +
            """$DO_NOT (search|searching|look(ing)? (it |this |that )?up|google|googling|research|verify))\b""",
    )

    private val redactar = Regex(
        """\b(redact\w*|escrib(e|eme|ele|eles|elo|ir)|reescrib\w*|respondele|contestale|""" +
            """(haz|hazme|preparame|prepara|dame|armame) (un|una|el|la|otro|otra) (\w+ )?(mensaje|correo|email|texto|carta|respuesta|contestacion|publicacion|nota|borrador|post)|""" +
            """(contesta|responde|contestame|respondeme) (a )?(est[ea] (mensaje|correo|email|chat|comentario|texto)|lo que (me|nos))|""" +
            """(contest|respond)\w* (a )?esto (de (una )?(manera|forma) |en tono )?(mas |muy )?(profesional|formal|amable)\w*|""" +
            """draft|write|rewrite|compose|reply to|(make|give|prepare) (me )?(a|an|another) (\w+ )?(message|email|text|letter|reply|note|post|draft))\b""",
    )

    /** Preguntas sobre escribir, no pedidos: «¿cómo se escribe…?», «¿quién escribe…?», “how do you write…?”. */
    private val sobreEscribir = Regex("""\b((se|quien|que) escribe|how (do|does|would|should|can|to) (you |i |we |one )?(write|draft))\b""")

    fun pideRedactar(texto: String): Boolean = plano(texto).let { t ->
        redactar.containsMatchIn(sobreEscribir.replace(t, " ")) || !pregunta.containsMatchIn(t) && pideMensaje.containsMatchIn(t)
    }

    // 1.5.0 · «genérame un mensaje…» y no contaba como redactar: salía una respuesta hablada, sin tarjeta.
    private const val MENSAJE = """(mensajes?|mensajito|correo|email|mail|texto|carta|respuesta|contestacion|publicacion|nota|borrador|post|saludo|felicitacion|""" +
        """invitacion|disculpa|agradecimiento|recordatorio|whatsapp|comentario|descripcion)"""
    private val pideMensaje = Regex(
        """\b((haz|hazme|hazle|hacer|hacerme|hagas|haga|hagame|haces|prepara|preparame|preparar|dame|arma|armame|genera|generame|generar|generes|""" +
            """crea|creame|creamos|crear|crees|elabora|elaborame|manda|mandame|mandale|mandar|mandes|envia|enviame|enviale|enviar|envies) (un|una|otro|otra) (\w+ ){0,2}$MENSAJE|""" +
            """(genera|generame|crea|creame|elabora|prepara) (\w+ )?$MENSAJE|""" +
            """(necesito|quiero|quisiera|ocupo|me hace falta|me gustaria) (que )?((me|le|les) )?((?!saber|entend|lee|leas|ver|expli|busc)\w+ )?(un|una|otro|otra) (\w+ ){0,2}$MENSAJE|""" +
            """(dile|diles|avisale|avisales|informale|recuerdale|mandale|enviale) (a (\w+ ){1,4})?(que|diciendo\w*)|preguntale (a (\w+ ){1,4})?(si|que|cuando|donde|como|cuanto)|""" +
            """(generate|create|make|prepare|give|send|need|want)( (me|him|her|them))? (a|an|another) (\w+ ){0,2}(message|email|text|letter|reply|note|post|draft|greeting|invitation|apology)|""" +
            """(tell|text) (him|her|them) (that|i|we)|let (him|her|them) know)\b""",
    )
    private val pregunta = Regex("""^(que (?!tal si)|quien|como|cuando|cuanto|donde|por que|cual|what|who|how (?!about)|why|when|where|which)""")

    private val cambiar = Regex(
        """\b(cambia\w*|corrig\w*|corregi\w*|hazlo|ponlo|ponle|quita\w*|agrega\w*|anade\w*|mejora\w*|acorta\w*|alarga\w*|traduc\w*|""" +
            """mas (corto|largo|formal|profesional|casual|amable|directo|serio|claro)|menos (formal|serio|largo)|otra version|en ingles|en espanol|""" +
            """change|fix|make it|remove|add|shorten|translate|shorter|longer|(more|less) (formal|professional|casual|friendly)|another version|in (english|spanish))\b|""" +
            // «Pon también que…», «pon que llego a las 5 en vez de las 4»: le suman o le cambian algo al borrador.
            """\b(pon\w*|escribe|anota|write|put) (tambien|al (final|principio|comienzo|inicio)|also|at the (end|beginning|start)|.{1,80} (en (vez|lugar) de|instead of))\b""",
    )

    /** Ojo: sin acentos, «lo que me contestó» (de la otra persona) y «¿qué contesto?» se parecen. */
    private val queDecir = Regex(
        """\b((?<!lo )(que|como) ((le|les|se lo) )?((puedo|podria|debo|deberia) )?(contesto|contestar\w*|respondo|responder\w*|digo|decir\w*|pongo|escribo|escribir\w*)|""" +
            """(contestar|responder|contesta|responde)(le|les|lo|la)|""" +
            """what (should|do|can|could|would) i (say|reply|answer|write|respond|tell)|how (should|do|can|would) i (reply|answer|respond)|(help me|how to|can you) (reply|respond|answer))\b""",
    )

    /** «¿Qué le digo?», «ayúdame a contestarle»: no es una orden de redactar, pero un texto en la tarjeta viene al caso. */
    fun preguntaQueDecir(texto: String): Boolean = queDecir.containsMatchIn(plano(texto))

    /** Con un borrador en la tarjeta: ¿pide cambiarlo? */
    fun pideCambio(texto: String): Boolean = cambiar.containsMatchIn(plano(texto))

    /**
     * Ya tapado con [OcultarDatos], ¿todavía parece traer una clave, un código o un número privado? Entonces no sale a
     * ninguna IA. Mira también las cifras dichas con palabras, que [OcultarDatos] no ve.
     */
    fun pareceDatoPrivado(texto: String): Boolean = OcultarDatos.pareceClave(texto) ||
        PoliticaPantalla.textoSensible(texto, modoAbierto = false) || CorreccionDictado.cifrasPrivadas(texto) ||
        nacimientoDicho(texto) || parteDelSeguro(texto)

    private val pistaNacimiento = Regex("""\b(nacimiento|naci|nacio|nacido|nacida|cumpleanos|birth|birthday|birthdate|born|dob)\b""")
    private val mes = Regex(
        """\b(enero|febrero|marzo|abril|mayo|junio|julio|agosto|sep?tiembre|octubre|noviembre|diciembre|""" +
            """january|february|march|april|may|june|july|august|september|october|november|december)\b""",
    )
    private val ano = Regex("""\b((19|20)\d\d|mil novecientos|dos mil|nineteen \w+ty|two thousand|twenty (twenty|\w+teen))\b""")

    /** Una fecha de nacimiento completa dicha con palabras («nací el 5 de marzo de 1985»): [OcultarDatos] solo tapa «5/3/1985». */
    private fun nacimientoDicho(texto: String): Boolean = plano(texto).let { t ->
        pistaNacimiento.containsMatchIn(t) && mes.containsMatchIn(t) && ano.containsMatchIn(t)
    }

    private val pistaSeguro = Regex("""\b(seguro social|social security|ssn|itin)\b""")
    private val anoEscrito = Regex("""\b(19|20)\d\d\b""")

    /** «Mi seguro social termina en 1234»: ahí bastan 4 cifras (un año no cuenta). */
    private fun parteDelSeguro(texto: String): Boolean = plano(texto).let { t ->
        pistaSeguro.containsMatchIn(t) && CorreccionDictado.cifrasPrivadas(anoEscrito.replace(t, "x"), 4)
    }
}
