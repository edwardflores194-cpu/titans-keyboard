package com.titanskeyboard.keyboard

import java.text.Normalizer
import java.util.Locale

/** 1.4.0 · Una corrección vista una vez ([veces] = 1), esperando a repetirse. [orden]: cuál es más nueva (sin reloj). */
internal data class CandidataCorreccion(
    val origen: String,
    val texto: String,
    val idioma: String,
    val veces: Int = 1,
    val orden: Long = 0,
) {
    fun valida(): Boolean = veces in 1..9 && orden >= 0 &&
        EntradaEscritura(ClaseEntrada.CORRECCION, idioma, texto, origen).valida()
}

/** 1.4.0 · Un par «lo que oyó el motor» → «lo que dejó la persona». */
internal data class ParCorreccion(val origen: String, val texto: String)

/**
 * 1.4.0 · «Aprender de mis correcciones del dictado». Todo puro y comprobable sin teléfono.
 *
 * Al insertar un texto dictado se alinean por palabras el texto del motor y el final. Solo cuentan los cambios
 * de 1 a 3 palabras por lado hechos solo de letras (sin cifras, correos ni enlaces); no cuentan los cambios de
 * solo puntuación, mayúsculas o acentos, ni las palabras puestas o quitadas sin reemplazo. Si el texto cambió
 * mucho (más del 35 % de las palabras) o algo parece una clave o un dato privado, no se aprende nada.
 * Una corrección se vuelve regla de la Memoria solo cuando se repite igual en otro mensaje.
 */
internal object AprendizajeDictado {
    /** Cuántas veces hay que ver la misma corrección para volverla regla. */
    const val VECES_PARA_REGLA = 2

    /** Tope de candidatas guardadas; al pasarlo salen las más viejas. */
    const val TOPE_CANDIDATAS = 200

    /** Palabras por lado de un cambio. */
    const val PALABRAS_MAXIMAS = 3

    /** Un texto con más palabras que esto no se mira (mucho trabajo para el hilo de la Memoria). */
    const val PALABRAS_TEXTO = 400

    private val palabraLimpia = Regex("""\p{L}+(?:['’\-]\p{L}+)*""")
    private val bordes = Regex("""^[^\p{L}\p{N}]+|[^\p{L}\p{N}]+$""")

    /** Una palabra del texto: [forma] como se escribió (sin signos alrededor) y [clave] para comparar. */
    private data class Pieza(val forma: String, val clave: String, val sirve: Boolean)

    private fun piezas(texto: String): List<Pieza> =
        texto.split(Regex("""\s+""")).mapNotNull { crudo ->
            val forma = crudo.replace(bordes, "")
            if (forma.isEmpty()) null else Pieza(forma, clave(forma), palabraLimpia.matches(forma))
        }

    /** Sin mayúsculas, sin acentos y sin signos internos: «Más» = «mas», «charge-off» = «chargeoff». */
    private fun clave(valor: String): String =
        Normalizer.normalize(valor.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("""\p{M}+"""), "")
            .replace(Regex("""[^\p{L}\p{N}]"""), "")

    /**
     * Los pares de corrección entre [original] y [final]. Vacío si no hay nada que aprender o si algo no se debe
     * mirar (dato privado, texto muy cambiado o muy largo).
     */
    fun pares(original: String, final: String): List<ParCorreccion> {
        if (original.isBlank() || final.isBlank() || original == final) return emptyList()
        if (CorreccionDictado.pareceDatoPrivado(original) || CorreccionDictado.pareceDatoPrivado(final)) return emptyList()
        val a = piezas(original)
        val b = piezas(final)
        if (a.isEmpty() || b.isEmpty() || a.size > PALABRAS_TEXTO || b.size > PALABRAS_TEXTO) return emptyList()
        // La misma medida que la corrección con IA: si cambió demasiado, es otro texto (no una corrección).
        val cambios = CorreccionDictado.cambios(a.map { it.clave }, b.map { it.clave })
        if (cambios > maxOf(CorreccionDictado.CAMBIOS_MINIMOS.toDouble(), CorreccionDictado.UMBRAL_CAMBIOS * a.size)) return emptyList()
        val resultado = ArrayList<ParCorreccion>()
        for ((de, a2) in tramos(a.map { it.clave }, b.map { it.clave })) {
            val antes = a.subList(de.first, de.last + 1)
            val despues = b.subList(a2.first, a2.last + 1)
            par(antes, despues)?.let { if (it !in resultado) resultado += it }
        }
        return resultado
    }

    private fun par(antes: List<Pieza>, despues: List<Pieza>): ParCorreccion? {
        if (antes.isEmpty() || despues.isEmpty()) return null
        if (antes.size > PALABRAS_MAXIMAS || despues.size > PALABRAS_MAXIMAS) return null
        if (antes.any { !it.sirve } || despues.any { !it.sirve }) return null
        // Solo mayúsculas, acentos o signos: no es una corrección de palabras.
        if (antes.joinToString("") { it.clave } == despues.joinToString("") { it.clave } &&
            antes.size == despues.size
        ) return null
        val origen = DiccionarioEscritura.normalizarOrigen(antes.joinToString(" ") { it.forma }).lowercase(Locale.ROOT)
        val texto = despues.joinToString(" ") { it.forma }
        if (ReglasVozMejorada.pareceClave(texto) || DatosPrivados.contiene(texto)) return null
        if (DiccionarioEscritura.riesgoOrigen(origen) != DiccionarioEscritura.RiesgoOrigen.NINGUNO) return null
        val prueba = EntradaEscritura(ClaseEntrada.CORRECCION, "ambos", texto, origen)
        if (!prueba.valida()) return null
        return ParCorreccion(origen, texto)
    }

