package com.titanskeyboard.core.audio

import com.titanskeyboard.core.audio.CoordinadorAudio.Uso
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class CoordinadorAudioTest {
    private val coordinador = CoordinadorAudio()

    @Test fun `ocupado solo consulta y sigue la reserva del microfono`() {
        assertFalse(coordinador.ocupado())
        val teclado = coordinador.reservar(Uso.TECLADO)!!
        assertTrue(coordinador.ocupado())
        assertTrue(teclado.tomar())
        assertTrue(coordinador.ocupado())
        teclado.close()
        assertFalse(coordinador.ocupado())
        // Consultar no reserva: otro uso puede reservar enseguida.
        assertNotNull(coordinador.reservar(Uso.TECLADO))
    }

    @Test fun `teclado espera la liberacion real y el asistente puede volver despues`() {
        val asistente = coordinador.reservar(Uso.ASISTENTE_VOZ)!!
        assertTrue(asistente.tomar())
        val teclado = coordinador.reservar(Uso.TECLADO)!!
        assertFalse(asistente.puedeContinuar())
        assertFalse(teclado.tomar())
        assertNull(coordinador.reservar(Uso.INTERRUPTOR))
        asistente.close()
        assertTrue(teclado.tomar())
        assertNull(coordinador.reservar(Uso.ASISTENTE_VOZ))
        teclado.close()
        assertTrue(coordinador.reservar(Uso.ASISTENTE_VOZ)!!.tomar())
    }

    @Test fun `cancelar solicitud no libera al asistente ni consumo ya reasignado`() {
        val asistente = coordinador.reservar(Uso.ASISTENTE_VOZ)!!
        assertTrue(asistente.tomar())
        val cancelada = coordinador.reservar(Uso.TECLADO)!!
        cancelada.close()
        assertTrue(asistente.puedeContinuar())
        assertFalse(cancelada.tomar())
        asistente.close()
        val siguiente = coordinador.reservar(Uso.TECLADO)!!
        assertTrue(siguiente.tomar())
        cancelada.close()
        asistente.close()
        assertTrue(siguiente.puedeContinuar())
    }

    @Test fun `conversacion interruptor y reconocedor bloquean al teclado hasta terminar`() {
        listOf(Uso.CONVERSACION, Uso.INTERRUPTOR, Uso.RECONOCEDOR_ANDROID).forEach { uso ->
            val actual = coordinador.reservar(uso)!!
            assertTrue(actual.tomar())
            assertNull(coordinador.reservar(Uso.TECLADO))
            assertTrue(actual.puedeContinuar())
            actual.close()
        }
        assertTrue(coordinador.reservar(Uso.TECLADO)!!.tomar())
    }

    @Test fun `el asistente hablando bloquea una nueva grabacion y recibe la cesion de la activa`() {
        val servicio = Any()
        val teclado = coordinador.reservar(Uso.TECLADO)!!
        assertTrue(teclado.tomar())
        coordinador.marcarConversacion(servicio, true)
        assertFalse(teclado.puedeContinuar())
        val interrupcion = coordinador.reservar(Uso.INTERRUPTOR)!!
        assertFalse(interrupcion.tomar())
        teclado.close()
        assertTrue(interrupcion.tomar())
        interrupcion.close()
        assertNull(coordinador.reservar(Uso.TECLADO))
        coordinador.marcarConversacion(Any(), false)
        assertNull(coordinador.reservar(Uso.TECLADO))
        coordinador.marcarConversacion(servicio, false)
        assertTrue(coordinador.reservar(Uso.TECLADO)!!.tomar())
    }

    @Test fun `conversacion invalida solo la reserva pendiente del teclado`() {
        val enEspera = coordinador.reservar(Uso.TECLADO)!!
        coordinador.marcarConversacion(Any(), true)
        assertFalse(enEspera.sigueReservado())
        assertFalse(enEspera.tomar())
        val hablar = coordinador.reservar(Uso.CONVERSACION)!!
        assertTrue(hablar.tomar())
        enEspera.close()
        assertTrue(hablar.puedeContinuar())
    }

    @Test fun `capturas simultaneas tienen un solo ganador`() {
        val pool = Executors.newFixedThreadPool(4)
        try {
            val inicio = CountDownLatch(1)
            val peticiones = listOf(Uso.TECLADO, Uso.ASISTENTE_VOZ, Uso.CONVERSACION, Uso.RECONOCEDOR_ANDROID)
                .map { uso -> pool.submit<Boolean> { inicio.await(); coordinador.reservar(uso)?.tomar() == true } }
            inicio.countDown()
            assertEquals(1, peticiones.count { it.get(2, TimeUnit.SECONDS) })
        } finally {
            pool.shutdownNow()
        }
    }
}
