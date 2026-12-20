package com.titanskeyboard.keyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo
import java.text.Normalizer
import java.util.Locale

/**
 * v0.2.7 · Motor «mi manera de escribir» (solo la lógica; se prueba sin teléfono).
 *
 * Cuando el usuario escribe una palabra [umbral] veces o más (de fábrica 3), queda en su biblioteca y el
 * teclado la sugiere. También cuenta en qué orden pone las palabras (pares «anterior → siguiente») para
 * sugerir la que sigue después del espacio. Todo vive solo en el teléfono ([AlmacenManera] lo guarda
 * cifrado con Android Keystore, fuera de la copia de seguridad, sin Internet y sin registros).
 *
 * Topes: [MAX_PALABRAS] palabras y [MAX_PARES] pares. Lo viejo sin uso se olvida: una palabra que no
 * llegó al umbral en [OLVIDO_CANDIDATA_DIAS] días, una aprendida sin usar en [OLVIDO_APRENDIDA_DIAS] días
 * y un par sin usar en [OLVIDO_PAR_DIAS] días. Si se llena, se va primero lo que no llegó al umbral y lo
 * más viejo. No es seguro para varios hilos: [AlmacenManera] lo usa siempre con `synchronized`.
 */
internal class ManeraDeEscribir(
    val umbral: Int = UMBRAL_FABRICA,
    val umbralPar: Int = UMBRAL_PAR_FABRICA,
    private val maxPalabras: Int = MAX_PALABRAS,
    private val maxPares: Int = MAX_PARES,
) {
    /** Lo que ve la pantalla: la forma más escrita, el total de veces (todas sus formas) y el último día. */
    internal data class Palabra(val forma: String, val conteo: Int, val dia: Int) {
        /** v0.2.7 (corrección): la forma sin tildes, calculada una vez (no en cada tecla). */
        val plegada: String = plegar(forma)
    }

    /** 1.3.0 · Una forma escrita de verdad («esta» o «está») con sus propias veces. */
    private class Variante(var forma: String, var conteo: Int, var dia: Int)

    /**
     * 1.3.0 · Todas las formas de una misma palabra sin tildes («esta» y «está»): se busca junta, pero cada forma
     * lleva su conteo, así nunca se sugiere la tilde equivocada. Clave de cada forma: minúsculas CON tildes.
     */
    private class Entrada {
        val variantes = LinkedHashMap<String, Variante>()
        val total: Int get() = minOf(variantes.values.sumOf { it.conteo }, MAX_CONTEO)
        val dia: Int get() = variantes.values.maxOf { it.dia }

        /** La más escrita (empate: la más reciente; luego por orden alfabético, para que sea estable). */
        fun principal(): Variante = variantes.values.sortedWith(
            compareByDescending<Variante> { it.conteo }.thenByDescending { it.dia }.thenBy { it.forma },
        ).first()

        /**
         * Si la persona escribió una tilde (p. ej. «est» no, «está» sí), la forma que empieza igual que lo tecleado;
         * si no, la más escrita.
         */
        fun elegir(prefijo: String?): Variante {
            if (prefijo != null) {
                val tecleado = claveForma(prefijo)
                if (tecleado != plegar(prefijo)) {
                    variantes.values.filter { claveForma(it.forma).startsWith(tecleado) }
                        .sortedWith(compareByDescending<Variante> { it.conteo }.thenByDescending { it.dia }.thenBy { it.forma })
                        .firstOrNull()?.let { return it }
                }
            }
            return principal()
        }

        fun sumar(forma: String, conteo: Int, dia: Int) {
            val k = claveForma(forma)
            val v = variantes[k]
            if (v == null) variantes[k] = Variante(forma, minOf(conteo, MAX_CONTEO), dia)
            else {
                v.forma = forma
                v.conteo = minOf(v.conteo + conteo, MAX_CONTEO)
                v.dia = maxOf(v.dia, dia)
            }
        }
    }

    /** clave (minúsculas, sin tildes; la ñ sigue siendo ñ) → sus formas. */
    private val palabras = HashMap<String, Entrada>()
    /** forma anterior (minúsculas CON tildes) → (clave siguiente sin tildes → formas de la siguiente). */
    private val pares = HashMap<String, HashMap<String, Entrada>>()
    /** clave sin tildes de la anterior → formas anteriores guardadas («como» → {como, cómo}). */
    private val anteriores = HashMap<String, HashSet<String>>()
    private var ultimoBarrido = Int.MIN_VALUE

    val cantidadPalabras: Int get() = palabras.size
    /** Cuántas líneas de pares se guardan (cada forma de la siguiente cuenta una). */
    val cantidadPares: Int get() = pares.values.sumOf { m -> m.values.sumOf { it.variantes.size } }
    private val formasGuardadas: Int get() = palabras.values.sumOf { it.variantes.size }

    /**
     * Cuenta una palabra escrita. [anterior] es la palabra que iba justo antes (sin signo de por medio),
     * o null. [alInicio]: la palabra empieza una oración (su mayúscula no cuenta como nombre propio).
     * Devuelve false si no se guardó nada (palabra que podría ser un dato privado, por ejemplo).
     */
    fun registrar(palabra: String, anterior: String?, alInicio: Boolean, dia: Int): Boolean {
        if (!FiltroAprendizaje.palabraSegura(palabra)) return false
        barrer(dia)
        val clave = clave(palabra)
        val entrada = palabras.getOrPut(clave) { Entrada() }
        val forma = formaNueva(palabra, alInicio, entrada.variantes[claveForma(palabra)]?.forma)
        entrada.sumar(forma, 1, dia)
        if (anterior != null && FiltroAprendizaje.palabraSegura(anterior)) {
            val ka = claveForma(anterior)
            pares.getOrPut(ka) { HashMap() }.getOrPut(clave) { Entrada() }.sumar(forma, 1, dia)
            anteriores.getOrPut(clave(anterior)) { HashSet() } += ka
        }
        recortar()
        return true
    }

    /** Palabras aprendidas (llegaron al umbral) que empiezan con [prefijo], de la más escrita a la menos. */
    fun completar(prefijo: String, maximo: Int = Prediccion.MAXIMO): List<String> {
        if (prefijo.isEmpty() || !prefijo.all(Char::isLetter)) return emptyList()
        val buscar = plegar(prefijo)
        // 1.3.0: sin ñ escrita, la n también vale por ñ («manan» → «mañana»), igual que en el diccionario grande.
        val suelta = sinEnie(buscar)
        val conEnie = suelta != buscar
        return palabras.entries.asSequence()
            .filter { (k, e) ->
                e.total >= umbral && (if (conEnie) k.startsWith(buscar) else sinEnie(k).startsWith(suelta))
            }
            .map { (_, e) -> Triple(e.elegir(prefijo).forma, e.total, e.dia) }
            .filter { it.first != prefijo }
            .sortedWith(compareByDescending<Triple<String, Int, Int>> { it.second }.thenByDescending { it.third }.thenBy { it.first })
            .take(maximo).map { it.first }.toList()
    }

    /**
     * Lo que la persona suele escribir después de [anterior] (pares que llegaron a [umbralPar]). Primero los pares de
     * esa forma exacta («está» → «bien»); si no hay, los de sus otras formas sin tildes («esta» o «como» sin tilde).
     * De la siguiente se da la forma que de verdad escribió ahí.
     */
    fun siguientes(anterior: String, maximo: Int = Prediccion.MAXIMO): List<String> {
        if (!FiltroAprendizaje.palabraSegura(anterior)) return emptyList()
        fun lista(mapa: Map<String, Entrada>) = mapa.entries.asSequence()
            .filter { it.value.total >= umbralPar }
            .sortedWith(compareByDescending<Map.Entry<String, Entrada>> { it.value.total }.thenByDescending { it.value.dia }.thenBy { it.key })
            .take(maximo).map { it.value.principal().forma }.toList()
        val exacta = pares[claveForma(anterior)]?.let { lista(it) }.orEmpty()
        if (exacta.isNotEmpty()) return exacta
        val juntas = HashMap<String, Entrada>()
        for (ka in anteriores[clave(anterior)].orEmpty()) for ((k, e) in pares[ka].orEmpty()) {
            val destino = juntas.getOrPut(k) { Entrada() }
            for (v in e.variantes.values) destino.sumar(v.forma, v.conteo, v.dia)
        }
        return lista(juntas)
    }

    /** Para la pantalla: las palabras aprendidas, de la más escrita a la menos. */
    fun aprendidas(): List<Palabra> = palabras.values.filter { it.total >= umbral }
        .map { Palabra(it.principal().forma, it.total, it.dia) }
        .sortedWith(compareByDescending<Palabra> { it.conteo }.thenBy { it.forma.lowercase(Locale.ROOT) })

    /** Cuántas palabras se están contando pero aún no llegan al umbral. */
    fun enObservacion(): Int = palabras.values.count { it.total < umbral }

    /** Borra una palabra (todas sus formas) y todos sus pares (antes y después). */
    fun olvidar(palabra: String): Boolean {
        val clave = clave(palabra)
        var cambio = palabras.remove(clave) != null
        anteriores.remove(clave)?.forEach { ka -> if (pares.remove(ka) != null) cambio = true }
        val vacios = mutableListOf<String>()
        for ((anterior, mapa) in pares) {
            if (mapa.remove(clave) != null) cambio = true
            if (mapa.isEmpty()) vacios += anterior
        }
        vacios.forEach(pares::remove)
        if (cambio) rehacerAnteriores()
        return cambio
    }

    fun borrarTodo() {
        palabras.clear()
        pares.clear()
        anteriores.clear()
    }

    /** Lo viejo sin uso se olvida (una vez por día como mucho). */
    fun barrer(dia: Int) {
        if (dia == ultimoBarrido) return
        ultimoBarrido = dia
        palabras.entries.removeAll { (_, e) ->
            val limite = if (e.total >= umbral) OLVIDO_APRENDIDA_DIAS else OLVIDO_CANDIDATA_DIAS
            e.variantes.entries.removeAll { (_, v) -> dia - v.dia > limite || v.dia > dia + 1 }
            e.variantes.isEmpty()
        }
        val vacios = mutableListOf<String>()
        for ((anterior, mapa) in pares) {
            mapa.entries.removeAll { (_, e) ->
                e.variantes.entries.removeAll { (_, v) -> dia - v.dia > OLVIDO_PAR_DIAS || v.dia > dia + 1 }
                e.variantes.isEmpty()
            }
            if (mapa.isEmpty()) vacios += anterior
        }
        vacios.forEach(pares::remove)
        rehacerAnteriores()
    }

    /**
     * Si pasa del tope ([maxPalabras] formas guardadas o [maxPares] líneas de pares), se queda con el 90 %:
     * primero se va lo que no llegó al umbral, luego lo más viejo.
     */
    private fun recortar() {
        if (formasGuardadas > maxPalabras) {
            val quedan = maxPalabras * 9 / 10
            var cuenta = formasGuardadas
            for ((k, e) in palabras.entries.sortedWith(
                compareBy<Map.Entry<String, Entrada>> { if (it.value.total >= umbral) 1 else 0 }
                    .thenBy { it.value.dia }.thenBy { it.value.total },
            ).toList()) {
                if (cuenta <= quedan) break
                cuenta -= e.variantes.size
                palabras.remove(k)
            }
        }
        if (cantidadPares > maxPares) {
            val quedan = maxPares * 9 / 10
            var cuenta = cantidadPares
            val todos = pares.flatMap { (anterior, mapa) -> mapa.map { (siguiente, e) -> Triple(anterior, siguiente, e) } }
            for ((anterior, siguiente, e) in todos.sortedWith(
                compareBy<Triple<String, String, Entrada>> { if (it.third.total >= umbralPar) 1 else 0 }
                    .thenBy { it.third.dia }.thenBy { it.third.total },
            )) {
                if (cuenta <= quedan) break
                val mapa = pares[anterior] ?: continue
                mapa.remove(siguiente)
                cuenta -= e.variantes.size
                if (mapa.isEmpty()) pares.remove(anterior)
            }
            rehacerAnteriores()
        }
    }

    private fun rehacerAnteriores() {
        anteriores.clear()
        for (ka in pares.keys) anteriores.getOrPut(plegar(ka)) { HashSet() } += ka
    }

    /**
     * Texto plano para cifrar. Cada línea se revisa al leer; nunca lleva nada que no sean palabras y números.
     * 1.3.0: el formato no cambia («manera v1»): cada forma va en su propia línea, igual que antes (la 0.3.x ya
     * guardaba «esta» y «está» por separado), así una versión vieja también lo lee.
     */
    fun aTexto(): String = buildString {
        append(CABECERA).append('\n')
        for (e in palabras.values) for (v in e.variantes.values) {
            append("P\t").append(v.forma).append('\t').append(v.conteo).append('\t').append(v.dia).append('\n')
        }
        for ((anterior, mapa) in pares) for (e in mapa.values) for (v in e.variantes.values) {
            append("D\t").append(anterior).append('\t').append(v.forma).append('\t').append(v.conteo).append('\t').append(v.dia).append('\n')
        }
    }

    companion object {
        /** Cuántas veces hay que escribir una palabra para que se sugiera (cámbialo aquí). */
        const val UMBRAL_FABRICA = 3
        /** Cuántas veces hay que poner dos palabras seguidas para sugerir la segunda. */
        const val UMBRAL_PAR_FABRICA = 2
        const val MAX_PALABRAS = 3_000
        const val MAX_PARES = 4_000
        const val OLVIDO_CANDIDATA_DIAS = 30
        const val OLVIDO_APRENDIDA_DIAS = 180
        const val OLVIDO_PAR_DIAS = 120
        const val MAX_CONTEO = 99_999
        private const val CABECERA = "manera v1"

        /**
         * Lee lo guardado. Las líneas que no pasan el filtro se descartan (nunca se confía en el archivo).
         * Archivos de la 0.3.x: cada forma («esta», «está») ya iba en su línea y queda con su propio conteo.
         * Leer, guardar y volver a leer da lo mismo.
         */
        fun desdeTexto(texto: String, umbral: Int = UMBRAL_FABRICA, umbralPar: Int = UMBRAL_PAR_FABRICA): ManeraDeEscribir {
            val manera = ManeraDeEscribir(umbral, umbralPar)
            val lineas = texto.split('\n')
            require(lineas.firstOrNull() == CABECERA)
            for (linea in lineas.drop(1)) {
                val c = linea.split('\t')
                when {
                    c.size == 4 && c[0] == "P" -> {
                        val conteo = c[2].toIntOrNull() ?: continue
                        val dia = c[3].toIntOrNull() ?: continue
                        if (!FiltroAprendizaje.palabraSegura(c[1]) || conteo !in 1..MAX_CONTEO) continue
                        manera.palabras.getOrPut(clave(c[1])) { Entrada() }.sumar(c[1], conteo, dia)
                    }
                    c.size == 5 && c[0] == "D" -> {
                        val conteo = c[3].toIntOrNull() ?: continue
                        val dia = c[4].toIntOrNull() ?: continue
                        if (!FiltroAprendizaje.palabraSegura(c[1]) || !FiltroAprendizaje.palabraSegura(c[2]) ||
                            conteo !in 1..MAX_CONTEO
                        ) continue
                        manera.pares.getOrPut(claveForma(c[1])) { HashMap() }
                            .getOrPut(clave(c[2])) { Entrada() }.sumar(c[2], conteo, dia)
                    }
                }
            }
            manera.rehacerAnteriores()
            manera.recortar()
            return manera
        }

        /** 1.3.0: la clave de búsqueda va sin tildes (como [plegar]); cada forma guarda su conteo aparte. */
        internal fun clave(palabra: String): String = plegar(Normalizer.normalize(palabra, Normalizer.Form.NFC))

        /** La clave de una forma: minúsculas con sus tildes («está» ≠ «esta»). Era la clave de la 0.3.x. */
        internal fun claveForma(palabra: String): String =
            Normalizer.normalize(palabra, Normalizer.Form.NFC).lowercase(Locale.ROOT)

        private val tilde = Regex("""[\u0300-\u0302\u0308]""")
        /** Para comparar prefijos: sin tildes ni diéresis, pero la ñ sigue siendo ñ. */
        internal fun plegar(valor: String): String {
            val sin = Normalizer.normalize(valor.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(tilde, "")
            return Normalizer.normalize(sin, Normalizer.Form.NFC)
        }

        /** 1.3.0 · Para buscar cuando no se escribió la ñ: la ñ pasa a n (en una cadena ya plegada). */
        internal fun sinEnie(plegada: String): String =
            if (plegada.indexOf('ñ') < 0) plegada else plegada.replace('ñ', 'n')

        /** La forma que se guarda: la mayúscula del comienzo de oración no convierte la palabra en nombre. */
        private fun formaNueva(escrita: String, alInicio: Boolean, previa: String?): String {
            val soloInicial = escrita.first().isUpperCase() && escrita.drop(1).none(Char::isUpperCase)
            if (alInicio && soloInicial) return previa ?: escrita.lowercase(Locale.ROOT)
            return escrita
        }
    }
}

/** Qué palabras se pueden aprender: nada que parezca una clave, un código, un número, un correo o un enlace. */
internal object FiltroAprendizaje {
    private val soloLetras = Regex("""^\p{L}+$""")
    private val vocal = Regex("""[aeiouyáéíóúüàèìòùâêîôûäëïöÿ]""", RegexOption.IGNORE_CASE)
    private val consonantesSeguidas = Regex("""[^aeiouyáéíóúüàèìòùâêîôûäëïöÿ]{5,}""", RegexOption.IGNORE_CASE)
    private val letraRepetida = Regex("""(\p{L})\1\1""", RegexOption.IGNORE_CASE)

    /** v0.2.7 (corrección): contraseñas comunes (solo letras) que nunca se aprenden, sin tildes y en minúsculas. */
    private val CLAVES_COMUNES = setOf(
        "password", "passw", "passwort", "contraseña", "contrasena", "qwerty", "qwertz", "azerty", "asdf", "asdfgh", "asdfghjkl",
        "zxcvbn", "qazwsx", "hunter", "letmein", "iloveyou", "trustno", "abcdef", "abcabc", "admin", "changeme",
    )

    /**
     * Solo letras (sin cifras, @, puntos, barras ni guiones), de 2 a 24 letras, con alguna vocal, sin
     * 5 consonantes seguidas ni la misma letra 3 veces seguidas, y sin mayúsculas raras en medio
     * («aZkQ»). Las siglas en mayúsculas solo hasta 5 letras («IRS», «CFPB»). Prefiere no aprender.
     */
    fun palabraSegura(palabra: String): Boolean {
        if (palabra.length !in 2..24 || !soloLetras.matches(palabra)) return false
        // v0.2.7 (corrección): contraseñas muy comunes nunca se aprenden.
        if (ManeraDeEscribir.plegar(palabra) in CLAVES_COMUNES) return false
        // Siglas cortas en mayúsculas («IRS», «CFPB»): pueden no llevar vocal. v0.2.7 (corrección): sin
        // vocal solo hasta 4 letras («XKCDQ» o «QWRTP» ya no se aprenden).
        val sigla = palabra.length <= 4 && palabra.all(Char::isUpperCase)
        if (!sigla && (!vocal.containsMatchIn(palabra) || consonantesSeguidas.containsMatchIn(palabra))) return false
        if (letraRepetida.containsMatchIn(palabra)) return false
        val resto = palabra.drop(1)
        if (resto.any(Char::isUpperCase)) {
            val todasMayusculas = palabra.all(Char::isUpperCase)
            if (!todasMayusculas || palabra.length > 5) return false
        }
        return true
    }
}

/**
 * Dónde se puede aprender. Nunca en contraseñas, PIN, correos, enlaces, números, teléfonos, tarjetas,
 * campos con pistas privadas (la misma lista de [PoliticaEditor.esSensible]), campos que piden no
 * personalizar (modo incógnito del navegador o de la app: IME_FLAG_NO_PERSONALIZED_LEARNING), campos
 * sin sugerencias, ni con el modo privado del teclado. Con el aprendizaje apagado, nunca.
 */
internal object PoliticaAprendizaje {
    private val variaciones = setOf(
        InputType.TYPE_TEXT_VARIATION_NORMAL, InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE,
        InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE, InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT,
    )

    /**
     * v0.2.7 (corrección): campos donde no se aprende aunque sí haya sugerencias: usuario, nombre de
     * soltera o de la madre, y pregunta o respuesta de seguridad.
     */
    private val pistasSinAprender = Regex(
        """(?i)(user.?name|\buser\b|\blogin\b|usuario|nombre de cuenta|account name|maiden|soltera|""" +
            """apellido de (la )?madre|nombre de (la )?madre|mother'?s|madre|(pregunta|respuesta) (de seguridad|secreta)|""" +
            """security (question|answer)|secret (question|answer)|challenge (question|answer))""",
    )

    fun pistaSinAprender(pistas: String): Boolean = pistasSinAprender.containsMatchIn(pistas)

    fun puede(tipo: Int, opciones: Int, pistas: String, privadoManual: Boolean, encendido: Boolean): Boolean {
        if (!encendido || privadoManual) return false
        if (pistaSinAprender(pistas)) return false
        if (opciones and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0) return false
        if (tipo and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
        if (tipo and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0) return false
        if (tipo and InputType.TYPE_MASK_VARIATION !in variaciones) return false
        return PoliticaEditor.de(tipo, opciones, pistas).permiteDictado
    }
}

/** Saca de lo escrito la palabra que se acaba de terminar y la anterior (solo si iban seguidas). */
internal object ExtraerPalabras {
    data class Escrita(val palabra: String, val anterior: String?, val alInicio: Boolean)

    private const val SEPARADORES = ".,;:!?…)]»\"”"
    private const val CIERRE = ".,;:!?…)]»\"”'’"
    /** 1.3.0: también las rayas (— –) y el guion de lista («-hola»), igual que en [PalabraActual]. */
    private const val APERTURA = "¿¡([«\"“'‘—–-"
    private const val FIN_ORACION = ".!?…"

    /**
     * [antes] es el texto antes del cursor justo después de escribir un espacio o un signo. Solo cuenta
     * si lo último fue un separador y antes había una letra (así un segundo espacio no cuenta doble).
     * La palabra debe ser solo letras; si toca cifras, @, puntos o barras («pepe@x.com», «abc123»,
     * «www.algo.com») no se aprende nada.
     */
    fun alSeparar(antes: CharSequence): Escrita? {
        val texto = antes.toString()
        if (texto.length < 2) return null
        val ultimo = texto.last()
        if (!ultimo.isWhitespace() && ultimo !in SEPARADORES) return null
        if (!texto[texto.length - 2].isLetter()) return null
        val sinUltimo = texto.dropLast(1)
        val crudo = sinUltimo.takeLastWhile { !it.isWhitespace() }
        val limpia = crudo.trimStart { it in APERTURA }
        if (limpia.isEmpty() || !limpia.all(Char::isLetter)) return null
        val previoTexto = sinUltimo.dropLast(crudo.length)
        val entreMedio = previoTexto.takeLastWhile(Char::isWhitespace)
        val anteriorCrudo = previoTexto.dropLast(entreMedio.length).takeLastWhile { !it.isWhitespace() }
        val alInicio = crudo.length != limpia.length && crudo.first() in "¿¡" ||
            anteriorCrudo.isEmpty() || anteriorCrudo.last() in FIN_ORACION || '\n' in entreMedio
        val anterior = anteriorCrudo.trimStart { it in APERTURA }.takeIf {
            it.isNotEmpty() && it.all(Char::isLetter) && crudo.length == limpia.length && '\n' !in entreMedio
        }
        return Escrita(limpia, anterior, alInicio)
    }

    /** La última palabra antes del cursor cuando lo último es un solo espacio tras una palabra (para «la que sigue»). */
    fun anteriorParaSiguiente(antes: CharSequence): String? {
        val texto = antes.toString()
        if (texto.length < 2 || texto.last() != ' ' || !texto[texto.length - 2].isLetter()) return null
        val crudo = texto.dropLast(1).takeLastWhile { !it.isWhitespace() }
        val limpia = crudo.trimStart { it in APERTURA }
        return limpia.takeIf { it.isNotEmpty() && it.all(Char::isLetter) && it.length <= 24 }
    }

    internal fun esCierre(c: Char) = c in CIERRE
}

/**
 * v0.2.7 (corrección del revisor): la palabra que el usuario va formando con las teclas del teclado (o al
 * tocar una sugerencia). Al separar, solo se aprende si la palabra antes del cursor es exactamente esta;
 * así nunca se aprende de lo pegado, de lo dictado ni de lo que ya estaba en el campo. Después de
 * separar se vacía: borrar el espacio y volver a ponerlo no cuenta la misma palabra otra vez.
 * Solo vive en memoria (nunca se guarda ni se registra).
 */
internal class PalabraTecleada {
    private val letras = StringBuilder()

    val actual: String get() = letras.toString()

    /** Se escribió [texto] con las teclas: si son solo letras, siguen la palabra; si no, se vacía. */
    fun escribio(texto: String) {
        if (texto.isNotEmpty() && texto.all(Char::isLetter) && letras.length + texto.length <= MAXIMO) letras.append(texto)
        else reiniciar()
    }

    /** ⌫ borró una letra al final de la palabra en curso (sin selección). */
    fun borroUna() {
        if (letras.isNotEmpty()) letras.setLength(letras.length - 1)
    }

    /** Se tocó una sugerencia: la palabra en curso pasa a ser esa (el usuario la escogió con el teclado). */
    fun reemplazar(palabra: String) {
        reiniciar()
        if (palabra.isNotEmpty() && palabra.all(Char::isLetter) && palabra.length <= MAXIMO) letras.append(palabra)
    }

    /** Lo que se va a aprender, solo si coincide exactamente con lo tecleado; luego se vacía siempre. */
    fun tomar(escrita: ExtraerPalabras.Escrita?): ExtraerPalabras.Escrita? {
        val propia = escrita?.takeIf { letras.isNotEmpty() && it.palabra == letras.toString() }
        reiniciar()
        return propia
    }

    fun reiniciar() {
        letras.setLength(0)
    }

    companion object {
        private const val MAXIMO = 48
    }
}
