package com.titanskeyboard.keyboard

import android.content.SharedPreferences
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 1.3.0 · Estilo del teclado. Se escoge en Ajustes de la app:
 * - Automático (como antes, de fábrica): Clásico con la pantalla angosta y Dividido separado con la ancha.
 * - Clásico: barra de herramientas, fila de editar (con «Pantalla grande») y fila de números.
 * - Limpio (como el iPhone): barra delgada, sin fila de números ni de editar (se pueden volver a mostrar),
 *   teclas más grandes, más espacio entre teclas y esquinas más redondas.
 * - Dividido separado: dos mitades pegadas a los bordes con un hueco en el medio.
 * - Dividido ergonómico: mitades más pequeñas e inclinadas unos 6° (el lado de adentro más bajo).
 * En los dos divididos el centro lleva siempre IA, Emoji, Escuchar y el micrófono (siempre).
 */
enum class EstiloTeclado : OpcionEstilo {
    AUTOMATICO, CLASICO, LIMPIO, SEPARADO, ERGONOMICO;

    override val id: String get() = name

    fun guardar(preferencias: SharedPreferences) {
        preferencias.edit().putString(CLAVE, name).apply()
    }

    /** La forma que se dibuja con este estilo y este ancho útil (dp). */
    internal fun forma(anchoDp: Int): FormaTeclado = when (this) {
        AUTOMATICO -> if (TecladoDividido.activo(ModoDividido.AUTOMATICO, anchoDp)) FormaTeclado.SEPARADO else FormaTeclado.CLASICO
        CLASICO -> FormaTeclado.CLASICO
        LIMPIO -> FormaTeclado.LIMPIO
        // Un dividido en una pantalla angosta deja las teclas diminutas: ahí se muestra como Limpio.
        SEPARADO -> if (anchoDp >= ANCHO_MINIMO_DIVIDIDO_DP) FormaTeclado.SEPARADO else FormaTeclado.LIMPIO
        ERGONOMICO -> if (anchoDp >= ANCHO_MINIMO_DIVIDIDO_DP) FormaTeclado.ERGONOMICO else FormaTeclado.LIMPIO
    }

    companion object {
        const val CLAVE = "estilo_teclado"

        /** Por debajo de este ancho (dp) un dividido escogido se dibuja como Limpio. */
        const val ANCHO_MINIMO_DIVIDIDO_DP = 500

        /**
         * Lee el estilo. Si nunca se escogió, se toma el ajuste viejo «Teclado dividido» (v0.2.10):
         * Automático → Automático (como antes), Siempre → Dividido separado, Nunca → Clásico.
         * El ajuste viejo no se borra (si se vuelve a una versión anterior, sigue igual).
         */
        fun de(valor: String?, dividido: String?): EstiloTeclado =
            entries.firstOrNull { it.name == valor } ?: when (ModoDividido.de(dividido)) {
                ModoDividido.AUTOMATICO -> AUTOMATICO
                ModoDividido.SIEMPRE -> SEPARADO
                ModoDividido.NUNCA -> CLASICO
            }

        fun leer(preferencias: SharedPreferences): EstiloTeclado =
            de(preferencias.getString(CLAVE, null), preferencias.getString(ModoDividido.CLAVE, null))
    }
}

/** Lo que de verdad se dibuja (Automático ya resuelto según el ancho). */
internal enum class FormaTeclado {
    CLASICO, LIMPIO, SEPARADO, ERGONOMICO;

    val dividida: Boolean get() = this == SEPARADO || this == ERGONOMICO
}

/** Tamaño de las teclas: tres atajos (Pequeño, Normal, Grande) y dos controles finos en porcentaje. */
enum class TamanoAtajo(val altura: Int) {
    PEQUENO(88), NORMAL(100), GRANDE(115);

    companion object {
        /** El atajo que corresponde a una altura guardada, o null si se ajustó a mano a otro valor. */
        fun de(altura: Int): TamanoAtajo? = entries.firstOrNull { it.altura == altura }
    }
}

