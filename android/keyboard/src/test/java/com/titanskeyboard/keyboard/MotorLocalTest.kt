package com.titanskeyboard.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 1.6.0 · Canary siempre; Whisper solo por dentro (poca memoria, o si Canary no abre). Vosk y Nemotron ya no existen. */
class MotorLocalTest {
    @Test fun deFabricaYLoGuardadoDeAntesEsCanary() {
        for (guardado in listOf(null, "VOSK", "WHISPER", "NEMOTRON", "CANARY", "algo raro")) {
            assertEquals("$guardado", MotorLocal.CANARY, MotorLocal.efectivo(guardado, memoriaSuficiente = true))
        }
    }

    @Test fun conPocaMemoriaEntraWhisperSalvoQueHubieraEscogidoCanary() {
        for (guardado in listOf(null, "VOSK", "WHISPER", "NEMOTRON")) {
            assertEquals("$guardado", MotorLocal.WHISPER, MotorLocal.efectivo(guardado, memoriaSuficiente = false))
        }
        assertEquals(MotorLocal.CANARY, MotorLocal.efectivo("CANARY", memoriaSuficiente = false))
    }

    @Test fun memoriaSuficiente() {
        assertTrue(MotorLocal.memoriaSuficiente(MotorLocal.MEMORIA_CANARY, pocaMemoria = false))
        assertFalse(MotorLocal.memoriaSuficiente(MotorLocal.MEMORIA_CANARY - 1, pocaMemoria = false))
        assertFalse(MotorLocal.memoriaSuficiente(12_000_000_000L, pocaMemoria = true))
    }

    @Test fun siCanaryNoAbreEntraWhisper() {
        assertEquals(MotorLocal.WHISPER, MotorLocal.respaldo(MotorLocal.CANARY))
        assertNull(MotorLocal.respaldo(MotorLocal.WHISPER))
        assertEquals(MotorLocal.WHISPER, MotorLocal.trasFallo(OutOfMemoryError(), MotorLocal.CANARY))
        assertEquals(MotorLocal.WHISPER, MotorLocal.trasFallo(UnsatisfiedLinkError(), MotorLocal.CANARY))
        assertNull(MotorLocal.trasFallo(OutOfMemoryError(), MotorLocal.WHISPER))
        // «Motor ocupado» no cambia de motor.
        assertNull(MotorLocal.trasFallo(MotorOcupadoException(), MotorLocal.CANARY))
    }

    @Test fun trasUnFalloCanaryDescansaDiezMinutosYSeReintentaSolo() {
        assertFalse(MotorLocal.canaryDescansa(null, 5))
        assertTrue(MotorLocal.canaryDescansa(1_000, 1_000))
        assertTrue(MotorLocal.canaryDescansa(1_000, 1_000 + MotorLocal.DESCANSO_CANARY_MS - 1))
        assertFalse(MotorLocal.canaryDescansa(1_000, 1_000 + MotorLocal.DESCANSO_CANARY_MS))
        assertEquals(MotorLocal.WHISPER, MotorLocal.aAbrir(MotorLocal.CANARY, canaryFallo = true))
        assertEquals(MotorLocal.CANARY, MotorLocal.aAbrir(MotorLocal.CANARY, canaryFallo = false))
        assertEquals(MotorLocal.WHISPER, MotorLocal.aAbrir(MotorLocal.WHISPER, canaryFallo = true))
    }

    /** El dictado y la guía deciden con la misma regla y pasan por el mismo respaldo. */
    @Test fun elDictadoYLaGuiaUsanLaMismaRegla() {
        for (ruta in listOf("TitansInputMethodService.kt", "guia/ServicioOidoVivo.kt")) {
            val codigo = File("src/main/java/com/titanskeyboard/keyboard/$ruta").readText()
            assertTrue(ruta, "MotorLocal.leer(" in codigo && "MotorLocal.trasFallo(error, " in codigo)
        }
    }
}
