package com.titanskeyboard.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

/** 1.3.0 · «Motor para español»: Canary en español sin tocar nada; el inglés sigue con «Motor local». */
class MotorEspanolTest {
    private val auto = MotorEspanol.AUTOMATICO
    private val elegido = MotorEspanol.ELEGIDO

    @Test fun deFabricaEsAutomaticoAunqueNoHayaNadaGuardado() {
        assertEquals(auto, MotorEspanol.de(null))
        assertEquals(auto, MotorEspanol.de("algo raro"))
        assertEquals(elegido, MotorEspanol.de("ELEGIDO"))
    }

    @Test fun quienTieneWhisperGuardadoQuedaConCanaryEnEspanol() {
        // Un caso real: Whisper guardado, teléfono con memoria, app autónoma.
        assertEquals(MotorLocal.CANARY, MotorLocal.efectivo(MotorLocal.WHISPER, "es", true, true))
        assertEquals(MotorLocal.CANARY, MotorLocal.efectivo(MotorLocal.WHISPER, "es", true, true, auto))
        for (motor in MotorLocal.entries) {
            assertEquals(MotorLocal.CANARY, MotorLocal.efectivo(motor, "es", true, true, auto))
        }
    }

    @Test fun enInglesMandaMotorLocal() {
        for (espanol in MotorEspanol.entries) {
            assertEquals(MotorLocal.WHISPER, MotorLocal.efectivo(MotorLocal.WHISPER, "en", true, true, espanol))
            assertEquals(MotorLocal.NEMOTRON, MotorLocal.efectivo(MotorLocal.NEMOTRON, "en", true, true, espanol))
            assertEquals(MotorLocal.CANARY, MotorLocal.efectivo(MotorLocal.VOSK, "en", true, true, espanol))
            assertEquals(MotorLocal.WHISPER, MotorLocal.efectivo(MotorLocal.VOSK, "en", false, true, espanol))
        }
    }

    @Test fun sinMemoriaEnEspanolSigueElEscogido() {
        for (motor in MotorLocal.entries) {
            assertEquals(motor, MotorLocal.efectivo(motor, "es", false, true, auto))
        }
    }

    @Test fun conElegidoEnEspanolMandaMotorLocal() {
        for (motor in MotorLocal.entries) {
            assertEquals(motor, MotorLocal.efectivo(motor, "es", true, true, elegido))
        }
    }

    @Test fun sinProveedorSoloVosk() {
        for (espanol in MotorEspanol.entries) for (idioma in listOf("es", "en")) {
            assertEquals(MotorLocal.VOSK, MotorLocal.efectivo(MotorLocal.WHISPER, idioma, true, false, espanol))
        }
    }

    @Test fun siCanaryFallaElRespaldoEsElMotorGuardado() {
        // Whisper guardado: Whisper en español (también en 16 KiB).
        assertEquals(MotorLocal.WHISPER, MotorLocal.respaldo(MotorLocal.CANARY, "es", 4096L, MotorLocal.WHISPER))
        assertEquals(MotorLocal.WHISPER, MotorLocal.respaldo(MotorLocal.CANARY, "es", 16384L, MotorLocal.WHISPER))
        // Vosk guardado: Vosk solo donde carga y nunca en inglés.
        assertEquals(MotorLocal.VOSK, MotorLocal.respaldo(MotorLocal.CANARY, "es", 4096L, MotorLocal.VOSK))
        assertEquals(MotorLocal.WHISPER, MotorLocal.respaldo(MotorLocal.CANARY, "es", 16384L, MotorLocal.VOSK))
        assertEquals(MotorLocal.WHISPER, MotorLocal.respaldo(MotorLocal.CANARY, "en", 4096L, MotorLocal.VOSK))
        // Canary o Nemotron guardados: lo de antes.
        assertEquals(MotorLocal.VOSK, MotorLocal.respaldo(MotorLocal.CANARY, "es", 4096L, MotorLocal.CANARY))
        assertEquals(MotorLocal.VOSK, MotorLocal.respaldo(MotorLocal.CANARY, "es", 4096L, MotorLocal.NEMOTRON))
    }

    @Test fun canaryFalloEnLaSesionAbreElRespaldoDelGuardado() {
        assertEquals(MotorLocal.CANARY, MotorLocal.aAbrir(MotorLocal.CANARY, false, "es", 4096L, MotorLocal.WHISPER))
        assertEquals(MotorLocal.WHISPER, MotorLocal.aAbrir(MotorLocal.CANARY, true, "es", 4096L, MotorLocal.WHISPER))
        assertEquals(MotorLocal.VOSK, MotorLocal.aAbrir(MotorLocal.CANARY, true, "es", 4096L, MotorLocal.VOSK))
        assertEquals(MotorLocal.WHISPER, MotorLocal.aAbrir(MotorLocal.CANARY, true, "es", 16384L, MotorLocal.VOSK))
    }

    @Test fun siCanaryFallaEnEspanolSeAbreElMotorGuardado() {
        assertEquals(MotorLocal.WHISPER, MotorLocal.trasFallo(OutOfMemoryError(), MotorLocal.CANARY, "es", 4096L, MotorLocal.WHISPER))
        assertEquals(null, MotorLocal.trasFallo(MotorOcupadoException(), MotorLocal.CANARY, "es", 4096L, MotorLocal.WHISPER))
        assertEquals(true, MotorLocal.reintentaCanary(MotorEspanol.CLAVE))
    }
}
