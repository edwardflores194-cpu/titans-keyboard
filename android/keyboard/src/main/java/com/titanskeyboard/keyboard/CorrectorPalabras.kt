package com.titanskeyboard.keyboard

import java.text.Normalizer
import java.util.Locale
import kotlin.math.ln

/*
 * v1.0.3 · Corrector de palabras mal escritas, SIN Internet y SIN IA.
 *
 * Kotlin puro (sin Android): para llevarlo al teclado privado basta cambiar la línea `package`.
 * - [LexicoCorrector]: el índice de un idioma (se arma una vez, en el hilo del diccionario).
 * - [CorrectorPalabras.corregir]: la consulta de cada palabra (menos de un milisegundo en la PC).
 * - [SesionCorrector]: deshacer con retroceso y la lista de «no corregir» de la sesión.
 *
 * Cómo busca: con un índice de borrados tipo SymSpell (cada palabra y cada forma con una letra menos,
 * guardadas como hash de 32 bits en un solo LongArray ordenado) encuentra en pocas búsquedas binarias
 * todo lo que está a una letra de distancia: una letra de más, de menos, cambiada o dos letras cruzadas.
 * Las tildes no cuentan como error (se compara sin tildes). En palabras de 7 letras o más busca también a
 * dos letras de distancia, recorriendo solo las 20.000 más comunes con un cálculo que se corta en cuanto
 * pasa de 2 (guardar los borrados dobles costaría unos 16 MB por idioma; así no cuesta memoria).
 */

