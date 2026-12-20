package com.titanskeyboard.keyboard

import java.util.Locale

/**
 * v0.2.7 · Autocompletar de verdad: junta, en este orden, la corrección guardada por el usuario, lo que su
 * motor «mi manera de escribir» aprendió (lo más escrito primero), su memoria personal y el diccionario
 * grande (de la palabra más común a la menos). Nunca más de [MAXIMO] sugerencias y sin repetir.
 */
internal object Prediccion {
    const val MAXIMO = 3

    fun completar(
        prefijo: String,
        correccion: String?,
        aprendidas: List<String>,
        personales: List<String>,
        diccionario: List<String>,
    ): List<String> {
        val salida = mutableListOf<String>()
        fun ofrecer(valor: String, ajustar: Boolean) {
            if (salida.size >= MAXIMO || valor.isEmpty() || valor == prefijo) return
            val final = if (ajustar) capitalizarComo(valor, prefijo) else valor
            if (final == prefijo || salida.any { it.equals(final, ignoreCase = true) }) return
            salida += final
        }
        correccion?.let { ofrecer(it, false) }
        aprendidas.forEach { ofrecer(it, it.none(Char::isUpperCase)) }
        personales.forEach { ofrecer(it, false) }
        diccionario.forEach { ofrecer(it, it.none(Char::isUpperCase)) }
        return salida
    }

    /**
     * v1.0.3 · Junta la lista de siempre con lo que propone el corrector (sin Internet ni IA):
     * - Sin propuesta, la lista queda igual que antes.
     * - Con una corrección guardada por el usuario (va primero), la propuesta va segunda.
     * - Palabra mal escrita: la propuesta va primera si el corrector está seguro o si ninguna opción
     *   completa lo tecleado; si hay completados por prefijo, va segunda (mientras se escribe, completar gana).
     * - Palabra que existe: solo entra si es segura (falta de tilde muy clara, «porfavor») o si queda sitio.
     */
    fun conCorreccion(lista: List<String>, resultado: ResultadoCorreccion?, prefijo: String, guardada: Boolean): List<String> {
        val propuesta = resultado?.mejor?.palabra ?: return lista
        if (propuesta.equals(prefijo, ignoreCase = true)) return lista
        val sin = lista.filterNot { it.equals(propuesta, ignoreCase = true) }
        val buscar = LexicoCorrector.plegar(prefijo)
        val completa = sin.any { LexicoCorrector.plegar(it).startsWith(buscar) }
        val posicion = when {
            guardada -> 1
            resultado.segura -> 0
            !resultado.palabraValida -> if (completa) 1 else 0
            sin.size < MAXIMO -> sin.size
            else -> return lista
        }
        val salida = sin.toMutableList()
        salida.add(minOf(posicion, salida.size), propuesta)
        return salida.take(MAXIMO)
    }

    /** La palabra que sigue: primero los pares del usuario, después los comunes del idioma. */
    fun siguientes(aprendidas: List<String>, comunes: List<String>, mayuscula: Boolean = false): List<String> {
        val salida = mutableListOf<String>()
        for (valor in aprendidas + comunes) {
            val final = if (mayuscula && valor.none(Char::isUpperCase)) valor.replaceFirstChar { it.titlecase(Locale.ROOT) } else valor
            if (salida.none { it.equals(final, ignoreCase = true) }) salida += final
            if (salida.size == MAXIMO) break
        }
        return salida
    }

    internal fun capitalizarComo(valor: String, muestra: String): String = when {
        muestra.isEmpty() -> valor
        muestra.length > 1 && muestra.all(Char::isUpperCase) -> valor.uppercase(Locale.ROOT)
        muestra.first().isUpperCase() -> valor.replaceFirstChar { it.titlecase(Locale.ROOT) }
        else -> valor
    }
}

/**
 * El diccionario grande de un idioma: una palabra por línea, de la más común a la menos (ver
 * `assets/diccionario/` y THIRD_PARTY_LICENSES.md). Se busca por prefijo sin
 * importar las tildes («cancion» encuentra «canción»), recorriendo en orden de frecuencia.
 */
internal class LexicoGrande private constructor(private val formas: Array<String>, private val claves: Array<String>) {
    val tamano: Int get() = formas.size

    /**
     * 1.3.0 · Las claves con la ñ vuelta n («mañana» → «manana»). Así «manan» encuentra «mañana» y «ano»
     * encuentra «año» aunque no se haya escrito la ñ. Si la palabra no lleva ñ, es la misma cadena (no gasta memoria).
     */
    private val sueltas: Array<String> = Array(claves.size) { ManeraDeEscribir.sinEnie(claves[it]) }

    /**
     * v0.2.7 (corrección de rendimiento): índice de las claves en orden alfabético. Las palabras con un
     * mismo comienzo quedan juntas, así se encuentran con una búsqueda binaria en vez de recorrer las
     * 40.000. El número de cada palabra es su rango de frecuencia (0 = la más común), así que el
     * resultado es el mismo que recorrer en orden de frecuencia. 1.3.0: se ordena por la clave sin ñ.
     */
    private val orden: IntArray = (0 until sueltas.size).sortedWith { a, b -> sueltas[a].compareTo(sueltas[b]) }.toIntArray()

