package com.titanskeyboard.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v0.2.6 · «Voz mejorada» para Escuchar lo copiado: reglas y paso a la voz del teléfono. Sin teléfono ni red. */
class VozMejoradaTest {
    /** La app falsa: anota cada pedido y responde cuando la prueba quiera. */
    private class VozFalsa(var lista: Boolean = true) : VozMejorada {
        val pedidos = mutableListOf<String>()
        var pendiente: ((AudioVoz?) -> Unit)? = null
        var cancelaciones = 0
        override fun vozMejoradaLista() = lista
        override fun pedirVoz(texto: String, alTerminar: (AudioVoz?) -> Unit): CancelarNube {
            pedidos += texto
            pendiente = alTerminar
            return CancelarNube { cancelaciones++ }
        }
    }

    private class TelefonoFalso : LectorDeTexto {
        val leidos = mutableListOf<String>()
        var cierres = 0
        override fun abrir(texto: String, idioma: Idioma) { leidos += texto }
        override fun cerrar() { cierres++ }
    }

    private class ReproductorFalso(var inicio: ReproductorAudio.Inicio = ReproductorAudio.Inicio.SUENA) : ReproductorAudio {
        val sonados = mutableListOf<AudioVoz>()
        var paradas = 0
        var fin: ((String) -> Unit)? = null
        override fun reproducir(audio: AudioVoz, alFin: (String) -> Unit): ReproductorAudio.Inicio {
            sonados += audio
            fin = alFin
            return inicio
        }
        override fun parar() { paradas++ }
    }

    private val audio = AudioVoz(ByteArray(9600) { 1 }, 24_000, 1)

    private class Montaje(val voz: VozFalsa?, val tel: TelefonoFalso, val rep: ReproductorFalso, var permitido: Boolean = true) {
        val voces = mutableListOf<VozLectura>()
        val finales = mutableListOf<String>()
        val lector = LectorCopiado({ voz }, tel, rep, { permitido }, { finales += it }, { voces += it })
    }

    private fun montar(voz: VozFalsa? = VozFalsa(), rep: ReproductorFalso = ReproductorFalso()) = Montaje(voz, TelefonoFalso(), rep)

    @Test fun lasReglasDecidenCuandoSaleLoCopiado() {
        assertEquals(ReglasVozMejorada.Ruta.MEJORADA, ReglasVozMejorada.ruta("Hola", true))
        assertEquals(ReglasVozMejorada.Ruta.TELEFONO, ReglasVozMejorada.ruta("Hola", false))
        assertEquals(ReglasVozMejorada.Ruta.MEJORADA, ReglasVozMejorada.ruta("a".repeat(1_500), true))
        assertEquals(ReglasVozMejorada.Ruta.TELEFONO_LARGO, ReglasVozMejorada.ruta("a".repeat(1_501), true))
        assertEquals(ReglasVozMejorada.Ruta.NADA, ReglasVozMejorada.ruta("   ", true))
        // Un clip privado nunca llega a la voz mejorada (ni a ninguna voz).
        val privado = LecturaCopiada.decidir("mi contraseña", sensible = true)
        assertEquals(ReglasVozMejorada.Ruta.NADA, ReglasVozMejorada.ruta(privado, true))
        assertEquals(ReglasVozMejorada.Ruta.NADA, ReglasVozMejorada.ruta(LecturaCopiada.decidir("", false), true))
        assertEquals(ReglasVozMejorada.Ruta.MEJORADA, ReglasVozMejorada.ruta(LecturaCopiada.decidir("Hola", false), true))
    }

    @Test fun conExitoSuenaLaVozMejoradaYLoDice() {
        val m = montar()
        m.lector.abrir("Hola, ¿cómo estás?", Idioma.ES)
        assertEquals(listOf("Hola, ¿cómo estás?"), m.voz!!.pedidos)
        assertEquals(listOf(VozLectura.PREPARANDO), m.voces)
        m.voz.pendiente!!(audio)
        assertEquals(listOf(audio), m.rep.sonados)
        assertEquals(VozLectura.MEJORADA, m.voces.last())
        assertTrue(m.tel.leidos.isEmpty())
        m.rep.fin!!("Lectura terminada")
        assertEquals(listOf("Lectura terminada"), m.finales)
    }

    @Test fun cualquierFalloCaeALaVozDelTelefonoSinPerderLaLectura() {
        val m = montar()
        m.lector.abrir("Mensaje copiado", Idioma.ES)
        m.voz!!.pendiente!!(null) // sin red, 401/403/429/5xx, 8 s, audio vacío o inválido: todo llega como null
        assertEquals(listOf("Mensaje copiado"), m.tel.leidos)
        assertEquals(VozLectura.TELEFONO_FALLO, m.voces.last())
        assertTrue(m.finales.isEmpty())
    }

    @Test fun formatoQueNoSeSabeTocarCaeALaVozDelTelefono() {
        val m = montar(rep = ReproductorFalso(ReproductorAudio.Inicio.NO_SOPORTADO))
        m.lector.abrir("Mensaje", Idioma.ES)
        m.voz!!.pendiente!!(audio)
        assertEquals(listOf("Mensaje"), m.tel.leidos)
        assertEquals(VozLectura.TELEFONO_FALLO, m.voces.last())
    }

    @Test fun audioOcupadoTerminaComoLaV024() {
        val m = montar(rep = ReproductorFalso(ReproductorAudio.Inicio.OCUPADO))
        m.lector.abrir("Mensaje", Idioma.ES)
        m.voz!!.pendiente!!(audio)
        assertEquals(listOf("Audio ocupado"), m.finales)
        assertEquals(FinLectura.OCUPADO, FinLectura.de(m.finales.single()))
    }

