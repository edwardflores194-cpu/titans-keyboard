package com.titanskeyboard.keyboard

import java.text.Normalizer
import java.util.Locale

/**
 * v1.0.3 · «Mejorar el corrector con IA» (opcional; sin Internet, sin clave o apagado, todo sigue con el motor local).
 *
 * El corrector de palabras funciona SIN Internet y SIN IA: el motor local propone los candidatos para una palabra
 * mal escrita y la barra de sugerencias los muestra enseguida. La autocorrección al dar espacio NUNCA espera a la
 * IA ni usa su respuesta: solo usa al motor local. Cuando hay «Usar Internet», una clave (o ChatGPT) y este ajuste
 * encendido, la IA solo puede ELEGIR o REORDENAR esos mismos candidatos mirando la oración en curso, y la barra se
 * actualiza si la respuesta llega a tiempo. Si ningún candidato sirve, puede proponer UNA palabra, que tiene que
 * parecerse a lo tecleado (distancia de edición de [ReglasCorrectorIA.DISTANCIA_MAXIMA] como mucho).
 *
 * Lo que sale es lo mínimo: la oración en curso (máximo [ReglasCorrectorIA.MAXIMO_FRASE] caracteres), la palabra y
 * los candidatos. Nunca el audio, nunca nada en contraseñas, campos sensibles, modo privado, teléfono bloqueado ni
 * si parece una clave o un dato privado (las mismas reglas de «Corregir el dictado con IA»).
 */
object ReglasCorrectorIA {
    /** Lo más largo de la oración en curso que puede salir. */
    const val MAXIMO_FRASE = 200

    /** Cuántos candidatos del motor local se mandan como opciones. */
    const val MAXIMO_CANDIDATOS = 5

    /** Pausa tras la última tecla antes de preguntar (para no pedir en cada letra). */
    const val PAUSA_TECLAS_MS = 350L

    /** Tiempo máximo esperando a la IA; después se corta y la barra se queda como la dejó el motor local. */
    const val ESPERA_MS = 2_000L

    /** Una palabra propuesta por la IA fuera de los candidatos solo vale si difiere en 2 cambios o menos. */
    const val DISTANCIA_MAXIMA = 2

    /** Largo de la palabra tecleada que se consulta (en caracteres). */
    const val LARGO_MINIMO = 2
    const val LARGO_MAXIMO = 30

    /** Tope de pedidos por minuto (para no gastar la cuota del proveedor escribiendo rápido). */
    const val PEDIDOS_POR_MINUTO = 20

    /** Tope del texto completo del pedido (oración + palabra + opciones + rótulos); la app lo vuelve a mirar. */
    const val MAXIMO_PEDIDO = 600

    enum class Decision {
        /** Sale a la IA. */
        ENVIAR,

        /** Apagado, sin Internet ni claves, campo no permitido o no es una palabra: no se dice nada. */
        NO,

        /** Parece una clave o un dato privado: no sale nada. */
        PRIVADO,
    }

    /**
     * [permitida]: el teclado muestra sugerencias en este campo (no es contraseña ni campo sensible, no hay modo
     * privado, el teléfono no está bloqueado y no se está dictando ni revisando).
     */
    fun decidir(palabra: String, frase: String, permitida: Boolean, ayuda: AyudaNube?): Decision = when {
        !permitida || ayuda == null -> Decision.NO
        !esPalabra(palabra) -> Decision.NO
        !ayuda.corregirPalabras() || !ayuda.encendida() -> Decision.NO
        CorreccionDictado.pareceDatoPrivado(frase) || CorreccionDictado.pareceDatoPrivado(palabra) -> Decision.PRIVADO
        else -> Decision.ENVIAR
    }

    private val unaPalabra = Regex("""[\p{L}\p{M}]+(?:['’\-][\p{L}\p{M}]+)*""")

    /** Solo letras (con apóstrofo o guion por dentro), sin cifras ni signos, de 2 a 30 caracteres. */
    fun esPalabra(texto: String): Boolean =
        texto.length in LARGO_MINIMO..LARGO_MAXIMO && unaPalabra.matches(texto)

    private const val FINALES = ".!?…\n"

