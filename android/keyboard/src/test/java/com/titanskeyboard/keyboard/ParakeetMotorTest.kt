package com.titanskeyboard.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.4.0 · Parakeet como motor opcional: elección, memoria y caída al motor de siempre. */
class ParakeetMotorTest {
    @Test fun parakeetSoloSiEstaActivo() {
        assertEquals(MotorLocal.PARAKEET, MotorLocal.conParakeet(MotorLocal.CANARY, true))
        assertEquals(MotorLocal.CANARY, MotorLocal.conParakeet(MotorLocal.CANARY, false))
        assertEquals(MotorLocal.WHISPER, MotorLocal.conParakeet(MotorLocal.WHISPER, false))
        // En inglés también: Parakeet entiende los dos idiomas.
        val enIngles = MotorLocal.efectivo(MotorLocal.VOSK, "en", true, true)
        assertEquals(MotorLocal.PARAKEET, MotorLocal.conParakeet(enIngles, true))
    }

    @Test fun memoriaTotalYLibreParaParakeet() {
        assertTrue(MotorLocal.parakeetCabe(11_500_000_000L, false))
        assertTrue(MotorLocal.parakeetCabe(7_400_000_000L, false)) // un «8 GB»
        assertFalse(MotorLocal.parakeetCabe(5_600_000_000L, false)) // un «6 GB»
        assertFalse(MotorLocal.parakeetCabe(11_500_000_000L, true)) // marcado de poca memoria
        assertTrue(MotorLocal.parakeetCargaAhora(11_500_000_000L, false, 3_000_000_000L, false))
        assertFalse(MotorLocal.parakeetCargaAhora(11_500_000_000L, false, 1_000_000_000L, false))
        assertFalse(MotorLocal.parakeetCargaAhora(11_500_000_000L, false, 3_000_000_000L, true))
        assertFalse(MotorLocal.parakeetCargaAhora(5_600_000_000L, false, 3_000_000_000L, false))
    }

    @Test fun porQueNoAbrioYQueAvisoSale() {
        assertEquals(FalloParakeet.MEMORIA, FalloParakeet.de(ParakeetNoDisponibleException(porMemoria = true)))
        assertEquals(FalloParakeet.MODELO, FalloParakeet.de(ParakeetNoDisponibleException(porMemoria = false)))
        assertEquals(FalloParakeet.MEMORIA, FalloParakeet.de(OutOfMemoryError()))
        assertEquals(FalloParakeet.MODELO, FalloParakeet.de(UnsatisfiedLinkError()))
        assertEquals(FalloParakeet.MODELO, FalloParakeet.de(IllegalStateException()))
        // «Motor ocupado» no es fallo de Parakeet: no cambia de motor.
        assertNull(FalloParakeet.de(MotorOcupadoException()))

        assertNull(FalloParakeet.aviso(null, MotorLocal.CANARY))
        assertEquals(R.string.tk_parakeet_memoria_canary, FalloParakeet.aviso(FalloParakeet.MEMORIA, MotorLocal.CANARY))
        assertEquals(R.string.tk_parakeet_memoria_otro, FalloParakeet.aviso(FalloParakeet.MEMORIA, MotorLocal.WHISPER))
        assertEquals(R.string.tk_parakeet_fallo_canary, FalloParakeet.aviso(FalloParakeet.MODELO, MotorLocal.CANARY))
        assertEquals(R.string.tk_parakeet_fallo_otro, FalloParakeet.aviso(FalloParakeet.MODELO, MotorLocal.VOSK))
    }

    @Test fun intentoConParakeetGuardaSuRespaldo() {
        val intento = IntentoMotor(MotorLocal.PARAKEET, MotorLocal.CANARY)
        assertEquals(MotorLocal.CANARY, intento.base)
        assertNull(intento.parakeetFallo)
        val normal = IntentoMotor(MotorLocal.CANARY)
        assertEquals(MotorLocal.CANARY, normal.base)
    }

    @Test fun avisosDeMotorConocenAParakeet() {
        assertEquals(R.string.tk_fallo_memoria_parakeet, AvisoMotor.de(FalloDictado.MEMORIA, MotorLocal.PARAKEET, false))
        assertEquals(R.string.tk_fallo_motor_parakeet, AvisoMotor.de(FalloDictado.MOTOR_NO_FUNCIONA, MotorLocal.PARAKEET, false))
    }

    @Test fun elDetectorDeIdiomaNoSeUsaConParakeet() {
        assertFalse(DeteccionIdiomaVoz.aplica(true, true, MotorLocal.PARAKEET, true))
    }

    @Test fun tocarParakeetEnAjustesLoVuelveAIntentar() {
        assertTrue(MotorLocal.reintentaParakeet(MotorLocal.CLAVE_PARAKEET))
        assertTrue(MotorLocal.reintentaParakeet(MotorLocal.CLAVE_PARAKEET_MODELO))
        assertFalse(MotorLocal.reintentaParakeet("motor_local"))
        assertFalse(MotorLocal.reintentaParakeet(null))
    }
}
