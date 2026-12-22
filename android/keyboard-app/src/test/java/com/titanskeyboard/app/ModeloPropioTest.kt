package com.titanskeyboard.app

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 1.4.0 · Descarga y comprobación del modelo propio (sin red: un servidor de mentira en memoria). */
class ModeloPropioTest {
    /** El siguiente de la lista puede ser de Internet: los textos lo dicen y no prometen que «nunca sale». */
    @Test fun losTextosDicenQueElSiguienteDeLaListaPuedeUsarInternet() {
        for ((carpeta, interruptor) in listOf("values" to "«Usar Internet»", "values-es" to "«Usar Internet»", "values-en" to "“Use internet”")) {
            val lineas = File("src/main/res/$carpeta/modelo_propio.xml").readLines() + File("src/main/res/$carpeta/strings.xml").readLines()
            for (clave in listOf("tkm_info", "tkm_seguro_usar_privado", "tk_nano_info")) {
                val texto = lineas.single { "name=\"$clave\"" in it }
                assertTrue("$carpeta/$clave", interruptor in texto)
                assertFalse("$carpeta/$clave", "never leaves the phone" in texto || "nunca sale del teléfono" in texto)
            }
        }
    }

    /** Lo que ML Kit arrastra y la app quita: el envío de estadísticas y la fuente de emojis de los servicios de Google. */
    @Test fun elManifiestoQuitaLasEstadisticasYLaFuenteDeEmojis() {
        val manifiesto = File("src/main/AndroidManifest.xml").readText()
        for (nombre in listOf("backend:com.google.android.datatransport.cct.CctBackendFactory", "androidx.emoji2.text.EmojiCompatInitializer")) {
            assertTrue(nombre, Regex(Regex.escape(nombre) + "\"\\s+tools:node=\"remove\"").containsMatchIn(manifiesto))
        }
    }

    @get:Rule val temporal = TemporaryFolder()

    private val datos = ByteArray(300_000).also { java.util.Random(56).nextBytes(it) }
    private fun sha(bytes: ByteArray) = ModeloParakeet.hex(MessageDigest.getInstance("SHA-256").digest(bytes))
    private val url = "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/main/prueba.task"
    private val esperado = ModeloPropio.Esperado(url, datos.size.toLong(), sha(datos))

    private class Respuesta(
        override val codigo: Int, private val cabeceras: Map<String, String>, override val largo: Long,
        override val cuerpo: InputStream,
    ) : RespuestaDescarga {
        override fun cabecera(nombre: String) = cabeceras[nombre]
        override fun close() {}
    }

