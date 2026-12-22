package com.titanskeyboard.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.4.0 · «Detectar idioma al dictar»: la decisión, sin teléfono. */
class DeteccionIdiomaVozTest {
    private fun d(es: Float, en: Float, respaldo: Idioma = Idioma.ES) =
        DeteccionIdiomaVoz.decidir(floatArrayOf(es, en), respaldo)

    @Test fun ganaElIdiomaClaro() {
        assertEquals(Idioma.EN, d(0.05f, 0.90f))
        assertEquals(Idioma.ES, d(0.85f, 0.10f, Idioma.EN))
    }

    @Test fun conDudaSeQuedaElDelTeclado() {
        assertEquals(Idioma.ES, d(0.40f, 0.45f, Idioma.ES))
        assertEquals(Idioma.EN, d(0.45f, 0.40f, Idioma.EN))
    }

    @Test fun ruidoUOtroIdiomaNoDecide() {
        // Español e inglés suman poco: probablemente ruido u otro idioma.
        assertEquals(Idioma.ES, d(0.02f, 0.20f, Idioma.ES))
    }

    @Test fun falloDelDetectorCaeAlGlobo() {
        assertEquals(Idioma.EN, DeteccionIdiomaVoz.decidir(null, Idioma.EN))
        assertEquals(Idioma.ES, DeteccionIdiomaVoz.decidir(floatArrayOf(0.9f), Idioma.ES))
        assertEquals(Idioma.ES, d(Float.NaN, 0.9f))
        assertEquals(Idioma.ES, d(-1f, 0.9f))
    }

    @Test fun elUmbralEsInclusivo() {
        assertEquals(Idioma.EN, d(0.25f, 0.75f))
    }

    @Test fun ventanaDeDosSegundosComoMaximoYNuncaMuyCorta() {
        assertNull(DeteccionIdiomaVoz.ventana(FloatArray(7_999)))
        assertEquals(8_000, DeteccionIdiomaVoz.ventana(FloatArray(8_000))?.size)
        assertEquals(32_000, DeteccionIdiomaVoz.ventana(FloatArray(100_000))?.size)
        val original = FloatArray(10_000) { 0.5f }
        val copia = checkNotNull(DeteccionIdiomaVoz.ventana(original))
        copia.fill(0f)
        assertEquals(0.5f, original[0]) // es copia: borrarla no toca el tramo que va a Canary
    }

    @Test fun soloConCanaryYConElDetector() {
        assertTrue(DeteccionIdiomaVoz.aplica(true, true, MotorLocal.CANARY, true))
        assertFalse(DeteccionIdiomaVoz.aplica(false, true, MotorLocal.CANARY, true))
        assertFalse(DeteccionIdiomaVoz.aplica(true, false, MotorLocal.CANARY, true))
        assertFalse(DeteccionIdiomaVoz.aplica(true, true, MotorLocal.VOSK, true))
        assertFalse(DeteccionIdiomaVoz.aplica(true, true, MotorLocal.WHISPER, true))
        // sin memoria de sobra no se abre Whisper junto a Canary.
        assertFalse(DeteccionIdiomaVoz.aplica(true, true, MotorLocal.CANARY, false))
    }

    @Test fun apagadoDeFabricaYCodigos() {
        assertFalse(DeteccionIdiomaVoz.DE_FABRICA)
        assertEquals("en", DeteccionIdiomaVoz.codigo(Idioma.EN))
        assertEquals("es", DeteccionIdiomaVoz.codigo(Idioma.ES))
        assertEquals(Idioma.EN, DeteccionIdiomaVoz.deCodigo("en"))
        assertEquals(Idioma.ES, DeteccionIdiomaVoz.deCodigo("es"))
    }

    @Test fun otraAppQueAlojeElTecladoNoDetecta() {
        val app = object : MotoresLocales {
            override fun abrir(motor: MotorLocal, idioma: String): ReconocedorPcm = error("no se usa")
        }
        assertFalse(app.detectaIdioma())
    }
}
