package com.titanskeyboard.keyboard

import org.junit.Assert.*
import org.junit.Test

/** v0.2.2 · Punto 3: la revisión puede mostrar lo que oyó el motor, antes de las correcciones. */
class TextoDelMotorTest {
    @Test fun guardaElTextoDelMotorJuntoAlCorregido() {
        val sesion = SesionDictado()
        val captura = sesion.iniciar(true)!!
        sesion.graba(captura, 1)
        assertTrue(sesion.confirmar(captura, SegmentoDictado(0, "hola Claude", crudo = "hola lo de")) { false })
        assertTrue(sesion.confirmar(captura, SegmentoDictado(1, "qué tal")) { false })
        sesion.finalizar()
        assertEquals(SesionDictado.Fin.BORRADOR, sesion.terminado(captura, true))
        assertEquals("hola Claude qué tal", sesion.texto)
        assertEquals("hola lo de qué tal", sesion.textoCrudo)
        sesion.invalidar()
        assertEquals("", sesion.textoCrudo)
    }

    @Test fun sinBorradorNoQuedaNada() {
        val sesion = SesionDictado()
        val captura = sesion.iniciar(true)!!
        sesion.graba(captura, 1)
        assertTrue(sesion.confirmar(captura, SegmentoDictado(0, "algo", crudo = "algo")) { false })
        assertEquals(SesionDictado.Fin.INTERRUMPIDO, sesion.terminado(captura, false))
        assertEquals("", sesion.textoCrudo)
    }

    @Test fun unaCopiaConservaElCrudoOriginal() {
        val segmento = SegmentoDictado(0, "hola lo de")
        val corregido = segmento.copy(texto = "hola Claude")
        assertEquals("hola lo de", corregido.crudo)
    }
}
