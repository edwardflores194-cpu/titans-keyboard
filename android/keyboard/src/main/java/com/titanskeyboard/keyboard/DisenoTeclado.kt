package com.titanskeyboard.keyboard

import android.content.SharedPreferences

/** Lo que se puede escoger como estilo: los de siempre ([EstiloTeclado]) o uno de los diseños 1.5.0 ([DisenoTeclado]). */
sealed interface OpcionEstilo {
    /** Lo que se guarda en las preferencias. */
    val id: String
}

/** Colores de un teclado. [FABRICA] son los de siempre. */
internal data class Paleta(
    val fondo: Int,
    val tecla: Int,
    val funcion: Int,
    val texto: Int,
    val acento: Int,
    val sobreAcento: Int,
    /** Borde fino de las teclas (los estilos «sin fondo»), o null. */
    val linea: Int? = null,
) {
    /** La tecla mientras se pulsa: un poco del acento sobre su color. */
    val pulsada: Int get() = if (this == FABRICA) 0xFF493C29.toInt() else mezclar(tecla, acento, .25f)
    val acentoPulsado: Int get() = if (this == FABRICA) 0xFFB8963F.toInt() else mezclar(acento, fondo, .2f)

    companion object {
        val FABRICA = Paleta(0xFF14110D.toInt(), 0xFF302B27.toInt(), 0xFF302B27.toInt(), 0xFFF9F7F2.toInt(), 0xFFD9B65E.toInt(), 0xFF14110D.toInt())

        internal val ERGONOMICO = Paleta(0xFF1B1712.toInt(), 0xFF302B27.toInt(), 0xFF211D19.toInt(), 0xFFF9F7F2.toInt(), 0xFFD9B65E.toInt(), 0xFF14110D.toInt())
        internal val ARCO = Paleta(0xFF14110D.toInt(), 0xFF2B2620.toInt(), 0xFF1E1A16.toInt(), 0xFFF9F7F2.toInt(), 0xFFD9B65E.toInt(), 0xFF14110D.toInt())
        internal val MINIMAL_CLARO = Paleta(0xFFE4E2DD.toInt(), 0xFFFFFFFF.toInt(), 0xFFF1EFEA.toInt(), 0xFF1C1A17.toInt(), 0xFF6E5516.toInt(), 0xFFFFFFFF.toInt())
        internal val MINIMAL_GRIS = Paleta(0xFF3A3937.toInt(), 0xFF62605D.toInt(), 0xFF4A4845.toInt(), 0xFFFFFFFF.toInt(), 0xFFD9B65E.toInt(), 0xFF14110D.toInt())
        internal val MINIMAL_OSCURO = Paleta(0xFF2A2825.toInt(), 0xFF4A4743.toInt(), 0xFF383531.toInt(), 0xFFFFFFFF.toInt(), 0xFFD9B65E.toInt(), 0xFF14110D.toInt())
        internal val HUESO = Paleta(0xFFEAE2D2.toInt(), 0xFFFFFDF8.toInt(), 0xFFDDD2BC.toInt(), 0xFF1F1A12.toInt(), 0xFF6E5516.toInt(), 0xFFFFFFFF.toInt())
        internal val MESA = Paleta(0xFF2F2E2C.toInt(), 0xFF55534F.toInt(), 0xFF403E3A.toInt(), 0xFFFFFFFF.toInt(), 0xFFD9B65E.toInt(), 0xFF14110D.toInt())
        internal val SIN_FONDO = Paleta(0xFF14110D.toInt(), 0xFF211D18.toInt(), 0xFF14110D.toInt(), 0xFFF9F7F2.toInt(), 0xFFD9B65E.toInt(), 0xFF14110D.toInt(), 0xFF5A4D2E.toInt())
        internal val SIN_FONDO_CLARO = Paleta(0xFFF7F4EC.toInt(), 0xFFFFFFFF.toInt(), 0xFFF7F4EC.toInt(), 0xFF1F1A12.toInt(), 0xFF6E5516.toInt(), 0xFFFFFFFF.toInt(), 0xFFA98F4E.toInt())

        fun mezclar(a: Int, b: Int, parte: Float): Int {
            fun canal(corre: Int): Int {
                val x = a ushr corre and 0xFF
                val y = b ushr corre and 0xFF
                return (x + (y - x) * parte + .5f).toInt() shl corre
            }
            return 0xFF000000.toInt() or canal(16) or canal(8) or canal(0)
        }
    }
}

/** Los cuatro botones del centro: tamaño, grosor del borde (0 = sin borde) y si el icono va en el color del texto. */
internal data class CentroDiseno(val diametro: Float, val borde: Float, val iconoTexto: Boolean = false)

/**
 * 1.5.0 · Estilos nuevos. Las letras y medidas salen del lienzo de diseño. [marca] es la MISMA letra o número del lienzo
 * (abierto: letras; cerrado: números), para que quien prueba pueda decir «me gusta la K» o «el 2».
 * Las medidas son las del lienzo (dp): alto de tecla, separación entre filas, esquinas, inclinación de cada mitad
 * y cuánto baja el arco. TableroCalculado las acomoda a la pantalla de verdad.
 */
