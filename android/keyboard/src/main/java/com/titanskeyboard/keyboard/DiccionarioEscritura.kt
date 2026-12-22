package com.titanskeyboard.keyboard

import java.text.Normalizer
import java.util.Locale

internal enum class ClaseEntrada { FRECUENTE, PROFESIONAL, NOMBRE, CORRECCION }

internal data class EntradaEscritura(
    val clase: ClaseEntrada,
    val idioma: String,
    val texto: String,
    val origen: String = "",
    val usos: Int = 0,
    /** 1.4.0: la aprendió el teclado de las correcciones de la persona en la Revisión (se ve en su propia lista). */
    val aprendida: Boolean = false,
) {
    fun valida(): Boolean {
        if (idioma !in listOf("es", "en", "ambos") || usos !in 0..9999) return false
        if (!esTermino(texto)) return false
        return if (clase == ClaseEntrada.CORRECCION) {
            // v0.2.2: el origen puede ser de 1 a 3 palabras, porque el motor de voz a veces parte
            // un nombre propio en dos («Claude» → «lo de»).
            origen.length in 2..32 && origenValido.matches(origen) && origen != texto
        } else origen.isEmpty()
    }

    fun aplica(a: String) = idioma == "ambos" || idioma == a

    fun coincideCon(otra: EntradaEscritura): Boolean {
        if (!aplica(otra.idioma) && !otra.aplica(idioma)) return false
        return if (clase == ClaseEntrada.CORRECCION || otra.clase == ClaseEntrada.CORRECCION) {
            clase == otra.clase && origen.equals(otra.origen, ignoreCase = true)
        } else texto.equals(otra.texto, ignoreCase = true)
    }

    companion object {
        private val termino = Regex("""\p{L}+(?:[ ’'\-]\p{L}+){0,5}""")
        private val origenValido = Regex("""\p{L}{2,}(?: \p{L}+){0,2}|\p{L}+(?: \p{L}+){1,2}""")
        fun esTermino(valor: String) = valor.length in 1..64 && termino.matches(valor)
    }
}

