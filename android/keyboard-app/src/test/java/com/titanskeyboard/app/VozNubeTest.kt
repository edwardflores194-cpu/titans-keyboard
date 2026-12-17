package com.titanskeyboard.app

import com.titanskeyboard.keyboard.AudioVoz
import com.titanskeyboard.app.nube.AjustesNube
import com.titanskeyboard.app.nube.AlmacenClaves
import com.titanskeyboard.app.nube.Cajon
import com.titanskeyboard.app.nube.Cifrador
import com.titanskeyboard.app.nube.Corte
import com.titanskeyboard.app.nube.FormatoVoz
import com.titanskeyboard.app.nube.Json
import com.titanskeyboard.app.nube.PeticionHttp
import com.titanskeyboard.app.nube.ProveedorNube
import com.titanskeyboard.app.nube.RespuestaAudio
import com.titanskeyboard.app.nube.TransporteAudio
import com.titanskeyboard.app.nube.VozOpenRouter
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.2.6 · «Voz mejorada» (OpenRouter): pedido, audio, fallos y guardas. Con transporte falso, sin red. */
class VozNubeTest {
    private val claveFalsa = "prueba-clave-falsa-0123456789-ABCD"

    private class CajonMemoria : Cajon {
        val datos = linkedMapOf<String, String>()
        override fun leer(nombre: String) = datos[nombre]
        override fun guardar(nombre: String, valor: String?) {
            if (valor == null) datos.remove(nombre) else datos[nombre] = valor
        }
    }

    private class CifradorFalso : Cifrador {
        override fun cifrar(claro: ByteArray) = byteArrayOf(7) + claro.map { (it.toInt() xor 0x5A).toByte() }
        override fun descifrar(datos: ByteArray) = datos.drop(1).map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
    }

    private class RedFalsa(var respuesta: () -> RespuestaAudio) : TransporteAudio {
        val intentos = mutableListOf<PeticionHttp>()
        override fun enviar(peticion: PeticionHttp, plazoMs: Int, corte: Corte): RespuestaAudio {
            intentos += peticion
            assertEquals(8_000, plazoMs)
            return respuesta()
        }
    }

    /** Un segundo de una onda a 24 kHz mono, 16 bits. */
    private fun pcm(segundos: Double = 1.0): ByteArray {
        val n = (24_000 * segundos).toInt()
        val b = ByteArray(n * 2)
        for (i in 0 until n) {
            val v = (Math.sin(i / 10.0) * 8000).toInt()
            b[2 * i] = v.toByte()
            b[2 * i + 1] = (v shr 8).toByte()
        }
        return b
    }

    private fun wav(datos: ByteArray, frecuencia: Int = 22_050, canales: Int = 1): ByteArray {
        fun le32(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())
        fun le16(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte())
        return "RIFF".toByteArray() + le32(36 + datos.size) + "WAVE".toByteArray() +
            "fmt ".toByteArray() + le32(16) + le16(1) + le16(canales) + le32(frecuencia) +
            le32(frecuencia * canales * 2) + le16(canales * 2) + le16(16) +
            "data".toByteArray() + le32(datos.size) + datos
    }

    private class Montaje(val ajustes: AjustesNube, val claves: AlmacenClaves, val red: RedFalsa, val voz: VozOpenRouter)

    private fun montar(
        encendida: Boolean = true,
        clave: Boolean = true,
        respuesta: () -> RespuestaAudio = { RespuestaAudio(200, "audio/pcm", pcm()) },
    ): Montaje {
        val ajustes = AjustesNube(CajonMemoria())
        val claves = AlmacenClaves(CifradorFalso(), CajonMemoria())
        if (clave) claves.guardar(ProveedorNube.OPENROUTER, claveFalsa)
        ajustes.vozMejorada = encendida
        val red = RedFalsa(respuesta)
        return Montaje(ajustes, claves, red, VozOpenRouter(ajustes, claves, red, { it.run() }, { it.run() }))
    }

