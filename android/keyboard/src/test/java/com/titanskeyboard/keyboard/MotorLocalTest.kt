package com.titanskeyboard.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class MotorLocalTest {
    @Test
    fun predeterminadoIncluyePreferenciasDeVersionesAnteriores() {
        assertEquals(MotorLocal.VOSK, MotorLocal.de(null))
        assertEquals(MotorLocal.VOSK, MotorLocal.de("otro"))
    }

    @Test
    fun conservaOpcionesPersistidas() {
        MotorLocal.entries.forEach { assertEquals(it, MotorLocal.de(it.name)) }
    }
}