enum class DisenoTeclado(
    val marca: String,
    val abierto: Boolean,
    internal val paleta: Paleta,
    internal val radio: Int,
    internal val inclinacion: Float = 0f,
    internal val arco: Float = 0f,
    internal val circulos: Boolean = false,
    internal val altoTecla: Float = 52f,
    internal val entreFilas: Float = 10f,
    internal val centro: CentroDiseno = CentroDiseno(54f, 1f),
    /** Esquinas de arriba de todo el teclado (los que tienen fondo propio y redondeado). */
    internal val esquinas: Int = 0,
) : OpcionEstilo {
    ABIERTO_A("A", true, Paleta.ERGONOMICO, 14, inclinacion = 8f, centro = CentroDiseno(58f, 1.5f), esquinas = 28),
    ABIERTO_B("B", true, Paleta.ARCO, 26, arco = 56f, centro = CentroDiseno(58f, 1.5f)),
    ABIERTO_C("C", true, Paleta.MINIMAL_CLARO, 12, centro = CentroDiseno(46f, 0f)),
    ABIERTO_D("D", true, Paleta.MINIMAL_GRIS, 8, centro = CentroDiseno(46f, 0f, iconoTexto = true)),
    ABIERTO_E("E", true, Paleta.HUESO, 18, inclinacion = 8f, centro = CentroDiseno(58f, 1.5f), esquinas = 28),
    ABIERTO_F("F", true, Paleta.SIN_FONDO, 28, inclinacion = 7f, centro = CentroDiseno(58f, 1.5f)),
    ABIERTO_G("G", true, Paleta.MESA, 10, altoTecla = 80f, entreFilas = 14f, centro = CentroDiseno(46f, 0f, iconoTexto = true)),
    ABIERTO_H("H", true, Paleta.SIN_FONDO_CLARO, 28, inclinacion = 7f),
    ABIERTO_I("I", true, Paleta.SIN_FONDO, 28),
    ABIERTO_J("J", true, Paleta.SIN_FONDO, 28, arco = 56f, circulos = true),
    ABIERTO_K("K", true, Paleta.SIN_FONDO, 28, inclinacion = 8f),
    ABIERTO_M("M", true, Paleta.SIN_FONDO, 36, altoTecla = 72f, entreFilas = 16f),

    CERRADO_1("1", false, Paleta.SIN_FONDO, 24, altoTecla = 48f, entreFilas = 9f),
    CERRADO_2("2", false, Paleta.SIN_FONDO_CLARO, 24, altoTecla = 48f, entreFilas = 9f),
    CERRADO_3("3", false, Paleta.MINIMAL_CLARO, 14, altoTecla = 48f, entreFilas = 9f),
    CERRADO_4("4", false, Paleta.MINIMAL_OSCURO, 14, altoTecla = 48f, entreFilas = 9f),
    CERRADO_5("5", false, Paleta.SIN_FONDO, 24, arco = 16f, altoTecla = 48f, entreFilas = 9f),
    CERRADO_6("6", false, Paleta.SIN_FONDO, 24, circulos = true, altoTecla = 48f, entreFilas = 9f),
    CERRADO_7("7", false, Paleta.SIN_FONDO, 24, inclinacion = 6f, altoTecla = 48f, entreFilas = 9f);

    override val id: String get() = name
}

/**
 * 1.5.0 · El estilo se escoge aparte para la pantalla abierta (≥ 600 dp de ancho) y para la angosta (teléfono
 * cerrado). Mientras no se escoja nada nuevo, vale para las dos lo que ya estaba guardado (1.3.0 o el ajuste viejo
 * «Teclado dividido»), que no se borra.
 */
object EstiloPorPantalla {
    const val ABIERTO = "estilo_abierto"
    const val CERRADO = "estilo_cerrado"
    val CLAVES = setOf(ABIERTO, CERRADO)

    /**
     * Abierta: 600 dp de ancho o más; o desde 500 dp si la pantalla es casi cuadrada o apaisada. Lo segundo es un
     * plegable abierto con el «Tamaño de pantalla» de Android agrandado: ningún teléfono cerrado es tan cuadrado.
     */
    fun esAbierta(anchoDp: Int, altoDp: Int = 0): Boolean = anchoDp >= TecladoDividido.ANCHO_MINIMO_DP ||
        (anchoDp >= EstiloTeclado.ANCHO_MINIMO_DIVIDIDO_DP && altoDp > 0 && altoDp < 1.35f * anchoDp)

    fun clave(abierta: Boolean) = if (abierta) ABIERTO else CERRADO

    /** Las opciones de cada lista. Con el teléfono cerrado un dividido se vería como Limpio, así que no se ofrece. */
    fun opciones(abierta: Boolean): List<OpcionEstilo> {
        val antes = if (abierta) EstiloTeclado.entries
        else listOf(EstiloTeclado.AUTOMATICO, EstiloTeclado.CLASICO, EstiloTeclado.LIMPIO)
        return antes + DisenoTeclado.entries.filter { it.abierto == abierta }
    }

    fun de(valor: String?, abierta: Boolean, anterior: EstiloTeclado): OpcionEstilo =
        DisenoTeclado.entries.firstOrNull { it.id == valor && it.abierto == abierta }
            ?: EstiloTeclado.entries.firstOrNull { it.id == valor }
            ?: anterior

    fun leer(preferencias: SharedPreferences, abierta: Boolean): OpcionEstilo =
        de(preferencias.getString(clave(abierta), null), abierta, EstiloTeclado.leer(preferencias))

    fun guardar(preferencias: SharedPreferences, abierta: Boolean, opcion: OpcionEstilo) {
        preferencias.edit().putString(clave(abierta), opcion.id).apply()
    }
}
