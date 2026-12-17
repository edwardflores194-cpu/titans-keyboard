package com.titanskeyboard.keyboard

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** v0.2.9 (arreglos de la revisión): orígenes permitidos, proveedor, envío e importación que se puede detener. */
class MisGifsRevisionTest {
    @get:Rule val carpeta = TemporaryFolder()
    private val paquete = "com.titanskeyboard.app"
    private val gif = "GIF89a".toByteArray() + ByteArray(40)

    // ---------- Compartir: solo content:// de otra app ----------

    @Test fun origenesPermitidosYRechazados() {
        fun ok(esquema: String?, autoridad: String?, dueno: String? = null) =
            ReglasGifs.origenPermitido(esquema, autoridad, paquete) { dueno }
        assertTrue(ok("content", "com.whatsapp.provider.media"))
        assertTrue(ok("content", "media", dueno = "com.android.providers.media"))
        assertFalse("file://", ok("file", null))
        assertFalse("http", ok("https", "example.com"))
        assertFalse("sin esquema", ok(null, "com.whatsapp.provider.media"))
        assertFalse("sin autoridad", ok("content", ""))
        assertFalse("otro perfil", ok("content", "10@media"))
        assertFalse("Mis GIFs propio", ok("content", "$paquete.misgifs"))
        assertFalse("otro proveedor del paquete", ok("content", "$paquete.otra"))
        assertFalse("el paquete mismo", ok("CONTENT", paquete.uppercase()))
        assertFalse("autoridad con otro nombre pero del propio paquete", ok("content", "x.y", dueno = paquete))
    }

    @Test fun filtrarQuitaRepetidosYRespetaElTope() {
        val uris = (1..30).map { "content" to "app$it" } + listOf("content" to "app1", "file" to null, "content" to "$paquete.misgifs")
        val elegidos = ReglasGifs.filtrarOrigenes(uris, { it }, paquete) { null }
        assertEquals(ReglasGifs.MAX_POR_VEZ, elegidos.size)
        assertEquals(elegidos.distinct(), elegidos)
        assertTrue(elegidos.none { it.first != "content" || it.second!!.startsWith(paquete) })
    }

    // ---------- Proveedor: solo lectura, ruta exacta, autoridad propia ----------

    @Test fun proveedorSoloEntregaRutasExactas() {
        val propia = "$paquete.misgifs"
        val nombre = ReglasGifs.nombre("ab".repeat(16), TipoGif.GIF)
        assertEquals(nombre, ReglasGifs.nombreDeRuta(propia, propia, listOf("g", nombre)))
        assertNull("autoridad ajena", ReglasGifs.nombreDeRuta("otra.app", propia, listOf("g", nombre)))
        assertNull("sin autoridad", ReglasGifs.nombreDeRuta(null, propia, listOf("g", nombre)))
        assertNull("más segmentos", ReglasGifs.nombreDeRuta(propia, propia, listOf("g", nombre, "x")))
        assertNull("ruta con ..", ReglasGifs.nombreDeRuta(propia, propia, listOf("g", "..", nombre)))
        assertNull("carpeta distinta", ReglasGifs.nombreDeRuta(propia, propia, listOf("h", nombre)))
        assertNull("nombre ajeno", ReglasGifs.nombreDeRuta(propia, propia, listOf("g", "secreto.txt")))
        assertNull(ReglasGifs.nombreDeRuta(propia, propia, emptyList()))
        assertTrue(ReglasGifs.modoPermitido("r"))
        for (modo in listOf("w", "rw", "rwt", "wa", "R", "", null)) assertFalse("«$modo»", ReglasGifs.modoPermitido(modo))
    }

    // ---------- Envío: bloqueado en privado, campo sensible, ocupado o tipo que no coincide ----------

    @Test fun cuandoNoSeEnvia() {
        val nombre = ReglasGifs.nombre("cd".repeat(16), TipoGif.GIF)
        val mp4 = ReglasGifs.nombre("cd".repeat(16), TipoGif.MP4)
        val imagenes = arrayOf("image/gif", "image/png")
        fun permitido(sensible: Boolean = false, privado: Boolean = false, bloqueado: Boolean = false) =
            ReglasGifs.mostrar(!sensible, privado, bloqueado, disponible = true)
        assertNull(ReglasGifs.motivoNoEnvio(permitido(), false, nombre, TipoGif.GIF, imagenes))
        val noAhora = ReglasGifs.MotivoNoEnvio.NO_AHORA
        assertEquals(noAhora, ReglasGifs.motivoNoEnvio(permitido(privado = true), false, nombre, TipoGif.GIF, imagenes))
        assertEquals(noAhora, ReglasGifs.motivoNoEnvio(permitido(sensible = true), false, nombre, TipoGif.GIF, imagenes))
        assertEquals(noAhora, ReglasGifs.motivoNoEnvio(permitido(bloqueado = true), false, nombre, TipoGif.GIF, imagenes))
        assertEquals(noAhora, ReglasGifs.motivoNoEnvio(permitido(), ocupado = true, nombre, TipoGif.GIF, imagenes))
        assertEquals(ReglasGifs.MotivoNoEnvio.NOMBRE, ReglasGifs.motivoNoEnvio(permitido(), false, nombre, TipoGif.MP4, null))
        assertEquals(ReglasGifs.MotivoNoEnvio.NOMBRE, ReglasGifs.motivoNoEnvio(permitido(), false, "../x.gif", TipoGif.GIF, imagenes))
        assertEquals(ReglasGifs.MotivoNoEnvio.NO_ACEPTA, ReglasGifs.motivoNoEnvio(permitido(), false, nombre, TipoGif.GIF, null))
        assertEquals(ReglasGifs.MotivoNoEnvio.NO_ACEPTA_VIDEO, ReglasGifs.motivoNoEnvio(permitido(), false, mp4, TipoGif.MP4, imagenes))
        assertNull(ReglasGifs.motivoNoEnvio(permitido(), false, mp4, TipoGif.MP4, arrayOf("video/*")))
    }

