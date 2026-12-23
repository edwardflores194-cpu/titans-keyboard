package com.titanskeyboard.keyboard

import org.junit.Assert.*
import org.junit.Test

class DisenoTecladoTest {
    @Test fun barraTieneOrdenAprobadoYEtiquetasDistintas() {
        assertEquals(
            // v0.2.8: Emoji junto al engranaje; Ampliar y Privado pasaron a Ajustes (la pastilla de estilo va antes de IA).
            listOf("AJUSTES", "EMOJI", "IA", "TRADUCIR", "ESCUCHAR", "HABLAR", "DICTAR"), // 1.5.0: Hablar con la IA
            AccionTeclado.entries.map { it.name },
        )
        assertEquals(7, AccionTeclado.entries.map { it.etiqueta }.distinct().size)
        assertEquals(7, AccionTeclado.entries.map { it.icono }.distinct().size)
    }

    @Test fun filasEscalanEnFoldConNumerosMasBajosYEnieCercaDelAnchoCompleto() {
        val cerrado = ProporcionesTeclado.para(360, 800)
        val abierto = ProporcionesTeclado.para(720, 800)
        val apaisado = ProporcionesTeclado.para(720, 390)
        assertTrue(cerrado.alturaNumeros < cerrado.altura)
        assertTrue(abierto.alturaNumeros < abierto.altura)
        assertTrue(apaisado.altura < abierto.altura)
        assertTrue(abierto.margen > cerrado.margen)
        assertEquals(1f, ProporcionesTeclado.anchoFila(0, Idioma.ES, false), 0f)
        assertEquals(.97f, ProporcionesTeclado.anchoFila(2, Idioma.ES, false), 0f)
        assertEquals(.91f, ProporcionesTeclado.anchoFila(2, Idioma.EN, false), 0f)
        val pesos = ProporcionesTeclado.barraInferior
        // v0.2.8: [!#1] [globo] [,] [espacio] [.] [Intro]; sin emoji ni «elegir teclado»; el espacio es la más ancha.
        assertEquals(listOf(1.3f, 1.1f, 1f, 5f, 1f, 1.5f), pesos)
        assertEquals(pesos.max(), pesos[3], 0f)
        assertTrue(pesos[3] / pesos.sum() in .38f.. .48f)
    }

    @Test fun hapticaSuavePorDefectoYCuatroNivelesOrdenados() {
        assertEquals(NivelHaptico.SUAVE, NivelHaptico.leer(null))
        assertEquals(NivelHaptico.SUAVE, NivelHaptico.leer("valor desconocido"))
        NivelHaptico.entries.forEach { assertEquals(it, NivelHaptico.leer(it.name)) }
        assertEquals(listOf(null, 35L, 42L, 49L), NivelHaptico.entries.map { it.duracionActiva(true) })
    }

    @Test fun hapticaNoEmitePulsoConAjusteApagadoODatosDesconocidos() {
        NivelHaptico.entries.forEach { nivel ->
            assertNull(nivel.duracionActiva(false))
            assertNull(nivel.duracionActiva(null))
        }
    }

    @Test fun espacioConservaToqueYArrastraCursorEnAmbosSentidos() {
        val arrastre = ArrastreEspacio(14f, 12f)
        arrastre.iniciar(50f, 4f)
        assertEquals(0, arrastre.mover(59f, 9f))
        assertFalse(arrastre.moviendo)
        assertEquals(0, arrastre.mover(65f, 23f))
        assertFalse(arrastre.moviendo)
        assertEquals(2, arrastre.mover(75f, 6f))
        assertTrue(arrastre.moviendo)
        assertEquals(-2, arrastre.mover(49f, 6f))
        arrastre.iniciar(50f, 4f)
        assertFalse(arrastre.moviendo)
    }
}