data class TamanoTeclas(
    val altura: Int = ALTURA_NORMAL,
    val separacion: Int = SEPARACION_NORMAL,
    /** Solo en Limpio: volver a mostrar la fila de números y la de editar. */
    val limpioNumeros: Boolean = false,
    val limpioEdicion: Boolean = false,
    /** 1.5.0 · En los estilos nuevos (A a M y 1 a 7) la fila de números viene apagada. */
    val disenoNumeros: Boolean = false,
) {
    fun guardar(preferencias: SharedPreferences) {
        preferencias.edit()
            .putInt(ALTURA, limitarAltura(altura))
            .putInt(SEPARACION, limitarSeparacion(separacion))
            .putBoolean(LIMPIO_NUMEROS, limpioNumeros)
            .putBoolean(LIMPIO_EDICION, limpioEdicion)
            .putBoolean(DISENO_NUMEROS, disenoNumeros)
            .apply()
    }

    companion object {
        const val ALTURA = "teclas_altura"
        const val SEPARACION = "teclas_separacion"
        const val LIMPIO_NUMEROS = "limpio_numeros"
        const val LIMPIO_EDICION = "limpio_edicion"
        const val DISENO_NUMEROS = "diseno_numeros"
        val CLAVES = setOf(ALTURA, SEPARACION, LIMPIO_NUMEROS, LIMPIO_EDICION, DISENO_NUMEROS)

        const val ALTURA_MINIMA = 80
        const val ALTURA_MAXIMA = 130
        const val ALTURA_NORMAL = 100
        const val SEPARACION_MINIMA = 50
        const val SEPARACION_MAXIMA = 150
        const val SEPARACION_NORMAL = 100

        fun limitarAltura(valor: Int) = valor.coerceIn(ALTURA_MINIMA, ALTURA_MAXIMA)
        fun limitarSeparacion(valor: Int) = valor.coerceIn(SEPARACION_MINIMA, SEPARACION_MAXIMA)

        fun leer(preferencias: SharedPreferences) = TamanoTeclas(
            altura = limitarAltura(preferencias.getInt(ALTURA, ALTURA_NORMAL)),
            separacion = limitarSeparacion(preferencias.getInt(SEPARACION, SEPARACION_NORMAL)),
            limpioNumeros = preferencias.getBoolean(LIMPIO_NUMEROS, false),
            limpioEdicion = preferencias.getBoolean(LIMPIO_EDICION, false),
            disenoNumeros = preferencias.getBoolean(DISENO_NUMEROS, false),
        )
    }
}

/**
 * Medidas de una forma en una pantalla (todo en dp). [medidas] son las de siempre (alto de teclas,
 * separaciones, alto de la barra) ya con el estilo y el tamaño aplicados.
 */