    /**
     * Hugging Face: primero una redirección relativa (como `/api/resolve-cache/…`), luego a su CDN (`cas-bridge.xethub.hf.co`)
     * que respeta `Range`. [cortarEn]: la conexión se cae tras ese byte. [destino]: a dónde manda la segunda redirección.
     */
    private inner class Servidor(
        val cuerpo: ByteArray = datos,
        var cortarEn: Long? = null,
        val destino: String = "https://cas-bridge.xethub.hf.co/xet-bridge-us/abc?X-Amz-Signature=x%3D",
        val ignorarRange: Boolean = false,
        /** Cabeceras X-Linked-* de la primera respuesta de huggingface.co (null: no las manda). */
        val enlazado: Map<String, String>? = null,
    ) : ConectorDescarga {
        val pedidos = mutableListOf<Pair<String, Long>>()
        override fun abrir(url: String, desde: Long): RespuestaDescarga {
            pedidos += url to desde
            if (url == this@ModeloPropioTest.url) {
                return Respuesta(
                    302, mapOf("Location" to "/api/resolve-cache/models/x/y/prueba.task") + enlazado.orEmpty(), 0,
                    ByteArrayInputStream(ByteArray(0)),
                )
            }
            if (url.startsWith("https://huggingface.co/api/resolve-cache/")) {
                return Respuesta(307, mapOf("Location" to destino), 0, ByteArrayInputStream(ByteArray(0)))
            }
            val inicio = if (ignorarRange) 0L else desde
            val resto = cuerpo.copyOfRange(inicio.toInt(), cuerpo.size)
            val corte = cortarEn
            val flujo: InputStream = if (corte == null) ByteArrayInputStream(resto) else object : InputStream() {
                var pos = inicio
                override fun read(): Int = throw UnsupportedOperationException()
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (pos >= corte) throw IOException("se cayó")
                    if (pos >= cuerpo.size) return -1
                    val n = minOf(len.toLong(), corte - pos, cuerpo.size - pos).toInt()
                    System.arraycopy(cuerpo, pos.toInt(), b, off, n)
                    pos += n
                    return n
                }
            }
            return if (inicio > 0) {
                Respuesta(206, mapOf("Content-Range" to "bytes $inicio-${cuerpo.size - 1}/${cuerpo.size}"), resto.size.toLong(), flujo)
            } else Respuesta(200, emptyMap(), cuerpo.size.toLong(), flujo)
        }
    }

    private fun base() = temporal.newFolder()

    @Test fun bajaSigueLasRedireccionesDeHuggingFaceYQuedaListoTrasComprobarLaHuella() {
        val base = base()
        val servidor = Servidor(enlazado = mapOf("X-Linked-Etag" to "\"${sha(datos)}\"", "X-Linked-Size" to datos.size.toString()))
        val d = DescargadorModeloPropio(servidor, esperado)
        d.bajar(ModeloPropio.parcial(base), { false }) { _, _ -> }
        d.instalar(ModeloPropio.parcial(base), ModeloPropio.final(base))
        assertArrayEquals(datos, ModeloPropio.final(base).readBytes())
        assertFalse(ModeloPropio.parcial(base).exists())
        assertTrue(ModeloPropio.instalado(base, esperado))
        assertEquals(3, servidor.pedidos.size)
        assertEquals("https://huggingface.co/api/resolve-cache/models/x/y/prueba.task", servidor.pedidos[1].first)
    }

    @Test fun huellaMalaRechazaYBorraLoBajado() {
        val base = base()
        val otro = datos.copyOf().also { it[10] = (it[10] + 1).toByte() }
        val d = DescargadorModeloPropio(Servidor(otro), esperado)
        d.bajar(ModeloPropio.parcial(base), { false }) { _, _ -> }
        try {
            d.instalar(ModeloPropio.parcial(base), ModeloPropio.final(base))
            fail("debía rechazar el archivo")
        } catch (e: ErrorDescarga) {
            assertEquals(MotivoDescarga.HUELLA, e.motivo)
        }
        assertFalse(ModeloPropio.parcial(base).exists())
        assertFalse(ModeloPropio.final(base).exists())
        assertFalse(ModeloPropio.instalado(base, esperado))
    }

    @Test fun otroTamanoSeRechazaAntesDeBajarlo() {
        val base = base()
        try {
            DescargadorModeloPropio(Servidor(datos + ByteArray(10)), esperado).bajar(ModeloPropio.parcial(base), { false }) { _, _ -> }
            fail("debía rechazar el tamaño")
        } catch (e: ErrorDescarga) {
            assertEquals(MotivoDescarga.HUELLA, e.motivo)
        }
    }

    @Test fun redireccionAOtroSitioSeRechaza() {
        val base = base()
        try {
            DescargadorModeloPropio(Servidor(destino = "https://ejemplo-malo.com/archivo.task"), esperado)
                .bajar(ModeloPropio.parcial(base), { false }) { _, _ -> }
            fail("debía rechazar la redirección")
        } catch (e: ErrorDescarga) {
            assertEquals(MotivoDescarga.SERVIDOR, e.motivo)
        }
        assertFalse(ModeloPropio.direccionPermitida("http://cas-bridge.xethub.hf.co/x", esperado))
        assertFalse(ModeloPropio.direccionPermitida("https://usuario:clave@cdn-lfs.hf.co/x", esperado))
        assertFalse(ModeloPropio.direccionPermitida("https://hf.co.malo.com/x", esperado))
        assertFalse(ModeloPropio.direccionPermitida("https://cdn-lfs.hf.co:8443/x", esperado))
        assertFalse(ModeloPropio.direccionPermitida("https://cdn-lfs.hf.co/a/../b", esperado))
        assertTrue(ModeloPropio.direccionPermitida("https://cdn-lfs-us-1.hf.co/repos/x?sig=1", esperado))
        assertTrue(ModeloPropio.direccionPermitida(ModeloPropio.URL))
    }

    @Test fun cancelarDejaLoBajadoYSeguirReanudaConRange() {
        val base = base()
        val parcial = ModeloPropio.parcial(base)
        val servidor = Servidor(cortarEn = 100_000)
        var cancelar = false
        try {
            DescargadorModeloPropio(servidor, esperado).bajar(parcial, { cancelar }) { hecho, _ -> if (hecho >= 64 * 1024) cancelar = true }
            fail("debía cancelarse")
        } catch (_: CancellationException) {
        }
        val bajado = parcial.length()
        assertTrue(bajado in 1 until datos.size)
        servidor.cortarEn = null
        val d = DescargadorModeloPropio(servidor, esperado)
        d.bajar(parcial, { false }) { _, _ -> }
        assertEquals(bajado, servidor.pedidos.last().second) // pidió desde lo que ya tenía
        d.instalar(parcial, ModeloPropio.final(base))
        assertArrayEquals(datos, ModeloPropio.final(base).readBytes())
    }

    @Test fun siElServidorIgnoraRangeEmpiezaDeCero() {
        val base = base()
        val parcial = ModeloPropio.parcial(base).also { it.parentFile!!.mkdirs(); it.writeBytes(datos.copyOf(5_000)) }
        val d = DescargadorModeloPropio(Servidor(ignorarRange = true), esperado)
        d.bajar(parcial, { false }) { _, _ -> }
        d.instalar(parcial, ModeloPropio.final(base))
        assertArrayEquals(datos, ModeloPropio.final(base).readBytes())
    }

    @Test fun sinEspacioNoEmpiezaYLoDice() {
        val base = base()
        val servidor = Servidor()
        val gestor = GestorModeloPropio(base, servidor, Executors.newSingleThreadExecutor(), { it.run() }, { 1_000L }, esperado = esperado)
        assertFalse(gestor.descargar())
        val estado = gestor.estado
        assertTrue(estado is EstadoModeloPropio.Error && estado.motivo == MotivoDescarga.ESPACIO)
        assertTrue(servidor.pedidos.isEmpty())
        assertTrue(gestor.mbNecesarios() >= 300)
    }

    @Test fun elGestorDescargaCompruebaYBorra() {
        val base = base()
        val ejecutor = Executors.newSingleThreadExecutor()
        val cambios = mutableListOf<Boolean>()
        val gestor = GestorModeloPropio(
            base, Servidor(), ejecutor, { it.run() }, { Long.MAX_VALUE / 2 }, { cambios += it }, esperado,
        )
        val vistos = mutableListOf<EstadoModeloPropio>()
        gestor.observar { vistos += it }
        assertTrue(gestor.descargar())
        ejecutor.submit {}.get(10, TimeUnit.SECONDS)
        assertEquals(EstadoModeloPropio.Listo, gestor.estado)
        assertTrue(vistos.any { it is EstadoModeloPropio.Comprobando })
        assertEquals(listOf(true), cambios)
        var hecho: Boolean? = null
        gestor.borrar({ ModeloPropio.borrarTodo(base) }) { hecho = it }
        ejecutor.submit {}.get(10, TimeUnit.SECONDS)
        assertEquals(true, hecho)
        assertEquals(EstadoModeloPropio.NoDescargado, gestor.estado)
        assertNull(ModeloPropio.archivo(base, esperado))
        assertEquals(listOf(true, false), cambios)
        ejecutor.shutdown()
    }

    @Test fun huellaFijadaTieneFormatoYEstaMarcadaPorConfirmar() {
        assertTrue(Regex("[0-9a-f]{64}").matches(ModeloPropio.SHA256))
        assertTrue(ModeloPropio.BYTES in 1_400_000_000L..1_800_000_000L)
        // 1.4.0: fijada a un commit, no a «main».
        assertTrue(Regex("[0-9a-f]{40}").matches(ModeloPropio.REVISION))
        assertTrue(ModeloPropio.URL.startsWith("https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/${ModeloPropio.REVISION}/"))
        // Mientras nadie calcule la huella con el archivo real (scripts/modelo-propio-sha256.ps1), queda marcada así.
        assertTrue(ModeloPropio.HUELLA_CONFIRMADA)
        val script = File("../scripts/modelo-propio-sha256.ps1").readText()
        assertTrue(ModeloPropio.SHA256 in script && ModeloPropio.BYTES.toString() in script && ModeloPropio.NOMBRE in script)
        assertTrue(ModeloPropio.REVISION in script)
        assertTrue("-C -" !in script && "Remove-Item -Force \$Destino }" in script) // siempre desde cero
    }

    // ---------- 1.4.0 ----------

    @Test fun siHuggingFaceDiceOtraHuellaParaAntesDeBajarYBorraLoViejo() {
        val base = base()
        val parcial = ModeloPropio.parcial(base).also { it.parentFile!!.mkdirs(); it.writeBytes(datos.copyOf(5_000)) }
        val servidor = Servidor(enlazado = mapOf("X-Linked-Etag" to "\"${"a".repeat(64)}\""))
        try {
            DescargadorModeloPropio(servidor, esperado).bajar(parcial, { false }) { _, _ -> }
            fail("debía parar")
        } catch (e: ErrorDescarga) {
            assertEquals(MotivoDescarga.HUELLA, e.motivo)
        }
        assertEquals(1, servidor.pedidos.size) // no siguió a la CDN
        assertFalse(parcial.exists())
    }

    @Test fun siHuggingFaceDiceOtroTamanoParaAntesDeBajar() {
        val base = base()
        val servidor = Servidor(enlazado = mapOf("X-Linked-Size" to (datos.size + 1).toString()))
        try {
            DescargadorModeloPropio(servidor, esperado).bajar(ModeloPropio.parcial(base), { false }) { _, _ -> }
            fail("debía parar")
        } catch (e: ErrorDescarga) {
            assertEquals(MotivoDescarga.HUELLA, e.motivo)
        }
        assertEquals(1, servidor.pedidos.size)
        // Una etiqueta que no es un SHA-256 no se usa para decidir.
        val d = DescargadorModeloPropio(Servidor(), esperado)
        val r = object : RespuestaDescarga {
            override val codigo = 302
            override fun cabecera(nombre: String) = if (nombre == "X-Linked-Etag") "\"abc-123\"" else null
            override val largo = 0L
            override val cuerpo: InputStream = ByteArrayInputStream(ByteArray(0))
            override fun close() {}
        }
        assertTrue(d.enlazadoCoincide(r))
    }

    @Test fun unRangoConOtroTotalBorraLoBajado() {
        val base = base()
        val parcial = ModeloPropio.parcial(base).also { it.parentFile!!.mkdirs(); it.writeBytes(datos.copyOf(5_000)) }
        try {
            DescargadorModeloPropio(Servidor(datos + ByteArray(10)), esperado).bajar(parcial, { false }) { _, _ -> }
            fail("debía rechazar el total")
        } catch (e: ErrorDescarga) {
            assertEquals(MotivoDescarga.HUELLA, e.motivo)
        }
        assertFalse(parcial.exists())
    }

    @Test fun elModeloSoloCuentaConSuHuellaGuardada() {
        val base = base()
        val final = ModeloPropio.final(base).also { it.parentFile!!.mkdirs(); it.writeBytes(datos) }
        assertNull(ModeloPropio.archivo(base, esperado)) // sin la huella al lado, no cuenta
        ModeloPropio.marcaHuella(base).writeText("b".repeat(64))
        assertNull(ModeloPropio.archivo(base, esperado)) // otra huella, tampoco
        ModeloPropio.marcaHuella(base).writeText(esperado.sha256 + "\n")
        assertEquals(final, ModeloPropio.archivo(base, esperado))
        assertTrue(ModeloPropio.borrarTodo(base))
        assertFalse(ModeloPropio.marcaHuella(base).exists())
    }
}