    fun completar(prefijo: String, maximo: Int = Prediccion.MAXIMO): List<String> {
        if (prefijo.isEmpty() || prefijo.length > 32 || !prefijo.all(Char::isLetter) || maximo <= 0) return emptyList()
        val buscar = ManeraDeEscribir.plegar(prefijo)
        // 1.3.0: sin ñ escrita, la n también vale por ñ; con ñ escrita, solo las palabras con ñ en ese sitio.
        val buscarSuelta = ManeraDeEscribir.sinEnie(buscar)
        val conEnie = buscar != buscarSuelta
        // Las «maximo» de menor rango (más comunes) entre las que empiezan con «buscar».
        val mejores = IntArray(maximo)
        var cuantas = 0
        var k = primeroDesde(buscarSuelta)
        while (k < orden.size) {
            val i = orden[k++]
            if (!sueltas[i].startsWith(buscarSuelta)) break
            if (conEnie && !claves[i].startsWith(buscar)) continue
            if (formas[i].equals(prefijo, ignoreCase = true)) continue
            if (cuantas < maximo) {
                mejores[cuantas++] = i
            } else if (i < mejores[maximo - 1]) {
                mejores[maximo - 1] = i
            } else continue
            // Mantiene «mejores» ordenado de menor a mayor rango (son 3 como mucho).
            var j = cuantas - 1
            while (j > 0 && mejores[j] < mejores[j - 1]) {
                val t = mejores[j]; mejores[j] = mejores[j - 1]; mejores[j - 1] = t
                j--
            }
        }
        return List(cuantas) { formas[mejores[it]] }
    }

    /** Primera posición de [orden] cuya clave (sin ñ) es mayor o igual que [buscar]. */
    private fun primeroDesde(buscar: String): Int {
        var bajo = 0
        var alto = orden.size
        while (bajo < alto) {
            val medio = (bajo + alto) ushr 1
            if (sueltas[orden[medio]] < buscar) bajo = medio + 1 else alto = medio
        }
        return bajo
    }

    /** La palabra exacta (sin importar tildes ni mayúsculas; la ñ sí cuenta: «ano» no es «año»). */
    fun contiene(palabra: String): Boolean {
        val c = ManeraDeEscribir.plegar(palabra)
        val suelta = ManeraDeEscribir.sinEnie(c)
        var k = primeroDesde(suelta)
        while (k < orden.size && sueltas[orden[k]] == suelta) {
            if (claves[orden[k]] == c) return true
            k++
        }
        return false
    }

    companion object {
        const val MAXIMO_PALABRAS = 60_000
        private val valida = Regex("""^\p{L}{1,24}$""")

        /** Solo acepta líneas de letras; lo demás se ignora. */
        fun desdeTexto(texto: String): LexicoGrande {
            val formas = ArrayList<String>()
            for (linea in texto.lineSequence()) {
                val p = linea.trim()
                if (valida.matches(p)) formas += p
                if (formas.size >= MAXIMO_PALABRAS) break
            }
            return LexicoGrande(formas.toTypedArray(), Array(formas.size) { ManeraDeEscribir.plegar(formas[it]) })
        }
    }
}

/**
 * Palabras que suelen seguir a otras, escritas a mano para este teclado (lista propia, sin licencia de
 * terceros). Sirven mientras el motor del usuario todavía no aprendió sus propios pares.
 */
internal object SiguientesBase {
    private val es: Map<String, List<String>> = leer(
        """
        buenos días tardes noches
        buenas tardes noches días
        muchas gracias felicidades
        muchísimas gracias
        mil gracias
        por favor eso qué
        de nada acuerdo verdad
        estoy bien de en
        está bien en listo
        todo bien está lo
        cómo estás está te
        qué tal hora pasó
        hasta mañana luego pronto
        nos vemos hablamos
        te llamo aviso escribo
        le llamo aviso escribo
        un momento abrazo saludo
        una pregunta duda cita
        me avisas puedes dices
        lo siento que tengo
        con gusto mucho todo
        claro que sí
        tengo que una un
        voy a para en
        vamos a bien
        quiero saber que hablar
        puedes enviarme confirmar llamarme
        puede enviarme confirmar llamarme
        feliz cumpleaños día año
        para que el la
        si quieres puedes no
        no sé hay te
        ya voy llegué estoy
        en camino la el
        al rato día final
        mañana te en por
        hoy no en es
        gracias por a
        perfecto gracias
        un saludo abrazo
        saludos cordiales
        quedo atento atenta pendiente
        estamos en hablando pendientes
        """,
    )
    private val en: Map<String, List<String>> = leer(
        """
        thank you
        thanks for so a
        good morning night luck
        how are about is
        are you we there
        I am will have
        see you
        talk to soon later
        let me you us
        have a a nice
        on my the it
        on the my way
        in the a
        looking forward
        please let send call
        just wanted a checking
        no problem worries
        of course the
        what time is do
        sounds good great
        happy birthday new
        at the home work
        will be do send
        can you I we
        do you not
        I will
        """,
    )

    /**
     * 1.3.0 · Se busca sin tildes y sin mayúsculas: «como», «Como» y «cómo» dan lo mismo («que» y «qué»,
     * «esta» y «está» también). Mucha gente escribe rápido sin tildes y antes no salía nada.
     */
    fun para(anterior: String, idioma: Idioma): List<String> {
        val mapa = if (idioma == Idioma.EN) en else es
        return mapa[ManeraDeEscribir.plegar(anterior)].orEmpty()
    }

    private fun leer(texto: String): Map<String, List<String>> = texto.trim().lines().mapNotNull { linea ->
        val partes = linea.trim().split(Regex("""\s+"""))
        if (partes.size < 2) null else ManeraDeEscribir.plegar(partes[0]) to partes.drop(1).take(Prediccion.MAXIMO)
    }.toMap()
}