internal data class GeometriaTeclado(
    val forma: FormaTeclado,
    val medidas: ProporcionesTeclado,
    /** Ancho máximo del teclado (Clásico y Limpio), centrado si sobra. */
    val anchoMaximoDp: Int,
    /** ¿Se dibuja la fila 1-0? (con símbolos siempre: ahí están los números). */
    val numeros: Boolean,
    /** Divididos: ancho de cada mitad, distancia de cada mitad al borde, inclinación y espacio extra abajo. */
    val anchoMitadDp: Int = 0,
    val margenBordeDp: Int = 0,
    val inclinacion: Float = 0f,
    val holguraInferiorDp: Int = 0,
) {
    /** Alto estimado de las teclas (sin la barra): sirve para la voz, los emojis y el límite al subir. */
    val altoTeclasDp: Int get() {
        val m = medidas
        val filas = if (numeros || forma.dividida) m.alturaNumeros + m.separacionVertical else 0
        return filas + 4 * (m.altura + m.separacionVertical) + holguraInferiorDp
    }

    companion object {
        /** Con el teclado normal (Clásico o Limpio) nunca más ancho que esto; antes era 740 dp (por eso «se juntaba al medio»). */
        const val ANCHO_MAXIMO_DP = 1100

        /** Las mitades de un dividido nunca más anchas que esto (en una tableta grande seguirían cómodas). */
        const val MITAD_MAXIMA_DP = 440
        const val FRACCION_SEPARADO = .38f
        const val FRACCION_ERGONOMICO = .32f
        const val MARGEN_SEPARADO_DP = 14
        const val MARGEN_ERGONOMICO_DP = 46
        const val INCLINACION_GRADOS = 6f

        /** Las teclas (sin la barra) nunca ocupan más de esta parte del alto de la pantalla. */
        const val PARTE_MAXIMA_ALTO = .5f

        fun calcular(
            forma: FormaTeclado, anchoDp: Int, altoDp: Int, tamano: TamanoTeclas = TamanoTeclas(),
            /** 1.5.0: cuánto se estiró el teclado con la barrita (dp), repartido entre las filas. */
            crecer: Int = 0,
        ): GeometriaTeclado {
            val base = ProporcionesTeclado.para(anchoDp, altoDp)
            val ancha = anchoDp >= TecladoDividido.ANCHO_MINIMO_DP
            // Teléfono cerrado alargado (≈ 412×915): las filas extra se comían el alto. Ahora la tecla crece con
            // el alto disponible (con tope), sin cambiar nada en pantallas normales o apaisadas.
            val alargado = altoDp > 430 && anchoDp > 0 && altoDp >= 1.9f * anchoDp
            val alturaClasica = if (alargado) maxOf(base.altura, (altoDp * .046f).roundToInt().coerceAtMost(50)) else base.altura
            val medidasForma = when (forma) {
                FormaTeclado.CLASICO -> base.copy(altura = alturaClasica, alturaNumeros = (.82f * alturaClasica).roundToInt())
                FormaTeclado.LIMPIO -> {
                    val altura = (alturaClasica * 1.15f).roundToInt().coerceIn(40, 60)
                    base.copy(
                        margen = if (ancha) 40 else base.margen,
                        separacion = if (ancha) 12 else base.separacion + 2,
                        altura = altura,
                        alturaNumeros = (.82f * altura).roundToInt(),
                        separacionVertical = base.separacionVertical + 3,
                        altoBarra = 40,
                        radio = 10,
                    )
                }
                FormaTeclado.SEPARADO, FormaTeclado.ERGONOMICO -> base.copy(
                    separacion = base.separacion + 2, separacionVertical = base.separacionVertical, radio = 8,
                )
            }
            val conTamano = aplicarTamano(medidasForma, tamano)
            val numeros = when (forma) {
                FormaTeclado.LIMPIO -> tamano.limpioNumeros
                else -> true
            }
            if (!forma.dividida) {
                return GeometriaTeclado(forma, conTamano, ANCHO_MAXIMO_DP, numeros).caber(altoDp).crecido(crecer)
            }
            val ergonomico = forma == FormaTeclado.ERGONOMICO
            val fraccion = if (ergonomico) FRACCION_ERGONOMICO else FRACCION_SEPARADO
            fun armar(margen: Int): GeometriaTeclado {
                val mitad = anchoMitad(anchoDp, fraccion, margen)
                val holgura = if (ergonomico) holguraInclinada(mitad) else 0
                return GeometriaTeclado(forma, conTamano, ANCHO_MAXIMO_DP, true, mitad, margen,
                    if (ergonomico) INCLINACION_GRADOS else 0f, holgura).caber(altoDp).crecido(crecer)
            }
            val g = armar(if (ergonomico) MARGEN_ERGONOMICO_DP else MARGEN_SEPARADO_DP)
            if (!ergonomico) return g
            // Revisión 1.3.0: la esquina de abajo-afuera inclinada tiene que caber en el relleno del cuerpo
            // (margen al borde menos el del teclado); si no, la fila la recorta y esas teclas no reciben el dedo.
            // Con teclas altas o mucha separación se aleja un poco del borde (la mitad se achica lo que haga falta).
            val necesario = g.medidas.margen + salidaLateral(g.altoTeclasDp - g.holguraInferiorDp) + 2
            return if (necesario > g.margenBordeDp) armar(necesario) else g
        }

        /** Altura y separación en porcentaje (80–130 % y 50–150 %); nada baja de 1 dp ni de 24 dp por tecla. */
        fun aplicarTamano(m: ProporcionesTeclado, tamano: TamanoTeclas): ProporcionesTeclado {
            val alto = TamanoTeclas.limitarAltura(tamano.altura) / 100f
            val sep = TamanoTeclas.limitarSeparacion(tamano.separacion) / 100f
            return m.copy(
                altura = (m.altura * alto).roundToInt().coerceAtLeast(24),
                alturaNumeros = (m.alturaNumeros * alto).roundToInt().coerceAtLeast(20),
                separacion = (m.separacion * sep).roundToInt().coerceAtLeast(1),
                separacionVertical = (m.separacionVertical * sep).roundToInt().coerceAtLeast(1),
            )
        }

        /**
         * Ancho de cada mitad: la fracción del ancho, con tope, y siempre dejando los dos márgenes y el centro
         * de los cuatro botones (si no cabe, se achica la mitad, nunca el centro).
         */
        fun anchoMitad(anchoDp: Int, fraccion: Float, margenDp: Int): Int {
            val deseada = (anchoDp * fraccion).roundToInt().coerceAtMost(MITAD_MAXIMA_DP)
            val cabe = (anchoDp - 2 * margenDp - TecladoDividido.ANCHO_CENTRO_DP) / 2
            return minOf(deseada, cabe).coerceAtLeast(0)
        }

        /** Lo que baja el lado de adentro de una mitad inclinada: ancho × sen(6°), más un poco de aire. */
        fun holguraInclinada(anchoMitadDp: Int): Int =
            ceil(anchoMitadDp * sin(Math.toRadians(INCLINACION_GRADOS.toDouble()))).toInt() + 4

        /** Con la inclinación, la esquina de abajo-afuera se sale hacia el borde: alto × sen(6°). */
        fun salidaLateral(altoMitadDp: Int): Int =
            ceil(altoMitadDp * sin(Math.toRadians(INCLINACION_GRADOS.toDouble()))).toInt()

        /** ¿Se ve la fila 1-0? Con símbolos siempre (es donde están los números). */
        fun filaNumerosVisible(numeros: Boolean, simbolos: Boolean): Boolean = numeros || simbolos

        /** En los divididos las cuatro herramientas del centro no se repiten arriba (mientras se ven las teclas). */
        fun herramientaArriba(accion: AccionTeclado, centroVisible: Boolean, centro: Collection<AccionTeclado> = TecladoDividido.CENTRO): Boolean =
            !(centroVisible && accion in centro)
    }

    /** 1.5.0: teclas más altas en todas las filas por igual (la separación y la barra no cambian). */
    private fun crecido(dp: Int): GeometriaTeclado {
        val porFila = dp.coerceAtLeast(0) / (if (numeros || forma.dividida) 5 else 4)
        if (porFila == 0) return this
        return copy(medidas = medidas.copy(altura = medidas.altura + porFila, alturaNumeros = medidas.alturaNumeros + porFila))
    }

    /**
     * Si con Grande y mucha separación las teclas pasaran de la mitad del alto de la pantalla (p. ej. apaisado),
     * se achican en proporción hasta caber. Con alto desconocido (0) no se toca.
     */
    private fun caber(altoDp: Int): GeometriaTeclado {
        if (altoDp <= 0) return this
        val maximo = (altoDp * PARTE_MAXIMA_ALTO).roundToInt()
        val actual = altoTeclasDp
        if (actual <= maximo) return this
        // La holgura de lo inclinado no se achica: se reparte lo que queda entre las filas.
        val factor = ((maximo - holguraInferiorDp).toFloat() / (actual - holguraInferiorDp)).coerceIn(.3f, 1f)
        val m = medidas
        val achicada = copy(medidas = m.copy(
            altura = (m.altura * factor).roundToInt().coerceAtLeast(24),
            alturaNumeros = (m.alturaNumeros * factor).roundToInt().coerceAtLeast(20),
            separacionVertical = (m.separacionVertical * factor).roundToInt().coerceAtLeast(1),
        ))
        return achicada
    }
}

