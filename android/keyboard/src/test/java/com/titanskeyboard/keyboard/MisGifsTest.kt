package com.titanskeyboard.keyboard

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream

/** v0.2.9 · «Mis GIFs»: tipo por los bytes, nombres generados, topes, carpeta privada y cuándo se ofrece. */
class MisGifsTest {
    @get:Rule val carpeta = TemporaryFolder()

    private fun bytes(vararg partes: Any): ByteArray {
        val salida = java.io.ByteArrayOutputStream()
        for (parte in partes) when (parte) {
            is String -> salida.write(parte.toByteArray(Charsets.ISO_8859_1))
            is Int -> salida.write(parte)
            is ByteArray -> salida.write(parte)
        }
        return salida.toByteArray()
    }

    private fun gif(relleno: Int = 64) = bytes("GIF89a", ByteArray(relleno) { it.toByte() })
    private fun webp(animado: Boolean) = bytes("RIFF", 0, 0, 0, 0, "WEBP", "VP8X", 10, 0, 0, 0,
        if (animado) 0x02 else 0x00, ByteArray(40))
    private fun mp4(marca: String, tamano: Int = 24) = bytes(0, 0, 0, tamano, "ftyp", marca, ByteArray(40))

    // ---------- El tipo se decide solo por los bytes ----------

    @Test fun reconoceGifWebpAnimadoYMp4() {
        assertEquals(TipoGif.GIF, ReglasGifs.detectar(bytes("GIF87a", ByteArray(10))))
        assertEquals(TipoGif.GIF, ReglasGifs.detectar(gif()))
        assertEquals(TipoGif.WEBP, ReglasGifs.detectar(webp(animado = true)))
        for (marca in listOf("isom", "mp42", "mp41", "avc1", "iso5")) {
            assertEquals(marca, TipoGif.MP4, ReglasGifs.detectar(mp4(marca)))
        }
    }

    @Test fun rechazaLoQueNoEsGifAunqueSeLlameAsi() {
        assertNull("WebP quieto", ReglasGifs.detectar(webp(animado = false)))
        assertNull("PNG", ReglasGifs.detectar(bytes(0x89, "PNG", 13, 10, 26, 10, ByteArray(30))))
        assertNull("JPEG", ReglasGifs.detectar(bytes(0xFF, 0xD8, 0xFF, 0xE0, ByteArray(30))))
        assertNull("HEIC (foto)", ReglasGifs.detectar(mp4("heic")))
        assertNull("QuickTime", ReglasGifs.detectar(mp4("qt  ")))
        assertNull("3GP", ReglasGifs.detectar(mp4("3gp4")))
        assertNull("caja ftyp imposible", ReglasGifs.detectar(mp4("isom", tamano = 4)))
        assertNull("texto", ReglasGifs.detectar("<html><script>".toByteArray()))
        assertNull("vacío", ReglasGifs.detectar(ByteArray(0)))
        assertNull("cabecera cortada", ReglasGifs.detectar(bytes("GIF8")))
        // Lo leído manda: una cabecera de GIF de la que solo se leyeron 4 bytes no cuenta.
        assertNull(ReglasGifs.detectar(gif(), largo = 4))
    }

    // ---------- Nombres generados por la app (sin el nombre original ni rutas) ----------

    @Test fun nombresGeneradosYValidados() {
        val huella = "0123456789abcdef".repeat(4)
        val nombre = ReglasGifs.nombre(huella, TipoGif.GIF)
        assertEquals("g0123456789abcdef0123456789abcdef.gif", nombre)
        assertEquals(TipoGif.GIF, ReglasGifs.tipoDeNombre(nombre))
        assertEquals(TipoGif.MP4, ReglasGifs.tipoDeNombre(ReglasGifs.nombre(huella, TipoGif.MP4)))
        for (malo in listOf(null, "", "../$nombre", "a/$nombre", nombre.uppercase(), "gato.gif",
            "g0123456789abcdef0123456789abcdef.png", "g0123456789abcdef0123456789abcde.gif", ".tmp-1234",
            "g0123456789abcdef0123456789abcdef.gif/..", "g0123456789abcdef0123456789abcdeg.gif")) {
            assertNull("«$malo»", ReglasGifs.tipoDeNombre(malo))
        }
        assertThrows(IllegalArgumentException::class.java) { ReglasGifs.nombre("../../x", TipoGif.GIF) }
    }

