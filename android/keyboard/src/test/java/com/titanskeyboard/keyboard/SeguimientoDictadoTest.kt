package com.titanskeyboard.keyboard

import org.junit.Assert.*
import org.junit.Test

class SeguimientoDictadoTest {
    @Test fun siguePorDefectoYConservaElPuntoDeLecturaHastaVolver() {
        val seguimiento = SeguimientoDictado()
        assertNull(seguimiento.ancla)
        seguimiento.desplazar(puedeBajar = true, caracter = 42, desplazamiento = 7)
        assertEquals(AnclaLectura(42, 7), seguimiento.ancla)
        seguimiento.volverAlFinal()
        assertNull(seguimiento.ancla)
    }

    @Test fun volverManualmenteAlFinalReactivaElSeguimiento() {
        val seguimiento = SeguimientoDictado()
        seguimiento.desplazar(puedeBajar = true, caracter = 5, desplazamiento = 1)
        seguimiento.desplazar(puedeBajar = false, caracter = 93, desplazamiento = 0)
        assertNull(seguimiento.ancla)
    }

    @Test fun elPanelDirectoConservaFrasesConfirmadasYActualizaSoloElParcial() {
        val sesion = SesionDictado()
        val escritos = mutableListOf<String>()
        val captura = sesion.iniciar(true, ModoDictado.DIRECTO, AnclaDictado(0))!!
        sesion.graba(captura, 0)
        assertTrue(sesion.confirmar(captura, SegmentoDictado(0, "Primera frase"), escritos::add))
        sesion.parcial(captura, "segunda")
        assertEquals("Primera frase segunda", sesion.texto)
        assertTrue(sesion.confirmar(captura, SegmentoDictado(0, "Primera frase"), escritos::add))
        sesion.parcial(captura, "última")
        assertEquals("Primera frase última", sesion.texto)
        assertEquals(listOf("Primera frase"), escritos)
        sesion.invalidar()
        assertEquals("", sesion.texto)
    }
}
