package com.titanskeyboard.keyboard

import org.junit.Assert.*
import org.junit.Test

/** Pruebas de la v0.2.1 (auditoría del 16 de diciembre de 2026): M-1. */
class ZonaTactilTest {
    // ---------- M-1: toques en los huecos ----------

    @Test fun celdasTactilesDibujanIgualQueLasTeclasConMargenesDeAntes() {
        val ancho = 1000f
        val mitad = 4f
        val pesos = listOf(1.42f) + List(7) { 1f } + listOf(1.42f)
        val celdas = ZonaTactil.celdas(ancho, pesos, mitad, 0f, 100f, 5f)
        assertEquals(ancho, celdas.last().der, .01f)
        val suma = pesos.sum()
        celdas.zip(pesos).forEach { (celda, peso) ->
            // Antes: (ancho − márgenes de todas las teclas) × peso / suma.
            val antes = (ancho - 2 * mitad * pesos.size) * peso / suma
            val dibujo = ZonaTactil.dibujo(celda, mitad, 5f)
            assertEquals(antes, dibujo.der - dibujo.izq, .01f)
            assertEquals(100f, dibujo.abajo - dibujo.arriba, .01f)
        }
    }

    @Test fun unToqueEnElHuecoVaALaTeclaMasCercanaDeSuMismaFila() {
        val mitad = 4f
        val vertical = 5f
        val pesos = List(10) { 1f }
        val celdas = ZonaTactil.celdas(400f, pesos, mitad, 0f, 50f, vertical)
        val dibujos = celdas.map { ZonaTactil.dibujo(it, mitad, vertical) }
        var huecos = 0
        var y = 0.25f
        while (y < 60f) {
            var x = 0.25f
            while (x < 400f) {
                val tocada = ZonaTactil.teclaTocada(celdas, x, y)
                assertNotNull("($x, $y) sin tecla", tocada)
                if (dibujos.none { it.contiene(x, y) }) huecos++
                assertEquals("($x, $y)", ZonaTactil.teclaMasCercana(dibujos, x, y), tocada)
                x += 0.5f
            }
            y += 0.5f
        }
        assertTrue(huecos > 0)
        // El hueco entre filas se reparte a la mitad: la franja de esta fila termina en su propio borde.
        assertNull(ZonaTactil.teclaTocada(celdas, 10f, 60f))
    }
}