    // ---------- Cuándo se ofrece la pestaña GIF ----------

    @Test fun pestanaGifSoloDondeSePermite() {
        assertTrue(ReglasGifs.mostrar(permiteAyudas = true, privado = false, bloqueado = false, disponible = true))
        assertFalse("contraseña, PIN o sensible", ReglasGifs.mostrar(false, false, false, true))
        assertFalse("modo privado", ReglasGifs.mostrar(true, true, false, true))
        assertFalse("teléfono bloqueado", ReglasGifs.mostrar(true, false, true, true))
        assertFalse("app sin Mis GIFs", ReglasGifs.mostrar(true, false, false, false))
    }

    @Test fun camposQueAceptanCadaTipo() {
        assertFalse("sin lista: solo texto", ReglasGifs.acepta(null, "image/gif"))
        assertFalse(ReglasGifs.acepta(emptyArray(), "image/gif"))
        assertTrue(ReglasGifs.acepta(arrayOf("image/gif"), "image/gif"))
        assertTrue(ReglasGifs.acepta(arrayOf("image/png", "image/*"), "image/webp"))
        assertTrue(ReglasGifs.acepta(arrayOf("*/*"), "video/mp4"))
        assertTrue(ReglasGifs.acepta(arrayOf("Image/GIF; charset=x"), "image/gif"))
        assertFalse(ReglasGifs.acepta(arrayOf("image/png", "image/jpeg"), "image/gif"))
        assertFalse("un campo de imágenes no recibe el mp4", ReglasGifs.acepta(arrayOf("image/*"), "video/mp4"))
        assertFalse(ReglasGifs.acepta(arrayOf("image", "/gif", "basura"), "image/gif"))
    }

    // ---------- Carpeta privada: guardar, repetir, topes y quitar ----------

    private fun almacen() = AlmacenGifs(File(carpeta.root, ReglasGifs.CARPETA))

    @Test fun guardaUnaVezYReconoceElRepetido() {
        val almacen = almacen()
        assertEquals(ResultadoGif.GUARDADO, almacen.guardar(ByteArrayInputStream(gif())))
        assertEquals(ResultadoGif.YA_ESTABA, almacen.guardar(ByteArrayInputStream(gif())))
        assertEquals(ResultadoGif.GUARDADO, almacen.guardar(ByteArrayInputStream(mp4("mp42"))))
        val lista = almacen.lista()
        assertEquals(2, lista.size)
        assertEquals(setOf(TipoGif.GIF, TipoGif.MP4), lista.map { it.tipo }.toSet())
        lista.forEach { assertNotNull(ReglasGifs.tipoDeNombre(it.nombre)) }
        assertNoQuedanTemporales(almacen)
    }

    @Test fun cortaAlPasarDeDiezMegasSinDejarRestos() {
        val almacen = almacen()
        val grande = object : InputStream() {
            var dados = 0L
            override fun read(): Int = if (dados++ < 6) "GIF89a"[dados.toInt() - 1].code else if (dados > ReglasGifs.MAX_BYTES + 10) -1 else 0
        }
        assertEquals(ResultadoGif.MUY_GRANDE, almacen.guardar(grande))
        assertTrue(almacen.lista().isEmpty())
        assertNoQuedanTemporales(almacen)
        // Justo 10 MB sí entra.
        val justo = ByteArray(ReglasGifs.MAX_BYTES.toInt()).also { "GIF89a".toByteArray().copyInto(it) }
        assertEquals(ResultadoGif.GUARDADO, almacen.guardar(ByteArrayInputStream(justo)))
    }

