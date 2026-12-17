package com.titanskeyboard.keyboard

import org.junit.Assert.*
import org.junit.Test

class PulsacionesEscrituraTest {
    @Test fun dosPulgaresEnLaMismaTeclaProducenDosClicsEnOrdenDeSuelta() {
        val tecla = PulsacionesEscritura()
        tecla.iniciar(3, 9)
        tecla.iniciar(17, 9)
        assertEquals(2, tecla.cantidad)
        assertTrue(tecla.soltar(17, 9, dentro = true))
        assertFalse(tecla.soltar(17, 9, dentro = true))
        assertEquals(1, tecla.cantidad)
        assertTrue(tecla.soltar(3, 9, dentro = true))
        assertEquals(0, tecla.cantidad)
    }

    @Test fun cancelarUnPunteroNoPierdeElOtro() {
        val tecla = PulsacionesEscritura()
        tecla.iniciar(0, 9)
        tecla.iniciar(31, 9)
        tecla.cancelar(0)
        assertFalse(tecla.soltar(0, 9, dentro = true))
        assertTrue(tecla.soltar(31, 9, dentro = true))
        tecla.iniciar(0, 9)
        tecla.iniciar(31, 9)
        assertFalse(tecla.soltar(31, 9, dentro = false))
        assertTrue(tecla.soltar(0, 9, dentro = true))
    }

    @Test fun cambioDeEditorCancelacionYResultadosDuplicadosNoEscriben() {
        val tecla = PulsacionesEscritura()
        tecla.iniciar(1, 9)
        assertFalse(tecla.soltar(1, 10, dentro = true))
        assertFalse(tecla.soltar(1, 9, dentro = true))
        tecla.iniciar(1, 10)
        tecla.iniciar(4, 10)
        tecla.cancelarTodas()
        assertEquals(0, tecla.cantidad)
        assertFalse(tecla.soltar(4, 10, dentro = true))
        assertFalse(tecla.soltar(1, 10, dentro = true))
        tecla.iniciar(1, 10)
        assertTrue(tecla.soltar(1, 10, dentro = true))
    }

    @Test fun holguraRetieneElToqueOriginalPeroUnaSalidaAmpliaSeRechaza() {
        assertFalse(dentroDeTecla(-1f, 18f, 32, 36, margen = 0f))
        assertTrue(dentroDeTecla(-1f, 18f, 32, 36, margen = 4f))
        assertTrue(dentroDeTecla(34f, 18f, 32, 36, margen = 4f))
        assertFalse(dentroDeTecla(36f, 18f, 32, 36, margen = 4f))
        assertFalse(dentroDeTecla(16f, 41f, 32, 36, margen = 4f))
    }
}
