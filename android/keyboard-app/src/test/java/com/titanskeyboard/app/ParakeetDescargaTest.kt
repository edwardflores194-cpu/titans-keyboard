package com.titanskeyboard.app

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 1.4.0 · Descarga, comprobación e instalación de Parakeet (sin red: un servidor de mentira en memoria). */
class ParakeetDescargaTest {
    @get:Rule val temporal = TemporaryFolder()

    private val cdn = "https://release-assets.githubusercontent.com/github-production-release-asset/1/abc?sp=r&sig=x%3D"
    private val prefijo = "modelo-prueba/"

    private fun sha(bytes: ByteArray) = ModeloParakeet.hex(MessageDigest.getInstance("SHA-256").digest(bytes))

    private val piezas = linkedMapOf(
        // Al azar (con semilla): así el .tar.bz2 no se comprime y mide más de un bloque de lectura.
        "encoder.int8.onnx" to ByteArray(200_000).also { java.util.Random(53).nextBytes(it) },
        "decoder.int8.onnx" to ByteArray(9_000) { (it * 3).toByte() },
        "joiner.int8.onnx" to ByteArray(5_000) { (it * 5).toByte() },
        "tokens.txt" to "hola 0\nmundo 1\n".toByteArray(),
    )

    /** Un .tar.bz2 como el de sherpa-onnx: los cuatro archivos más otros que no se usan. */
    private fun paquete(cambiar: String? = null, extra: List<Pair<String, ByteArray>> = emptyList()): ByteArray {
        val salida = ByteArrayOutputStream()
        TarArchiveOutputStream(BZip2CompressorOutputStream(salida)).use { tar ->
            val todos = listOf(prefijo + "README.md" to "léeme".toByteArray()) +
                piezas.map { (nombre, datos) -> prefijo + nombre to if (nombre == cambiar) datos.copyOf().also { it[0] = 99 } else datos } +
                extra
            for ((nombre, datos) in todos) {
                tar.putArchiveEntry(TarArchiveEntry(nombre).apply { size = datos.size.toLong() })
                tar.write(datos)
                tar.closeArchiveEntry()
            }
        }
        return salida.toByteArray()
    }

    private fun edicion(paquete: ByteArray) = ModeloParakeet.Edicion(
        "prueba", paquete.size.toLong(), sha(paquete),
        piezas.map { (nombre, datos) -> ModeloParakeet.Pieza(nombre, datos.size.toLong(), sha(datos)) },
    )

    // ---------- Servidor de mentira ----------

    private class Respuesta(
        override val codigo: Int, private val cabeceras: Map<String, String>, override val largo: Long,
        override val cuerpo: InputStream,
    ) : RespuestaDescarga {
        override fun cabecera(nombre: String) = cabeceras[nombre]
        override fun close() {}
    }