    /**
     * La oración en curso: lo que hay antes del cursor desde el último punto, signo de cierre o salto de línea (o
     * desde «¿» o «¡» si abren la oración), con [limite] caracteres como mucho y sin cortar una palabra por la
     * mitad. Nada de oraciones anteriores ni de lo que hay después del cursor.
     */
    fun fraseActual(antesDelCursor: String, limite: Int = MAXIMO_FRASE): String {
        val texto = antesDelCursor.trimEnd()
        var inicio = texto.indexOfLast { it in FINALES } + 1
        val abre = texto.indexOfLast { it == '¿' || it == '¡' }
        if (abre >= inicio) inicio = abre
        var frase = texto.substring(inicio).trim()
        if (frase.length > limite) {
            frase = frase.substring(frase.length - limite)
            val espacio = frase.indexOfFirst { it.isWhitespace() }
            // Si el recorte cayó a mitad de palabra, se quita ese pedazo.
            if (espacio in 0 until frase.length - 1) frase = frase.substring(espacio + 1)
            frase = frase.trim()
        }
        return frase
    }

    /** El texto que recibe la IA (la app le pone las instrucciones aparte, en Instrucciones). */
    fun texto(frase: String, palabra: String, candidatos: List<String>): String = buildString {
        append("Frase: ").append(frase).append('\n')
        append("Palabra escrita: ").append(palabra).append('\n')
        append("Opciones: ").append(if (candidatos.isEmpty()) "(ninguna)" else candidatos.joinToString(" | "))
    }

    private val sinRespuesta = setOf("ninguna", "ninguno", "none", "nada", "no")
    private val vinieta = Regex("""^\s*(?:\d+[.)]|[-*•])\s*""")
    private const val BORDES = "\"'“”«»`.,;:!?¡¿()[]{} "

    /**
     * Lee la respuesta. Devuelve la lista nueva para la barra (los candidatos que la IA eligió primero, en su orden,
     * y luego los demás en el orden del motor local), o null si hay que dejar la barra como está: sin respuesta,
     * «ninguna», la misma palabra tecleada (ya estaba bien), una palabra fuera de los candidatos que no se parece a
     * lo tecleado, o el mismo orden de antes.
     */
    fun interpretar(respuesta: String?, palabra: String, candidatos: List<String>): List<String>? {
        val limpio = CorreccionDictado.limpiar(respuesta, "") ?: return null
        val piezas = limpio.split('|', '\n', ',', ';')
            .map { it.replace(vinieta, "").trim { c -> c in BORDES } }
            .filter { it.isNotEmpty() }
        if (piezas.isEmpty() || piezas.size == 1 && minusculas(piezas[0]) in sinRespuesta) return null
        val elegidas = piezas.mapNotNull { buscar(it, candidatos) }.distinct()
        if (elegidas.isNotEmpty()) {
            val lista = elegidas + candidatos.filterNot { it in elegidas }
            return lista.takeIf { it != candidatos }
        }
        // Ningún candidato: solo se acepta UNA palabra propuesta, parecida a lo tecleado.
        if (piezas.size != 1) return null
        val propuesta = piezas[0]
        if (!esPalabra(propuesta)) return null
        val distancia = distancia(minusculas(propuesta), minusculas(palabra))
        if (distancia == 0 || distancia > DISTANCIA_MAXIMA) return null
        return listOf(conMayuscula(propuesta, palabra)) + candidatos
    }

    /** El candidato igual a [pieza] (sin mayúsculas); si no, el único igual sin acentos. */
    private fun buscar(pieza: String, candidatos: List<String>): String? {
        val baja = minusculas(pieza)
        candidatos.firstOrNull { minusculas(it) == baja }?.let { return it }
        val sinAcentos = sinMarcas(baja)
        return candidatos.filter { sinMarcas(minusculas(it)) == sinAcentos }.singleOrNull()
    }

    private fun minusculas(texto: String) = texto.lowercase(Locale.ROOT)

    private fun sinMarcas(texto: String) =
        Normalizer.normalize(texto, Normalizer.Form.NFD).replace(Regex("""\p{M}+"""), "")

    /** Si la persona empezó con mayúscula, la propuesta también. */
    private fun conMayuscula(propuesta: String, tecleada: String): String =
        if (tecleada.firstOrNull()?.isUpperCase() == true) propuesta.replaceFirstChar { it.titlecase(Locale.ROOT) }
        else propuesta

    /**
     * Distancia de edición (inserción, borrado, cambio y cambio de lugar de dos letras vecinas). Un acento cuenta
     * como un cambio: «cancion» → «canción» es 1.
     */
    fun distancia(a: String, b: String): Int {
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) {
            for (j in 1..b.length) {
                val costo = if (a[i - 1] == b[j - 1]) 0 else 1
                d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + costo)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + 1)
                }
            }
        }
        return d[a.length][b.length]
    }
}

