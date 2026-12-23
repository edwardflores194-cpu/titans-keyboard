package com.titanskeyboard.keyboard

import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.tan

/** Una tecla ya puesta en su lugar (dp, desde arriba-izquierda del tablero): centro, tamaño y giro en grados. */
internal data class TeclaColocada(
    /** La tecla, o null si es un botón del centro ([herramienta]). */
    val pieza: PiezaDividida?,
    val herramienta: AccionTeclado?,
    val fila: Int,
    val cx: Float,
    val cy: Float,
    val ancho: Float,
    val alto: Float,
    val grados: Float,
) {
    /** El punto visto desde la tecla (sin su giro), con el origen en su esquina de arriba-izquierda. */
    fun aLocal(x: Float, y: Float): Pair<Float, Float> {
        val a = Math.toRadians(-grados.toDouble())
        val dx = x - cx
        val dy = y - cy
        return (dx * cos(a) - dy * sin(a)).toFloat() + ancho / 2 to (dx * sin(a) + dy * cos(a)).toFloat() + alto / 2
    }

    /** Distancia del punto a la tecla tal como se ve (0 si cae adentro). */
    fun distancia(x: Float, y: Float): Float {
        val (lx, ly) = aLocal(x, y)
        return hypot(maxOf(-lx, 0f, lx - ancho), maxOf(-ly, 0f, ly - alto))
    }

    fun esquinas(): List<Pair<Float, Float>> {
        val a = Math.toRadians(grados.toDouble())
        return listOf(-1 to -1, 1 to -1, 1 to 1, -1 to 1).map { (sx, sy) ->
            val dx = sx * ancho / 2
            val dy = sy * alto / 2
            (cx + dx * cos(a) - dy * sin(a)).toFloat() to (cy + dx * sin(a) + dy * cos(a)).toFloat()
        }
    }
}

/**
 * 1.5.0 · Dónde va cada tecla en los estilos nuevos. Cuentas puras (sin Android): se prueban sin teléfono que nada
 * se corta, que ninguna tecla tapa a otra y que el toque cae en la tecla que se ve.
 */
internal data class TableroCalculado(val diseno: DisenoTeclado, val ancho: Float, val alto: Float, val teclas: List<TeclaColocada>) {

    /** La tecla que recibe el dedo: la que se ve ahí o, en un hueco, la más cercana (hasta [HUECO_MAXIMO_DP]). */
    fun tocada(x: Float, y: Float): Int? = teclas.indices.minByOrNull { teclas[it].distancia(x, y) }
        ?.takeIf { teclas[it].distancia(x, y) <= HUECO_MAXIMO_DP }

    /**
     * Dónde empieza el gesto dentro de la tecla [indice] (dp, sin su giro). Un dedo en el hueco o justo en el borde
     * entra [APOYO_DP]: si empezara en el mismo borde, temblar un poco lo sacaría y Espacio, Borrar, Intro, Mayúscula
     * o «123» cancelarían el toque.
     */
    fun apoyo(indice: Int, x: Float, y: Float): Pair<Float, Float> {
        val tecla = teclas[indice]
        val (lx, ly) = tecla.aLocal(x, y)
        fun adentro(p: Float, largo: Float) = minOf(APOYO_DP, largo / 2).let { p.coerceIn(it, largo - it) }
        return adentro(lx, tecla.ancho) to adentro(ly, tecla.alto)
    }

