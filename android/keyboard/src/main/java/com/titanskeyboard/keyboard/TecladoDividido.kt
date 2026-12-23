package com.titanskeyboard.keyboard

import android.content.SharedPreferences

/**
 * «Teclado dividido». Se escoge en Ajustes de la app:
 * - Automático (de fábrica): dividido solo con la pantalla ancha (plegable abierto, tableta).
 * - Siempre: dividido en cualquier pantalla.
 * - Nunca: el teclado de siempre.
 */
enum class ModoDividido {
    AUTOMATICO, SIEMPRE, NUNCA;

    fun guardar(preferencias: SharedPreferences) {
        preferencias.edit().putString(CLAVE, name).apply()
    }

    companion object {
        const val CLAVE = "teclado_dividido"
        fun de(valor: String?): ModoDividido = entries.firstOrNull { it.name == valor } ?: AUTOMATICO
        fun leer(preferencias: SharedPreferences): ModoDividido = de(preferencias.getString(CLAVE, null))
    }
}

/** Una pieza de una mitad: una letra o símbolo, o una de las teclas especiales, con su ancho relativo. */
internal sealed class PiezaDividida(open val peso: Float) {
    data class Letra(val texto: String) : PiezaDividida(1f)
    data class Mayuscula(override val peso: Float) : PiezaDividida(peso)
    data class Borrar(override val peso: Float) : PiezaDividida(peso)
    data class Simbolos(override val peso: Float) : PiezaDividida(peso)
    data class Globo(override val peso: Float) : PiezaDividida(peso)
    data class Coma(override val peso: Float) : PiezaDividida(peso)
    data class Espacio(override val peso: Float) : PiezaDividida(peso)
    data class Punto(override val peso: Float) : PiezaDividida(peso)
    data class Intro(override val peso: Float) : PiezaDividida(peso)
}

/** Una fila de una mitad. [proporcion]: parte del ancho de la mitad que ocupa (centrada). [numeros]: fila 1-0. */
internal data class FilaDividida(val piezas: List<PiezaDividida>, val proporcion: Float, val numeros: Boolean)

/**
 * v1.0.2: cómo se reparte el ancho del teclado dividido. [fraccion]: parte de su lado que ocupa cada mitad;
 * [anchoMitadDp]: ancho de cada mitad; [huecoDp]: espacio vacío entre cada mitad y la columna central;
 * [anchoTeclaDp]: ancho de una tecla de letra (con su separación).
 */
internal data class RepartoDividido(val fraccion: Float, val anchoMitadDp: Float, val huecoDp: Float, val anchoTeclaDp: Float)

internal data class MitadesTeclado(val izquierda: List<FilaDividida>, val derecha: List<FilaDividida>)

/** Reglas puras (sin Android) del teclado dividido: cuándo se activa, qué va en cada mitad y en el centro. */
internal object TecladoDividido {
    /** Ancho útil (dp) desde el que «Automático» divide: un plegable abierto y las tabletas pasan; un teléfono normal no. */
    const val ANCHO_MINIMO_DP = 600

    /** Cuántas teclas de cada fila van a la mitad izquierda (columnas 1-5, Q-T, A-G, Z-B). */
    const val CORTE = 5

    /** Ancho del hueco central (dp) con los cuatro botones. */
    const val ANCHO_CENTRO_DP = 76

    /** Alto mínimo de cada botón del centro (dp), el objetivo táctil de Android. */
    const val ALTO_MINIMO_BOTON_DP = 48

    /** Con el teclado dividido, el teclado puede ocupar hasta este ancho (dp); el normal se queda en 740. */
    const val ANCHO_MAXIMO_DP = 1200

    const val PESO_MAYUSCULA = 1.42f
    const val PESO_SIMBOLOS = 1.3f
    const val PESO_GLOBO = 1.1f
    const val PESO_COMA = 1f
    const val PESO_ESPACIO = 2.6f
    const val PESO_PUNTO = 1f
    const val PESO_INTRO = 1.5f

    /**
     * Botones del hueco central, de ARRIBA hacia ABAJO: ✨ IA, emoji, escuchar y micrófono (el micrófono
     * queda abajo, el más fácil de alcanzar). Orden fijo de diseño (tiene prueba).
     */
    val CENTRO: List<AccionTeclado> = listOf(AccionTeclado.IA, AccionTeclado.EMOJI, AccionTeclado.ESCUCHAR, AccionTeclado.DICTAR)

    /** 1.5.0: lado (o alto) mínimo de los botones del centro para que quepa además «Hablar con la IA». */
    const val LADO_MINIMO_CON_HABLAR_DP = 38f

    /**
     * 1.5.0 · Los botones del centro para [alto] dp libres: los cuatro de siempre, en su orden, y «Hablar con la IA» justo
     * encima del micrófono. Si con cinco quedarían demasiado pequeños (teléfono apaisado, teclas pequeñas), se quedan los
     * cuatro y «Hablar con la IA» va en la barra de arriba.
     */
    fun centro(alto: Float): List<AccionTeclado> {
        val con = CENTRO.dropLast(1) + AccionTeclado.HABLAR + CENTRO.last()
        return if ((alto - (con.size - 1) * HUECO_CENTRO_DP) / con.size >= LADO_MINIMO_CON_HABLAR_DP) con else CENTRO
    }

