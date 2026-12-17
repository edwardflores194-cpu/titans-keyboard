package com.titanskeyboard.keyboard

import org.junit.Assert.*
import org.junit.Test

class PulsacionTeclaTest {
    @Test fun aceptaUnaSolaVezElPunteroOriginalEnElEditorOriginal() {
        val toque = PulsacionTecla()
        toque.iniciar(3, 7)
        assertTrue(toque.activa(3))
        assertFalse(toque.activa(4))
        assertTrue(toque.finalizar(3, 7, dentro = true))
        assertFalse(toque.finalizar(3, 7, dentro = true))
        toque.iniciar(3, 7)
        assertFalse(toque.finalizar(4, 7, dentro = true))
        assertFalse(toque.finalizar(3, 7, dentro = true))
    }

    @Test fun salidaYCambioDeEditorInvalidanElToque() {
        val toque = PulsacionTecla()
        toque.iniciar(0, 7)
        assertFalse(toque.finalizar(0, 7, dentro = false))
        toque.iniciar(0, 7)
        assertFalse(toque.finalizar(0, 8, dentro = true))
        assertFalse(toque.finalizar(0, 7, dentro = true))
    }

    @Test fun pulsacionLargaArrastreOCancelacionNoSeConviertenEnClic() {
        val toque = PulsacionTecla()
        repeat(3) {
            toque.iniciar(0, 7)
            toque.cancelar()
            assertFalse(toque.finalizar(0, 7, dentro = true))
        }
        toque.iniciar(1, 7)
        assertTrue(toque.finalizar(1, 7, dentro = true))
    }

    @Test fun mayusculasCambianContenidoYVariantesConLaMismaDistribucion() {
        val teclas = Teclas()
        val base = teclas.filasBase()
        teclas.cambiarMayusculas()
        assertEquals(base, teclas.filasBase())
        assertEquals("Ñ", teclas.rotulo("ñ"))
        assertEquals("Á", teclas.variantes(teclas.rotulo("a")).first())
        assertTrue(teclas.escribioLetra())
        assertEquals(base, teclas.filasBase())
        assertEquals("ñ", teclas.rotulo("ñ"))
        assertEquals("á", teclas.variantes(teclas.rotulo("a")).first())
    }
}