/** Índice de un idioma para el corrector. Las palabras llegan de la más común a la menos. */
internal class LexicoCorrector private constructor(
    private val formas: Array<String>,
    private val claves: Array<String>,
) {
    val tamano: Int get() = formas.size

    /** Posiciones ordenadas por clave sin tildes (para buscar por clave con búsqueda binaria). */
    private val orden: IntArray = (0 until claves.size).sortedWith { a, b ->
        val c = claves[a].compareTo(claves[b]); if (c != 0) c else a - b
    }.toIntArray()

    /** Qué letras (a–z) tiene cada palabra: descarta rápido las que no pueden estar a 2 letras. */
    private val mascaras: IntArray = IntArray(claves.size) { mascara(claves[it]) }

    /** (hash de 32 bits << 32) | número de palabra, ordenado: la palabra entera y cada borrado de una letra. */
    private val borrados: LongArray = armarBorrados()

    private fun armarBorrados(): LongArray {
        var total = 0
        for (c in claves) total += c.length + 1
        val salida = LongArray(total)
        var n = 0
        val vistos = IntArray(64)
        for (i in claves.indices) {
            val c = claves[i]
            var cuantos = 0
            fun poner(h: Int) {
                for (k in 0 until cuantos) if (vistos[k] == h) return
                if (cuantos < vistos.size) vistos[cuantos++] = h
                salida[n++] = empaquetar(h, i)
            }
            poner(hashSin(c, -1))
            for (k in c.indices) poner(hashSin(c, k))
        }
        val listo = salida.copyOf(n)
        listo.sort()
        return listo
    }

    fun rango(palabra: String): Int {
        val minus = palabra.lowercase(Locale.ROOT)
        var mejor = -1
        porClave(plegar(palabra)) { i -> if (formas[i].lowercase(Locale.ROOT) == minus && (mejor < 0 || i < mejor)) mejor = i }
        return mejor
    }

    fun rangoPlegado(palabra: String): Int {
        var mejor = -1
        porClave(plegar(palabra)) { i -> if (mejor < 0 || i < mejor) mejor = i }
        return mejor
    }

    internal fun forma(i: Int): String = formas[i]
    internal fun mascara(i: Int): Int = mascaras[i]
    internal fun clave(i: Int): String = claves[i]

    /** Cada palabra cuya clave sin tildes es exactamente [clave]. */
    internal fun porClave(clave: String, accion: (Int) -> Unit) {
        var bajo = 0
        var alto = orden.size
        while (bajo < alto) {
            val medio = (bajo + alto) ushr 1
            if (claves[orden[medio]] < clave) bajo = medio + 1 else alto = medio
        }
        var k = bajo
        while (k < orden.size && claves[orden[k]] == clave) accion(orden[k++])
    }

    /** Cada palabra que comparte el hash [h] (la clave o uno de sus borrados). Puede traer falsos: se verifican fuera. */
    internal fun porHash(h: Int, accion: (Int) -> Unit) {
        val desde = empaquetar(h, 0)
        var bajo = 0
        var alto = borrados.size
        while (bajo < alto) {
            val medio = (bajo + alto) ushr 1
            if (borrados[medio] < desde) bajo = medio + 1 else alto = medio
        }
        var k = bajo
        while (k < borrados.size && (borrados[k] ushr 32).toInt() == h) {
            accion((borrados[k] and 0x7fffffffL).toInt())
            k++
        }
    }

    companion object {
        const val MAXIMO_PALABRAS = 60_000
        private val valida = Regex("""^\p{L}{1,24}$""")

        fun desdeTexto(texto: String): LexicoCorrector {
            val lista = ArrayList<String>()
            for (linea in texto.lineSequence()) {
                val p = linea.trim()
                if (valida.matches(p)) lista += p
                if (lista.size >= MAXIMO_PALABRAS) break
            }
            return desdePalabras(lista)
        }

        fun desdePalabras(palabras: List<String>): LexicoCorrector {
            val formas = palabras.asSequence().map { it.trim() }.filter { valida.matches(it) }.take(MAXIMO_PALABRAS).toList()
            return LexicoCorrector(formas.toTypedArray(), Array(formas.size) { plegar(formas[it]) })
        }

        /** Un bit por letra de la a a la z (las demás no cuentan). */
        internal fun mascara(c: String): Int {
            var m = 0
            for (ch in c) if (ch in 'a'..'z') m = m or (1 shl (ch - 'a'))
            return m
        }

        private fun empaquetar(h: Int, i: Int): Long = (h.toLong() shl 32) or i.toLong()

        /** FNV-1a de 32 bits de [c] sin la letra en [sin] (o entera con -1). Sin crear textos nuevos. */
        internal fun hashSin(c: CharSequence, sin: Int, sin2: Int = -1): Int {
            var h = -0x7ee3623b // 2166136261
            for (k in 0 until c.length) {
                if (k == sin || k == sin2) continue
                h = (h xor c[k].code) * 16777619
            }
            return h
        }

        private val tilde = Regex("""\p{Mn}+""")

        /** Minúsculas y sin tildes (la ñ queda como n, igual que en el resto del teclado). */
        fun plegar(valor: String): String {
            val sin = Normalizer.normalize(valor.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(tilde, "")
            return Normalizer.normalize(sin, Normalizer.Form.NFC)
        }
    }
}

/** Por qué se propone un candidato. */
internal enum class Motivo { TILDE, ERROR, LETRAS_CRUZADAS, SEPARAR, RARA }

internal data class Candidato(
    /** Ya con la mayúscula del usuario («Kasa» al inicio → «Casa»). Puede llevar un espacio («por favor»). */
    val palabra: String,
    /** Mayor es mejor. */
    val puntaje: Double,
    /** Costo del arreglo: 0,15 tilde; 0,5 fonética; 0,6 tecla vecina; 0,7 letras cruzadas; 1 lo demás. */
    val costo: Double,
    val motivo: Motivo,
)

internal data class ResultadoCorreccion(
    /** El mejor primero; vacía si no hay nada que proponer. */
    val candidatos: List<Candidato>,
    /** Se puede autocorregir al dar espacio. */
    val segura: Boolean,
    /** La palabra existe en algún idioma cargado o entre las propias del usuario. */
    val palabraValida: Boolean,
) {
    val mejor: Candidato? get() = candidatos.firstOrNull()

    companion object {
        val NADA = ResultadoCorreccion(emptyList(), false, false)
    }
}

internal object CorrectorPalabras {
    /** Peso de cada unidad de error frente a la frecuencia (en logaritmo natural). */
    private const val PESO_COSTO = 3.0
    private const val BONO_CONTEXTO = 2.5
    private const val BONO_PROPIA = 1.5
    private const val CASTIGO_OTRO_IDIOMA = 1.0
    /** Rango con el que cuenta una palabra propia que no está en el diccionario. */
    private const val RANGO_PROPIA = 3_000
    /** Ventaja mínima del primero sobre el segundo para corregir solo. */
    private const val MARGEN_SEGURO = 1.5
    private const val AJUSTE_OMISION = 1.8
    /** Solo se busca a 2 letras de distancia entre las más comunes (palabras de 7 letras o más). */
    private const val TOPE_DISTANCIA_DOS = 20_000
    /** Una corrección automática nunca lleva a una palabra rarísima. */
    private const val RANGO_MAXIMO_SEGURO = 15_000
    /** …y si solo existe en el otro idioma, tiene que estar entre sus 3.000 más comunes. */
    private const val RANGO_MAXIMO_OTRO_IDIOMA = 3_000

    /** Pares con y sin tilde que son palabras distintas: nunca se cambian solos. */
    private val AMBIGUAS = setOf(
        "esta", "este", "esto", "el", "si", "tu", "mi", "te", "se", "de", "mas", "solo", "aun", "que", "como",
        "donde", "cuando", "quien", "quienes", "cual", "cuales", "cuanto", "cuanta", "cuantos", "cuantas", "porque",
        "ese", "esa", "aquel", "aquella", "estas", "estos", "esas", "esos", "publico", "termino", "practico",
        "hablo", "paso", "llego", "trabajo", "estudio", "continuo", "valido", "limite",
        "rio", "sabia", "seria", "papa", "mama", "secretaria", "animo", "domino", "deposito", "calculo", "transito",
    )

    private val SIN_RIESGO_DE_NOMBRE = setOf(Motivo.TILDE, Motivo.LETRAS_CRUZADAS, Motivo.SEPARAR)

    /**
     * REVISIÓN 2 · Palabras que NUNCA se corrigen ni reciben propuestas (en minúscula, con mayúscula inicial o TODO
     * MAYÚSCULAS): marcas y nombres del trabajo de Edward, leyes y términos de crédito en inglés. Para ampliarla,
     * añadir la palabra aquí (sin tildes y en minúscula).
     */
    val NUNCA_CORREGIR: Set<String> = setOf(
        "transunion", "equifax", "experian", "destinny", "exclusive", "atlas", "titans", "croa", "fcra", "fdcpa", "cfpb",
        "tsr", "glba", "zelle", "venmo", "delaware",
        "collection", "collections", "charge", "chargeoff", "chargeoffs", "off", "late", "payment", "payments", "hard",
        "inquiry", "inquiries", "repossession", "repossessions", "bankruptcy", "bankruptcies", "student", "loan", "loans",
    )

    /**
     * REVISIÓN 2 · Nombres y lugares que en documentos de EE. UU. se escriben sin tilde: la forma con tilde solo se
     * propone en la barra, nunca se pone sola.
     */
    private val NOMBRES_SIN_TILDE = setOf(
        "jose", "maria", "raul", "ruben", "ivan", "adrian", "hector", "oscar", "martin", "ramon", "simon", "andres", "tomas",
        "nicolas", "lucia", "sofia", "monica", "angel", "cesar", "jesus", "julian", "sebastian", "joaquin", "ines", "belen",
        "efrain", "german", "ismael", "rafael", "angela", "veronica", "barbara", "beatriz", "dario", "fabian", "agustin",
        "mexico", "peru", "panama", "canada", "haiti", "japon", "bogota", "medellin", "neuquen", "rodriguez", "gonzalez",
        "hernandez", "martinez", "perez", "garcia", "lopez", "sanchez", "ramirez", "gomez", "diaz", "fernandez", "jimenez",
        "alvarez", "gutierrez", "dominguez", "vazquez", "suarez", "mendez", "nunez", "ibanez", "benitez", "marquez",
        "echevarria", "echeverria", "monzon", "leon", "colon", "galvan", "roman", "ruiz",
    )

    /**
     * Rango en el otro idioma por debajo del cual una palabra se considera de ese idioma (y no se le ponen tildes
     * solas). Si las teclas están en ese otro idioma, basta con que esté en su lista («inversion» con teclas en inglés).
     */
    private const val RANGO_OTRO_IDIOMA_PROTEGIDO = 20_000

    /** Abreviaturas y palabras de chat que no se corrigen. */
    private val ABREVIATURAS = setOf(
        "xq", "pq", "porq", "tb", "tmb", "tbn", "tqm", "tkm", "ntp", "npi", "bn", "xd", "dnd", "msj", "grax", "xfa",
        "pls", "plz", "thx", "lol", "omg", "idk", "btw", "brb", "ty", "np", "ur", "ok", "okey", "okay", "wtf", "lmao",
        "asap", "fyi", "imo", "imho", "tbh", "smh", "ttyl", "jk", "pa", "pal", "q", "k", "d", "x", "ud", "uds", "sr", "sra",
        "srta", "dr", "dra", "etc", "aprox", "tel", "cel", "whatsapp", "insta", "face",
    )
    private val risa = Regex("""^(ja|je|ji|jo|ha|he|hi|js|xd)+[jhs]?$""", RegexOption.IGNORE_CASE)
    private val soloLetras = Regex("""^\p{L}+$""")
    private val letraTriple = Regex("""(\p{L})\1\1""", RegexOption.IGNORE_CASE)

    fun corregir(
        palabra: String,
        anterior: String?,
        idioma: String,
        lexicos: Map<String, LexicoCorrector>,
        propias: Set<String> = emptySet(),
        pares: (String) -> List<String> = { emptyList() },
        alInicioDeOracion: Boolean = false,
        maximo: Int = 3,
    ): ResultadoCorreccion {
        if (palabra.length !in 3..24 || !soloLetras.matches(palabra) || maximo <= 0) return ResultadoCorreccion.NADA
        val minus = palabra.lowercase(Locale.ROOT)
        val plegada = LexicoCorrector.plegar(palabra)
        val propiasMinus = propias.mapTo(HashSet()) { it.lowercase(Locale.ROOT) }
        val esPropia = minus in propiasMinus
        val rangos = lexicos.mapValues { (_, l) -> l.rango(palabra) }
        val valida = esPropia || rangos.values.any { it >= 0 }
        // Nombres propios, siglas, mayúsculas internas, abreviaturas, risas y letras alargadas: no se tocan.
        if (palabra.drop(1).any(Char::isUpperCase)) return ResultadoCorreccion(emptyList(), false, valida)
        // 0.2.12: con mayúscula a mitad de frase («Calculadoa») ya se sugiere (conservando la mayúscula), pero nunca se corrige sola.
        // REVISIÓN 2: la lista fija va antes que todo (también en TODO MAYÚSCULAS y con mayúscula inicial).
        if (plegada in NUNCA_CORREGIR) return ResultadoCorreccion(emptyList(), false, true)
        if (esPropia || plegada in ABREVIATURAS || risa.matches(palabra) || letraTriple.containsMatchIn(palabra)) {
            return ResultadoCorreccion(emptyList(), false, valida)
        }

        val contexto = anterior?.takeIf { it.isNotBlank() }?.let { a ->
            pares(a).mapTo(HashSet()) { LexicoCorrector.plegar(it) }
        }.orEmpty()
        val conTilde = minus != plegada
        val cand = HashMap<String, Candidato>()

        fun frecuencia(forma: String): Double {
            var mejor = Double.NEGATIVE_INFINITY
            for ((codigo, l) in lexicos) {
                val r = l.rango(forma)
                if (r < 0) continue
                val v = -ln(r + 20.0) - if (codigo == idioma) 0.0 else CASTIGO_OTRO_IDIOMA
                if (v > mejor) mejor = v
            }
            if (forma.lowercase(Locale.ROOT) in propiasMinus) {
                if (mejor == Double.NEGATIVE_INFINITY) mejor = -ln(RANGO_PROPIA + 20.0)
                mejor += BONO_PROPIA
            }
            return mejor
        }

        fun ofrecer(forma: String, costo: Double, motivo: Motivo) {
            val minusForma = forma.lowercase(Locale.ROOT)
            if (minusForma == minus) return
            val f = if (motivo == Motivo.SEPARAR) {
                forma.split(' ').sumOf { frecuencia(it) } / 2.0
            } else frecuencia(forma)
            if (f == Double.NEGATIVE_INFINITY) return
            val ultima = forma.substringAfterLast(' ')
            val primera = forma.substringBefore(' ')
            val enContexto = LexicoCorrector.plegar(if (motivo == Motivo.SEPARAR) primera else forma) in contexto ||
                motivo == Motivo.SEPARAR && LexicoCorrector.plegar(ultima) in pares(primera).map { LexicoCorrector.plegar(it) }
            // 0.2.12: en palabras de 6+ letras, olvidar una letra («calculadoa» → «calculadora») es más común que
            // sobrar una al final («calculado»): la que añade una letra va un poco antes.
            val ajuste = if (motivo != Motivo.SEPARAR && plegada.length >= 6 && forma.length == minus.length + 1 &&
                lexicos[idioma]?.rango(forma)?.let { it >= 0 } == true && soloDeEsteIdioma(forma, lexicos, idioma)) AJUSTE_OMISION else 0.0
            val puntaje = f - PESO_COSTO * costo + ajuste + if (enContexto) BONO_CONTEXTO else 0.0
            val previo = cand[minusForma]
            if (previo == null || previo.puntaje < puntaje) cand[minusForma] = Candidato(forma, puntaje, costo, motivo)
        }

        // 1) La misma palabra con otras tildes («tambien» → «también», «manana» → «mañana»).
        for (l in lexicos.values) l.porClave(plegada) { i -> ofrecer(l.forma(i), 0.15, Motivo.TILDE) }
        for ((p, clave) in plegadasDe(propias)) if (clave == plegada) ofrecer(p, 0.15, Motivo.TILDE)

        val maxDistancia = if (plegada.length >= 7) 2 else 1
        // 2) A una letra (índice de borrados) y, en palabras largas, a dos letras.
        run {
            for (l in lexicos.values) {
                val vistos = HashSet<Int>()
                fun revisar(i: Int) {
                    if (!vistos.add(i)) return
                    val clave = l.clave(i)
                    if (clave == plegada || Distancia.osa(plegada, clave, 1) != 1) return
                    ofrecer(l.forma(i), Distancia.costo(plegada, clave), motivoDe(plegada, clave))
                }
                l.porHash(LexicoCorrector.hashSin(plegada, -1)) { revisar(it) }
                for (k in plegada.indices) l.porHash(LexicoCorrector.hashSin(plegada, k)) { revisar(it) }
                // A dos letras solo si a una no apareció nada (como SymSpell «lo más cercano»): así es rápido.
                if (maxDistancia == 2 && !valida && cand.isEmpty()) {
                    val tope = minOf(l.tamano, TOPE_DISTANCIA_DOS)
                    val mia = LexicoCorrector.mascara(plegada)
                    for (i in 0 until tope) {
                        val clave = l.clave(i)
                        if (kotlin.math.abs(clave.length - plegada.length) > 2) continue
                        // Con dos errores casi siempre se acierta la primera o la segunda letra (o se cruzan).
                        if (clave[0] != plegada[0] && clave[1] != plegada[1] && !(clave[0] == plegada[1] && clave[1] == plegada[0])) continue
                        // Con 2 cambios como mucho, cada palabra tiene como mucho 2 letras que la otra no tiene.
                        val suya = l.mascara(i)
                        if (Integer.bitCount(mia and suya.inv()) > 2 || Integer.bitCount(suya and mia.inv()) > 2 || i in vistos) continue
                        if (Distancia.osa(plegada, clave, 2) == 2) ofrecer(l.forma(i), Distancia.costo(plegada, clave), Motivo.ERROR)
                    }
                }
            }
            for ((p, clave) in plegadasDe(propias)) {
                if (clave == plegada) continue
                val d = Distancia.osa(plegada, clave, maxDistancia)
                if (d in 1..maxDistancia) ofrecer(p, Distancia.costo(plegada, clave), motivoDe(plegada, clave))
            }
        }

        // 3) Dos palabras pegadas que suelen ir juntas («porfavor» → «por favor»).
        val idiomaLex = lexicos[idioma]
        if (idiomaLex != null && plegada.length >= 5 && !conTilde) {
            for (k in 2..plegada.length - 2) {
                val a = plegada.substring(0, k)
                val b = plegada.substring(k)
                val ra = idiomaLex.rangoPlegado(a)
                val rb = idiomaLex.rangoPlegado(b)
                if (ra !in 0..1_000 || rb !in 0..1_000) continue
                val siguen = pares(mejorForma(idiomaLex, a)).map { LexicoCorrector.plegar(it) }
                if (b in siguen) ofrecer(mejorForma(idiomaLex, a) + " " + mejorForma(idiomaLex, b), 0.5, Motivo.SEPARAR)
            }
        }

        val ordenados = cand.values.sortedWith(compareByDescending<Candidato> { it.puntaje }.thenBy { it.palabra })
        if (ordenados.isEmpty()) return ResultadoCorreccion(emptyList(), false, valida)

        // ¿La palabra tecleada es válida? Entonces solo se proponen arreglos y casi nunca se corrige solo.
        val (lista, segura) = if (valida) decidirValida(palabra, plegada, conTilde, rangos, lexicos, ordenados, idioma)
        else decidirInvalida(plegada, ordenados, lexicos, idioma, propiasMinus)
        val final = lista.take(maximo).map { it.copy(palabra = capitalizar(it.palabra, palabra)) }
        // Con mayúscula al empezar la oración puede ser un nombre («Destinny»): solo se corrige solo si el arreglo
        // es de tilde, de letras cruzadas o de palabras pegadas; lo demás queda como propuesta en la barra.
        val nombrePosible = palabra.first().isUpperCase() && (!alInicioDeOracion || final.firstOrNull()?.motivo !in SIN_RIESGO_DE_NOMBRE)
        return ResultadoCorreccion(final, segura && final.isNotEmpty() && !nombrePosible, valida)
    }

    private fun decidirValida(
        palabra: String,
        plegada: String,
        conTilde: Boolean,
        rangos: Map<String, Int>,
        lexicos: Map<String, LexicoCorrector>,
        ordenados: List<Candidato>,
        idioma: String,
    ): Pair<List<Candidato>, Boolean> {
        val rangoTecleada = rangos.values.filter { it >= 0 }.minOrNull() ?: Int.MAX_VALUE
        val minus = palabra.lowercase(Locale.ROOT)
        // A) Falta una tilde muy clara: la forma con tilde es mucho más común (8 veces o más) y no es un par ambiguo.
        if (!conTilde && plegada !in AMBIGUAS) {
            for ((codigo, l) in lexicos) {
                val rt = rangos[codigo] ?: -1
                if (rt < 0) continue
                var mejor = -1
                l.porClave(plegada) { i -> if (l.forma(i).lowercase(Locale.ROOT) != minus && (mejor < 0 || i < mejor)) mejor = i }
                if (mejor in 0..3_000 && rt >= 8 * (mejor + 1)) {
                    val forma = l.forma(mejor)
                    val c = ordenados.firstOrNull { it.palabra.equals(forma, ignoreCase = true) } ?: continue
                    // REVISIÓN 2: si la palabra tecleada es común en el OTRO idioma («decision», «area», «version»)
                    // o es un nombre o lugar que en EE. UU. va sin tilde («jose», «mexico»), solo se propone.
                    val delOtro = rangos.any { (otro, r) -> otro != codigo && r >= 0 && (otro == idioma || r < RANGO_OTRO_IDIOMA_PROTEGIDO) }
                    val segura = !delOtro && plegada !in NOMBRES_SIN_TILDE
                    return listOf(c) + ordenados.filter { it !== c && it.motivo == Motivo.TILDE } to segura
                }
            }
        }
        // B) Dos letras cruzadas en una palabra rarísima («teh» → «the», «recieve» → «receive»).
        if (!conTilde && rangoTecleada >= 25_000) {
            val c = ordenados.firstOrNull {
                val r = rangoDe(it.palabra, lexicos)
                it.motivo == Motivo.LETRAS_CRUZADAS && (r in 0..1_000 || rangoTecleada >= 30_000 && r in 0..5_000 && r * 10 <= rangoTecleada)
            }
            if (c != null) return listOf(c) to true
        }
        // C) Dos palabras pegadas con par conocido («porfavor»), si la pegada es poco común.
        if (rangoTecleada >= 10_000) {
            val c = ordenados.firstOrNull { it.motivo == Motivo.SEPARAR }
            if (c != null) return listOf(c) to true
        }
        // Si no: otras tildes como propuesta, y en palabras rarísimas un arreglo muy común (sin corregir solo).
        val propuestas = ordenados.filter { it.motivo == Motivo.TILDE }.toMutableList()
        if (rangoTecleada >= 20_000) {
            ordenados.filter { it.motivo != Motivo.TILDE && it.costo <= 1.0 && rangoDe(it.palabra, lexicos) in 0..5_000 &&
                rangoDe(it.palabra, lexicos) * 20 <= rangoTecleada }
                .forEach { propuestas += it.copy(motivo = Motivo.RARA) }
        }
        return propuestas to false
    }

    private fun decidirInvalida(
        plegada: String,
        ordenados: List<Candidato>,
        lexicos: Map<String, LexicoCorrector>,
        idioma: String,
        propias: Set<String>,
    ): Pair<List<Candidato>, Boolean> {
        // REVISIÓN 2: si solo falta la tilde («buro» → «buró»), esa va primera aunque haya otra más común.
        val tilde = ordenados.firstOrNull { it.motivo == Motivo.TILDE }
        if (tilde != null && tilde !== ordenados[0]) {
            val rIdioma = lexicos[idioma]?.rango(tilde.palabra) ?: -1
            val lista = listOf(tilde) + ordenados.filter { it !== tilde }
            return lista to (rIdioma in 0..RANGO_MAXIMO_SEGURO && plegada !in NOMBRES_SIN_TILDE && !verboPosible(plegada, lexicos))
        }
        val mejor = ordenados[0]
        val segundo = ordenados.getOrNull(1)
        // REVISIÓN 2: corregir solo pide costo ≤ 1 (a dos letras, «transunion» → «transición», solo se propone).
        val topeCosto = 1.0
        val rango = rangoDe(mejor.palabra.substringBefore(' '), lexicos)
        // Un verbo en -o que no está en la lista («elimino», «autorizo», «opero») nunca se cambia solo.
        if (verboPosible(plegada, lexicos)) return ordenados to false
        if (mejor.motivo == Motivo.TILDE && plegada in NOMBRES_SIN_TILDE) return ordenados to false
        // Cambiar a una palabra que no es común en el idioma de las teclas pide que en el otro sea bien común.
        val delOtroIdioma = mejor.motivo != Motivo.SEPARAR && mejor.palabra.lowercase(Locale.ROOT) !in propias &&
            (lexicos[idioma]?.rango(mejor.palabra) ?: -1).let { it !in 0..RANGO_MAXIMO_SEGURO && !(it in 0..40_000 && soloDeEsteIdioma(mejor.palabra, lexicos, idioma)) }
        val segura = mejor.costo <= topeCosto && (!delOtroIdioma || rango in 0..RANGO_MAXIMO_OTRO_IDIOMA) &&
            (segundo == null || mejor.puntaje - segundo.puntaje >= MARGEN_SEGURO) &&
            (rango in 0..RANGO_MAXIMO_SEGURO || ((lexicos[idioma]?.rango(mejor.palabra) ?: -1) in 0..40_000 && soloDeEsteIdioma(mejor.palabra, lexicos, idioma)) || rango < 0 && mejor.puntaje > Double.NEGATIVE_INFINITY && mejor.motivo != Motivo.SEPARAR)
        return ordenados to segura
    }

    /** Las propias sin tildes, calculadas una vez por lista (no en cada tecla). */
    @Volatile private var cachePropias: Pair<Set<String>, List<Pair<String, String>>>? = null

    private fun plegadasDe(propias: Set<String>): List<Pair<String, String>> {
        if (propias.isEmpty()) return emptyList()
        cachePropias?.let { (lista, plegadas) -> if (lista === propias) return plegadas }
        val plegadas = propias.filter { p -> soloLetras.matches(p) && p.length in 2..24 && !(p.drop(1).any(Char::isUpperCase) && p.any(Char::isLowerCase)) }
            .map { it to LexicoCorrector.plegar(it) }
        cachePropias = propias to plegadas
        return plegadas
    }

    /**
     * REVISIÓN 2: ¿puede ser un verbo válido que falta en la lista? Termina en -o y la raíz con -ó, -a, -as o -ar
     * existe («elimino»: «eliminó», «elimina»; «opero»: «opera», «operar»).
     */
    private fun verboPosible(plegada: String, lexicos: Map<String, LexicoCorrector>): Boolean {
        if (plegada.length < 4 || !plegada.endsWith('o')) return false
        val raiz = plegada.dropLast(1)
        return listOf("a", "as", "ar").any { fin -> lexicos.values.any { it.rangoPlegado(raiz + fin) >= 0 } }
    }

    /** 0.2.12: la palabra está en el diccionario del idioma de las teclas y no en el otro (no es un préstamo dudoso). */
    private fun soloDeEsteIdioma(forma: String, lexicos: Map<String, LexicoCorrector>, idioma: String): Boolean =
        lexicos.none { (c, l) -> c != idioma && l.rango(forma) >= 0 }

    private fun rangoDe(forma: String, lexicos: Map<String, LexicoCorrector>): Int =
        lexicos.values.map { it.rango(forma) }.filter { it >= 0 }.minOrNull() ?: -1

    private fun mejorForma(l: LexicoCorrector, clave: String): String {
        var mejor = -1
        l.porClave(clave) { i -> if (mejor < 0 || i < mejor) mejor = i }
        return if (mejor >= 0) l.forma(mejor) else clave
    }

    private fun motivoDe(a: String, b: String): Motivo =
        if (a.length == b.length && Distancia.esCruce(a, b)) Motivo.LETRAS_CRUZADAS else Motivo.ERROR

    /** La mayúscula del usuario: «Kasa» → «Casa». Las formas con mayúscula propia (nombres) se respetan. */
    internal fun capitalizar(valor: String, muestra: String): String = when {
        valor.any(Char::isUpperCase) -> valor
        muestra.first().isUpperCase() -> valor.replaceFirstChar { it.titlecase(Locale.ROOT) }
        else -> valor
    }
}

/** Distancias entre palabras sin tildes (ya plegadas). */
internal object Distancia {
    private val filas = ThreadLocal.withInitial { Array(3) { IntArray(64) } }

    /** Distancia de Damerau (letras cruzadas contiguas) sin pasar de [tope]: devuelve tope + 1 si se pasa. */
    fun osa(a: String, b: String, tope: Int): Int {
        val la = a.length
        val lb = b.length
        if (kotlin.math.abs(la - lb) > tope) return tope + 1
        if (lb >= 63) return tope + 1
        // Tres filas reutilizadas (sin crear arreglos en cada comparación).
        val buf = filas.get()
        var previa2 = buf[0]
        var previa = buf[1]
        var fila = buf[2]
        for (j in 0..lb) previa[j] = j
        for (i in 1..la) {
            fila[0] = i
            var minimo = fila[0]
            for (j in 1..lb) {
                val c = if (a[i - 1] == b[j - 1]) 0 else 1
                var v = minOf(previa[j] + 1, fila[j - 1] + 1, previa[j - 1] + c)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = minOf(v, previa2[j - 2] + 1)
                fila[j] = v
                if (v < minimo) minimo = v
            }
            if (minimo > tope) return tope + 1
            val t = previa2; previa2 = previa; previa = fila; fila = t
        }
        return minOf(previa[lb], tope + 1)
    }

    fun esCruce(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var i = 0
        while (i < a.length && a[i] == b[i]) i++
        return i + 1 < a.length && a[i] == b[i + 1] && a[i + 1] == b[i] && a.substring(i + 2) == b.substring(i + 2)
    }

    /**
     * Costo ponderado del arreglo (igual que [osa], pero cada error pesa según qué tan probable es):
     * letra cambiada por su sonido (b/v, c/k/s/z, g/j, y/i) 0,5; por la tecla de al lado 0,6;
     * letras cruzadas 0,7; letra doble de más o de menos 0,5; «h» de más o de menos 0,6; lo demás 1.
     */
    fun costo(a: String, b: String): Double {
        val la = a.length
        val lb = b.length
        val d = Array(la + 1) { DoubleArray(lb + 1) }
        for (i in 1..la) d[i][0] = d[i - 1][0] + quitar(a, i - 1)
        for (j in 1..lb) d[0][j] = d[0][j - 1] + quitar(b, j - 1)
        for (i in 1..la) for (j in 1..lb) {
            val x = a[i - 1]
            val y = b[j - 1]
            var v = minOf(d[i - 1][j] + quitar(a, i - 1), d[i][j - 1] + quitar(b, j - 1), d[i - 1][j - 1] + cambiar(x, y))
            if (i > 1 && j > 1 && x == b[j - 2] && a[i - 2] == y) v = minOf(v, d[i - 2][j - 2] + 0.7)
            d[i][j] = v
        }
        return d[la][lb]
    }

    /** Quitar (o poner) la letra en [i] de [s]. */
    private fun quitar(s: String, i: Int): Double {
        val c = s[i]
        if (s.getOrNull(i - 1) == c || s.getOrNull(i + 1) == c) return 0.5
        if (c == 'h') return 0.6
        return 1.0
    }

    private fun cambiar(x: Char, y: Char): Double = when {
        x == y -> 0.0
        fonetica(x, y) -> 0.5
        vecinas(x, y) -> 0.6
        else -> 1.0
    }

    private val SONIDOS = listOf("bv", "ck", "cs", "cz", "sz", "kq", "cq", "gj", "yi", "ll")
    private fun fonetica(x: Char, y: Char): Boolean = SONIDOS.any { (it[0] == x && it[1] == y) || (it[0] == y && it[1] == x) }

    /** Teclas vecinas en QWERTY (la ñ ya llega como n). */
    private val FILAS = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
    private val VECINAS: Map<Char, Set<Char>> = buildMap {
        for ((r, fila) in FILAS.withIndex()) for ((i, c) in fila.withIndex()) {
            val s = HashSet<Char>()
            fila.getOrNull(i - 1)?.let(s::add)
            fila.getOrNull(i + 1)?.let(s::add)
            FILAS.getOrNull(r + 1)?.let { abajo -> abajo.getOrNull(i - 1)?.let(s::add); abajo.getOrNull(i)?.let(s::add) }
            FILAS.getOrNull(r - 1)?.let { arriba -> arriba.getOrNull(i)?.let(s::add); arriba.getOrNull(i + 1)?.let(s::add) }
            put(c, s)
        }
    }
    fun vecinas(x: Char, y: Char): Boolean = VECINAS[x]?.contains(y) == true
}

/** Lo que hay que cambiar para deshacer: borrar [borrar] caracteres antes del cursor y escribir [escribir]. */
internal data class Deshacer(val borrar: Int, val escribir: String)

/**
 * Estado de la sesión del corrector (solo en memoria; se borra al cambiar de campo): la última
 * autocorrección, que se deshace con retroceso justo después, y las palabras que no se vuelven a corregir.
 */
internal class SesionCorrector {
    private data class Pendiente(val original: String, val corregida: String, val separador: String, val cursor: Int)

    private var pendiente: Pendiente? = null
    private val bloqueadas = HashSet<String>()

    val hayPendiente: Boolean get() = pendiente != null

    fun corregida(original: String, corregida: String, separador: String, cursor: Int) {
        pendiente = Pendiente(original, corregida, separador, cursor)
    }

    /** Vale una sola vez y solo si el cursor y el texto siguen tal como quedaron tras corregir. */
    fun deshacer(cursor: Int, antes: CharSequence): Deshacer? {
        val p = pendiente ?: return null
        pendiente = null
        if (cursor != p.cursor || !antes.endsWith(p.corregida + p.separador)) return null
        noCorregir(p.original)
        return Deshacer(p.corregida.length + p.separador.length, p.original)
    }

    fun olvidarPendiente() {
        pendiente = null
    }

    fun noCorregir(palabra: String) {
        if (bloqueadas.size < MAXIMO) bloqueadas += LexicoCorrector.plegar(palabra)
    }

    fun bloqueada(palabra: String): Boolean = LexicoCorrector.plegar(palabra) in bloqueadas

    fun reiniciar() {
        pendiente = null
        bloqueadas.clear()
    }

    private companion object {
        const val MAXIMO = 500
    }
}
