package com.titanskeyboard.app

import com.titanskeyboard.keyboard.ResultadoPcm
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReconocedorSegmentadoTest {
    private class Detector : DetectorSegmentos {
        private var final: FloatArray? = null

        override fun aceptar(pcm: ShortArray, cantidad: Int, entregar: (Tramo) -> Unit) {
            if (pcm[0] > 0) entregar(Tramo(floatArrayOf(pcm[0].toFloat()), solapado = cantidad > 1))
            if (pcm[0] < 0) final = floatArrayOf(-pcm[0].toFloat())
        }

        override fun finalizar(entregar: (Tramo) -> Unit) {
            val cola = final
            final = null
            cola?.let { entregar(Tramo(it)) }
        }

        override fun close() {}
    }

    @Test
    fun cortaHablaContinuaSinCerrarLaSesionYReiniciaConSilencio() {
        // Sin micropausas: corte forzado al límite, como antes.
        val limite = LimiteHabla(limite = 110, buscarDesde = 75)
        val cortes = (1..25).filter { limite.cortar(hayVoz = true, micropausa = false, nuevas = 10) == LimiteHabla.Corte.FORZADO }
        assertEquals(listOf(11, 22), cortes)
        assertEquals(LimiteHabla.Corte.NINGUNO, limite.cortar(hayVoz = false, micropausa = false, nuevas = 10))
        assertEquals(LimiteHabla.Corte.NINGUNO, limite.cortar(hayVoz = true, micropausa = false, nuevas = 100))
        assertEquals(LimiteHabla.Corte.FORZADO, limite.cortar(hayVoz = true, micropausa = false, nuevas = 10))
    }

    @Test
    fun desdeSieteYMedioSegundosCortaEnLaPrimeraMicropausa() {
        val limite = LimiteHabla()
        val segundo = 16000
        // Antes de 7,5 s una micropausa no corta (el tramo sería muy corto y perdería contexto).
        repeat(7) { assertEquals(LimiteHabla.Corte.NINGUNO, limite.cortar(true, micropausa = true, nuevas = segundo)) }
        assertEquals(LimiteHabla.Corte.NINGUNO, limite.cortar(true, micropausa = false, nuevas = segundo / 2))
        assertEquals(LimiteHabla.Corte.EN_PAUSA, limite.cortar(true, micropausa = true, nuevas = segundo / 2))
        // Tras el corte vuelve a contar desde cero.
        assertEquals(LimiteHabla.Corte.NINGUNO, limite.cortar(true, micropausa = true, nuevas = segundo))
        // Sin micropausa, a los 11 s: forzado.
        val otro = LimiteHabla()
        val cortes = (1..110).map { otro.cortar(true, micropausa = false, nuevas = 1600) }
        assertEquals(LimiteHabla.Corte.FORZADO, cortes[109])
        assertTrue(cortes.dropLast(1).all { it == LimiteHabla.Corte.NINGUNO })
    }

    @Test
    fun trasUnCorteElDetectorNoSeReinicia() {
        // reset() tras el corte perdía 0,3–0,5 s de voz (una o dos palabras) al empezar el tramo siguiente.
        for (corte in LimiteHabla.Corte.entries) assertTrue(!PlanCorte.de(corte).reiniciar)
        assertEquals(PlanCorte(vaciar = false, reiniciar = false, solapar = false), PlanCorte.de(LimiteHabla.Corte.NINGUNO))
        assertEquals(PlanCorte(vaciar = true, reiniciar = false, solapar = false), PlanCorte.de(LimiteHabla.Corte.EN_PAUSA))
        assertEquals(PlanCorte(vaciar = true, reiniciar = false, solapar = true), PlanCorte.de(LimiteHabla.Corte.FORZADO))
        assertEquals(0.5f, TiemposCorte.SILENCIO_TRAMO)
        assertEquals(0.2f, TiemposCorte.SILENCIO_MICROPAUSA)
    }

    @Test
    fun elSolapeDiceCuantosSegundosTrae() {
        val solape = SolapeTramos()
        solape.alCortarForzado(FloatArray(16000))
        assertEquals(0.75, solape.tramo(FloatArray(10)).segundosSolape, 1e-9)
        // Un tramo cortado más corto que el solape va entero.
        solape.alCortarForzado(FloatArray(8000))
        assertEquals(0.5, solape.tramo(FloatArray(10)).segundosSolape, 1e-9)
    }

    @Test
    fun elSolapeVaDelanteDelTramoSiguienteYSeBorra() {
        val solape = SolapeTramos(solape = 3, espera = 5)
        val cortado = floatArrayOf(1f, 2f, 3f, 4f, 5f)
        solape.alCortarForzado(cortado)
        // Copia: el tramo cortado sigue intacto para el motor.
        assertEquals(5f, cortado[4])
        val siguiente = floatArrayOf(6f, 7f)
        val tramo = solape.tramo(siguiente)
        assertTrue(tramo.solapado)
        assertEquals(listOf(3f, 4f, 5f, 6f, 7f), tramo.muestras.toList())
        assertTrue(siguiente.all { it == 0f })
        // Solo una vez.
        assertTrue(!solape.tramo(floatArrayOf(8f)).solapado)
    }

    @Test
    fun siLaVozNoVuelveProntoNoHaySolape() {
        val solape = SolapeTramos(solape = 3, espera = 5)
        solape.alCortarForzado(floatArrayOf(1f, 2f, 3f))
        solape.alAceptar(hayVoz = false, nuevas = 3)
        solape.alAceptar(hayVoz = true, nuevas = 3)
        solape.alAceptar(hayVoz = false, nuevas = 3)
        // 6 muestras de silencio > 5: se descarta.
        assertTrue(!solape.tramo(floatArrayOf(9f)).solapado)
        // Un corte sin tramo no deja solape.
        solape.alCortarForzado(null)
        assertTrue(!solape.tramo(floatArrayOf(9f)).solapado)
    }

    @Test
    fun alUnirTramosConSolapeSeQuitanLasPalabrasRepetidas() {
        val textos = ArrayDeque(listOf("Quiero pagar el charge-off", "charge-off de Experian hoy.", "Gracias."))
        val motor = object : MotorSegmentos {
            override fun transcribir(muestras: FloatArray) = textos.removeFirst()
            override fun close() {}
        }
        val salida = mutableListOf<ResultadoPcm>()
        ReconocedorSegmentado(Detector(), motor).use {
            salida += it.aceptar(shortArrayOf(1), 1)
            salida += it.aceptar(shortArrayOf(2, 2), 2) // tramo con solape
            salida += it.aceptar(shortArrayOf(3), 1)    // sin solape: no se toca
            it.finalizar({ true }, salida::add)
        }
        assertEquals(
            listOf("Quiero pagar el charge-off", "de Experian hoy.", "Gracias."),
            salida.filter { it.confirmado }.map { it.texto },
        )
    }

    @Test
    fun laColaAguantaSeisTramosYNoMas() {
        val soltar = CountDownLatch(1)
        val motor = object : MotorSegmentos {
            override fun transcribir(muestras: FloatArray): String { soltar.await(2, TimeUnit.SECONDS); return "x" }
            override fun close() {}
        }
        ReconocedorSegmentado(Detector(), motor).use {
            repeat(ReconocedorSegmentado.COLA_MAXIMA) { _ -> it.aceptar(shortArrayOf(1), 1) }
            val error = runCatching { it.aceptar(shortArrayOf(1), 1) }.exceptionOrNull()
            assertTrue(error is IllegalStateException)
            soltar.countDown()
        }
    }

    @Test
    fun silencioNoAbreSegmentoYElAudioConfirmadoSeLimpia() {
        val muestras = mutableListOf<FloatArray>()
        val liberado = CountDownLatch(1)
        val motor = object : MotorSegmentos {
            override fun transcribir(muestrasRecibidas: FloatArray): String {
                muestras += muestrasRecibidas
                return muestrasRecibidas[0].toInt().toString()
            }
            override fun close() {}
        }
        val salida = mutableListOf<ResultadoPcm>()
        ReconocedorSegmentado(Detector(), motor) { liberado.countDown() }.use {
            salida += it.aceptar(shortArrayOf(0), 1)
            salida += it.aceptar(shortArrayOf(4), 1)
            salida += it.aceptar(shortArrayOf(0), 1)
            salida += it.aceptar(shortArrayOf(-7), 1)
            it.finalizar({ true }, salida::add)
        }
        assertTrue(liberado.await(2, TimeUnit.SECONDS))
        assertEquals(listOf(ResultadoPcm("4", true), ResultadoPcm("7", true)), salida.filter { it.confirmado })
        assertTrue(salida.filterNot { it.confirmado }.all { it.texto == ReconocedorSegmentado.EN_CURSO })
        assertEquals(2, muestras.size)
        assertTrue(muestras.all { it[0] == 0f })
    }

    @Test
    fun cancelarDescartaResultadosYEsperaAntesDeLiberarMotor() {
        val entrada = CountDownLatch(1)
        val cancelar = CountDownLatch(1)
        val salio = CountDownLatch(1)
        val liberado = CountDownLatch(1)
        val pendientesAlCerrar = AtomicLong(-1)
        val motor = object : MotorSegmentos {
            override fun transcribir(muestras: FloatArray): String {
                entrada.countDown()
                try { cancelar.await(2, TimeUnit.SECONDS) }
                finally { salio.countDown() }
                return "tardío"
            }
            override fun cancelar() { cancelar.countDown() }
            override fun close() { pendientesAlCerrar.set(salio.count) }
        }
        val salida = mutableListOf<ResultadoPcm>()
        ReconocedorSegmentado(Detector(), motor) { liberado.countDown() }.use {
            salida += it.aceptar(shortArrayOf(1), 1)
            assertTrue(entrada.await(2, TimeUnit.SECONDS))
            it.finalizar({ false }, salida::add)
        }
        assertTrue(liberado.await(2, TimeUnit.SECONDS))
        assertEquals(0L, pendientesAlCerrar.get())
        assertTrue(salida.none { it.confirmado })
    }

    @Test
    fun avisaQueUnTramoSeEstaTranscribiendoSinConfirmarlo() {
        val soltar = CountDownLatch(1)
        val motor = object : MotorSegmentos {
            override fun transcribir(muestras: FloatArray): String {
                soltar.await(2, TimeUnit.SECONDS)
                return "hola"
            }
            override fun close() {}
        }
        val salida = mutableListOf<ResultadoPcm>()
        ReconocedorSegmentado(Detector(), motor).use {
            assertEquals(emptyList<ResultadoPcm>(), it.aceptar(shortArrayOf(0), 1))
            assertEquals(listOf(ResultadoPcm(ReconocedorSegmentado.EN_CURSO, false)), it.aceptar(shortArrayOf(5), 1))
            soltar.countDown()
            it.finalizar({ true }, salida::add)
            assertEquals(emptyList<ResultadoPcm>(), it.aceptar(shortArrayOf(0), 1))
        }
        assertEquals(listOf(ResultadoPcm("hola", true)), salida)
    }

    @Test
    fun rechazaConfirmacionSiLaSesionCambiaDuranteLaEspera() {
        val motor = object : MotorSegmentos {
            override fun transcribir(muestras: FloatArray) = "tardío"
            override fun close() {}
        }
        val salida = mutableListOf<ResultadoPcm>()
        ReconocedorSegmentado(Detector(), motor).use {
            it.aceptar(shortArrayOf(-3), 1)
            var llamadas = 0
            it.finalizar({ ++llamadas <= 4 }, salida::add)
        }
        assertTrue(salida.isEmpty())
    }

    @Test
    fun elAudioAtrasadoAlAbrirElMotorNoLlenaLaCola() {
        // 1.4.0: tras cargar el motor llegan de corrido muchas frases cortas; sin esperar turno, la séptima fallaría.
        val motor = object : MotorSegmentos {
            override fun transcribir(muestras: FloatArray): String { Thread.sleep(3); return muestras[0].toInt().toString() }
            override fun close() {}
        }
        val textos = mutableListOf<String>()
        ReconocedorSegmentado(Detector(), motor).use { reconocedor ->
            for (n in 1..20) {
                val limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
                while (!reconocedor.listoParaMas()) { check(System.nanoTime() < limite); Thread.sleep(1) }
                reconocedor.aceptar(shortArrayOf(n.toShort()), 1).filter { it.confirmado }.forEach { textos += it.texto }
            }
            reconocedor.finalizar({ true }) { textos += it.texto }
        }
        assertEquals((1..20).map(Int::toString), textos)
    }
}
