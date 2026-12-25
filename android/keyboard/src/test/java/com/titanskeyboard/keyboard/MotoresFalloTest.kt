package com.titanskeyboard.keyboard

import org.junit.Assert.*
import org.junit.Test

/** Pruebas de la v0.2.1 (auditoría del 16 de diciembre de 2026): M-3 y M-5. */
class MotoresFalloTest {
    @Test fun erroresGravesDanUnAvisoClaroYNoGenerico() {
        assertNull(FalloDictado.de(null))
        assertEquals(FalloDictado.MEMORIA, FalloDictado.de(OutOfMemoryError()))
        assertEquals(FalloDictado.MOTOR_NO_FUNCIONA, FalloDictado.de(UnsatisfiedLinkError()))
        assertEquals(FalloDictado.MOTOR_OCUPADO, FalloDictado.de(MotorOcupadoException()))
        assertEquals(FalloDictado.OTRO, FalloDictado.de(IllegalStateException()))
        assertEquals(FalloDictado.OTRO, FalloDictado.de(RuntimeException()))
        val envuelto = java.util.concurrent.ExecutionException(OutOfMemoryError())
        assertEquals(FalloDictado.MEMORIA, FalloDictado.de(envuelto))
        assertEquals(FalloDictado.OTRO, FalloDictado.de(java.util.concurrent.ExecutionException(null as Throwable?)))
    }

    @Test fun siElAvisoFallaPorFaltaDeMemoriaElBotonSeSueltaIgual() {
        // R-4: el botón de dictar nunca se queda en «Liberando…».
        val enviados = mutableListOf<Runnable>()
        var liberado = false
        val liberar = Runnable { liberado = true }
        FinCaptura.avisar({ enviados += it }, liberar) { throw OutOfMemoryError() }
        assertEquals(listOf(liberar), enviados)
        enviados.single().run()
        assertTrue(liberado)
        // Si el aviso normal sale bien, no se manda la orden de respaldo.
        enviados.clear()
        var avisado = false
        FinCaptura.avisar({ enviados += it }, liberar) { avisado = true }
        assertTrue(avisado)
        assertTrue(enviados.isEmpty())
        // Aunque también falle mandar la orden, no lanza nada.
        FinCaptura.avisar({ throw OutOfMemoryError() }, liberar) { throw OutOfMemoryError() }
    }
}