/**
 * 1.5.0 · Hacer más alto el teclado con la barrita de arriba: las teclas crecen y la fila de abajo no se mueve de
 * su lugar. (En la 1.3.0 se subía todo el teclado y quedaba un espacio vacío debajo.) El valor (dp de más) se
 * recuerda por postura: teléfono cerrado, Fold abierto y apaisado, porque cada una necesita algo distinto.
 */
object DesplazamientoTeclado {
    const val MAXIMO_DP = 160

    /** Espacio mínimo (dp) que siempre le queda a la app arriba del teclado para ver el campo de texto. */
    const val ESPACIO_APP_DP = 220

    /**
     * Lo que se guardó en la 1.3.0 significaba «espacio vacío debajo». No se convierte todo en teclas gigantes de
     * golpe: al actualizar se toma como mucho esto, hasta que la persona vuelva a mover la barrita.
     */
    const val HEREDADO_MAXIMO_DP = 40

    /** Lo que hay que mantener pulsada la barrita antes de que empiece a mover el teclado. */
    const val ESPERA_MS = 350L

    /** Un toque en la barrita (Accesibilidad): sube o baja de 16 en 16 dp. */
    const val PASO_DP = 16

    const val PREFIJO = "crecimiento_"

    /** La clave de la 1.3.0: solo se lee (no se borra, por si se vuelve a una versión anterior). */
    const val PREFIJO_ANTERIOR = "desplazamiento_"

    enum class Postura(val clave: String) { CERRADO("cerrado"), ABIERTO("abierto"), HORIZONTAL("horizontal") }