/**
 * v1.0.3 · El pedido a la IA para una palabra mal escrita. Puro (se prueba sin teléfono ni red): un pedido a la vez
 * (uno nuevo corta el anterior), plazo de [ReglasCorrectorIA.ESPERA_MS], memoria corta de respuestas y tope de
 * pedidos por minuto. Una respuesta que llega tarde (otro turno, campo cambiado o ya no permitido) se ignora.
 *
 * PUNTO DE CONEXIÓN con la barra de sugerencias: después de mostrar los candidatos del motor local para la palabra
 * en curso, llamar a [mejorar] con la palabra, esos candidatos y el texto antes del cursor; en [mejorar]'s
 * `alMejorar` comprobar que la palabra en curso sigue siendo la misma y volver a dibujar la barra con la lista
 * nueva. Llamar a [cancelar] al dar espacio, cambiar de campo, abrir la Revisión o descartar las sugerencias.
 */
class CorrectorConIA(
    private val ayuda: () -> AyudaNube?,
    private val permitida: () -> Boolean,
    /** Programa [accion] dentro de [ms] milisegundos en el hilo principal; devuelve con qué cancelarlo. */
    private val programar: (ms: Long, accion: () -> Unit) -> CancelarNube,
    private val reloj: () -> Long = System::currentTimeMillis,
) {
    private var turno = 0L
    private var pedido: CancelarNube? = null
    private var plazo: CancelarNube? = null
    private val recientes = ArrayDeque<Long>()

    /** Respuestas recientes (null = la IA dejó la barra igual), para no volver a preguntar lo mismo. */
    private val memoria = object : LinkedHashMap<String, List<String>?>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<String>?>?) = size > 32
    }

    /** ¿Hay un pedido esperando respuesta? */
    val esperando: Boolean get() = pedido != null

    /**
     * Pide a la IA que mejore la lista de [candidatos] del motor local para [palabra], usando la oración en curso de
     * [antesDelCursor]. [alMejorar] se llama como mucho una vez, en el hilo principal, solo si la lista cambió (puede
     * ser enseguida si la respuesta estaba en la memoria). Devuelve verdadero si se pidió o se respondió de memoria.
     */
    fun mejorar(
        palabra: String,
        candidatos: List<String>,
        antesDelCursor: String,
        idioma: Idioma,
        alMejorar: (List<String>) -> Unit,
    ): Boolean {
        cancelar()
        val lista = candidatos.distinct().take(ReglasCorrectorIA.MAXIMO_CANDIDATOS)
        val frase = ReglasCorrectorIA.fraseActual(antesDelCursor)
        val nube = ayuda()
        if (ReglasCorrectorIA.decidir(palabra, frase, permitida(), nube) != ReglasCorrectorIA.Decision.ENVIAR) return false
        val texto = ReglasCorrectorIA.texto(frase, palabra, lista)
        if (texto.length > ReglasCorrectorIA.MAXIMO_PEDIDO) return false
        val clave = idioma.name + "\u0000" + texto
        if (memoria.containsKey(clave)) {
            memoria[clave]?.let(alMejorar)
            return true
        }
        val ahora = reloj()
        while (recientes.isNotEmpty() && ahora - recientes.first() >= 60_000L) recientes.removeFirst()
        if (recientes.size >= ReglasCorrectorIA.PEDIDOS_POR_MINUTO) return false
        recientes.addLast(ahora)
        val mio = turno
        var llego = false
        val cancelacion = checkNotNull(nube).pedir(
            PedidoNube(texto, idioma, traducir = false, corregirPalabra = true),
        ) { respuesta ->
            if (mio != turno) return@pedir
            llego = true
            pedido = null
            plazo?.cancelar()
            plazo = null
            if (!permitida()) return@pedir
            // Solo se recuerda lo que alguien respondió (un fallo de red se puede volver a intentar).
            if (respuesta.texto == null) return@pedir
            val mejor = ReglasCorrectorIA.interpretar(respuesta.texto, palabra, lista)
            memoria[clave] = mejor
            if (mejor != null) alMejorar(mejor)
        }
        // La respuesta pudo llegar ya (sin red, la app responde enseguida): entonces no queda nada pendiente.
        if (!llego && mio == turno) {
            pedido = cancelacion
            plazo = programar(ReglasCorrectorIA.ESPERA_MS) { if (mio == turno) cancelar() }
        }
        return true
    }

    /** Cambio de campo o modo privado: corta lo que haya y vacía la memoria de oraciones. */
    fun olvidar() {
        cancelar()
        memoria.clear()
        recientes.clear()
    }

    /** Corta el pedido en curso (y la conexión) y olvida su respuesta. */
    fun cancelar() {
        turno++
        val actual = pedido
        pedido = null
        plazo?.cancelar()
        plazo = null
        actual?.cancelar()
    }
}
