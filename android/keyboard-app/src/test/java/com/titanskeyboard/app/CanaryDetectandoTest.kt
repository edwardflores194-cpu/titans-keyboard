package com.titanskeyboard.app

import com.titanskeyboard.keyboard.Idioma
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.4.0 · Canary con detección: decide una sola vez, cambia la pista y libera el detector. */
class CanaryDetectandoTest {
    private class Motor : MotorSegmentos {
        var cerrado = false
        override fun transcribir(muestras: FloatArray) = "texto"
        override fun close() { cerrado = true }
    }

    private class Detector(private val salida: FloatArray?, val cerrados: AtomicInteger, val llamadas: AtomicInteger) : DetectorVoz {
        override fun probabilidades(muestras: FloatArray): FloatArray? { llamadas.incrementAndGet(); return salida }
        override fun close() { cerrados.incrementAndGet() }
    }

    @Test fun detectaInglesUnaVezYLiberaElDetector() {
        val cerrados = AtomicInteger()
        val llamadas = AtomicInteger()
        val pistas = mutableListOf<String>()
        val decididos = mutableListOf<Idioma>()
        val motor = Motor()
        val canary = CanaryDetectando(motor, { pistas += it }, { Detector(floatArrayOf(0.05f, 0.9f), cerrados, llamadas) },
            Idioma.ES, { decididos += it })
        assertEquals("texto", canary.transcribir(FloatArray(16_000)))
        assertEquals("texto", canary.transcribir(FloatArray(16_000)))
        assertEquals(listOf("en"), pistas)
        assertEquals(listOf(Idioma.EN), decididos)
        assertEquals(1, llamadas.get())
        assertEquals(1, cerrados.get())
        canary.close()
        assertTrue(motor.cerrado)
        assertEquals(1, cerrados.get())
    }

    @Test fun mismoIdiomaQueElGloboNoCambiaLaPista() {
        val pistas = mutableListOf<String>()
        val canary = CanaryDetectando(Motor(), { pistas += it },
            { Detector(floatArrayOf(0.9f, 0.05f), AtomicInteger(), AtomicInteger()) }, Idioma.ES, { })
        canary.transcribir(FloatArray(16_000))
        assertTrue(pistas.isEmpty())
    }

    @Test fun tramoMuyCortoOFalloCaenAlGlobo() {
        val decididos = mutableListOf<Idioma>()
        val cerrados = AtomicInteger()
        val corto = CanaryDetectando(Motor(), { }, { Detector(floatArrayOf(0f, 1f), cerrados, AtomicInteger()) }, Idioma.EN, { decididos += it })
        corto.transcribir(FloatArray(100))
        val falla = CanaryDetectando(Motor(), { }, { error("sin biblioteca") }, Idioma.ES, { decididos += it })
        falla.transcribir(FloatArray(16_000))
        assertEquals(listOf(Idioma.EN, Idioma.ES), decididos)
    }

    @Test fun cerrarMientrasCargaLiberaElDetectorAlLlegar() {
        val cerrados = AtomicInteger()
        val soltar = CountDownLatch(1)
        val listo = CountDownLatch(1)
        val canary = CanaryDetectando(Motor(), { }, {
            soltar.await(5, TimeUnit.SECONDS)
            object : DetectorVoz {
                override fun probabilidades(muestras: FloatArray): FloatArray? = null
                override fun close() { cerrados.incrementAndGet(); listo.countDown() }
            }
        }, Idioma.ES, { })
        canary.close()
        soltar.countDown()
        assertTrue(listo.await(5, TimeUnit.SECONDS))
        assertEquals(1, cerrados.get())
    }

    @Test fun siCanaryNoAceptaElCambioSigueConElGlobo() {
        val decididos = mutableListOf<Idioma>()
        val canary = CanaryDetectando(Motor(), { error("setConfig falló") },
            { Detector(floatArrayOf(0.05f, 0.9f), AtomicInteger(), AtomicInteger()) }, Idioma.ES, { decididos += it })
        assertEquals("texto", canary.transcribir(FloatArray(16_000)))
        assertEquals(listOf(Idioma.ES), decididos)
    }
}