    @Test fun rechazaLoQueNoEsGifYRespetaElTope() {
        val almacen = almacen()
        assertEquals(ResultadoGif.NO_ES_GIF, almacen.guardar(ByteArrayInputStream("hola".toByteArray())))
        assertNoQuedanTemporales(almacen)
        almacen.carpeta.mkdirs()
        repeat(ReglasGifs.MAX_GIFS) { indice ->
            File(almacen.carpeta, ReglasGifs.nombre("%032x".format(indice), TipoGif.GIF)).writeBytes(gif())
        }
        assertEquals(ReglasGifs.MAX_GIFS, almacen.cantidad())
        assertEquals(ResultadoGif.LLENO, almacen.guardar(ByteArrayInputStream(gif(relleno = 99))))
        assertEquals(ReglasGifs.MAX_GIFS, almacen.cantidad())
        assertNoQuedanTemporales(almacen)
    }

    @Test fun soloEntregaArchivosPropiosDentroDeLaCarpeta() {
        val almacen = almacen()
        almacen.guardar(ByteArrayInputStream(gif()))
        val nombre = almacen.lista().single().nombre
        assertNotNull(almacen.archivo(nombre))
        File(carpeta.root, "secreto.txt").writeText("x")
        File(almacen.carpeta, "ajeno.gif").writeBytes(gif())
        assertNull(almacen.archivo("../secreto.txt"))
        assertNull(almacen.archivo("ajeno.gif"))
        assertNull(almacen.archivo(null))
        assertEquals("los archivos ajenos no salen en la lista", 1, almacen.lista().size)
        assertThrows(IllegalArgumentException::class.java) { almacen.ruta("../secreto.txt") }
        assertTrue(almacen.quitar(nombre))
        assertFalse(almacen.quitar(nombre))
        assertFalse(almacen.quitar("../secreto.txt"))
        assertTrue(File(carpeta.root, "secreto.txt").exists())
    }

    @Test fun quitarTodosDejaLaCarpetaVacia() {
        val almacen = almacen()
        almacen.guardar(ByteArrayInputStream(gif()))
        almacen.guardar(ByteArrayInputStream(webp(animado = true)))
        File(almacen.carpeta, ".tmp-abc").writeBytes(ByteArray(3))
        assertEquals(2, almacen.quitarTodos())
        assertEquals(0, almacen.cantidad())
        assertNoQuedanTemporales(almacen)
    }

    @Test fun resumenDelAviso() {
        val resumen = ResumenGifs(listOf(ResultadoGif.GUARDADO, ResultadoGif.YA_ESTABA, ResultadoGif.MUY_GRANDE,
            ResultadoGif.MUY_GRANDE, ResultadoGif.NO_ES_GIF))
        assertEquals(1, resumen.guardados)
        assertEquals(1, resumen.yaEstaban)
        assertEquals(3, resumen.fallidos)
        assertEquals(ResultadoGif.MUY_GRANDE, resumen.motivo)
        assertNull(ResumenGifs(listOf(ResultadoGif.GUARDADO)).motivo)
    }

    @Test fun miniaturaReducidaConservaLaProporcion() {
        assertEquals(200 to 100, MiniaturasGifs.ajustar(800, 400, 200))
        assertEquals(50 to 100, MiniaturasGifs.ajustar(100, 200, 100))
        assertEquals("nunca se agranda", 40 to 30, MiniaturasGifs.ajustar(40, 30, 200))
        assertEquals(1 to 1, MiniaturasGifs.ajustar(0, -5, 200))
    }

    private fun assertNoQuedanTemporales(almacen: AlmacenGifs) {
        assertTrue(almacen.carpeta.listFiles().orEmpty().none { it.name.startsWith(".tmp-") })
    }
}
