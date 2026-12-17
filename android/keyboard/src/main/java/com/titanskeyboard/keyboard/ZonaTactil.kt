package com.titanskeyboard.keyboard

/**
 * Zonas táctiles de una fila de teclas (v0.2.1, hallazgo M-1).
 *
 * Antes cada tecla tenía márgenes y el hueco entre teclas no pertenecía a ninguna: un toque rápido ahí
 * se perdía. Ahora cada tecla ocupa toda su celda (márgenes en cero) y solo su fondo se dibuja más
 * adentro, con el mismo hueco de antes. Así el dibujo no cambia y el hueco se reparte a la mitad entre
 * las dos teclas vecinas, que es lo mismo que mandar el toque a la tecla más cercana de esa misma fila.
 * Los huecos entre filas también quedan repartidos a la mitad: un toque nunca salta a una fila lejana.
 */
internal data class Caja(val izq: Float, val arriba: Float, val der: Float, val abajo: Float) {
    fun contiene(x: Float, y: Float) = x >= izq && x < der && y >= arriba && y < abajo

    fun distancia2(x: Float, y: Float): Float {
        val dx = maxOf(izq - x, 0f, x - der)
        val dy = maxOf(arriba - y, 0f, y - abajo)
        return dx * dx + dy * dy
    }
}

internal object ZonaTactil {
    /**
     * Celdas táctiles de una fila como las reparte LinearLayout: cada tecla mide de base el hueco
     * completo (2 × [mitad]) y el resto del ancho se reparte por peso.
     */
    fun celdas(ancho: Float, pesos: List<Float>, mitad: Float, arriba: Float, alto: Float, mitadVertical: Float): List<Caja> {
        val suma = pesos.sum()
        val libre = ancho - 2 * mitad * pesos.size
        var x = 0f
        return pesos.map { peso ->
            val celda = 2 * mitad + libre * peso / suma
            Caja(x, arriba, x + celda, arriba + alto + 2 * mitadVertical).also { x += celda }
        }
    }

    /** Lo que se ve de la tecla: la celda menos el hueco de cada lado. */
    fun dibujo(celda: Caja, mitad: Float, mitadVertical: Float) =
        Caja(celda.izq + mitad, celda.arriba + mitadVertical, celda.der - mitad, celda.abajo - mitadVertical)

    /** Tecla dibujada más cercana al punto (dentro de la fila que recibió el toque). */
    fun teclaMasCercana(dibujos: List<Caja>, x: Float, y: Float): Int? =
        dibujos.indices.minByOrNull { dibujos[it].distancia2(x, y) }

    /** Tecla cuya zona táctil recibe el toque. */
    fun teclaTocada(celdas: List<Caja>, x: Float, y: Float): Int? =
        celdas.indexOfFirst { it.contiene(x, y) }.takeIf { it >= 0 }
}