    /**
     * Cerrado: angosto y vertical. Abierto: ancho (EstiloPorPantalla.esAbierta) pero casi cuadrado (Fold, Pixel Fold, OnePlus Open
     * abiertos). Apaisado: más ancho que alto en un teléfono, o bastante más ancho que alto (> 1,3) abierto.
     */
    fun postura(anchoDp: Int, altoDp: Int): Postura = when {
        !EstiloPorPantalla.esAbierta(anchoDp, altoDp) -> if (anchoDp > altoDp && altoDp > 0) Postura.HORIZONTAL else Postura.CERRADO
        altoDp > 0 && anchoDp > 1.3f * altoDp -> Postura.HORIZONTAL
        else -> Postura.ABIERTO
    }

    fun clave(postura: Postura) = PREFIJO + postura.clave

    val CLAVES: Set<String> = Postura.entries.map(::clave).toSet()

    /** Tope para esta pantalla: hasta 160 dp, sin quitarle a la app menos de [ESPACIO_APP_DP]. */
    fun limite(altoPantallaDp: Int, altoTecladoDp: Int): Int {
        if (altoPantallaDp <= 0) return 0
        return (altoPantallaDp - altoTecladoDp - ESPACIO_APP_DP).coerceIn(0, MAXIMO_DP)
    }

    fun limitar(valor: Int, altoPantallaDp: Int, altoTecladoDp: Int): Int =
        valor.coerceIn(0, limite(altoPantallaDp, altoTecladoDp))

    /** Al arrastrar: subir el dedo hace crecer el teclado. [inicioY] y [y] en dp de pantalla. */
    fun arrastrar(inicial: Int, inicioY: Float, y: Float, altoPantallaDp: Int, altoTecladoDp: Int): Int =
        limitar(inicial + (inicioY - y).roundToInt(), altoPantallaDp, altoTecladoDp)

    fun leer(preferencias: SharedPreferences, postura: Postura): Int =
        if (preferencias.contains(clave(postura))) preferencias.getInt(clave(postura), 0).coerceIn(0, MAXIMO_DP)
        else preferencias.getInt(PREFIJO_ANTERIOR + postura.clave, 0).coerceIn(0, HEREDADO_MAXIMO_DP)

    fun guardar(preferencias: SharedPreferences, postura: Postura, valor: Int) {
        preferencias.edit().putInt(clave(postura), valor.coerceIn(0, MAXIMO_DP)).apply()
    }

    fun restablecerTodo(preferencias: SharedPreferences) {
        val editor = preferencias.edit()
        CLAVES.forEach { editor.putInt(it, 0) } // cero y no «borrar»: si no, volvería lo de la 1.3.0
        editor.apply()
    }
}

/**
 * Gestos de la barrita, sin Android: pulsación larga (350 ms sin moverse) para arrastrar y doble toque
 * (dos toques cortos seguidos) para volver a la altura de fábrica.
 */
internal class GestoBarrita(private val holgura: Float, private val dobleToqueMs: Long) {
    private var abajoEn = -1L
    private var abajoY = 0f
    private var ultimoToque = -1L
    var arrastrando = false
        private set
    var cancelado = false
        private set

    fun bajar(tiempo: Long, y: Float) {
        abajoEn = tiempo
        abajoY = y
        arrastrando = false
        cancelado = false
    }

    /** Se movió antes de cumplir la espera: ya no es pulsación larga (para no robarle el gesto a nada). */
    fun mover(y: Float) {
        if (!arrastrando && abajoEn >= 0 && kotlin.math.abs(y - abajoY) > holgura) cancelado = true
    }

    /** Pasó la espera sin soltar ni moverse: empieza el arrastre. Devuelve true si empieza ahora. */
    fun cumplirEspera(): Boolean {
        if (abajoEn < 0 || cancelado || arrastrando) return false
        arrastrando = true
        return true
    }

    /** Devuelve true si este toque completa un doble toque. */
    fun soltar(tiempo: Long): Boolean {
        val corto = !arrastrando && !cancelado && abajoEn >= 0
        abajoEn = -1
        arrastrando = false
        if (!corto) {
            ultimoToque = -1
            return false
        }
        val doble = ultimoToque >= 0 && tiempo - ultimoToque <= dobleToqueMs
        ultimoToque = if (doble) -1 else tiempo
        return doble
    }

    fun cancelar() {
        abajoEn = -1
        arrastrando = false
        cancelado = true
        ultimoToque = -1
    }
}