    private fun pedir(m: Montaje, texto: String = "Hola, te escribo para confirmar la cita."): Pair<Boolean, AudioVoz?> {
        var llamado = false
        var audio: AudioVoz? = null
        m.voz.pedirVoz(texto) { llamado = true; audio = it }
        return llamado to audio
    }

    @Test fun deFabricaApagada() {
        val ajustes = AjustesNube(CajonMemoria())
        assertFalse(ajustes.vozMejorada)
        assertEquals("google/gemini-3.8-flash-tts", ajustes.modeloVoz)
        assertEquals("Leda", ajustes.nombreVoz)
    }

    @Test fun conExitoMandaSoloEseTextoConLaClaveEnLaCabecera() {
        val m = montar()
        assertTrue(m.voz.vozMejoradaLista())
        val (llamado, audio) = pedir(m)
        assertTrue(llamado)
        assertNotNull(audio)
        assertEquals(24_000, audio!!.frecuencia)
        assertEquals(1, audio.canales)
        val p = m.red.intentos.single()
        assertEquals("https://openrouter.ai/api/v1/audio/speech", p.url)
        assertEquals("POST", p.metodo)
        assertEquals("Bearer $claveFalsa", p.cabeceras["Authorization"])
        assertFalse(p.cuerpo.contains(claveFalsa))
        val cuerpo = Json.leer(p.cuerpo) as Map<*, *>
        assertEquals("google/gemini-3.8-flash-tts", cuerpo["model"])
        assertEquals("Hola, te escribo para confirmar la cita.", cuerpo["input"])
        assertEquals("Leda", cuerpo["voice"])
        assertEquals("pcm", cuerpo["response_format"])
        assertFalse(p.toString().contains("Hola"))
        assertFalse(p.toString().contains(claveFalsa))
    }

    @Test fun leeLaFrecuenciaDelTipoODeUnWav() {
        val conRate = FormatoVoz.leerAudio(pcm(), "audio/pcm; rate=16000; channels=1")
        assertEquals(16_000, conRate!!.frecuencia)
        val w = FormatoVoz.leerAudio(wav(pcm()), "audio/wav")
        assertEquals(22_050, w!!.frecuencia)
        assertEquals(pcm().size, w.pcm.size)
        assertNotNull(FormatoVoz.leerAudio(pcm(), null))
    }

    @Test fun audioVacioEnSilencioOInvalidoNoSirve() {
        assertNull(FormatoVoz.leerAudio(ByteArray(0), "audio/pcm"))
        assertNull(FormatoVoz.leerAudio(ByteArray(48_000), "audio/pcm")) // un segundo de silencio
        assertNull(FormatoVoz.leerAudio(pcm(0.02), "audio/pcm")) // demasiado corto
        assertNull(FormatoVoz.leerAudio(pcm(), "audio/mpeg")) // MP3: no se toca aquí
        assertNull(FormatoVoz.leerAudio("""{"error":{"code":400}}""".toByteArray(), "application/json"))
        assertNull(FormatoVoz.leerAudio(pcm(), "audio/pcm; rate=999999"))
        assertNull(FormatoVoz.leerAudio("RIFF\u0000\u0000\u0000\u0000WAVEbasura".toByteArray(), "audio/wav"))
        // Un WAV que no es PCM de 16 bits tampoco.
        val wav8 = wav(pcm()).also { it[34] = 8 }
        assertNull(FormatoVoz.leerAudio(wav8, "audio/wav"))
    }

