package com.titanskeyboard.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.2.10 · Parte 2: reglas del teclado dividido («Opción B»), sin teléfono. */
class TecladoDivididoTest {
    private fun texto(fila: FilaDividida): List<String> = fila.piezas.map {
        when (it) {
            is PiezaDividida.Letra -> it.texto
            is PiezaDividida.Mayuscula -> "⇧"
            is PiezaDividida.Borrar -> "⌫"
            is PiezaDividida.Simbolos -> "!#1"
            is PiezaDividida.Globo -> "globo"
            is PiezaDividida.Coma -> ","
            is PiezaDividida.Espacio -> "espacio"
            is PiezaDividida.Punto -> "."
            is PiezaDividida.Intro -> "intro"
        }
    }

    /** Lo que tiene el teclado normal (TecladoVista.dibujarTeclas): filas, mayúscula, borrar y la fila de abajo. */
    private fun normal(teclas: Teclas): List<String> =
        teclas.filasBase().flatten() + (if (teclas.simbolos) emptyList() else listOf("⇧")) +
            listOf("⌫", "!#1", "globo", ",", "espacio", ".", "intro")

    private fun teclas(idioma: Idioma, simbolos: Boolean) = Teclas().apply {
        elegirIdioma(idioma)
        if (simbolos) cambiarSimbolos()
    }

    @Test fun losBotonesDelCentroVanDeArribaAAbajoIaEmojiEscucharMicrofono() {
        assertEquals(listOf(AccionTeclado.IA, AccionTeclado.EMOJI, AccionTeclado.ESCUCHAR, AccionTeclado.DICTAR),
            TecladoDividido.CENTRO)
        // De abajo hacia arriba (orden fijo de diseño): micrófono, escuchar, emoji, estrellita.
        assertEquals(listOf(AccionTeclado.DICTAR, AccionTeclado.ESCUCHAR, AccionTeclado.EMOJI, AccionTeclado.IA),
            TecladoDividido.CENTRO.reversed())
    }

    @Test fun lasMitadesEnEspanolSonLasAprobadas() {
        val t = teclas(Idioma.ES, false)
        val m = TecladoDividido.mitades(t.filasBase(), false)
        assertEquals(listOf(
            listOf("1", "2", "3", "4", "5"), listOf("q", "w", "e", "r", "t"), listOf("a", "s", "d", "f", "g"),
            listOf("⇧", "z", "x", "c", "v", "b"), listOf("!#1", "globo", ",", "espacio"),
        ), m.izquierda.map(::texto))
        assertEquals(listOf(
            listOf("6", "7", "8", "9", "0"), listOf("y", "u", "i", "o", "p"), listOf("h", "j", "k", "l", "ñ"),
            listOf("n", "m", "⌫"), listOf("espacio", ".", "intro"),
        ), m.derecha.map(::texto))
    }

    @Test fun enInglesLaDerechaNoTieneÑYSeCentra() {
        val t = teclas(Idioma.EN, false)
        val m = TecladoDividido.mitades(t.filasBase(), false)
        assertEquals(listOf("h", "j", "k", "l"), texto(m.derecha[2]))
        assertEquals(.8f, m.derecha[2].proporcion, .001f)
        assertEquals(listOf("a", "s", "d", "f", "g"), texto(m.izquierda[2]))
        assertEquals(1f, m.izquierda[2].proporcion, .001f)
    }

    @Test fun lasDosMitadesSumanTodasLasTeclasSinPerderNiDuplicar() {
        for (idioma in Idioma.entries) for (simbolos in listOf(false, true)) {
            val t = teclas(idioma, simbolos)
            val m = TecladoDividido.mitades(t.filasBase(), simbolos)
            val todas = (m.izquierda + m.derecha).flatMap(::texto).toMutableList()
            // La barra espaciadora va a propósito en las dos mitades (un pulgar en cada lado).
            assertEquals(2, todas.count { it == "espacio" })
            todas.remove("espacio")
            assertEquals("$idioma símbolos=$simbolos", normal(t).sorted(), todas.sorted())
        }
    }

