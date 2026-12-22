package com.titanskeyboard.keyboard

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout

/** 1.4.0 · El micrófono abre primero y el motor carga en paralelo, con micrófono y motor falsos. */
class CapturaEnParaleloTest {
    /** Cada lectura entrega 100 muestras numeradas en orden; al detener quedan [cola] muestras más. */
    private inner class Microfono(var cola: Int = 0) : MicrofonoPcm {
        val cerrado = AtomicBoolean()
        val lecturas = AtomicInteger()
        @Volatile var vale = true
        @Volatile var pausado = false
        /** El motor, cuando ya abrió. */
        @Volatile var motor: Motor? = null
        /** Lo que hace la prueba en cada lectura (recibe cuántas van). */
        var alLeer: (Int) -> Unit = {}
        val entregadas = mutableListOf<Short>()
        override var inicio = 0L
        override val bluetooth = false
        override val sesionAudio = 7
        override val capacidad = 4_000
        override fun vigente() = vale && !cerrado.get()
        override fun leer(destino: ShortArray, desde: Int, maximo: Int): Int {
            check(!cerrado.get())
            val terminando = control.actual == OrdenDictado.FINALIZAR
            if (!terminando) alLeer(lecturas.incrementAndGet())
            val cantidad = when {
                terminando -> minOf(cola, maximo).also { cola -= it }
                pausado -> 0
                // Con la CPU saturada, el hilo del motor puede tardar en arrancar: el micrófono falso (que no va al ritmo
                // de la voz) nunca se adelanta tanto como para llenar la cola de 30 s.
                entregadas.size - (motor?.recibidas?.size ?: 0) >= ADELANTO -> 0
                else -> 100
            }
            for (i in 0 until cantidad) {
                val muestra = (entregadas.size % 30_000 + 1).toShort()
                destino[desde + i] = muestra
                entregadas += muestra
            }
            return cantidad
        }
        override fun close() { cerrado.set(true) }
    }

    private class Motor(val listo: () -> Boolean = { true }) : ReconocedorPcm {
        val recibidas = mutableListOf<Short>()
        val cierres = AtomicInteger()
        val cerrado = CountDownLatch(1)
        @Volatile var finalizado = false
        var alAceptar: () -> Unit = {}
        override fun listoParaMas() = listo()
        override fun aceptar(pcm: ShortArray, cantidad: Int): List<ResultadoPcm> {
            for (i in 0 until cantidad) recibidas += pcm[i]
            alAceptar()
            return emptyList()
        }
        override fun finalizar(vigente: () -> Boolean, entregar: (ResultadoPcm) -> Unit) {
            finalizado = true
            if (vigente()) entregar(ResultadoPcm("hola", true))
        }
        override fun close() { cierres.incrementAndGet(); cerrado.countDown() }
    }

    private class Eventos : EventosDictado {
        val inicio = CountDownLatch(1)
        val textos = mutableListOf<String>()
        val cargando = java.util.concurrent.CopyOnWriteArrayList<Boolean>()
        override fun motorCargando(cargando: Boolean) { this.cargando += cargando }
        override fun inicio(desde: Long) = inicio.countDown()
        override fun parcial(texto: String) = Unit
        override fun confirmar(segmento: SegmentoDictado) { textos += segmento.texto }
        override fun nivel(amplitud: Float) = Unit
    }

    /** Un fallo de hilos se ve como prueba fallida, no como una batería colgada. */
    @get:Rule val tope: Timeout = Timeout.seconds(20)

    private val control = ControlDictado()
    private val eventos = Eventos()

    private fun captura(maximo: Int = CapturaEnParalelo.MAXIMO_COLA, plazo: Long = 10_000L, reintento: Long = 100L) =
        CapturaEnParalelo({ System.nanoTime() / 1_000_000 }, { Thread.sleep(1) }, maximo, plazo) { CargaMotor(it, reintento) }

    private fun capturar(microfono: Microfono?, con: CapturaEnParalelo = captura(), abrir: () -> ReconocedorPcm) =
        con.capturar(control, { control.actual != OrdenDictado.CANCELAR }, eventos, { microfono }) {
            abrir().also { microfono?.motor = it as? Motor }
        }

    private fun esperar(cierre: CountDownLatch) = assertTrue(cierre.await(5, TimeUnit.SECONDS))

    @Test fun avisaQueEscuchaAntesDeQueElMotorTermineDeAbrir() {
        val microfono = Microfono()
        val inicioAntes = AtomicBoolean()
        val motor = Motor().apply { alAceptar = { control.finalizar() } }
        assertTrue(capturar(microfono) {
            inicioAntes.set(eventos.inicio.await(5, TimeUnit.SECONDS)) // si no se emitiera antes, esto vencería
            motor
        })
        assertTrue(inicioAntes.get())
    }