    @Test fun cadaFalloDevuelveNullParaUsarLaVozDelTelefono() {
        val fallos: List<() -> RespuestaAudio> = listOf(
            { throw IOException("sin red") },
            { throw SocketTimeoutException("8 s") },
            { throw InterruptedIOException("plazo") },
            { throw SecurityException("sin permiso") },
            { RespuestaAudio(401, null, ByteArray(0)) },
            { RespuestaAudio(403, null, ByteArray(0)) },
            { RespuestaAudio(402, null, ByteArray(0)) },
            { RespuestaAudio(429, null, ByteArray(0)) },
            { RespuestaAudio(500, null, ByteArray(0)) },
            { RespuestaAudio(503, null, ByteArray(0)) },
            { RespuestaAudio(200, "audio/pcm", ByteArray(0)) },
            { RespuestaAudio(200, "audio/pcm", ByteArray(10_000)) },
        )
        for ((i, fallo) in fallos.withIndex()) {
            val m = montar(respuesta = fallo)
            val (llamado, audio) = pedir(m)
            assertTrue("$i", llamado)
            assertNull("$i", audio)
            assertEquals("$i", 1, m.red.intentos.size)
        }
    }

    @Test fun masDe1500NoSaleNada() {
        val m = montar()
        val (llamado, audio) = pedir(m, "a".repeat(1_501))
        assertTrue(llamado)
        assertNull(audio)
        assertTrue(m.red.intentos.isEmpty())
        assertNull(FormatoVoz.peticion(claveFalsa, "google/gemini-3.8-flash-tts", "Leda", "a".repeat(1_501)))
        assertNotNull(FormatoVoz.peticion(claveFalsa, "google/gemini-3.8-flash-tts", "Leda", "a".repeat(1_500)))
    }

    @Test fun apagadaSinClaveOSinInternetNuncaSeConecta() {
        for (m in listOf(montar(encendida = false), montar(clave = false), montar().also { it.ajustes.usarInternet = false })) {
            assertFalse(m.voz.vozMejoradaLista())
            val (llamado, audio) = pedir(m)
            assertTrue(llamado)
            assertNull(audio)
            assertTrue(m.red.intentos.isEmpty())
        }
    }

    @Test fun pararCancelaYCortaLaConexionEnCurso() {
        val ajustes = AjustesNube(CajonMemoria()).also { it.vozMejorada = true }
        val claves = AlmacenClaves(CifradorFalso(), CajonMemoria()).also { it.guardar(ProveedorNube.OPENROUTER, claveFalsa) }
        val dentro = CountDownLatch(1)
        val cortada = CountDownLatch(1)
        val red = TransporteAudio { _, _, corte ->
            corte.alCortar { cortada.countDown() }
            dentro.countDown()
            if (!cortada.await(5, TimeUnit.SECONDS)) error("no se cortó")
            throw InterruptedIOException("Cancelado")
        }
        val hilos = Executors.newSingleThreadExecutor()
        var llamado = false
        val voz = VozOpenRouter(ajustes, claves, red, hilos, { it.run() })
        val cancelar = voz.pedirVoz("Hola") { llamado = true }
        assertTrue(dentro.await(5, TimeUnit.SECONDS))
        cancelar.cancelar()
        assertTrue(cortada.await(1, TimeUnit.SECONDS))
        hilos.shutdown()
        assertTrue(hilos.awaitTermination(5, TimeUnit.SECONDS))
        assertFalse(llamado) // tras Parar no llega nada
    }

    @Test fun cancelarAntesDeEmpezarNoEnvia() {
        val m = montar()
        val pendientes = mutableListOf<Runnable>()
        val voz = VozOpenRouter(m.ajustes, m.claves, m.red, { pendientes += it }, { it.run() })
        var llamado = false
        voz.pedirVoz("Hola") { llamado = true }.cancelar()
        pendientes.forEach { it.run() }
        assertTrue(m.red.intentos.isEmpty())
        assertFalse(llamado)
    }

    @Test fun elModeloYLaVozSeEditanYSeValidan() {
        val ajustes = AjustesNube(CajonMemoria())
        ajustes.modeloVoz = "google/gemini-3.8-flash-lite-tts"
        ajustes.nombreVoz = "Kore"
        assertEquals("google/gemini-3.8-flash-lite-tts", ajustes.modeloVoz)
        assertEquals("Kore", ajustes.nombreVoz)
        ajustes.nombreVoz = "Kore\"; rm"
        assertEquals("Kore", ajustes.nombreVoz) // no válido: se queda el anterior
        ajustes.modeloVoz = ""
        ajustes.nombreVoz = ""
        assertEquals(FormatoVoz.MODELO_FABRICA, ajustes.modeloVoz)
        assertEquals(FormatoVoz.VOZ_FABRICA, ajustes.nombreVoz)
    }

