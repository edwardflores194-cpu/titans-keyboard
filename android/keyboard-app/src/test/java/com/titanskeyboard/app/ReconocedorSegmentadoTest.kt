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

        override fun aceptar(pcm: ShortArray, cantidad: Int, entregar: (FloatArray) -> Unit) {
            if (pcm[0] > 0) entregar(floatArrayOf(pcm[0].toFloat()))
            if (pcm[0] < 0) final = floatArrayOf(-pcm[0].toFloat())
        }

        override fun finalizar(entregar: (FloatArray) -> Unit) {
            val cola = final
            final = null
            cola?.let(entregar)
        }

        override fun close() {}
    }

    @Test
    fun cortaHablaContinuaSinCerrarLaSesionYReiniciaConSilencio() {
        val limite = LimiteHabla(limite = 110)
        val cortes = (1..25).filter { limite.cortar(hayVoz = true, nuevas = 10) }
        assertEquals(listOf(11, 22), cortes)
        assertTrue(!limite.cortar(hayVoz = false, nuevas = 10))
        assertTrue(!limite.cortar(hayVoz = true, nuevas = 100))
        assertTrue(limite.cortar(hayVoz = true, nuevas = 10))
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
}