    const val HUECO_CENTRO_DP = 6f

    /** ¿Se dibuja dividido? Sin ancho conocido (0), «Automático» no divide. */
    fun activo(modo: ModoDividido, anchoDp: Int): Boolean = when (modo) {
        ModoDividido.SIEMPRE -> true
        ModoDividido.NUNCA -> false
        ModoDividido.AUTOMATICO -> anchoDp >= ANCHO_MINIMO_DP
    }

    /**
     * Reparte las filas de [filas] (las de `Teclas.filasBase()`: números y tres filas) en dos mitades.
     * Izquierda: 1-5, QWERT, ASDFG, mayúscula + ZXCVB, y «!#1», globo, coma y espacio.
     * Derecha: 6-0, YUIOP, HJKLÑ, NM + borrar, y espacio, punto e Intro.
     * Con símbolos no hay mayúscula (igual que el teclado normal). La barra espaciadora va en las dos mitades
     * a propósito (un pulgar en cada lado); es la única tecla repetida.
     */
    fun mitades(filas: List<List<String>>, simbolos: Boolean): MitadesTeclado {
        val izquierda = mutableListOf<FilaDividida>()
        val derecha = mutableListOf<FilaDividida>()
        for ((indice, fila) in filas.withIndex()) {
            val izq = fila.take(CORTE).map { PiezaDividida.Letra(it) }
            val der = fila.drop(CORTE).map { PiezaDividida.Letra(it) }
            val numeros = indice == 0
            if (indice == filas.lastIndex) {
                // Fila de abajo: mayúscula a la izquierda, borrar a la derecha llenando lo que falta.
                val conMayuscula = if (simbolos) izq else listOf(PiezaDividida.Mayuscula(PESO_MAYUSCULA)) + izq
                izquierda += FilaDividida(conMayuscula, 1f, numeros)
                val borrar = PiezaDividida.Borrar((CORTE - der.size).coerceAtLeast(1).toFloat())
                derecha += FilaDividida(der + borrar, 1f, numeros)
            } else {
                izquierda += FilaDividida(izq, proporcion(izq.size), numeros)
                derecha += FilaDividida(der, proporcion(der.size), numeros)
            }
        }
        izquierda += FilaDividida(listOf(
            PiezaDividida.Simbolos(PESO_SIMBOLOS), PiezaDividida.Globo(PESO_GLOBO),
            PiezaDividida.Coma(PESO_COMA), PiezaDividida.Espacio(PESO_ESPACIO),
        ), 1f, false)
        derecha += FilaDividida(listOf(
            PiezaDividida.Espacio(PESO_ESPACIO), PiezaDividida.Punto(PESO_PUNTO), PiezaDividida.Intro(PESO_INTRO),
        ), 1f, false)
        return MitadesTeclado(izquierda, derecha)
    }

    /**
     * v1.0.2: cada mitad mide este tanto del ancho que tendría si llenara todo su lado (teclas ≈ 15 % más
     * angostas; el alto no cambia). La mitad queda pegada a su borde (cerca del pulgar) y lo que sobra queda
     * vacío entre la mitad y la columna central, que sigue igual y centrada.
     */
    const val FRACCION_ANCHO_MITAD = .85f

    /** v1.0.2: la reducción nunca deja una tecla de letra más angosta que esto (dp); si haría falta, se reduce menos. */
    const val ANCHO_MINIMO_TECLA_DP = 40f

    /**
     * v1.0.2: reparto del ancho del cuerpo dividido ([anchoDp], ya sin márgenes ni lo que tapa Android).
     * Orden de izquierda a derecha: mitad, hueco, columna central ([ANCHO_CENTRO_DP]), hueco, mitad.
     * Si la pantalla es angosta (teléfono con «Siempre»), la fracción sube hacia 1 (sin reducción) para que
     * la tecla no baje de [ANCHO_MINIMO_TECLA_DP]; si ni sin reducción llega, se queda como antes (fracción 1).
     */
    fun reparto(anchoDp: Float): RepartoDividido {
        val lado = ((anchoDp - ANCHO_CENTRO_DP) / 2f).coerceAtLeast(0f)
        val teclaLlena = lado / CORTE
        val fraccion = if (teclaLlena <= 0f) 1f
        else (ANCHO_MINIMO_TECLA_DP / teclaLlena).coerceIn(FRACCION_ANCHO_MITAD, 1f)
        val mitad = lado * fraccion
        return RepartoDividido(fraccion, mitad, lado - mitad, mitad / CORTE)
    }

    /** Una fila con menos de 5 teclas (HJKL en inglés) se centra con el mismo ancho de tecla que las demás. */
    private fun proporcion(cantidad: Int): Float = (cantidad.toFloat() / CORTE).coerceIn(.2f, 1f)
}