    @Test fun elTransporteDeLaVozEsSeguro() {
        val transporte = File("src/main/java/com/titanskeyboard/app/nube/TransporteHttps.kt").readText()
        assertTrue("FormatoVoz.MAXIMO_AUDIO" in transporte)
        assertTrue("instanceFollowRedirects = false" in transporte)
        assertTrue("useCaches = false" in transporte)
        assertEquals(8 * 1024 * 1024, FormatoVoz.MAXIMO_AUDIO)
        assertTrue(FormatoVoz.URL.startsWith("https://"))
        val codigo = File("src/main/java/com/titanskeyboard/app/nube/VozNube.kt").readText()
        assertFalse(Regex("""\bLog\.|println|printStackTrace|FileOutputStream|cacheDir|filesDir|primaryClip""").containsMatchIn(codigo))
    }

    @Test fun losTextosDicenQueLoCopiadoSaleSoloConLaVozMejorada() {
        val textos = File("src/main/res/values/internet.xml").readText()
        assertTrue("lo que COPIAS sale de tu teléfono" in textos)
        assertTrue("WhatsApp" in textos)
        val ajustes = File("src/main/res/values/strings.xml").readText()
        assertTrue("Lo copiado solo sale si enciendes «Voz mejorada»" in ajustes)
        assertTrue("lo que copias solo sale si enciendes «Voz mejorada»" in ajustes)
    }

    // ---------- v0.2.6 · arreglos de la revisión ----------

    @Test fun respetaElInterruptorUsarOpenRouter() {
        val m = montar()
        m.ajustes.activar(ProveedorNube.OPENROUTER, false)
        assertFalse(m.voz.vozMejoradaLista())
        val (llamado, audio) = pedir(m)
        assertTrue(llamado)
        assertNull(audio)
        assertTrue(m.red.intentos.isEmpty())
        val textos = File("src/main/res/values/internet.xml").readText()
        assertTrue("respeta «Usar OpenRouter»" in textos)
    }

    @Test fun loQuePareceUnaClaveNoSeEnvia() {
        for (texto in listOf(
            "sk-proj-abcdefghijklmnop1234",
            "Mi clave es gsk_ABCdef1234567890xyz",
            "AIzaSyA1b2C3d4E5f6G7h8I9j0",
            "ghp_0123456789abcdefABCDEF0123",
            "token: 9f8e7d6c5b4a39281706f5e4d3c2b1a0ffeeddcc",
        )) {
            val m = montar()
            val (llamado, audio) = pedir(m, texto)
            assertTrue(texto, llamado)
            assertNull(texto, audio)
            assertTrue(texto, m.red.intentos.isEmpty())
            assertNull(FormatoVoz.peticion(claveFalsa, FormatoVoz.MODELO_FABRICA, FormatoVoz.VOZ_FABRICA, texto))
        }
        // Un mensaje normal sí sale.
        val m = montar()
        assertNotNull(pedir(m, "Hola Ana, la cita es mañana a las 3 en la calle 42.").second)
        val textos = File("src/main/res/values/internet.xml").readText()
        assertTrue("parece una clave" in textos)
    }

    @Test fun wavEnStreamingSeLeeHastaElFinal() {
        val datos = pcm()
        for (tam in listOf(0, -1)) {
            val w = wav(datos).also {
                // El tamaño del bloque «data» (bytes 40 a 43) en 0 o 0xFFFFFFFF, como en un WAV en streaming.
                for (k in 40..43) it[k] = if (tam == 0) 0 else 0xFF.toByte()
            }
            val audio = FormatoVoz.leerAudio(w, "audio/wav")
            assertNotNull("tamaño $tam", audio)
            assertEquals(datos.size, audio!!.pcm.size)
        }
    }
}