    @Test fun masDe1500UsaElTelefonoSinEnviarNada() {
        val m = montar()
        val largo = "palabra ".repeat(250)
        m.lector.abrir(largo, Idioma.ES)
        assertTrue(m.voz!!.pedidos.isEmpty())
        assertEquals(listOf(largo), m.tel.leidos)
        assertEquals(listOf(VozLectura.TELEFONO_LARGO), m.voces)
    }

    @Test fun apagadaOSinClaveNuncaPide() {
        val m = montar(VozFalsa(lista = false))
        m.lector.abrir("Hola", Idioma.ES)
        assertTrue(m.voz!!.pedidos.isEmpty())
        assertEquals(listOf("Hola"), m.tel.leidos)
        assertEquals(listOf(VozLectura.TELEFONO), m.voces)
        // Otra app (sin voz mejorada): igual que la v0.2.4.
        val sinApp = montar(voz = null)
        sinApp.lector.abrir("Hola", Idioma.ES)
        assertEquals(listOf("Hola"), sinApp.tel.leidos)
    }

    @Test fun pararCancelaLaConexionYElAudio() {
        val m = montar()
        m.lector.abrir("Hola", Idioma.ES)
        val respuesta = m.voz!!.pendiente!!
        m.lector.cerrar()
        assertEquals(1, m.voz.cancelaciones)
        assertTrue(m.rep.paradas >= 1)
        // Si la respuesta llega tarde, ya no suena nada ni se lee nada.
        respuesta(audio)
        assertTrue(m.rep.sonados.isEmpty())
        assertTrue(m.tel.leidos.isEmpty())
        assertTrue(m.finales.isEmpty())
    }

    @Test fun siDejoDeEstarPermitidaAlLlegarNoSuena() {
        val m = montar()
        m.lector.abrir("Hola", Idioma.ES)
        m.permitido = false // contraseña, modo privado, teléfono bloqueado o cambio de campo
        m.voz!!.pendiente!!(audio)
        assertTrue(m.rep.sonados.isEmpty())
        assertEquals(listOf(""), m.finales)
        assertEquals(FinLectura.TERMINADA, FinLectura.de(""))
    }

    @Test fun sinPermisoNoSeEnviaNada() {
        val m = montar()
        m.permitido = false
        m.lector.abrir("Hola", Idioma.ES)
        assertTrue(m.voz!!.pedidos.isEmpty())
        // Y la lectura termina (vuelven las teclas), no se queda colgada.
        assertEquals(listOf(""), m.finales)
    }

    @Test fun elTecladoNoTieneInternetYElAudioNoVaADisco() {
        val manifiesto = File("src/main/AndroidManifest.xml").takeIf { it.isFile }?.readText().orEmpty()
        assertFalse("android.permission.INTERNET" in manifiesto)
        for (nombre in listOf("VozMejorada.kt", "ReproductorPcm.kt")) {
            val codigo = File("src/main/java/com/titanskeyboard/keyboard/$nombre").readText()
            assertFalse(nombre, Regex("""\bLog\.|println|printStackTrace|FileOutputStream|cacheDir|filesDir|openFileOutput""").containsMatchIn(codigo))
        }
        // Un aviso corto (bajar el volumen) no corta la lectura, como en la v0.2.4.
        val reproductor = File("src/main/java/com/titanskeyboard/keyboard/ReproductorPcm.kt").readText()
        assertTrue("AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) return" in reproductor)
        assertTrue("MODE_STREAM" in reproductor)
    }

    @Test fun elAudioNoSeMuestraAlImprimir() {
        assertEquals("AudioVoz(9600 bytes, 24000 Hz, 1 canal(es))", audio.toString())
    }

    @Test fun loQuePareceClaveSeLeeConElTelefonoSinEnviar() {
        val m = montar()
        m.lector.abrir("sk-proj-abcdefghijklmnop1234", Idioma.ES)
        assertTrue(m.voz!!.pedidos.isEmpty())
        assertEquals(listOf("sk-proj-abcdefghijklmnop1234"), m.tel.leidos)
        assertEquals(listOf(VozLectura.TELEFONO_CLAVE), m.voces)
        for (clave in listOf("AIzaSyA1b2C3d4E5f6G7h8I9j0", "gsk_ABCdef1234567890xyz", "xoxb-1234-abcd-efgh",
            "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.abc", "Q2xhdmUgZGUgcHJ1ZWJhIDEyMzQ1Njc4OTAxMjM0NTY3OA")) {
            assertTrue(clave, ReglasVozMejorada.pareceClave(clave))
        }
        for (normal in listOf("Hola, ¿cómo estás? Nos vemos a las 3.", "Te llamo al 555-123-4567 mañana",
            "Mira https://www.ejemplo.com/noticias", "Calle 42 #15-30, apartamento 201")) {
            assertFalse(normal, ReglasVozMejorada.pareceClave(normal))
        }
    }

    @Test fun arreglosDelReproductor() {
        val reproductor = File("src/main/java/com/titanskeyboard/keyboard/ReproductorPcm.kt").readText()
        // Si play() falla, la pista se libera (el hilo de escritura no llegó a empezar).
        val falla = reproductor.substringAfter("pista.play()").substringBefore("return ReproductorAudio.Inicio.NO_SOPORTADO")
        assertTrue("envoltura.terminoDeEscribir()" in falla)
        val lectura = File("src/main/java/com/titanskeyboard/keyboard/LecturaCopiada.kt").readText()
        assertFalse("y no sale del teléfono" in lectura)
    }
}