    @Test fun loDichoMientrasCargaLlegaCompletoYEnOrdenAntesDeLoVivo() {
        val soltar = CountDownLatch(1)
        val motor = Motor()
        val microfono = Microfono(cola = 3_700)
        var alAbrir = 0
        microfono.alLeer = { lectura ->
            if (lectura == 50) soltar.countDown()
            if (motor.recibidas.size >= 6_000) control.finalizar()
        }
        assertTrue(capturar(microfono) { soltar.await(); alAbrir = microfono.lecturas.get(); motor })
        assertTrue(alAbrir >= 50) // ya había audio esperando
        assertEquals(microfono.entregadas, motor.recibidas) // ni saltos, ni repeticiones, con lo del final
        assertEquals(listOf("hola"), eventos.textos)
        assertEquals(1, motor.cierres.get())
        assertTrue(microfono.cerrado.get())
    }

    @Test fun elAudioAtrasadoVaAlRitmoDelMotorYLuegoEnVivo() {
        val soltar = CountDownLatch(1)
        val turno = AtomicInteger()
        // Solo acepta una de cada tres veces mientras se pone al día: nada se pierde y no se le amontona.
        val motor = Motor { turno.incrementAndGet() % 3 == 0 }
        val microfono = Microfono()
        microfono.alLeer = { lectura ->
            if (lectura == 20) { microfono.pausado = true; soltar.countDown() }
            if (motor.recibidas.size >= 1_900) microfono.pausado = false
            if (motor.recibidas.size >= 3_000) control.finalizar()
        }
        assertTrue(capturar(microfono) { soltar.await(); motor })
        assertEquals(microfono.entregadas, motor.recibidas)
        val consultas = turno.get()
        assertTrue(consultas >= 57) // 19 o más bloques atrasados a tres preguntas cada uno
    }

    @Test fun cancelarDuranteLaCargaCierraTodoYNoEntregaNada() {
        val soltar = CountDownLatch(1)
        val motor = Motor()
        val microfono = Microfono()
        microfono.alLeer = { if (it == 5) control.cancelar() }
        val microfonoCerradoAntes = AtomicBoolean()
        Thread {
            while (!microfono.cerrado.get()) Thread.sleep(1)
            microfonoCerradoAntes.set(true) // el micrófono no espera a que el motor termine de cargar
            soltar.countDown()
        }.apply { isDaemon = true }.start()
        assertFalse(capturar(microfono) { soltar.await(); motor })
        assertTrue(microfonoCerradoAntes.get())
        // Al volver, el motor ya se cerró: el siguiente dictado no lo encuentra ocupado.
        assertEquals(1, motor.cierres.get())
        assertTrue(motor.recibidas.isEmpty() && eventos.textos.isEmpty() && !motor.finalizado)
    }

    @Test fun terminarDuranteLaCargaEsperaYEntregaElResultado() {
        val soltar = CountDownLatch(1)
        val motor = Motor()
        val microfono = Microfono(cola = 1_650)
        microfono.alLeer = { if (it == 10) control.finalizar() }
        Thread {
            while (!microfono.cerrado.get()) Thread.sleep(1)
            soltar.countDown() // el motor solo abre cuando el micrófono ya se cerró
        }.apply { isDaemon = true }.start()
        assertTrue(capturar(microfono) { soltar.await(); motor })
        assertEquals(1_000 + 1_650, motor.recibidas.size)
        assertEquals(microfono.entregadas, motor.recibidas)
        assertEquals(listOf("hola"), eventos.textos)
        assertEquals(1, motor.cierres.get())
    }

    @Test fun cancelarTrasTerminarTampocoEntregaNada() {
        val soltar = CountDownLatch(1)
        val motor = Motor()
        val microfono = Microfono()
        microfono.alLeer = { if (it == 5) control.finalizar() }
        Thread {
            while (!microfono.cerrado.get()) Thread.sleep(1)
            control.cancelar()
            soltar.countDown()
        }.apply { isDaemon = true }.start()
        assertFalse(capturar(microfono) { soltar.await(); motor })
        assertTrue(eventos.textos.isEmpty() && !motor.finalizado)
        assertEquals(1, motor.cierres.get())
    }

    @Test fun siElMotorFallaAlAbrirSeCierraElMicrofonoYSaleElMismoError() {
        for (error in listOf(OutOfMemoryError(), MotorOcupadoException(), ParakeetNoDisponibleException(true), UnsatisfiedLinkError())) {
            val microfono = Microfono()
            val visto = try { capturar(microfono) { throw error }; null } catch (e: Throwable) { e }
            assertSame(error, visto) // sin envolver: los avisos y la caída a otro motor siguen igual
            assertTrue(microfono.cerrado.get())
        }
        assertTrue(eventos.textos.isEmpty())
    }

    @Test fun siElMotorFallaDespuesDeTerminarTambienSaleElError() {
        val microfono = Microfono()
        microfono.alLeer = { if (it == 3) control.finalizar() }
        val error = OutOfMemoryError()
        val visto = try {
            capturar(microfono) { while (!microfono.cerrado.get()) Thread.sleep(1); throw error }
            null
        } catch (e: Throwable) { e }
        assertSame(error, visto)
    }

