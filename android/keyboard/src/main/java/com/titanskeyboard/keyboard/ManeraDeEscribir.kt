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
    internal data class Palabra(val forma: String, val conteo: Int, val dia: Int) {
        /** v0.2.7 (corrección): la forma sin tildes, calculada una vez (no en cada tecla). */
        val plegada: String = plegar(forma)
    }
    internal data class Par(val forma: String, val conteo: Int, val dia: Int)

    /** clave (minúsculas, con acentos) → palabra. */
    private val palabras = HashMap<String, Palabra>()
    /** clave anterior → (clave siguiente → par). */
    private val pares = HashMap<String, HashMap<String, Par>>()
    private var totalPares = 0
    private var ultimoBarrido = Int.MIN_VALUE

    val cantidadPalabras: Int get() = palabras.size
    val cantidadPares: Int get() = totalPares

    /**
     * Cuenta una palabra escrita. [anterior] es la palabra que iba justo antes (sin signo de por medio),
     * o null. [alInicio]: la palabra empieza una oración (su mayúscula no cuenta como nombre propio).
     * Devuelve false si no se guardó nada (palabra que podría ser un dato privado, por ejemplo).
     */
    fun registrar(palabra: String, anterior: String?, alInicio: Boolean, dia: Int): Boolean {
        if (!FiltroAprendizaje.palabraSegura(palabra)) return false
        barrer(dia)
        val clave = clave(palabra)
        val previa = palabras[clave]
        val forma = formaNueva(palabra, alInicio, previa?.forma)
        palabras[clave] = Palabra(forma, minOf((previa?.conteo ?: 0) + 1, MAX_CONTEO), dia)
        if (anterior != null && FiltroAprendizaje.palabraSegura(anterior)) {
            val delAnterior = pares.getOrPut(clave(anterior)) { HashMap() }
            val par = delAnterior[clave]
            if (par == null) totalPares++
            delAnterior[clave] = Par(forma, minOf((par?.conteo ?: 0) + 1, MAX_CONTEO), dia)
        }
        recortar()
        return true
    }

    /** Palabras aprendidas (llegaron al umbral) que empiezan con [prefijo], de la más escrita a la menos. */
    fun completar(prefijo: String, maximo: Int = Prediccion.MAXIMO): List<String> {
        if (prefijo.isEmpty() || !prefijo.all(Char::isLetter)) return emptyList()
        val buscar = plegar(prefijo)
        return palabras.values.asSequence()
            .filter { it.conteo >= umbral && it.plegada.startsWith(buscar) && it.forma != prefijo }
            .sortedWith(compareByDescending<Palabra> { it.conteo }.thenByDescending { it.dia }.thenBy { it.forma })
            .take(maximo).map { it.forma }.toList()
    }

    /** Lo que el usuario suele escribir después de [anterior] (pares que llegaron a [umbralPar]). */
    fun siguientes(anterior: String, maximo: Int = Prediccion.MAXIMO): List<String> {
        if (!FiltroAprendizaje.palabraSegura(anterior)) return emptyList()
        val delAnterior = pares[clave(anterior)] ?: return emptyList()
        return delAnterior.entries.asSequence()
            .filter { it.value.conteo >= umbralPar }
            .sortedWith(compareByDescending<Map.Entry<String, Par>> { it.value.conteo }.thenByDescending { it.value.dia }.thenBy { it.key })
            .take(maximo).map { palabras[it.key]?.forma ?: it.value.forma }.toList()
    }

    /** Para la pantalla: las palabras aprendidas, de la más escrita a la menos. */
    fun aprendidas(): List<Palabra> = palabras.values.filter { it.conteo >= umbral }
        .sortedWith(compareByDescending<Palabra> { it.conteo }.thenBy { it.forma.lowercase(Locale.ROOT) })

    /** Cuántas palabras se están contando pero aún no llegan al umbral. */
    fun enObservacion(): Int = palabras.values.count { it.conteo < umbral }

    /** Borra una palabra y todos sus pares (antes y después). */
    fun olvidar(palabra: String): Boolean {
        val clave = clave(palabra)
        var cambio = palabras.remove(clave) != null
        pares.remove(clave)?.let { totalPares -= it.size; cambio = true }
        val vacios = mutableListOf<String>()
        for ((anterior, mapa) in pares) {
            if (mapa.remove(clave) != null) { totalPares--; cambio = true }
            if (mapa.isEmpty()) vacios += anterior
        }
        vacios.forEach(pares::remove)
        return cambio
    }

    fun borrarTodo() {
        palabras.clear()
        pares.clear()
        totalPares = 0
    }

    /** Lo viejo sin uso se olvida (una vez por día como mucho). */
    fun barrer(dia: Int) {
        if (dia == ultimoBarrido) return
        ultimoBarrido = dia
        palabras.entries.removeAll { (_, p) ->
            val limite = if (p.conteo >= umbral) OLVIDO_APRENDIDA_DIAS else OLVIDO_CANDIDATA_DIAS
            dia - p.dia > limite || p.dia > dia + 1
        }
        val vacios = mutableListOf<String>()
        for ((anterior, mapa) in pares) {
            mapa.entries.removeAll { (_, par) -> dia - par.dia > OLVIDO_PAR_DIAS || par.dia > dia + 1 }
            if (mapa.isEmpty()) vacios += anterior
        }
        vacios.forEach(pares::remove)
        totalPares = pares.values.sumOf { it.size }
    }

    /** Si pasa del tope, se queda con el 90 %: primero se va lo que no llegó al umbral, luego lo más viejo. */
    private fun recortar() {
        if (palabras.size > maxPalabras) {
            val quedan = maxPalabras * 9 / 10
            palabras.entries.sortedWith(
                compareBy<Map.Entry<String, Palabra>> { if (it.value.conteo >= umbral) 1 else 0 }
                    .thenBy { it.value.dia }.thenBy { it.value.conteo },
            ).take(palabras.size - quedan).map { it.key }.forEach(palabras::remove)
        }
        if (totalPares > maxPares) {
            val quedan = maxPares * 9 / 10
            val todos = pares.flatMap { (anterior, mapa) -> mapa.map { (siguiente, par) -> Triple(anterior, siguiente, par) } }
            todos.sortedWith(
                compareBy<Triple<String, String, Par>> { if (it.third.conteo >= umbralPar) 1 else 0 }
                    .thenBy { it.third.dia }.thenBy { it.third.conteo },
            ).take(todos.size - quedan).forEach { (anterior, siguiente, _) ->
                val mapa = pares[anterior] ?: return@forEach
                mapa.remove(siguiente)
                if (mapa.isEmpty()) pares.remove(anterior)
            }
            totalPares = pares.values.sumOf { it.size }
        }
    }

    /** Texto plano para cifrar. Cada línea se revisa al leer; nunca lleva nada que no sean palabras y números. */
    fun aTexto(): String = buildString {
        append(CABECERA).append('\n')
        for (p in palabras.values) append("P\t").append(p.forma).append('\t').append(p.conteo).append('\t').append(p.dia).append('\n')
        for ((anterior, mapa) in pares) for (par in mapa.values) {
            append("D\t").append(anterior).append('\t').append(par.forma).append('\t').append(par.conteo).append('\t').append(par.dia).append('\n')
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

        /** Lee lo guardado. Las líneas que no pasan el filtro se descartan (nunca se confía en el archivo). */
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
                        manera.palabras[clave(c[1])] = Palabra(c[1], conteo, dia)
                    }
                    c.size == 5 && c[0] == "D" -> {
                        val conteo = c[3].toIntOrNull() ?: continue
                        val dia = c[4].toIntOrNull() ?: continue
                        if (!FiltroAprendizaje.palabraSegura(c[1]) || !FiltroAprendizaje.palabraSegura(c[2]) ||
                            conteo !in 1..MAX_CONTEO
                        ) continue
                        val mapa = manera.pares.getOrPut(clave(c[1])) { HashMap() }
                        if (mapa.put(clave(c[2]), Par(c[2], conteo, dia)) == null) manera.totalPares++
                    }
                }
            }
            manera.recortar()
            return manera
        }

        internal fun clave(palabra: String): String =
            Normalizer.normalize(palabra, Normalizer.Form.NFC).lowercase(Locale.ROOT)

        private val tilde = Regex("""[\u0300-\u0302\u0308]""")
        /** Para comparar prefijos: sin tildes ni diéresis, pero la ñ sigue siendo ñ. */
        internal fun plegar(valor: String): String {
            val sin = Normalizer.normalize(valor.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(tilde, "")
            return Normalizer.normalize(sin, Normalizer.Form.NFC)
        }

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
    private const val APERTURA = "¿¡([«\"“'‘"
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
