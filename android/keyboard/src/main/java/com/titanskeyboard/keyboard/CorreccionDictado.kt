package com.titanskeyboard.keyboard

import java.text.Normalizer
import java.util.Locale

/**
 * v0.2.10 · «Corregir el dictado con IA».
 *
 * Al terminar de dictar, el texto que llega a la Revisión puede ir a la IA (la misma cadena de proveedores
 * de «IA» y «Traducir») SOLO para arreglar palabras mal oídas, puntuación y mayúsculas. Todo lo que decide
 * si sale y si se acepta la respuesta vive aquí, sin teléfono, para poder probarlo.
 *
 * Nunca sale: el audio, un campo de contraseña o sensible, el modo privado, el teléfono bloqueado, un texto
 * de más de [ReglasNube.MAXIMO] caracteres ni algo que parezca una clave o un dato privado (tarjeta, cuenta,
 * Seguro Social, códigos). Sin «Usar Internet» o sin ninguna clave ni ChatGPT, tampoco, salvo que (1.4.0) la IA
 * del teléfono esté lista: entonces el texto va solo a AICore del propio teléfono, sin red.
 */
object CorreccionDictado {
    /** Más de este tanto de palabras cambiadas y la respuesta se descarta (se queda el texto del motor). */
    const val UMBRAL_CAMBIOS = 0.35

    /** Aun en un texto corto se aceptan hasta estos cambios («reponuevo» → «repositorio nuevo» son 2). */
    const val CAMBIOS_MINIMOS = 2

    /** El largo en letras de la respuesta no puede pasar de este rango respecto al original. */
    const val LARGO_MINIMO = 0.6
    const val LARGO_MAXIMO = 1.6

    /** Diferencia de letras que siempre se tolera (textos cortos: «reponuevo» → «repositorio nuevo»). */
    const val LETRAS_TOLERADAS = 12

    /**
     * Tiempo máximo esperando a la IA; después se queda el texto del motor. 1.4.0: 18 s (antes 15), para
     * que tras los 10 s del modelo propio le queden sus 8 s completos al primer proveedor de Internet. «Insertar» no espera.
     */
    const val ESPERA_MS = 18_000L

    /** Por qué no salió el texto (para decirlo corto en la Revisión, o callar). */
    enum class Decision {
        /** Sale a corregirse. */
        ENVIAR,
        /** El interruptor está apagado, no hay Internet ni claves, o la Revisión no lo permite: no se dice nada. */
        NO,
        /** Pasa de 4.000 caracteres: se dice. */
        LARGO,
        /** Parece una clave o un dato privado: se dice. */
        PRIVADO,
    }

    /**
     * [permitida]: la Revisión está abierta y `revisionPermitida()` (campo vigente, no es contraseña ni dato
     * sensible, no hay modo privado, el teléfono no está bloqueado y no se está dictando).
     */
    fun decidir(texto: String, permitida: Boolean, ayuda: AyudaNube?): Decision = when {
        !permitida || ayuda == null || texto.isBlank() -> Decision.NO
        // v0.2.10 (revisión): solo signos o emojis, nada que corregir.
        texto.none { it.isLetterOrDigit() } -> Decision.NO
        !ayuda.corregirDictado() || !ayuda.encendida() -> Decision.NO
        texto.length > ReglasNube.MAXIMO -> Decision.LARGO
        pareceDatoPrivado(texto) -> Decision.PRIVADO
        else -> Decision.ENVIAR
    }

    private val cifrasDichas = mapOf(
        "cero" to 1, "uno" to 1, "dos" to 1, "tres" to 1, "cuatro" to 1, "cinco" to 1, "seis" to 1, "siete" to 1,
        "ocho" to 1, "nueve" to 1, "oh" to 1,
        "zero" to 1, "one" to 1, "two" to 1, "three" to 1, "four" to 1, "five" to 1, "six" to 1, "seven" to 1,
        "eight" to 1, "nine" to 1,
    )

    /** Seis o más cifras seguidas, contando las dichas con palabras y los grupos separados por espacios o guiones. */
    internal const val CIFRAS_PRIVADAS = 6

    /**
     * v0.2.10 (revisión): lo de «Responder» (claves, tarjetas, Seguro Social, 6 cifras juntas…) y, además, lo que
     * el dictado suele escribir: cifras dichas con palabras («cuatro ocho dos nueve uno tres», «four eight two
     * nine one three», «oh») y grupos de cifras separados por espacios o guiones («482 913», «48-29-13»), también
     * mezclados. Una fecha («15 de marzo de 2024») o «tres cosas» no llegan a 6 seguidas.
     */
    fun pareceDatoPrivado(texto: String): Boolean {
        if (ReglasVozMejorada.pareceClave(texto) || DatosPrivados.contiene(texto)) return true
        return cifrasPrivadas(texto)
    }