    @Test fun laColaTieneTopeYElMotorQueLlegaTardeSeCierraSolo() {
        val soltar = CountDownLatch(1)
        val motor = Motor()
        val microfono = Microfono()
        val visto = try { capturar(microfono, captura(maximo = 5_000)) { soltar.await(); motor }; null } catch (e: Throwable) { e }
        assertTrue(visto is MotorTardaException)
        assertEquals(5_100, microfono.entregadas.size) // 5.000 guardadas y el bloque que ya no cupo
        assertTrue(microfono.cerrado.get())
        assertEquals(R.string.tk_fallo_motor_tarda, AvisoMotor.de(FalloDictado.de(visto, MotorLocal.CANARY, 4096L), MotorLocal.CANARY, false))
        soltar.countDown()
        esperar(motor.cerrado) // y así se suelta la reserva de los motores
        assertTrue(motor.recibidas.isEmpty())
    }

    @Test fun terminarConUnMotorQueNuncaCargaTienePlazo() {
        val soltar = CountDownLatch(1)
        val microfono = Microfono()
        microfono.alLeer = { if (it == 3) control.finalizar() }
        val visto = try { capturar(microfono, captura(plazo = 50)) { soltar.await(); Motor() }; null } catch (e: Throwable) { e }
        soltar.countDown()
        assertTrue(visto is MotorTardaException)
    }

    @Test fun perderLaRutaOElSilencioDuranteLaCargaCortaComoSiempre() {
        val soltar = CountDownLatch(1)
        val motor = Motor()
        val microfono = Microfono()
        microfono.alLeer = { if (it == 4) microfono.vale = false }
        assertFalse(capturar(microfono) { soltar.await(); motor }) // no espera al motor para avisar
        assertTrue(microfono.cerrado.get())
        soltar.countDown()
        esperar(motor.cerrado)
        assertTrue(motor.recibidas.isEmpty() && eventos.textos.isEmpty())
    }

    @Test fun sinMicrofonoNoSeCargaElMotor() {
        val abiertos = AtomicInteger()
        assertFalse(capturar(null) { abiertos.incrementAndGet(); Motor() })
        control.finalizar()
        assertFalse(capturar(Microfono()) { abiertos.incrementAndGet(); Motor() })
        assertEquals(0, abiertos.get())
    }

    @Test fun siElMotorAnteriorSeEstaCerrandoSeReintentaSinPerderAudio() {
        val intentos = AtomicInteger()
        val motor = Motor()
        val microfono = Microfono()
        microfono.alLeer = { if (motor.recibidas.size >= 1_000) control.finalizar() }
        assertTrue(capturar(microfono, captura(reintento = 10_000)) {
            if (intentos.incrementAndGet() < 3) throw MotorOcupadoException()
            motor
        })
        assertEquals(3, intentos.get())
        assertEquals(microfono.entregadas, motor.recibidas)
    }

    @Test fun cancelarCortaElReintento() {
        val intentos = AtomicInteger()
        val microfono = Microfono()
        microfono.alLeer = { if (intentos.get() >= 2) control.cancelar() }
        val desde = System.nanoTime()
        assertFalse(capturar(microfono, captura(reintento = 60_000)) { intentos.incrementAndGet(); throw MotorOcupadoException() })
        assertTrue(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - desde) < 10) // no esperó el minuto ni el plazo
        val alVolver = intentos.get()
        Thread.sleep(200)
        assertEquals(alVolver, intentos.get()) // nadie sigue intentando
    }

    @Test fun siElMotorTardaSeDiceQueSiEscuchaYSeQuitaAlAbrir() {
        val soltar = CountDownLatch(1)
        val motor = Motor()
        val microfono = Microfono()
        microfono.inicio = System.nanoTime() / 1_000_000 - CapturaEnParalelo.AVISO_CARGA_MS // ya lleva 5 s grabando
        microfono.alLeer = {
            if (eventos.cargando.isNotEmpty()) soltar.countDown()
            if (eventos.cargando.size == 2) control.finalizar()
        }
        assertTrue(capturar(microfono) { soltar.await(); motor })
        assertEquals(listOf(true, false), eventos.cargando.toList())
    }

    @Test fun siElMotorAbreProntoNoSeDiceNada() {
        val microfono = Microfono()
        val motor = Motor().apply { alAceptar = { control.finalizar() } }
        microfono.inicio = System.nanoTime() / 1_000_000 + 60_000
        assertTrue(capturar(microfono) { motor })
        assertTrue(eventos.cargando.isEmpty())
    }

    @Test fun laColaBorraLoUsadoYLoPendiente() {
        val cola = ColaAudio(10)
        val origen = shortArrayOf(1, 2, 3, 4)
        cola.agregar(origen, 3)
        origen.fill(9) // guarda una copia
        assertEquals(listOf<Short>(1, 2, 3), cola.sacar().toList())
        cola.agregar(origen, 4)
        cola.borrar()
        assertTrue(cola.vacia && cola.muestras == 0)
        val visto = AtomicReference<Throwable?>()
        cola.agregar(ShortArray(10), 10)
        try { cola.agregar(origen, 1) } catch (e: Throwable) { visto.set(e) }
        assertTrue(visto.get() is MotorTardaException)
        assertEquals(10, cola.muestras)
        assertNull(FalloDictado.de(null, MotorLocal.VOSK, 4096L))
    }

    private companion object { const val ADELANTO = 20_000 }
}