    /** GitHub (302 a la CDN) y la CDN (respeta Range). [cortarEn]: la conexión se cae tras ese byte. */
    private inner class Servidor(
        val datos: ByteArray,
        val redireccion: String? = cdn,
        val ignorarRange: Boolean = false,
        var cortarEn: Long? = null,
    ) : ConectorDescarga {
        val pedidos = mutableListOf<Pair<String, Long>>()
        override fun abrir(url: String, desde: Long): RespuestaDescarga {
            pedidos += url to desde
            if (url == ModeloParakeet.URL && redireccion != null) {
                return Respuesta(302, mapOf("Location" to redireccion), 0, ByteArrayInputStream(ByteArray(0)))
            }
            val inicio = if (ignorarRange) 0L else desde
            val resto = datos.copyOfRange(inicio.toInt(), datos.size)
            val corte = cortarEn
            val cuerpo: InputStream = if (corte == null) ByteArrayInputStream(resto) else object : InputStream() {
                var pos = inicio
                override fun read(): Int = throw UnsupportedOperationException()
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (pos >= corte) throw IOException("conexión caída")
                    if (pos >= datos.size) return -1
                    val n = minOf(len.toLong(), corte - pos, datos.size - pos).toInt()
                    System.arraycopy(datos, pos.toInt(), b, off, n)
                    pos += n
                    return n
                }
            }
            return if (inicio > 0) Respuesta(206, mapOf("Content-Range" to "bytes $inicio-${datos.size - 1}/${datos.size}"), resto.size.toLong(), cuerpo)
            else Respuesta(200, emptyMap(), datos.size.toLong(), cuerpo)
        }
    }

    // ---------- Reglas ----------

    @Test fun soloLaDireccionDelPaqueteYLaCdnDeGithub() {
        assertTrue(ReglasDescarga.inicioPermitido(ModeloParakeet.URL))
        assertFalse(ReglasDescarga.inicioPermitido(ModeloParakeet.URL + "?x=1"))
        assertFalse(ReglasDescarga.inicioPermitido("https://github.com/otro/repo/releases/download/x/y.tar.bz2"))
        assertTrue(ReglasDescarga.redireccionPermitida(cdn))
        assertTrue(ReglasDescarga.redireccionPermitida("https://objects.githubusercontent.com/x/y?z=1"))
        assertFalse(ReglasDescarga.redireccionPermitida("http://release-assets.githubusercontent.com/x"))
        assertFalse(ReglasDescarga.redireccionPermitida("https://release-assets.githubusercontent.com.malo.com/x"))
        assertFalse(ReglasDescarga.redireccionPermitida("https://malo.com/x"))
        assertFalse(ReglasDescarga.redireccionPermitida("https://yo:clave@release-assets.githubusercontent.com/x"))
        assertFalse(ReglasDescarga.redireccionPermitida("https://release-assets.githubusercontent.com:8443/x"))
        assertFalse(ReglasDescarga.redireccionPermitida("https://release-assets.githubusercontent.com/a/../b"))
        assertFalse(ReglasDescarga.redireccionPermitida(null))
        assertFalse(ReglasDescarga.redireccionPermitida("no es una dirección"))
    }

    @Test fun alVolverSoloSigueSolaSiSePidioYLaRedNoEsMedida() {
        fun sigue(
            pedida: Boolean = true, trabajando: Boolean = false, listo: Boolean = false,
            error: MotivoDescarga? = null, medida: Boolean = false,
        ) = ReglasDescarga.sigueSola(pedida, trabajando, listo, error, medida)
        assertTrue(sigue())
        assertTrue(sigue(error = MotivoDescarga.RED))
        assertFalse("con datos del celular no sigue sola", sigue(medida = true))
        assertFalse(sigue(error = MotivoDescarga.RED, medida = true))
        assertFalse(sigue(pedida = false))
        assertFalse(sigue(trabajando = true))
        assertFalse(sigue(listo = true))
        for (m in listOf(MotivoDescarga.SERVIDOR, MotivoDescarga.ESPACIO, MotivoDescarga.HUELLA)) assertFalse(sigue(error = m))
    }

    @Test fun lasHuellasFijadasTienenElFormatoCorrecto() {
        for (edicion in ModeloParakeet.EDICIONES) {
            assertTrue(edicion.paqueteSha256.matches(Regex("[0-9a-f]{64}")))
            assertEquals(listOf("encoder.int8.onnx", "decoder.int8.onnx", "joiner.int8.onnx", "tokens.txt"), edicion.piezas.map { it.nombre })
            edicion.piezas.forEach { assertTrue(it.sha256.matches(Regex("[0-9a-f]{64}"))) }
        }
        assertEquals(488_251_891L, ModeloParakeet.ESPERADA.paqueteBytes)
        assertEquals(ModeloParakeet.EDICION_ANTERIOR, ModeloParakeet.edicionPorTamano(487_211_443L))
        assertNull(ModeloParakeet.edicionPorTamano(123L))
    }

    @Test fun respuestaDelServidor() {
        val total = ModeloParakeet.ESPERADA.paqueteBytes
        assertEquals(ReglasDescarga.Plan(0, total), ReglasDescarga.interpretar(200, null, total, 0))
        assertEquals(ReglasDescarga.Plan(0, total), ReglasDescarga.interpretar(200, null, total, 5_000)) // ignoró el Range
        assertEquals(ReglasDescarga.Plan(100, total), ReglasDescarga.interpretar(206, "bytes 100-${total - 1}/$total", total - 100, 100))
        fun motivo(bloque: () -> Unit): MotivoDescarga? = try { bloque(); null } catch (e: ErrorDescarga) { e.motivo }
        assertEquals(MotivoDescarga.SERVIDOR, motivo { ReglasDescarga.interpretar(206, "bytes 99-${total - 1}/$total", 0, 100) })
        assertEquals(MotivoDescarga.SERVIDOR, motivo { ReglasDescarga.interpretar(206, "basura", 0, 100) })
        assertEquals(MotivoDescarga.SERVIDOR, motivo { ReglasDescarga.interpretar(404, null, 0, 0) })
        assertEquals(MotivoDescarga.SERVIDOR, motivo { ReglasDescarga.interpretar(200, null, -1, 0) })
        assertEquals(MotivoDescarga.HUELLA, motivo { ReglasDescarga.interpretar(200, null, 1234, 0) }) // otra edición
    }

    @Test fun espacioLibre() {
        val e = ModeloParakeet.ESPERADA
        val necesario = e.paqueteBytes + e.bytesModelo + ReglasDescarga.MARGEN_BYTES
        assertTrue(ReglasDescarga.espacioSuficiente(necesario, 0))
        assertFalse(ReglasDescarga.espacioSuficiente(necesario - 1, 0))
        assertTrue(ReglasDescarga.espacioSuficiente(necesario - 1000, 1000)) // lo ya bajado no cuenta otra vez
        assertTrue(ReglasDescarga.mbNecesarios(0) in 1400L..1500L)
        assertEquals(37, ReglasDescarga.porcentaje(37, 100))
        assertEquals(0, ReglasDescarga.porcentaje(5, 0))
    }

    @Test fun estadoSegunElDisco() {
        assertEquals(EstadoParakeet.Listo, EstadoParakeet.deDisco(true, 50, 100))
        assertEquals(EstadoParakeet.EnPausa(50), EstadoParakeet.deDisco(false, 50, 100))
        assertEquals(EstadoParakeet.NoDescargado, EstadoParakeet.deDisco(false, 0, 100))
        assertTrue(EstadoParakeet.Descargando(3).trabajando)
        assertTrue(EstadoParakeet.Preparando(3).trabajando)
        assertFalse(EstadoParakeet.EnPausa(3).trabajando)
    }

    // ---------- Descarga ----------

    @Test fun bajaSiguiendoUnaSolaRedireccionALaCdn() {
        val datos = paquete()
        val servidor = Servidor(datos)
        val parcial = temporal.newFile("p.parcial").apply { delete() }
        val edicion = DescargadorPaquete(servidor, listOf(edicion(datos))).bajar(parcial, { false }) { _, _ -> }
        assertEquals(datos.size.toLong(), edicion.paqueteBytes)
        assertArrayEquals(datos, parcial.readBytes())
        assertEquals(listOf(ModeloParakeet.URL to 0L, cdn to 0L), servidor.pedidos)
    }

    @Test fun seReanudaDesdeLoBajadoConRange() {
        val datos = paquete()
        val parcial = temporal.newFile("p.parcial")
        val servidor = Servidor(datos, cortarEn = 30_000)
        val descargador = DescargadorPaquete(servidor, listOf(edicion(datos)))
        try {
            descargador.bajar(parcial, { false }) { _, _ -> }
            fail("debía cortarse")
        } catch (e: ErrorDescarga) {
            assertEquals(MotivoDescarga.RED, e.motivo)
        }
        assertEquals(30_000L, parcial.length())
        servidor.cortarEn = null
        servidor.pedidos.clear()
        descargador.bajar(parcial, { false }) { _, _ -> }
        assertArrayEquals(datos, parcial.readBytes())
        assertEquals(listOf(ModeloParakeet.URL to 30_000L, cdn to 30_000L), servidor.pedidos)
    }

    @Test fun siElServidorIgnoraElRangeSeEmpiezaDeCero() {
        val datos = paquete()
        val parcial = temporal.newFile("p.parcial").apply { writeBytes(ByteArray(1000) { 7 }) }
        DescargadorPaquete(Servidor(datos, ignorarRange = true), listOf(edicion(datos))).bajar(parcial, { false }) { _, _ -> }
        assertArrayEquals(datos, parcial.readBytes())
    }

    @Test fun redireccionAOtroSitioSeRechaza() {
        val datos = paquete()
        val parcial = temporal.newFile("p.parcial").apply { delete() }
        val servidor = Servidor(datos, redireccion = "https://malo.com/paquete.tar.bz2")
        try {
            DescargadorPaquete(servidor, listOf(edicion(datos))).bajar(parcial, { false }) { _, _ -> }
            fail("debía rechazarse")
        } catch (e: ErrorDescarga) {
            assertEquals(MotivoDescarga.SERVIDOR, e.motivo)
        }
        assertEquals(1, servidor.pedidos.size) // nunca se abrió el otro sitio
    }

    @Test fun cancelarDejaLoBajadoParaSeguir() {
        val datos = paquete()
        val parcial = temporal.newFile("p.parcial").apply { delete() }
        var cancelado = false
        try {
            DescargadorPaquete(Servidor(datos), listOf(edicion(datos))).bajar(parcial, { cancelado }) { hecho, _ ->
                if (hecho > 0) cancelado = true
            }
            fail("debía cancelarse")
        } catch (_: CancellationException) {
        }
        assertTrue(parcial.length() in 1 until datos.size)
    }

    // ---------- Instalación ----------

    @Test fun instalaSoloLosCuatroArchivosVerificados() {
        val datos = paquete(extra = listOf("../fuera.txt" to "malo".toByteArray(), "/tmp/absoluto" to "malo".toByteArray()))
        val base = temporal.newFolder("base")
        val archivo = File(base, ModeloParakeet.PARCIAL).apply { writeBytes(datos) }
        val avance = mutableListOf<Int>()
        ModeloParakeet.instalar(base, archivo, { false }, { avance += it }, listOf(edicion(datos)), prefijo)
        val carpeta = File(base, ModeloParakeet.CARPETA)
        assertEquals(setOf("encoder.int8.onnx", "decoder.int8.onnx", "joiner.int8.onnx", "tokens.txt", ModeloParakeet.MARCA),
            carpeta.list()!!.toSet())
        piezas.forEach { (nombre, bytes) -> assertArrayEquals(bytes, File(carpeta, nombre).readBytes()) }
        assertFalse(archivo.exists()) // el paquete se borra al terminar
        assertFalse(File(base, "fuera.txt").exists())
        assertFalse(File(temporal.root, "fuera.txt").exists())
        assertEquals(100, avance.last())
        assertNotNull(ModeloParakeet.lista(base, listOf(edicion(datos))))
        // Un archivo que cambia de tamaño deja de contar como instalado.
        File(carpeta, "joiner.int8.onnx").appendBytes(byteArrayOf(1))
        assertNull(ModeloParakeet.lista(base, listOf(edicion(datos))))
    }

    @Test fun unArchivoAlteradoNoSePublicaYSeBorraElPaquete() {
        val bueno = paquete()
        val alterado = paquete(cambiar = "encoder.int8.onnx")
        val base = temporal.newFolder("base")
        // La edición dice la huella del paquete alterado, pero el encoder adentro no es el esperado.
        val edicion = edicion(bueno).copy(paqueteBytes = alterado.size.toLong(), paqueteSha256 = sha(alterado))
        val archivo = File(base, ModeloParakeet.PARCIAL).apply { writeBytes(alterado) }
        try {
            ModeloParakeet.instalar(base, archivo, { false }, {}, listOf(edicion), prefijo)
            fail("debía fallar")
        } catch (e: ErrorDescarga) {
            assertEquals(MotivoDescarga.HUELLA, e.motivo)
        }
        assertFalse(File(base, ModeloParakeet.CARPETA).exists())
        assertFalse(archivo.exists())
        assertNull(ModeloParakeet.lista(base, listOf(edicion)))
    }

    @Test fun paqueteConOtraHuellaSeRechaza() {
        val datos = paquete()
        val base = temporal.newFolder("base")
        val archivo = File(base, ModeloParakeet.PARCIAL).apply { writeBytes(datos.copyOf().also { it[it.size - 1] = 0x55 }) }
        try {
            ModeloParakeet.instalar(base, archivo, { false }, {}, listOf(edicion(datos)), prefijo)
            fail("debía fallar")
        } catch (e: ErrorDescarga) {
            assertEquals(MotivoDescarga.HUELLA, e.motivo)
        }
        assertFalse(File(base, ModeloParakeet.CARPETA).exists())
    }

    @Test fun cancelarAlComprobarNoBorraLoBajado() {
        val datos = paquete()
        val base = temporal.newFolder("base")
        val archivo = File(base, ModeloParakeet.PARCIAL).apply { writeBytes(datos) }
        try {
            ModeloParakeet.instalar(base, archivo, { true }, {}, listOf(edicion(datos)), prefijo)
            fail("debía cancelarse")
        } catch (_: CancellationException) {
        }
        assertTrue(archivo.exists())
        assertFalse(File(base, ModeloParakeet.CARPETA).exists())
    }

    // ---------- Gestor (de punta a punta) ----------

    private object EnElMismoHilo : AbstractExecutorService() {
        override fun execute(command: Runnable) = command.run()
        override fun shutdown() {}
        override fun shutdownNow(): MutableList<Runnable> = mutableListOf()
        override fun isShutdown() = false
        override fun isTerminated() = false
        override fun awaitTermination(timeout: Long, unit: TimeUnit) = true
    }

    @Test fun gestorDescargaComprobandoYQuedaListo() {
        val datos = paquete()
        val base = temporal.newFolder("base")
        val cambios = mutableListOf<Boolean>()
        val estados = mutableListOf<EstadoParakeet>()
        val gestor = GestorParakeet(base, Servidor(datos), EnElMismoHilo, { it.run() }, { Long.MAX_VALUE / 2 },
            alCambiarModelo = { cambios += it }, ediciones = listOf(edicion(datos)), prefijo = prefijo)
        gestor.observar { estados += it }
        assertEquals(EstadoParakeet.NoDescargado, gestor.estado)
        assertTrue(gestor.descargar())
        assertEquals(EstadoParakeet.Listo, gestor.estado)
        assertEquals(listOf(true), cambios)
        assertTrue(estados.any { it is EstadoParakeet.Descargando })
        assertTrue(estados.any { it is EstadoParakeet.Preparando })
        assertFalse(gestor.descargar()) // ya está listo

        var borrado: Boolean? = null
        gestor.borrar({ ModeloParakeet.borrarTodo(base) }) { borrado = it }
        assertEquals(true, borrado)
        assertEquals(listOf(true, false), cambios)
        assertEquals(EstadoParakeet.NoDescargado, gestor.estado)
        assertFalse(File(base, ModeloParakeet.CARPETA).exists())
    }

    @Test fun gestorSinEspacioNoDescarga() {
        val datos = paquete()
        val servidor = Servidor(datos)
        val gestor = GestorParakeet(temporal.newFolder("base"), servidor, EnElMismoHilo, { it.run() }, { 10L },
            ediciones = listOf(edicion(datos)), prefijo = prefijo)
        assertFalse(gestor.descargar())
        assertEquals(MotivoDescarga.ESPACIO, (gestor.estado as EstadoParakeet.Error).motivo)
        assertTrue(servidor.pedidos.isEmpty())
    }

    @Test fun gestorConCorteQuedaEnErrorDeRedYSigue() {
        val datos = paquete()
        val servidor = Servidor(datos, cortarEn = 20_000)
        val base = temporal.newFolder("base")
        val gestor = GestorParakeet(base, servidor, EnElMismoHilo, { it.run() }, { Long.MAX_VALUE / 2 },
            ediciones = listOf(edicion(datos)), prefijo = prefijo)
        gestor.descargar()
        assertEquals(MotivoDescarga.RED, (gestor.estado as EstadoParakeet.Error).motivo)
        servidor.cortarEn = null
        assertTrue(gestor.descargar())
        assertEquals(EstadoParakeet.Listo, gestor.estado)
        assertEquals(20_000L, servidor.pedidos.last().second) // siguió desde lo bajado
    }

    @Test fun borrarMientrasSeDictaNoBorraNada() {
        val datos = paquete()
        val base = temporal.newFolder("base")
        val gestor = GestorParakeet(base, Servidor(datos), EnElMismoHilo, { it.run() }, { Long.MAX_VALUE / 2 },
            ediciones = listOf(edicion(datos)), prefijo = prefijo)
        gestor.descargar()
        var borrado: Boolean? = null
        gestor.borrar({ false }) { borrado = it }
        assertEquals(false, borrado)
        assertEquals(EstadoParakeet.Listo, gestor.estado)
    }
}