    @Test fun conSimbolosNoHayMayusculaYElBorrarSigueALaDerecha() {
        val t = teclas(Idioma.ES, true)
        val m = TecladoDividido.mitades(t.filasBase(), true)
        assertFalse(m.izquierda.flatMap(::texto).contains("⇧"))
        assertEquals("⌫", texto(m.derecha[3]).last())
        assertEquals("!#1", texto(m.izquierda.last()).first())
    }

    @Test fun lasDosMitadesTienenLasMismasFilasYLasMismasAlturas() {
        for (idioma in Idioma.entries) {
            val m = TecladoDividido.mitades(teclas(idioma, false).filasBase(), false)
            assertEquals(m.izquierda.size, m.derecha.size)
            assertEquals(m.izquierda.map { it.numeros }, m.derecha.map { it.numeros })
            assertTrue(m.izquierda.first().numeros)
        }
    }

    @Test fun elBorrarLlenaLaFilaDeNMConAnchoNormalParaLasLetras() {
        val m = TecladoDividido.mitades(teclas(Idioma.ES, false).filasBase(), false)
        val fila = m.derecha[3]
        assertEquals(1f, fila.proporcion, .001f)
        assertEquals(1f, fila.piezas[0].peso, .001f)
        assertEquals(1f, fila.piezas[1].peso, .001f)
        // N y M miden lo mismo que Y, U, I, O, P: el borrar ocupa las 3 columnas que sobran.
        assertEquals(5f, fila.piezas.sumOf { it.peso.toDouble() }.toFloat(), .001f)
    }

    @Test fun cuandoSeDivide() {
        // Automático: solo con la pantalla ancha (plegable abierto ≈ 670 a 900 dp; teléfono normal ≈ 360 a 420).
        assertFalse(TecladoDividido.activo(ModoDividido.AUTOMATICO, 0))
        assertFalse(TecladoDividido.activo(ModoDividido.AUTOMATICO, 412))
        assertFalse(TecladoDividido.activo(ModoDividido.AUTOMATICO, 599))
        assertTrue(TecladoDividido.activo(ModoDividido.AUTOMATICO, 600))
        assertTrue(TecladoDividido.activo(ModoDividido.AUTOMATICO, 840))
        assertTrue(TecladoDividido.activo(ModoDividido.SIEMPRE, 360))
        assertTrue(TecladoDividido.activo(ModoDividido.SIEMPRE, 0))
        assertFalse(TecladoDividido.activo(ModoDividido.NUNCA, 840))
    }

    @Test fun deFabricaEsAutomatico() {
        assertEquals(ModoDividido.AUTOMATICO, ModoDividido.de(null))
        assertEquals(ModoDividido.AUTOMATICO, ModoDividido.de("otro"))
        assertEquals(ModoDividido.SIEMPRE, ModoDividido.de("SIEMPRE"))
        assertEquals(ModoDividido.NUNCA, ModoDividido.de("NUNCA"))
        assertEquals("teclado_dividido", ModoDividido.CLAVE)
    }

    @Test fun elCentroCabeConBotonesDeAlMenos48dp() {
        assertTrue(TecladoDividido.ANCHO_CENTRO_DP >= TecladoDividido.ALTO_MINIMO_BOTON_DP)
        // Con las medidas dun plegable abierto, las 5 filas dan para 4 botones de 48 dp o más.
        val medidas = ProporcionesTeclado.para(673, 841)
        val alto = medidas.alturaNumeros + 4 * medidas.altura + 5 * medidas.separacionVertical
        assertTrue("alto=$alto", alto / TecladoDividido.CENTRO.size >= TecladoDividido.ALTO_MINIMO_BOTON_DP)
    }
}
