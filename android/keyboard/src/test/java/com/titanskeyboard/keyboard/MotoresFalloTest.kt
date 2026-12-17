package com.titanskeyboard.keyboard

import org.junit.Assert.*
import org.junit.Test

/** Pruebas de la v0.2.1 (auditoría del 16 de diciembre de 2026): M-3 y M-5. */
class MotoresFalloTest {
    // ---------- M-3 y M-5: motores que fallan ----------

    @Test fun voskNoSeOfreceEnTelefonosDePaginasDe16KiB() {
        assertTrue(MotorLocal.seleccionable(MotorLocal.VOSK, 4096))
        assertFalse(MotorLocal.seleccionable(MotorLocal.VOSK, 16384))
        for (motor in listOf(MotorLocal.WHISPER, MotorLocal.CANARY, MotorLocal.NEMOTRON)) {
            assertTrue(MotorLocal.seleccionable(motor, 16384))
        }
        assertEquals(MotorLocal.WHISPER, MotorLocal.predeterminado(16384))
    }

    @Test fun erroresGravesDanUnAvisoClaroYNoGenerico() {
        assertNull(FalloDictado.de(null, MotorLocal.WHISPER, 4096))
        assertEquals(FalloDictado.MEMORIA, FalloDictado.de(OutOfMemoryError(), MotorLocal.WHISPER, 4096))
        assertEquals(FalloDictado.MOTOR_NO_FUNCIONA, FalloDictado.de(UnsatisfiedLinkError(), MotorLocal.WHISPER, 16384))
        assertEquals(FalloDictado.MOTOR_NO_FUNCIONA, FalloDictado.de(UnsatisfiedLinkError(), MotorLocal.VOSK, 4096))
        assertEquals(FalloDictado.VOSK_PAGINA_16K, FalloDictado.de(UnsatisfiedLinkError(), MotorLocal.VOSK, 16384))
        assertEquals(FalloDictado.VOSK_PAGINA_16K, FalloDictado.de(NoClassDefFoundError(), MotorLocal.VOSK, 16384))
        assertEquals(FalloDictado.MOTOR_OCUPADO, FalloDictado.de(MotorOcupadoException(), MotorLocal.WHISPER, 4096))
        assertEquals(FalloDictado.OTRO, FalloDictado.de(IllegalStateException(), MotorLocal.WHISPER, 4096))
        assertEquals(FalloDictado.OTRO, FalloDictado.de(RuntimeException(), MotorLocal.CANARY, 4096))
        val envuelto = java.util.concurrent.ExecutionException(OutOfMemoryError())
        assertEquals(FalloDictado.MEMORIA, FalloDictado.de(envuelto, MotorLocal.CANARY, 4096))
        assertEquals(FalloDictado.OTRO, FalloDictado.de(java.util.concurrent.ExecutionException(null as Throwable?), MotorLocal.CANARY, 4096))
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