    /** 1.5.0: solo la cuenta de cifras seguidas (dichas o escritas), también para «Hablar con la IA». */
    internal fun cifrasPrivadas(texto: String, minimo: Int = CIFRAS_PRIVADAS): Boolean {
        val normal = Normalizer.normalize(texto.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(Regex("""\p{M}+"""), "")
        var seguidas = 0
        var fin = 0
        for (m in Regex("""[\p{L}\p{N}]+""").findAll(normal)) {
            // Solo espacios o guiones entre una cifra y la otra; una coma o un punto corta («17, 2026»).
            if (normal.substring(fin, m.range.first).any { !it.isWhitespace() && it != '-' }) seguidas = 0
            fin = m.range.last + 1
            val palabra = m.value
            val cuantas = if (palabra.all { it.isDigit() }) palabra.length else cifrasDichas[palabra] ?: 0
            seguidas = if (cuantas == 0) 0 else seguidas + cuantas
            if (seguidas >= minimo) return true
        }
        return false
    }

    fun puedeSalir(texto: String, permitida: Boolean, ayuda: AyudaNube?): Boolean =
        decidir(texto, permitida, ayuda) == Decision.ENVIAR

    /** Palabras para comparar: sin mayúsculas, sin acentos y sin signos (esos cambios sí se esperan). */
    internal fun palabras(texto: String): List<String> {
        val sinAcentos = Normalizer.normalize(texto.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("""\p{M}+"""), "")
        return sinAcentos.split(Regex("""[^\p{L}\p{N}]+""")).filter { it.isNotEmpty() }
    }

    /** Cuántas palabras hay que cambiar, quitar o poner para pasar de [a] a [b] (distancia por palabras). */
    internal fun cambios(a: List<String>, b: List<String>): Int {
        var previa = IntArray(b.size + 1) { it }
        var actual = IntArray(b.size + 1)
        for (i in 1..a.size) {
            actual[0] = i
            for (j in 1..b.size) {
                val costo = if (a[i - 1] == b[j - 1]) 0 else 1
                actual[j] = minOf(previa[j] + 1, actual[j - 1] + 1, previa[j - 1] + costo)
            }
            val cambio = previa
            previa = actual
            actual = cambio
        }
        return previa[b.size]
    }

    /**
     * ¿Se acepta la corrección? Se descarta si cambió más del 35 % de las palabras (con un mínimo de 2
     * cambios permitidos), si el largo cambió mucho (más de 12 letras y fuera de 0,6 a 1,6 veces), o si vino vacía. Puntuación, mayúsculas y acentos no
     * cuentan como cambios.
     */
    fun aceptable(original: String, corregido: String?): Boolean {
        if (corregido.isNullOrBlank()) return false
        val antes = palabras(original)
        val despues = palabras(corregido)
        if (antes.isEmpty() || despues.isEmpty()) return false
        // v0.2.10 (revisión): agregar o quitar una negación cambia el sentido.
        if (negaciones(original) != negaciones(corregido)) return false
        // En 1 o 2 palabras, a lo sumo 1 palabra nueva.
        if (antes.size <= 2 && nuevas(antes, despues) > 1) return false
        val letrasAntes = antes.sumOf { it.length }.toDouble()
        val letrasDespues = despues.sumOf { it.length }.toDouble()
        val proporcion = letrasDespues / letrasAntes
        // En un texto corto unas pocas letras cambian mucho la proporción: ahí se tolera una diferencia chica.
        val diferencia = kotlin.math.abs(letrasDespues - letrasAntes)
        if ((proporcion < LARGO_MINIMO || proporcion > LARGO_MAXIMO) && diferencia > LETRAS_TOLERADAS) return false
        val permitidos = maxOf(CAMBIOS_MINIMOS.toDouble(), UMBRAL_CAMBIOS * antes.size)
        return cambios(antes, despues) <= permitidos
    }

    private val listaNegaciones = setOf(
        "no", "nunca", "jamas", "ni", "tampoco", "nada", "nadie", "ningun", "ninguno", "ninguna",
        "not", "never", "nor", "neither", "none", "nobody", "nothing", "cannot", "dont", "doesnt", "didnt", "cant",
        "wont", "isnt", "arent", "wasnt", "werent", "shouldnt", "wouldnt", "couldnt", "havent", "hasnt", "hadnt",
        "aint", "mustnt", "neednt",
    )

    /** Cuántas veces sale cada negación (sin acentos ni apóstrofos: «don't» → «dont»). */
    internal fun negaciones(texto: String): Map<String, Int> =
        palabras(texto.replace("'", "").replace("’", "")).filter { it in listaNegaciones }.groupingBy { it }.eachCount()

    /** Palabras de [despues] que no estaban en [antes] (contando repeticiones). */
    internal fun nuevas(antes: List<String>, despues: List<String>): Int {
        val quedan = antes.groupingBy { it }.eachCount().toMutableMap()
        var nuevas = 0
        for (p in despues) {
            val n = quedan[p] ?: 0
            if (n > 0) quedan[p] = n - 1 else nuevas++
        }
        return nuevas
    }

    /** v0.2.10 (revisión): tiempo en que «Insertar» espera tras cambiar el texto la IA, para que se vea el cambio. */
    const val PAUSA_INSERTAR_MS = 600L

    fun insertarPermitido(ahora: Long, cambioDeIA: Long?): Boolean =
        cambioDeIA == null || ahora - cambioDeIA >= PAUSA_INSERTAR_MS

    /** Qué hacer con la respuesta de la IA. */
    sealed class Resultado {
        /** Nadie respondió (o la respuesta vino vacía tras limpiarla). */
        object Fallo : Resultado()
        object Demasiado : Resultado()
        object SinCambios : Resultado()
        data class Corregido(val texto: String) : Resultado()
    }

    fun resultado(original: String, respuesta: String?): Resultado {
        val limpio = limpiar(respuesta, original) ?: return Resultado.Fallo
        return when {
            !aceptable(original, limpio) -> Resultado.Demasiado
            limpio == original -> Resultado.SinCambios
            else -> Resultado.Corregido(limpio)
        }
    }

    private val encabezado = Regex(
        """^\s*(texto corregido|texto final|corrected text|corrected version|aqu[ií] (est[aá]|tienes)[^:\n]{0,60}|here('s| is| are)[^:\n]{0,60}|claro[^:\n]{0,60}|sure[^:\n]{0,60}|ok(ay)?[^:\n]{0,40})\s*:\s*""",
        RegexOption.IGNORE_CASE,
    )
    private val cerco = Regex("""^\s*```[\w-]*\s*$""")

    /**
     * Limpia lo que algunos modelos agregan alrededor: comillas, cercos de código (```) y encabezados como
     * «Texto corregido:», «Corrected text:», «Aquí está…:», «Here is…:» o «Claro,…:». Un encabezado solo se
     * quita si el texto dictado no empezaba igual ([original]).
     */
    fun limpiar(respuesta: String?, original: String = ""): String? {
        var texto = respuesta?.trim() ?: return null
        texto = texto.lines().filterNot { cerco.matches(it) }.joinToString("\n").trim()
        val coincide = encabezado.find(texto)
        if (coincide != null) {
            val dictadoIgual = palabras(original).take(palabras(coincide.value).size) == palabras(coincide.value)
            if (!dictadoIgual) texto = texto.substring(coincide.range.last + 1).trim()
        }
        val comillas = listOf("\"" to "\"", "“" to "”", "«" to "»", "'" to "'")
        for ((abre, cierra) in comillas) {
            if (texto.length >= 2 && texto.startsWith(abre) && texto.endsWith(cierra)) {
                texto = texto.substring(abre.length, texto.length - cierra.length).trim()
            }
        }
        return texto.ifBlank { null }
    }
}

/**
 * v0.2.10 · El pedido de corrección en curso. Puro: cancelar invalida el turno y corta la conexión, y una
 * respuesta que llega tarde (otro turno, texto editado o Revisión cerrada) se ignora.
 */
internal class PedidoCorreccion {
    private var turno = 0L
    private var cancelar: CancelarNube? = null
    var pendiente = false
        private set

    /** Empieza un pedido nuevo (cancela el anterior) y devuelve su turno. */
    fun empezar(): Long {
        cortar()
        pendiente = true
        return turno
    }

    fun fijar(cancelacion: CancelarNube) {
        cancelar = cancelacion
    }

    /** ¿La respuesta del turno [mio] todavía vale? Solo una vez: después ya no está pendiente. */
    fun tomar(mio: Long): Boolean {
        if (mio != turno || !pendiente) return false
        pendiente = false
        cancelar = null
        return true
    }

    /** El tiempo máximo: si el turno [mio] sigue esperando, se corta y devuelve verdadero. */
    fun vencer(mio: Long): Boolean {
        if (mio != turno || !pendiente) return false
        cortar()
        return true
    }

    /** Insertar, Atrás, Teclado, editar, cerrar o el tiempo máximo: corta la conexión y olvida la respuesta. */
    fun cortar() {
        turno++
        pendiente = false
        val actual = cancelar
        cancelar = null
        actual?.cancelar()
    }
}