    /**
     * Alineación sencilla por palabras (subsecuencia común más larga): los tramos que cambiaron, como pares de
     * rangos (en [a], en [b]). Un tramo con un lado vacío (solo se puso o se quitó) no se devuelve.
     */
    internal fun tramos(a: List<String>, b: List<String>): List<Pair<IntRange, IntRange>> {
        val largo = Array(a.size + 1) { IntArray(b.size + 1) }
        for (i in a.indices.reversed()) for (j in b.indices.reversed()) {
            largo[i][j] = if (a[i] == b[j]) largo[i + 1][j + 1] + 1 else maxOf(largo[i + 1][j], largo[i][j + 1])
        }
        val salida = ArrayList<Pair<IntRange, IntRange>>()
        var i = 0
        var j = 0
        var inicioA = 0
        var inicioB = 0
        fun cerrar() {
            if (i > inicioA && j > inicioB) salida += (inicioA until i) to (inicioB until j)
        }
        while (i < a.size && j < b.size) {
            if (a[i] == b[j]) {
                cerrar()
                i++; j++
                inicioA = i; inicioB = j
            } else if (largo[i + 1][j] >= largo[i][j + 1]) i++ else j++
        }
        i = a.size
        j = b.size
        cerrar()
        return salida
    }

    /**
     * Anota los [pares] de un mensaje. Una corrección ya vista se vuelve regla aprendida (CORRECCION) cuando llega a
     * [VECES_PARA_REGLA]; si la persona ya tiene una regla con ese origen, o la Memoria está llena, no se toca.
     */
    fun registrar(diccionario: DiccionarioEscritura, pares: List<ParCorreccion>, idioma: String): DiccionarioEscritura {
        if (pares.isEmpty()) return diccionario
        var entradas = diccionario.entradas
        val candidatas = diccionario.candidatas.toMutableList()
        var siguiente = (candidatas.maxOfOrNull { it.orden } ?: 0L) + 1
        for (par in pares) {
            val nueva = EntradaEscritura(ClaseEntrada.CORRECCION, idioma, par.texto, par.origen, aprendida = true)
            // Ya hay una regla (de la persona o aprendida) con ese origen: no se aprende otra encima.
            if (entradas.any { it.coincideCon(nueva) }) {
                candidatas.removeAll { it.origen.equals(par.origen, true) && it.idioma == idioma }
                continue
            }
            val indice = candidatas.indexOfFirst {
                it.origen.equals(par.origen, true) && it.texto == par.texto && it.idioma == idioma
            }
            val veces = if (indice >= 0) candidatas[indice].veces + 1 else 1
            if (indice >= 0) candidatas.removeAt(indice)
            if (veces >= VECES_PARA_REGLA && nueva.valida() && entradas.size < DiccionarioEscritura.LIMITE) {
                entradas = entradas + nueva
                candidatas.removeAll { it.origen.equals(par.origen, true) && it.idioma == idioma }
            } else if (veces < VECES_PARA_REGLA || entradas.size >= DiccionarioEscritura.LIMITE) {
                candidatas += CandidataCorreccion(par.origen, par.texto, idioma, veces.coerceAtMost(9), siguiente++)
            }
        }
        val recortadas = if (candidatas.size > TOPE_CANDIDATAS) candidatas.sortedBy { it.orden }.takeLast(TOPE_CANDIDATAS) else candidatas
        return diccionario.copy(entradas = entradas, candidatas = recortadas)
    }

    /**
     * Suma un uso a cada regla aprendida que hizo falta en este mensaje: el motor oyó su origen ([crudo]) y el
     * texto insertado ([final]) trae la forma correcta.
     */
    fun contarUsos(diccionario: DiccionarioEscritura, crudo: String, final: String, idioma: String): DiccionarioEscritura {
        if (crudo.isBlank() || diccionario.aprendidas.isEmpty()) return diccionario
        var cambio = false
        val nuevas = diccionario.entradas.map { entrada ->
            if (!entrada.aprendida || !entrada.aplica(idioma) || entrada.usos >= 9999) return@map entrada
            if (contiene(crudo, entrada.origen) && contiene(final, entrada.texto)) {
                cambio = true
                entrada.copy(usos = entrada.usos + 1)
            } else entrada
        }
        return if (cambio) diccionario.copy(entradas = nuevas) else diccionario
    }

    private fun contiene(texto: String, frase: String): Boolean {
        val patron = "(?<![\\p{L}\\p{N}])" + frase.trim().split(Regex("""\s+""")).joinToString("\\s+") { Regex.escape(it) } +
            "(?![\\p{L}\\p{N}])"
        return Regex(patron, RegexOption.IGNORE_CASE).containsMatchIn(texto)
    }
}