    companion object {
        const val HUECO_MAXIMO_DP = 26f
        const val APOYO_DP = 8f

        /**
         * Letra más grande (dp) que cabe entera en una tecla: [porDp] es lo que mide el rótulo a 1 dp de letra. Con la
         * letra de Android al doble, sin esto se cortaban la «w», «123» y «Español». Al tamaño normal no cambia nada.
         */
        fun letraMaxima(ancho: Float, alto: Float, porDp: Float): Float =
            minOf(alto * .72f, (ancho - 4f) / porDp.coerceAtLeast(.1f)).coerceAtLeast(6f)

        /** Lo mínimo que se ve entre dos teclas giradas. */
        private const val AIRE_MINIMO = 1.5f
        private const val AIRE_ARRIBA = 4f
        private const val AIRE_ABAJO = 5f

        /** Medidas de una pasada: se van ajustando hasta que todo cabe. */
        private data class Medidas(val alto: Float, val filas: Float, val inclinacion: Float, val arco: Float)

        /**
         * [ancho]: lo que mide el tablero (dp). [altoPantalla]: 0 si no se sabe. [crecer]: cuánto se estiró con la
         * barrita (dp en total, se reparte entre las filas).
         */
        fun calcular(
            diseno: DisenoTeclado, ancho: Float, altoPantalla: Int, tamano: TamanoTeclas,
            filas: List<List<String>>, simbolos: Boolean, crecer: Int = 0,
        ): TableroCalculado {
            val conNumeros = tamano.disenoNumeros || simbolos
            val usadas = if (conNumeros) filas else filas.drop(1)
            val renglones = usadas.size + 1
            val altura = TamanoTeclas.limitarAltura(tamano.altura) / 100f
            val aire = TamanoTeclas.limitarSeparacion(tamano.separacion) / 100f
            fun armar(m: Medidas, extra: Float) = if (diseno.abierto)
                abierto(diseno, ancho, m, aire, usadas, conNumeros, simbolos, extra)
            else cerrado(diseno, ancho, m, aire, usadas, conNumeros, simbolos, extra)

            var medidas = Medidas(diseno.altoTecla * altura, diseno.entreFilas * aire, diseno.inclinacion, diseno.arco)
            var hecho = armar(medidas, 0f)
            if (altoPantalla > 0) {
                // Como en los demás estilos, las teclas no pasan de la mitad de la pantalla. Primero se achica la
                // tecla hasta un mínimo cómodo; si no basta (teléfono apaisado), se aplanan el arco y la inclinación.
                val tope = altoPantalla * GeometriaTeclado.PARTE_MAXIMA_ALTO
                var vueltas = 0
                while (hecho.alto > tope && vueltas++ < 12) {
                    val sobra = (hecho.alto - tope) / renglones
                    medidas = when {
                        medidas.alto > 34f -> medidas.copy(alto = (medidas.alto - sobra - .1f).coerceAtLeast(34f))
                        medidas.arco > 4f || medidas.inclinacion > 1f ->
                            medidas.copy(arco = medidas.arco * .5f, inclinacion = medidas.inclinacion * .5f)
                        medidas.filas > 5f -> medidas.copy(filas = (medidas.filas - sobra - .1f).coerceAtLeast(5f))
                        else -> medidas.copy(alto = (medidas.alto - sobra - .1f).coerceAtLeast(22f))
                    }
                    hecho = armar(medidas, 0f)
                }
            }
            return if (crecer <= 0) hecho else armar(medidas, crecer.toFloat() / renglones)
        }

        private fun esRedonda(pieza: PiezaDividida) = pieza !is PiezaDividida.Espacio &&
            pieza !is PiezaDividida.Simbolos && pieza !is PiezaDividida.Intro

        /** Tamaño dibujado: con «círculos», las teclas de un solo signo son redondas (y solo se alargan al crecer). */
        private fun tamanoDe(d: DisenoTeclado, pieza: PiezaDividida, w: Float, h: Float, extra: Float): Pair<Float, Float> {
            if (!d.circulos || !esRedonda(pieza)) return w to h
            val normal = h - extra
            val diametro = minOf(w, normal, d.altoTecla)
            val estirado = extra + (normal - d.altoTecla).coerceAtLeast(0f)
            return diametro to minOf(h, diametro + estirado)
        }

        // ---------- Pantalla abierta: dos mitades y el centro ----------

        private fun filasDeMitad(izquierda: Boolean, filas: List<List<String>>, simbolos: Boolean): List<List<PiezaDividida>> {
            val corte = TecladoDividido.CORTE
            val salida = filas.mapIndexed { i, fila ->
                if (i != filas.lastIndex) (if (izquierda) fila.take(corte) else fila.drop(corte)).map { PiezaDividida.Letra(it) }
                else {
                    val letras = (if (izquierda) fila.take(4) else fila.drop(4)).map { PiezaDividida.Letra(it) }
                    when {
                        izquierda && simbolos -> letras
                        izquierda -> listOf(PiezaDividida.Mayuscula(1.3f)) + letras
                        simbolos -> letras + PiezaDividida.Borrar(1.3f)
                        else -> letras + PiezaDividida.Punto(.8f) + PiezaDividida.Borrar(1.3f)
                    }
                }
            }
            // El lienzo no dibujó el cambio de idioma ni la coma: van junto a «123», como tecla pequeña, para no perderlos.
            return salida + listOf(
                if (izquierda) listOf(PiezaDividida.Simbolos(1.3f), PiezaDividida.Globo(.9f), PiezaDividida.Coma(.8f), PiezaDividida.Espacio(2.2f))
                else listOf(PiezaDividida.Espacio(3f), PiezaDividida.Intro(1.9f)),
            )
        }

        private fun abierto(
            d: DisenoTeclado, ancho: Float, m: Medidas, aire: Float, filas: List<List<String>>,
            conNumeros: Boolean, simbolos: Boolean, extra: Float,
        ): TableroCalculado {
            val g = (8f * aire).coerceAtLeast(2f)
            val margen = (ancho * .028f).coerceIn(6f, 30f)
            val h = m.alto + extra
            val altos = filas.indices.map { if (conNumeros && it == 0) .82f * m.alto + extra else h } + h
            val total = altos.sum() + m.filas * (altos.size - 1)

            fun mitad(izquierda: Boolean, w: Float): List<TeclaColocada> {
                val arco = m.arco * w / 338f
                val giro = if (izquierda) m.inclinacion else -m.inclinacion
                val a = Math.toRadians(giro.toDouble())
                val salida = mutableListOf<TeclaColocada>()
                var y = 0f
                filasDeMitad(izquierda, filas, simbolos).forEachIndexed { ri, fila ->
                    val alto = altos[ri]
                    val suma = fila.sumOf { it.peso.toDouble() }.toFloat()
                    // Una fila corta (HJKL en inglés) conserva el ancho de tecla de las demás y se centra.
                    val corta = fila.size < TecladoDividido.CORTE && fila.all { it is PiezaDividida.Letra } && !simbolos
                    val u = if (corta) (w - g * (TecladoDividido.CORTE - 1)) / TecladoDividido.CORTE else (w - g * (fila.size - 1)) / suma
                    var x = if (corta) (w - u * suma - g * (fila.size - 1)) / 2 else 0f
                    for (pieza in fila) {
                        val wt = u * pieza.peso
                        val cx = x + wt / 2
                        val p = if (izquierda) cx / w else 1 - cx / w
                        val dy = arco * p * p
                        val grados = Math.toDegrees(atan(2.0 * arco * p / w)).toFloat() * (if (izquierda) 1 else -1)
                        val (bw, bh) = tamanoDe(d, pieza, wt, alto, extra)
                        val px = cx - w / 2
                        val py = y + alto / 2 + dy - total / 2
                        salida += TeclaColocada(pieza, null, ri,
                            (px * cos(a) - py * sin(a)).toFloat() + w / 2, (px * sin(a) + py * cos(a)).toFloat() + total / 2,
                            bw, bh, grados + giro)
                        x += wt + g
                    }
                    y += alto + m.filas
                }
                return salida
            }

            val altoLibreCentro = { alto: Float -> alto - AIRE_ARRIBA - AIRE_ABAJO }
            var w = (ancho * .381f).coerceAtMost(GeometriaTeclado.MITAD_MAXIMA_DP.toFloat())
            val columna = d.centro.diametro + 12f
            var izq = mitad(true, w)
            var der = mitad(false, w)
            var borde = margen
            for (vuelta in 0 until 16) {
                // La esquina girada no se sale de la pantalla ni entra en la columna del centro.
                val salida = maxOf(-minX(izq), maxX(der) - w)
                borde = maxOf(margen, salida + 1f)
                val adentro = maxOf(maxX(izq), w - minX(der))
                val pasa = borde + adentro - (ancho - columna) / 2
                if (pasa <= 0f) break
                w -= pasa + .5f
                izq = mitad(true, w)
                der = mitad(false, w)
            }
            val arriba = minOf(minY(izq), minY(der))
            val alto = maxOf(maxY(izq), maxY(der)) - arriba + AIRE_ARRIBA + AIRE_ABAJO
            val teclas = izq.map { it.copy(cx = it.cx + borde, cy = it.cy - arriba + AIRE_ARRIBA) } +
                der.map { it.copy(cx = it.cx + ancho - borde - w, cy = it.cy - arriba + AIRE_ARRIBA) }

            val libre = altoLibreCentro(alto)
            // Se decide sin lo que estira la barrita: mientras se arrastra no aparece ni desaparece un botón.
            val botones = TecladoDividido.centro(libre - extra * altos.size)
            var hueco = 12f
            var lado = d.centro.diametro
            if (botones.size * lado + (botones.size - 1) * hueco > libre) {
                hueco = TecladoDividido.HUECO_CENTRO_DP
                lado = minOf(lado, (libre - (botones.size - 1) * hueco) / botones.size)
            }
            val alzada = botones.size * lado + (botones.size - 1) * hueco
            val y0 = AIRE_ARRIBA + (libre - alzada) / 2
            val centro = botones.mapIndexed { i, accion ->
                TeclaColocada(null, accion, i, ancho / 2, y0 + i * (lado + hueco) + lado / 2, lado, lado, 0f)
            }
            return TableroCalculado(d, ancho, alto, separar(teclas, m) + centro)
        }

        // ---------- Teléfono cerrado: un solo bloque ----------

        private fun filasCerradas(filas: List<List<String>>, simbolos: Boolean): List<List<PiezaDividida>> =
            filas.mapIndexed { i, fila ->
                val letras = fila.map { PiezaDividida.Letra(it) }
                when {
                    i != filas.lastIndex -> letras
                    simbolos -> letras + PiezaDividida.Borrar(3f)
                    else -> listOf(PiezaDividida.Mayuscula(1.5f)) + letras + PiezaDividida.Borrar(1.5f)
                }
            } + listOf(listOf(
                PiezaDividida.Simbolos(1.45f), PiezaDividida.Globo(1f), PiezaDividida.Coma(1f),
                PiezaDividida.Espacio(3.65f), PiezaDividida.Punto(1f), PiezaDividida.Intro(1.9f),
            ))

        private fun cerrado(
            d: DisenoTeclado, ancho: Float, m: Medidas, aire: Float, filas: List<List<String>>,
            conNumeros: Boolean, simbolos: Boolean, extra: Float,
        ): TableroCalculado {
            val g = (4f * aire).coerceAtLeast(2f)
            val h = m.alto + extra
            val renglones = filasCerradas(filas, simbolos)

            fun bloque(a: Float): List<TeclaColocada> {
                val salida = mutableListOf<TeclaColocada>()
                val medio = a / 2
                val tangente = tan(Math.toRadians(m.inclinacion.toDouble())).toFloat()
                var y = 0f
                renglones.forEachIndexed { ri, fila ->
                    val ultima = ri == renglones.lastIndex
                    val alto = if (conNumeros && ri == 0) .82f * m.alto + extra else h
                    val inclinada = m.inclinacion > 0 && !ultima
                    // Las dos mitades inclinadas se acercan por arriba: se abre un poco la costura del medio.
                    val costura = if (inclinada) (alto * sin(Math.toRadians(m.inclinacion.toDouble())).toFloat() - g + 2).coerceAtLeast(0f) else 0f
                    val u = (a - costura - 9 * g) / 10
                    val suma = fila.sumOf { it.peso.toDouble() }.toFloat()
                    val largo = u * suma + g * (suma - 1)
                    // Todo lo inclinado baja hacia el medio: la fila de abajo se aparta lo justo para que no la tape.
                    if (ultima && m.inclinacion > 0) y = maxOf(y, maxY(salida) + 3f)
                    var x = (a - costura - largo) / 2
                    for (pieza in fila) {
                        val w = u * pieza.peso + g * (pieza.peso - 1)
                        var cx = x + w / 2
                        val lejos = cx - (a - costura) / 2
                        var dy = 0f
                        var grados = 0f
                        if (inclinada) {
                            val lado = when { abs(lejos) < 2f -> 0; lejos < 0 -> -1; else -> 1 }
                            dy = (a * .2513f - abs(lejos)) * tangente
                            grados = -lado * m.inclinacion
                            cx += when (lado) { -1 -> 0f; 0 -> costura / 2; else -> costura }
                        } else if (m.arco > 0) {
                            val t = (cx - medio) / medio
                            dy = m.arco * (t * t - .5f)
                            grados = Math.toDegrees(atan(2.0 * m.arco * t / medio)).toFloat()
                        }
                        val (bw, bh) = tamanoDe(d, pieza, w, alto, extra)
                        salida += TeclaColocada(pieza, null, ri, cx, y + alto / 2 + dy, bw, bh, grados)
                        x += w + g
                    }
                    y += alto + m.filas
                }
                return salida
            }

            var a = ancho
            var teclas = bloque(a)
            for (vuelta in 0 until 8) {
                val pasa = maxOf(-minX(teclas), maxX(teclas) - a)
                if (pasa <= (ancho - a) / 2 + .01f) break
                a = ancho - 2 * pasa - .5f
                teclas = bloque(a)
            }
            val arriba = minY(teclas)
            return TableroCalculado(d, ancho, maxY(teclas) - arriba + AIRE_ARRIBA + AIRE_ABAJO,
                separar(teclas, m).map { it.copy(cx = it.cx + (ancho - a) / 2, cy = it.cy - arriba + AIRE_ARRIBA) })
        }

        /**
         * En un arco o una inclinación, dos teclas vecinas giradas distinto se acercan por una punta (más cuanto más
         * altas son). Si llegan a rozarse, se adelgazan un poco las dos: de ancho si son de la misma fila, de alto si no.
         */
        private fun separar(teclas: List<TeclaColocada>, m: Medidas): List<TeclaColocada> {
            if (m.arco <= 0 && m.inclinacion <= 0) return teclas
            val lista = teclas.toMutableList()
            for (vuelta in 0 until 10) {
                var roces = 0
                for (i in lista.indices) for (j in 0 until i) {
                    val a = lista[i]
                    val b = lista[j]
                    if (abs(a.fila - b.fila) > 1) continue
                    val falta = AIRE_MINIMO - separacion(a, b)
                    if (falta <= .05f) continue
                    roces++
                    val menos = falta / 2 + .1f
                    if (a.fila == b.fila) {
                        lista[i] = a.copy(ancho = a.ancho - menos)
                        lista[j] = b.copy(ancho = b.ancho - menos)
                    } else {
                        lista[i] = a.copy(alto = a.alto - menos)
                        lista[j] = b.copy(alto = b.alto - menos)
                    }
                }
                if (roces == 0) break
            }
            return lista
        }

        /** Aire entre dos teclas giradas (negativo si se tapan), por ejes separadores. */
        internal fun separacion(a: TeclaColocada, b: TeclaColocada): Float {
            if (hypot(a.cx - b.cx, a.cy - b.cy) > (hypot(a.ancho, a.alto) + hypot(b.ancho, b.alto)) / 2 + AIRE_MINIMO) return Float.MAX_VALUE
            val pa = a.esquinas()
            val pb = b.esquinas()
            var mayor = -Float.MAX_VALUE
            for (grados in floatArrayOf(a.grados, a.grados + 90, b.grados, b.grados + 90)) {
                val r = Math.toRadians(grados.toDouble())
                val c = cos(r).toFloat()
                val s = sin(r).toFloat()
                val ejeA = pa.map { it.first * c + it.second * s }
                val ejeB = pb.map { it.first * c + it.second * s }
                mayor = maxOf(mayor, maxOf(ejeB.min() - ejeA.max(), ejeA.min() - ejeB.max()))
            }
            return mayor
        }

        private fun minX(t: List<TeclaColocada>) = t.minOf { k -> k.esquinas().minOf { it.first } }
        private fun maxX(t: List<TeclaColocada>) = t.maxOf { k -> k.esquinas().maxOf { it.first } }
        private fun minY(t: List<TeclaColocada>) = t.minOf { k -> k.esquinas().minOf { it.second } }
        private fun maxY(t: List<TeclaColocada>) = t.maxOf { k -> k.esquinas().maxOf { it.second } }
    }
}