    // ---------- Importación que no depende de la pantalla y se puede detener ----------

    private fun almacen() = AlmacenGifs(File(carpeta.root, ReglasGifs.CARPETA))

    /** Como un archivo de otra app que se traba: lee el principio y luego espera hasta que lo cierren. */
    private class Trabado(private val inicio: ByteArray) : InputStream() {
        val leyendo = CountDownLatch(1)
        private val cerrado = CountDownLatch(1)
        private var pos = 0
        override fun read(): Int = throw UnsupportedOperationException()
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (pos < inicio.size) {
                val n = minOf(len, inicio.size - pos)
                System.arraycopy(inicio, pos, b, off, n)
                pos += n
                return n
            }
            leyendo.countDown()
            cerrado.await(10, TimeUnit.SECONDS)
            throw IOException("cerrado")
        }
        override fun close() = cerrado.countDown()
    }

    @Test fun cancelarSueltaUnaLecturaTrabadaYNoDejaRestos() {
        val almacen = almacen()
        val trabado = Trabado(gif)
        val importacion = ImportacionGifs(almacen, listOf({ ByteArrayInputStream(gif) }, { trabado },
            { ByteArrayInputStream(gif + 1) }))
        var resumen: ResumenGifs? = null
        val hilo = thread { resumen = importacion.ejecutar() }
        assertTrue(trabado.leyendo.await(5, TimeUnit.SECONDS))
        importacion.detener(ImportacionGifs.Fin.CANCELADA)
        hilo.join(5000)
        assertFalse("el hilo terminó", hilo.isAlive)
        assertEquals(listOf(ResultadoGif.GUARDADO, ResultadoGif.CANCELADO, ResultadoGif.CANCELADO), resumen!!.resultados)
        assertEquals(ImportacionGifs.Fin.CANCELADA, importacion.fin)
        assertEquals(1, almacen.cantidad())
        assertTrue(almacen.carpeta.listFiles().orEmpty().none { it.name.startsWith(".tmp-") })
        assertEquals(AvisoGifs.CANCELADO, AvisosGifs.de(resumen!!, importacion.fin))
    }

    @Test fun tiempoAgotadoGanaSobreCancelarDespues() {
        val trabado = Trabado(gif)
        val importacion = ImportacionGifs(almacen(), listOf { trabado })
        val hilo = thread { importacion.ejecutar() }
        assertTrue(trabado.leyendo.await(5, TimeUnit.SECONDS))
        importacion.detener(ImportacionGifs.Fin.AGOTADA)
        importacion.detener(ImportacionGifs.Fin.CANCELADA)
        hilo.join(5000)
        assertEquals(ImportacionGifs.Fin.AGOTADA, importacion.fin)
    }

    @Test fun archivoQueNoAbreCuentaComoError() {
        val importacion = ImportacionGifs(almacen(), listOf({ null }, { throw SecurityException("sin permiso") },
            { ByteArrayInputStream(gif) }))
        val resumen = importacion.ejecutar()
        assertEquals(listOf(ResultadoGif.ERROR, ResultadoGif.ERROR, ResultadoGif.GUARDADO), resumen.resultados)
        assertEquals(AvisoGifs.MIXTO, AvisosGifs.de(resumen, importacion.fin))
    }

    @Test fun guardarSeDetieneSiYaNoSigue() {
        assertEquals(ResultadoGif.CANCELADO, almacen().guardar(ByteArrayInputStream(gif)) { false })
        assertEquals(0, almacen().cantidad())
    }

    @Test fun avisos() {
        val normal = ImportacionGifs.Fin.NORMAL
        assertEquals(AvisoGifs.NADA, AvisosGifs.de(ResumenGifs(emptyList()), normal))
        assertEquals(AvisoGifs.GUARDADO_UNO, AvisosGifs.de(ResumenGifs(listOf(ResultadoGif.GUARDADO)), normal))
        assertEquals(AvisoGifs.GUARDADOS, AvisosGifs.de(ResumenGifs(listOf(ResultadoGif.GUARDADO, ResultadoGif.GUARDADO)), normal))
        assertEquals(AvisoGifs.YA_ESTABA, AvisosGifs.de(ResumenGifs(listOf(ResultadoGif.YA_ESTABA)), normal))
        assertEquals(AvisoGifs.NO_GUARDADO, AvisosGifs.de(ResumenGifs(listOf(ResultadoGif.MUY_GRANDE)), normal))
        assertEquals(AvisoGifs.AGOTADO, AvisosGifs.de(ResumenGifs(listOf(ResultadoGif.GUARDADO)), ImportacionGifs.Fin.AGOTADA))
    }
}