internal data class DiccionarioEscritura(
    val entradas: List<EntradaEscritura> = emptyList(),
    val sugerir: Boolean = true,
    val aprender: Boolean = false,
    val corregir: Boolean = false,
    val personalizar: Boolean = true,
    /**
     * 1.4.0 · Términos «de fábrica» que trae la app ([TerminosDeFabrica]). No se guardan en el archivo ni ocupan el
     * tope de [LIMITE]; lo de la persona siempre gana (una entrada suya igual tapa la de fábrica).
     */
    val fabrica: List<EntradaEscritura> = emptyList(),
    /** 1.4.0 · Interruptor de todos los términos de fábrica (encendido de fábrica). */
    val fabricaActiva: Boolean = true,
    /** 1.4.0 · Términos de fábrica que la persona quitó uno por uno: no vuelven ([claveFabrica]). */
    val fabricaQuitadas: Set<String> = emptySet(),
    /** 1.4.0 · «Aprender de mis correcciones del dictado» (APAGADO de fábrica). */
    val aprenderCorrecciones: Boolean = false,
    /** 1.4.0 · Correcciones vistas una vez, esperando la segunda para volverse regla (tope [AprendizajeDictado.TOPE_CANDIDATAS]). */
    val candidatas: List<CandidataCorreccion> = emptyList(),
) {
    /** 1.4.0 · Lo de fábrica que sigue vigente: interruptor encendido, no quitado y sin una entrada de la persona igual. */
    val fabricaVigente: List<EntradaEscritura> =
        if (!fabricaActiva) emptyList()
        else fabrica.filter { f -> claveFabrica(f) !in fabricaQuitadas && entradas.none { it.coincideCon(f) } }

    /** Lo de la persona y, detrás, lo de fábrica vigente. */
    private val efectivas = entradas + fabricaVigente

    // Los índices se calculan una vez por cambio de diccionario, nunca por pulsación.
    private val terminos = efectivas.sortedByDescending { it.usos }.map { it to clave(it.texto) }
    private val reglas = efectivas.filter { it.clase == ClaseEntrada.CORRECCION }.groupBy { it.origen.lowercase(Locale.ROOT) }
    // Reglas de varias palabras: se buscan como frase completa, nunca dentro de otra palabra.
    private val frases = efectivas.filter { it.clase == ClaseEntrada.CORRECCION && ' ' in it.origen }
        .sortedByDescending { it.origen.length }
        .map { it to Regex("(?<!\\p{L})" + it.origen.split(' ').joinToString("\\s+") { parte -> Regex.escape(parte) } +
            "(?!\\p{L})", RegexOption.IGNORE_CASE) }

    fun guardar(anterior: EntradaEscritura?, nueva: EntradaEscritura): DiccionarioEscritura {
        require(nueva.valida())
        val resto = if (anterior == null) entradas else quitar(anterior).entradas
        require(resto.size < LIMITE && resto.none { it.coincideCon(nueva) })
        return copy(entradas = resto + nueva)
    }

    fun quitar(anterior: EntradaEscritura): DiccionarioEscritura {
        require(anterior in entradas)
        return copy(entradas = entradas - anterior)
    }

    /** 1.4.0 · Quita un término de fábrica para siempre (aunque se apague y se vuelva a encender el interruptor). */
    fun quitarFabrica(entrada: EntradaEscritura): DiccionarioEscritura {
        require(entrada in fabrica)
        return copy(fabricaQuitadas = fabricaQuitadas + claveFabrica(entrada))
    }

    /** 1.4.0 · Lo aprendido de las correcciones del dictado (para su lista en Memoria). */
    val aprendidas: List<EntradaEscritura> get() = entradas.filter { it.aprendida }

    /** 1.4.0 · «Olvidar»: quita una regla aprendida y la candidata igual, si quedaba. */
    fun olvidar(entrada: EntradaEscritura): DiccionarioEscritura {
        require(entrada in entradas && entrada.aprendida)
        return copy(
            entradas = entradas - entrada,
            candidatas = candidatas.filterNot { it.origen.equals(entrada.origen, true) && it.texto == entrada.texto },
        )
    }

    /** 1.4.0 · «Olvidar todo»: todas las reglas aprendidas y todas las candidatas. Lo que la persona escribió a mano se queda. */
    fun olvidarTodo(): DiccionarioEscritura = copy(entradas = entradas.filterNot { it.aprendida }, candidatas = emptyList())

    /**
     * 1.4.0 · Al pulsar «Insertar» en la Revisión de un texto DICTADO: compara el texto que llegó del motor
     * ([original], ya con las reglas de la Memoria) con el que se inserta ([final]) y anota las correcciones.
     * Una corrección se vuelve regla solo a la segunda vez (en otro mensaje). También cuenta el uso de las reglas
     * aprendidas que el motor necesitó ([crudo]: lo que oyó el motor, sin reglas). Sin los interruptores, nada.
     * Quién llama ya comprobó que no es contraseña, campo sensible, modo privado ni teléfono bloqueado.
     */
    fun aprenderDeRevision(original: String, crudo: String, final: String, idioma: String): DiccionarioEscritura {
        if (!personalizar || !sugerir || !aprender || !aprenderCorrecciones || idioma !in listOf("es", "en", "ambos")) return this
        val conUsos = AprendizajeDictado.contarUsos(this, crudo, final, idioma)
        return AprendizajeDictado.registrar(conUsos, AprendizajeDictado.pares(original, final), idioma)
    }

    /** Solo se llama al elegir una sugerencia ofrecida por el teclado y confirmar su inserción. */
    fun aceptar(palabra: String, idioma: String): DiccionarioEscritura {
        if (!personalizar || !sugerir || !aprender || idioma !in listOf("es", "en") ||
            !EntradaEscritura.esTermino(palabra)
        ) return this
        val indice = entradas.indexOfFirst { it.aplica(idioma) && it.texto.equals(palabra, ignoreCase = true) }
        if (indice < 0) {
            if (entradas.size >= LIMITE) return this
            val termino = lexico(idioma).firstOrNull { it.first.equals(palabra, ignoreCase = true) }?.first ?: return this
            return guardar(null, EntradaEscritura(ClaseEntrada.FRECUENTE, idioma, termino, usos = 1))
        }
        val previa = entradas[indice]
        if (previa.usos == 9999) return this
        return copy(entradas = entradas.toMutableList().apply { set(indice, previa.copy(usos = previa.usos + 1)) })
    }

    fun sugerencias(prefijo: String, idioma: String): List<String> {
        if (!sugerir || prefijo.length !in 1..32 || !prefijo.all(Char::isLetter)) return emptyList()
        val buscar = clave(prefijo)
        val resultado = mutableListOf<String>()
        fun ofrecer(valor: String) {
            if (valor != prefijo && resultado.none { it.equals(valor, ignoreCase = true) }) resultado.add(valor)
        }
        if (personalizar) {
            regla(prefijo, idioma)?.let { ofrecer(it) }
            for ((entrada, clave) in terminos) {
                if (entrada.aplica(idioma) && clave.startsWith(buscar)) {
                    val conservarMayusculas = entrada.clase != ClaseEntrada.FRECUENTE || entrada.texto.any(Char::isUpperCase)
                    ofrecer(if (conservarMayusculas) entrada.texto else capitalizarComo(entrada.texto, prefijo))
                    if (resultado.size == 3) return resultado
                }
            }
        }
        for ((palabra, clave) in lexico(idioma)) {
            if (clave.startsWith(buscar)) {
                ofrecer(capitalizarComo(palabra, prefijo))
                if (resultado.size == 3) return resultado
            }
        }
        // Una errata de una letra ofrece corrección manual, jamás reemplazo por similitud.
        if (prefijo.length >= 4) {
            for ((palabra, clave) in lexico(idioma)) {
                if (unaErrata(buscar, clave)) {
                    ofrecer(capitalizarComo(palabra, prefijo))
                    if (resultado.size == 3) break
                }
            }
        }
        return resultado
    }

    /** v0.2.7: solo lo personal del usuario (términos guardados), sin la lista corta de palabras comunes. */
    fun personales(prefijo: String, idioma: String): List<String> {
        if (!sugerir || !personalizar || prefijo.length !in 1..32 || !prefijo.all(Char::isLetter)) return emptyList()
        val buscar = clave(prefijo)
        val resultado = mutableListOf<String>()
        for ((entrada, claveEntrada) in terminos) {
            if (entrada.aplica(idioma) && claveEntrada.startsWith(buscar)) {
                val conservarMayusculas = entrada.clase != ClaseEntrada.FRECUENTE || entrada.texto.any(Char::isUpperCase)
                val valor = if (conservarMayusculas) entrada.texto else capitalizarComo(entrada.texto, prefijo)
                if (valor != prefijo && resultado.none { it.equals(valor, ignoreCase = true) }) resultado.add(valor)
                if (resultado.size == 3) break
            }
        }
        return resultado
    }

    private fun regla(palabra: String, idioma: String): String? {
        val candidatas = reglas[palabra.lowercase(Locale.ROOT)] ?: return null
        val entrada = candidatas.firstOrNull { it.aplica(idioma) } ?: return null
        // Acrónimos y nombres con mayúsculas internas solo cambian si coinciden exactamente.
        if (entrada.origen == palabra) return entrada.texto
        if (entrada.origen.any(Char::isUpperCase) || palabra.drop(1).any(Char::isUpperCase)) return null
        return capitalizarComo(entrada.texto, palabra)
    }

    fun correccion(palabra: String, idioma: String): String? =
        if (personalizar && corregir) regla(palabra, idioma) else null

    fun corregirDictado(texto: String, idioma: String): String {
        if (!personalizar || !corregir || reglas.isEmpty()) return texto
        var resultado = texto
        for ((entrada, patron) in frases) {
            if (!entrada.aplica(idioma)) continue
            resultado = patron.replace(resultado) { match ->
                val valor = match.value
                // Igual que con una palabra: lo escrito con mayúsculas internas («LO DE») o una regla
                // con mayúsculas solo cambian si coinciden exactamente.
                if (valor != entrada.origen &&
                    (entrada.origen.any(Char::isUpperCase) || valor.drop(1).any(Char::isUpperCase))
                ) valor else capitalizarComo(entrada.texto, valor)
            }
        }
        return palabraAislada.replace(resultado) { match ->
            val termino = match.groupValues[2]
            val corregido = regla(termino, idioma)
            if (corregido == null) match.value else match.groupValues[1] + corregido
        }
    }

    /** Qué tan arriesgado es el origen de una corrección (v0.2.2, hallazgo I-2 del revisor). */
    enum class RiesgoOrigen { NINGUNO, COMUN, PROHIBIDO }

    companion object {
        const val LIMITE = 250

        /** 1.4.0 · Cómo se recuerda un término de fábrica quitado (sin acentos ni mayúsculas). */
        fun claveFabrica(entrada: EntradaEscritura): String =
            listOf(entrada.clase.name, entrada.idioma, entrada.origen.lowercase(Locale.ROOT), entrada.texto.lowercase(Locale.ROOT)).joinToString("|")

        // Palabras de enlace que el léxico no trae y que aparecen en casi cualquier frase.
        private val enlace by lazy {
            preparar(
                """
                a al ante bajo de del desde e el en entre es ha he la las le les lo los me mi mis muy ni no o os
                se si su sus te ti tu tus u un una unas uno unos y yo él tú ella eso le lo me nos son fue era
                the a an of to in on at by is it be as or and but if so do no not my me we us he she they them
                his her its our was were am i you
                """
            ).map { it.second }.toSet()
        }

        /**
         * Una corrección cuyo origen es una palabra de enlace sola («de», «la», «the») cambiaría casi
         * todos los dictados: se rechaza. Si todas sus palabras son comunes («lo de», «hola»), se pide
         * confirmación. Los nombres que el motor inventa («clod», «titanes») no avisan.
         */
        fun riesgoOrigen(origen: String): RiesgoOrigen {
            val partes = origen.trim().split(Regex("""\s+""")).filter(String::isNotEmpty).map(::clave)
            if (partes.isEmpty()) return RiesgoOrigen.NINGUNO
            if (partes.size == 1 && partes[0] in enlace) return RiesgoOrigen.PROHIBIDO
            val comunes = espanol.mapTo(HashSet()) { it.second } + ingles.map { it.second }
            return if (partes.all { it in enlace || it in comunes }) RiesgoOrigen.COMUN else RiesgoOrigen.NINGUNO
        }

        /** Junta espacios repetidos al guardar («lo  de» → «lo de»). */
        fun normalizarOrigen(origen: String): String = origen.trim().replace(Regex("""\s+"""), " ")
        private val palabraAislada = Regex("""(^|\s)(\p{L}{2,32})(?=[.,;:!?]?(?:\s|$))""")

        private fun capitalizarComo(valor: String, muestra: String): String = when {
            muestra.length > 1 && muestra.all(Char::isUpperCase) -> valor.uppercase(Locale.ROOT)
            muestra.first().isUpperCase() -> valor.replaceFirstChar(Char::uppercaseChar)
            else -> valor
        }

        private val tilde = Regex("""[\u0300-\u0302\u0308]""")
        // Equivale á a a y ü a u, sin convertir la ñ en n.
        private fun clave(valor: String): String {
            val sinAcentos = Normalizer.normalize(valor.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(tilde, "")
            return Normalizer.normalize(sinAcentos, Normalizer.Form.NFC)
        }

        private fun unaErrata(a: String, b: String): Boolean {
            if (kotlin.math.abs(a.length - b.length) > 1 || a == b) return false
            val comun = a.commonPrefixWith(b).length
            if (a.length != b.length) {
                val larga = if (a.length > b.length) a else b
                val corta = if (a.length > b.length) b else a
                return larga.regionMatches(comun + 1, corta, comun, corta.length - comun)
            }
            if (a.regionMatches(comun + 1, b, comun + 1, a.length - comun - 1)) return true
            return comun + 1 < a.length && a[comun] == b[comun + 1] && a[comun + 1] == b[comun] &&
                a.regionMatches(comun + 2, b, comun + 2, a.length - comun - 2)
        }

        private fun lexico(idioma: String) = if (idioma == "en") ingles else espanol
        private fun preparar(lista: String) = lista.trim().split(Regex("""\s+""")).map { it to clave(it) }

        private val espanol by lazy {
            preparar(
                """
                hola gracias buenos buenas días tardes noches mañana saludos feliz bien favor sí también perdón
                ahora cuando qué cómo estás estoy estamos estas este esta esto ellos ella usted ustedes entonces
                viernes lunes martes miércoles jueves sábado domingo hoy ayer pronto porque para pero que tengo
                tienes donde aquí siempre quiero puedes puedo vamos hacer está hasta con momento otra vez hablamos
                avísame enviar envíame llamo llamar llamada mensaje trabajo tiempo acuerdo siguiente semana reunión
                oficina proyecto cuenta recibido pendiente documento documentos confirmo confirmar confirmado recibí
                enviaré necesito necesitamos información recibir revisión solicitud servicio servicios dirección
                teléfono número correo electrónico adjunto archivo pago pagos cliente clientes profesional personal
                pregunta preguntas respuesta respuestas consulta disponible hora horas tarde próximo próxima meses
                mes fecha minutos minuto después antes durante noche día salud familia casa abrazo besos amor vuelta
                ver vemos venir voy llegando llegué llegó camino esperando espera pasar decir dijo dice podía podría
                gustaría sabes saber mucho muchas muchos poco pocos todo toda todos todas mejor excelente perfecto
                genial hace hice hizo hecho haciendo nuevo nueva nosotros nuestro nuestra mismo misma nada algo
                nadie estar serán podemos queremos quieren será fuera cerca desde dentro bueno buena gusto por dónde
                cuánto cuál cuáles quién cuándo ahí allá arriba abajo jamás aún todavía solo solamente casi claro
                cierto verdad eso estos esas aquellos ya hay más menos sobre entre sin así problema problemas
                resolver detalles cambiar necesario confirmaré terminado iniciar terminar presencial virtual
                conexión celular computadora internet enlace descargar instalar firma firmado contrato factura costo
                precio total cantidad saldo banco transferencia dinero presupuesto ingresos gastos entrega horario
                atención contacto equipo empresa propuesta solución ayuda ayudar ayudarte disculpa disculpe
                disculpas entiendo entendido reviso revisar revisado agendar cita agenda citas programar calendario
                seguir seguimiento opciones opción preferencia importante reporte informe formato ciudad estado país
                español inglés traducción traducir idioma idiomas escuchar audio voz dictado teclado escribir
                escrito texto lectura palabra palabras nombre archivos foto video imagen imágenes pantalla
                aplicación aplicaciones café agua comida almuerzo cena viaje carro puerta escuela tienda compra abre
                salir salgo regreso entrar llamaré hablar listo lista hacerme decirme mandarme contigo conmigo quedo
                atento atenta quedamos felicidades cumpleaños fin vacaciones bendiciones bienvenida bienvenido
                oportunidad temprano recordar recuerda finalmente revisando posible confirmarás videollamada
                acompañar completar historia nos vimos moneda salida bono deberían visitar llegamos empresas menudo
                verificar envío envió envié enviaste quedan disponibilidad vuelvo vehículo presentes corrección
                pulsación regresar crédito agradezco agradecemos cordialmente necesidad domicilio compromiso acceso
                adjunta recepción tenemos hagamos recuerden ojalá
                """
            )
        }
        private val ingles by lazy {
            preparar(
                """
                hello thanks thank good morning afternoon evening night please tomorrow today yesterday how are you
                your here there yes sure can could would should what when where why which who have has had that this
                these those will with from for the and more one all some about now sorry right welcome back soon
                hope well great perfect sounds okay fine busy later happy birthday family love people everyone
                friend friends home work coming going already waiting Monday Tuesday Wednesday Thursday Friday
                Saturday Sunday weekend week month year time next minute minutes hour hours last first second early
                late after before during until then meeting office appointment schedule team project report message
                call phone number address email information reply response questions question answer available send
                sending sent receive received see need want know check let make take done help wanted doing been
                anything something someone another every everything only still always never anyone give find come
                look like just really very much many less most best better new current because while again together
                talk invoice payment payments document documents account file files attached attachment review
                reviewed reviewing confirm confirmation confirmed request status update updated details process
                complete completed important agreement signature sign signed customer customers client clients
                contact professional personal business service services support contract delivery price total
                balance bank transfer amount budget cost income expenses company date calendar follow follow-up
                issue problem problems solution required approved approval changes change correct ready pending
                opportunity notes reminder remind assistance reference link notification mobile computer download
                install device screen application online internet browser photo image video voice audio recording
                keyboard language translation translate English Spanish writing reading read write written words
                text listen name lunch dinner coffee close open school store street door car trip driving arriving
                expected appreciate attention concern checking reach forward regarding returning possible convenient
                speak speaking conversation understand understood agree apologize else kind regards sincerely wishes
                congratulations wonderful excellent
                """
            )
        }
    }
}
