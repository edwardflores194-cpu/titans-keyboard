package com.titanskeyboard.app

import com.titanskeyboard.keyboard.MotorLocal
import java.io.EOFException
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CancellationException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LaboratorioVozTest {
    @get:Rule val temporales = TemporaryFolder()

    private fun wav(
        canales: Int = 1, frecuencia: Int = 16000, codigo: Int = 1,
        cantidad: Int = 8, declarado: Int = 54,
    ) = ByteBuffer.allocate(62).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray())
        putInt(declarado)
        put("WAVE".toByteArray())
        put("JUNK".toByteArray())
        putInt(1)
        put(42)
        put(0)
        put("fmt ".toByteArray())
        putInt(16)
        putShort(codigo.toShort())
        putShort(canales.toShort())
        putInt(frecuencia)
        putInt(frecuencia * 2)
        putShort(2)
        putShort(16)
        put("data".toByteArray())
        putInt(cantidad)
        putShort(Short.MIN_VALUE)
        putShort(-1)
        putShort(0)
        putShort(Short.MAX_VALUE)
    }.array()

    @Test fun wavMonoConMetadatoImparPreservaLasMuestrasExactas() {
        val pcm = leerWavLaboratorio(wav().inputStream())
        assertArrayEquals(shortArrayOf(Short.MIN_VALUE, -1, 0, Short.MAX_VALUE), pcm)
    }

    @Test fun rechazaEstereoFormatoIncompatibleYFrecuenciaDistinta() {
        listOf(wav(canales = 2), wav(codigo = 3), wav(frecuencia = 44100)).forEach { archivo ->
            assertThrows(IllegalArgumentException::class.java) { leerWavLaboratorio(archivo.inputStream()) }
        }
    }

    @Test fun acotaMemoriaYRechazaTamanoImposible() {
        val excesivo = LIMITE_LAB * 2 + 2
        listOf(
            wav(cantidad = excesivo, declarado = excesivo + 46),
            wav(cantidad = 7), wav(cantidad = 0), wav(cantidad = -1),
            wav(declarado = Int.MAX_VALUE), wav(declarado = 53),
        ).forEach { archivo ->
            assertThrows(IllegalArgumentException::class.java) { leerWavLaboratorio(archivo.inputStream()) }
        }
        assertThrows(EOFException::class.java) { leerWavLaboratorio(wav().copyOf(61).inputStream()) }
    }

    @Test fun werIgnoraPuntuacionYRespetaAcentos() {
        assertEquals(0.0, errorPorPalabra("¡Qué tal, Marisol! Don't", "que\u0301 TAL marisol don’t")!!, 0.0)
        assertEquals(0.5, errorPorPalabra("Qué tal", "que tal")!!, 0.0)
        assertNull(errorPorPalabra(" - ", "frase"))
    }

    @Test fun werCalculaBorradosSustitucionesEInserciones() {
        assertEquals(1.0, errorPorPalabra("Hoy es lunes", "")!!, 0.0)
        assertEquals(1.0 / 3, errorPorPalabra("Hoy es lunes", "hoy lunes")!!, 0.00001)
        assertEquals(0.5, errorPorPalabra("orden 402", "orden 403")!!, 0.0)
        assertEquals(2.0, errorPorPalabra("hoy", "solo para hoy")!!, 0.0)
    }

    @Test fun editarLaReferenciaDescartaWerYRespuestasEnCola() {
        val registro = RegistroComparacion()
        val turno = registro.version
        val muestra = MedicionVoz(
            motor = MotorLocal.VOSK, idioma = "es", transcripcion = "buen día",
            cargaMs = 15, primerParcialMs = 100, primerConfirmadoMs = 800, confirmacionAlCerrar = false,
            cierreMs = 15, tiempoMs = 815, cpuMs = 90, pssKiB = 35000,
            temperaturaInicial = null, temperaturaFinal = null, estadoTermico = 0, wer = 0.0,
        )
        assertFalse(registro.puedeExportar(turno))
        assertTrue(registro.recibir(turno, muestra.motor, muestra))
        assertTrue(registro.puedeExportar(turno))
        registro.invalidar()
        assertFalse(registro.recibir(turno, muestra.motor, muestra))
        assertTrue(registro.resultados.isEmpty())
        assertFalse(registro.puedeExportar(turno))
    }

    @Test fun elSelectorDeExportacionNoReutilizaUnaComparacionAnterior() {
        val registro = RegistroComparacion()
        val primera = registro.version
        assertTrue(registro.recibir(primera, MotorLocal.VOSK, null))
        assertTrue(registro.puedeExportar(primera))
        registro.invalidar()
        assertTrue(registro.fallos.isEmpty())
        assertTrue(registro.recibir(registro.version, MotorLocal.CANARY, null))
        assertFalse(registro.puedeExportar(primera))
        assertFalse(registro.puedeExportar(null))
        assertTrue(registro.puedeExportar(registro.version))
        assertEquals(listOf(MotorLocal.CANARY), registro.fallos)
    }

    @Test fun paqueteIncompletoNoPublicaArchivosYRespetaOtrosDatos() {
        val base = temporales.newFolder()
        val existente = File(base, "otro-modelo").apply { writeText("conservar") }
        assertThrows(IllegalArgumentException::class.java) {
            ModeloNemotron.instalar(base, "archivo incorrecto".byteInputStream()) {}
        }
        assertEquals(listOf(existente), base.listFiles()!!.toList())
        assertEquals("conservar", existente.readText())
    }

    @Test fun cancelaImportacionYRetiraTemporales() {
        val base = temporales.newFolder()
        val residuos = File(base, "nemotron-en-preparacion")
        assertTrue(residuos.mkdir())
        File(residuos, "anterior").writeText("interrumpido")
        assertThrows(CancellationException::class.java) {
            ModeloNemotron.instalar(base, ByteArray(65536).inputStream()) { throw CancellationException() }
        }
        assertFalse(residuos.exists())
        assertFalse(File(base, ModeloNemotron.VERSION).exists())
    }
}
