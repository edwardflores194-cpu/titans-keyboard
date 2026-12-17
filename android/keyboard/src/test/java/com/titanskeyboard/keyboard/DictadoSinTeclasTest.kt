package com.titanskeyboard.keyboard

import org.junit.Assert.*
import org.junit.Test

/** v0.2.3 · A, B y C1: dictado sin teclas, animación y Escuchar con lo copiado. */
class DictadoSinTeclasTest {
    @Test fun lasTeclasSeEscondenDesdeElDictadoHastaInsertar() {
        // Preparando, grabando, finalizando y revisión: zona de voz en lugar de teclas.
        assertTrue(ModoVoz.activa(true, true, capturando = true, finalizando = false, enRevision = false))
        assertTrue(ModoVoz.activa(true, true, capturando = false, finalizando = true, enRevision = false))
        assertTrue(ModoVoz.activa(true, true, capturando = false, finalizando = false, enRevision = true))
        assertFalse(ModoVoz.teclasVisibles(vozActiva = true, enRevision = true, ampliado = false))
        // Escribiendo normal: teclas.
        assertFalse(ModoVoz.activa(true, true, capturando = false, finalizando = false, enRevision = false))
        assertTrue(ModoVoz.teclasVisibles(vozActiva = false, enRevision = false, ampliado = false))
    }

    @Test fun elBotonTecladoDevuelveLasTeclas() {
        // Tras «Teclado» (sinTeclas = false) se ven las teclas aunque siga el dictado o la revisión.
        assertFalse(ModoVoz.activa(true, false, capturando = true, finalizando = false, enRevision = false))
        assertTrue(ModoVoz.teclasVisibles(vozActiva = false, enRevision = true, ampliado = false))
        // El teclado integrado sin dictado avanzado se queda como antes.
        assertFalse(ModoVoz.activa(false, true, capturando = true, finalizando = false, enRevision = false))
    }

    @Test fun lasTeclasNuncaSeQuedanEscondidas() {
        // Insertar, Cancelar, Cerrar, un dictado Directo que terminó o un error: listo y sin revisión.
        assertFalse(ModoVoz.sigueSinTeclas(sinTeclas = true, listo = true, enRevision = false))
        assertTrue(ModoVoz.sigueSinTeclas(sinTeclas = true, listo = true, enRevision = true))
        assertTrue(ModoVoz.sigueSinTeclas(sinTeclas = true, listo = false, enRevision = false))
        assertFalse(ModoVoz.sigueSinTeclas(sinTeclas = false, listo = false, enRevision = false))
    }

    @Test fun elTecladoNoCambiaDeAlto() {
        // La revisión ocupa lo mismo que las teclas, menos el mensaje y los botones.
        assertEquals(500, ModoVoz.altoRevision(alturaTeclas = 596, fijo = 96, minimo = 84))
        assertEquals(84, ModoVoz.altoRevision(alturaTeclas = 120, fijo = 96, minimo = 84))
        val medidas = ProporcionesTeclado.para(400, 800)
        assertEquals(medidas.alturaNumeros + 4 * medidas.altura + 5 * medidas.separacionVertical,
            ModoVoz.alturaEstimada(medidas))
    }

    @Test fun laAnimacionQuedaEnSuRangoYQuietaSinMovimiento() {
        for (estado in EstadoVoz.entries) for (i in 0 until OndaVoz.BARRAS) for (nivel in listOf(0f, .5f, 1f, 3f)) {
            for (fase in listOf(0f, .37f, 12.5f)) {
                val valor = OndaVoz.altura(i, estado, nivel, fase, quieta = false)
                assertTrue("$estado $i $nivel", valor in .08f..1f)
                // Quieta: no depende ni del tiempo ni de la voz.
                assertEquals(OndaVoz.altura(i, estado, 0f, 0f, true), OndaVoz.altura(i, estado, nivel, fase, true), 0f)
            }
        }
        // Más voz, barras más altas (en el centro).
        val centro = OndaVoz.BARRAS / 2
        assertTrue(OndaVoz.altura(centro, EstadoVoz.ESCUCHANDO, 1f, 0f, false) >
            OndaVoz.altura(centro, EstadoVoz.ESCUCHANDO, 0f, 0f, false))
        // Simétrica y más brillante al centro.
        assertEquals(OndaVoz.opacidad(0), OndaVoz.opacidad(OndaVoz.BARRAS - 1), 1e-6f)
        assertTrue(OndaVoz.opacidad(centro) > OndaVoz.opacidad(0))
    }

    @Test fun elNivelSeSuavizaSinSalirseDelRango() {
        var nivel = 0f
        repeat(40) { nivel = OndaVoz.suavizar(nivel, 1f) }
        assertTrue(nivel in .95f..1f)
        repeat(80) { nivel = OndaVoz.suavizar(nivel, 0f) }
        assertTrue(nivel in 0f..0.05f)
        assertEquals(1f, OndaVoz.suavizar(1f, 5f), 0f)
    }

    @Test fun escucharLeeLoCopiadoSoloSiSePuede() {
        assertEquals(LecturaCopiada.Resultado.Leer("Hola, ¿vienes?"), LecturaCopiada.decidir(" Hola, ¿vienes? ", false))
        assertEquals(LecturaCopiada.Resultado.SinTexto, LecturaCopiada.decidir(null, false))
        assertEquals(LecturaCopiada.Resultado.SinTexto, LecturaCopiada.decidir("  ", false))
        assertEquals(LecturaCopiada.Resultado.Sensible, LecturaCopiada.decidir("Clave1234", true))
        assertEquals(LecturaCopiada.Resultado.Largo, LecturaCopiada.decidir("x".repeat(12_001), false))
    }

    @Test fun adivinaElIdiomaDeLoQueVaALeer() {
        assertEquals(Idioma.ES, DetectorIdioma.de("Hola, ¿cómo estás? Nos vemos mañana en la oficina"))
        assertEquals(Idioma.EN, DetectorIdioma.de("Hello, are you coming to the meeting with your team?"))
        assertEquals(Idioma.ES, DetectorIdioma.de("Marisol Kalindra Acme"))
        assertEquals(Idioma.EN, DetectorIdioma.de("Marisol Kalindra Acme", Idioma.EN))
    }
}
