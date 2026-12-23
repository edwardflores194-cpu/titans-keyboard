package com.titanskeyboard.keyboard.hablar

/** Un rectángulo en dp. */
internal data class Caja(val x: Float, val y: Float, val ancho: Float, val alto: Float) {
    val derecha get() = x + ancho
    val abajo get() = y + alto
    fun toca(otra: Caja) = x < otra.derecha && otra.x < derecha && y < otra.abajo && otra.y < abajo
}

/**
 * 1.5.0 · Dónde va cada cosa del panel, en dp y sin Android. El panel mide lo mismo que el teclado que tapa, en cualquier
 * pantalla: sin texto, el orbe grande al centro; con texto y ancho de sobra, orbe a la izquierda y texto a la derecha; con
 * texto y pantalla angosta, orbe pequeño arriba y el texto debajo.
 */
internal data class DisposicionHablar(
    val orbeX: Float, val orbeY: Float, val radio: Float,
    val estado: Caja, val texto: Caja?, val boton: Caja?, val equis: Caja,
    /** El estado va centrado (bajo el orbe) o a la izquierda (junto a él). */
    val centrado: Boolean,
    /** 1.5.0 · «Usar mis palabras», a la derecha del botón principal. */
    val boton2: Caja? = null,
    /** 1.5.0 · «Mirar»: arriba a la izquierda con el orbe grande; si no, junto a la X. null: no cabe (se pide de voz). */
    val mirar: Caja? = null,
) {
    companion object {
        const val EQUIS = 48f
        const val BOTON = 48f
        const val MIRAR = 72f
        private const val AIRE = 8f

        /** [altoEstado]: lo que piden las dos líneas de estado con la letra de Android que tenga la persona. */
        fun calcular(ancho: Float, alto: Float, altoEstado: Float, conTexto: Boolean, conBoton: Boolean, conDos: Boolean = false): DisposicionHablar {
            val d = conMirar(calcular(ancho, alto, altoEstado, conTexto, conBoton))
            val uno = d.boton
            if (!conDos || uno == null) return d
            // Los dos en la misma fila, sin quitarle sitio al texto: el segundo es más ancho porque dice más.
            val x = if (d.centrado || d.texto == null || uno.x > d.texto.x) AIRE else uno.x
            val fila = minOf(ancho - x - AIRE, 380f)
            val desde = if (x == AIRE) (ancho - fila) / 2 else x
            val primero = (fila - AIRE) * .4f
            return d.copy(boton = uno.copy(x = desde, ancho = primero),
                boton2 = uno.copy(x = desde + primero + AIRE, ancho = fila - AIRE - primero))
        }

        private fun conMirar(d: DisposicionHablar): DisposicionHablar {
            if (d.centrado) {
                val caja = Caja(4f, 4f, MIRAR, EQUIS)
                val dx = d.orbeX - caja.derecha
                val dy = d.orbeY - caja.abajo
                return if (dx > 0 && dy > 0 && dx * dx + dy * dy < d.radio * d.radio) d else d.copy(mirar = caja)
            }
            val caja = Caja(d.equis.x - MIRAR, d.equis.y, MIRAR, EQUIS)
            if (!caja.toca(d.estado)) return d.copy(mirar = caja)
            val estado = d.estado.copy(ancho = d.estado.ancho - MIRAR)
            return if (estado.ancho < 90f) d else d.copy(estado = estado, mirar = caja)
        }

        private fun calcular(ancho: Float, alto: Float, altoEstado: Float, conTexto: Boolean, conBoton: Boolean): DisposicionHablar {
            val equis = Caja(ancho - EQUIS - 4f, 4f, EQUIS, EQUIS)
            val pie = if (conBoton) BOTON + AIRE else 0f
            val bajo = alto < 250f
            if (ancho >= 1.5f * alto && (conTexto || bajo)) {
                val columna = minOf(ancho * .36f, alto * 1.1f)
                val radio = minOf(columna * .36f, alto * .34f)
                val x = columna + AIRE
                val libre = ancho - x - AIRE
                val alturaEstado = minOf(altoEstado, alto - pie - 2 * AIRE)
                val estado = if (conTexto) Caja(x, AIRE, equis.x - x - AIRE, alturaEstado)
                else Caja(x, ((alto - pie - alturaEstado) / 2).coerceAtLeast(AIRE), equis.x - x - AIRE, alturaEstado)
                val boton = if (conBoton) Caja(x, alto - BOTON - AIRE, minOf(libre, 220f), BOTON) else null
                val desde = maxOf(estado.abajo, equis.abajo) + 4f
                val hasta = (boton?.y ?: alto) - AIRE
                return DisposicionHablar(columna / 2, alto / 2, radio, estado,
                    if (conTexto) Caja(x, desde, libre, (hasta - desde).coerceAtLeast(0f)) else null, boton, equis, centrado = false)
            }
            val boton = if (conBoton) minOf(ancho - 2 * AIRE, 220f).let { Caja((ancho - it) / 2, alto - BOTON - AIRE, it, BOTON) } else null
            val fondo = alto - pie - AIRE
            if (conTexto) {
                val radio = minOf(34f, alto * .13f, ancho * .11f)
                val fila = maxOf(2 * radio + 14f, minOf(altoEstado, alto * .35f), EQUIS)
                val cx = AIRE + radio * 1.35f
                val x = cx + radio * 1.35f + 4f
                val estado = Caja(x, 4f, equis.x - x - 4f, fila)
                val desde = fila + 8f
                return DisposicionHablar(cx, 4f + fila / 2, radio, estado, Caja(AIRE, desde, ancho - 2 * AIRE, (fondo - desde).coerceAtLeast(0f)),
                    boton, equis, centrado = false)
            }
            val estado = Caja(AIRE, fondo - altoEstado, ancho - 2 * AIRE, altoEstado)
            val radio = minOf(ancho * .32f, (estado.y - 4f) / 2 * .84f).coerceAtLeast(16f)
            return DisposicionHablar(ancho / 2, estado.y / 2 + 2f, radio, estado, null, boton, equis, centrado = true)
        }
    }
}
