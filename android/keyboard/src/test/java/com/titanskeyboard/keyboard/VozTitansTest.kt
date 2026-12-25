package com.titanskeyboard.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 1.6.0 · Voces Titans: cuándo hablan, el orden de los trozos y la caída a la voz del teléfono. Sin motor ni audio real. */
class VozTitansTest {
    @Test fun ariaVieneDeFabricaYLoGuardadoSeRespeta() {
        // «La del teléfono» de antes no guardaba nada: también pasa a Aria.
        for (nada in listOf(null, "", "otra")) assertEquals(VozTitans.ARIA, ReglasVozTitans.elegida(nada, disponibles = true))
        for (voz in VozTitans.entries) assertEquals(voz, ReglasVozTitans.elegida(voz.id, disponibles = true))
        // Una APK sin las voces lee con la del teléfono.
        assertNull(ReglasVozTitans.elegida("aria", disponibles = false))
        assertEquals(listOf("Atlas", "Prometeo", "Aria", "Destinny"), VozTitans.entries.map { it.nombre })
        assertEquals(listOf("Aria", "Destinny"), VozTitans.entries.filter { it.mujer }.map { it.nombre })
    }

    @Test fun soloEnEspanolYSiPuede() {
        assertEquals(VozTitans.ATLAS, ReglasVozTitans.paraLeer(VozTitans.ATLAS, Idioma.ES) { true })
        assertNull(ReglasVozTitans.paraLeer(VozTitans.ATLAS, Idioma.ES) { false })
        assertNull(ReglasVozTitans.paraLeer(null, Idioma.ES) { true })
        var pregunto = false
        assertNull(ReglasVozTitans.paraLeer(VozTitans.ATLAS, Idioma.EN) { pregunto = true; true })
        assertFalse(pregunto)
    }

    private class Montaje(val partes: List<String>) : Altavoz, LecturaTitans.Oyente {
        val pedidos = LinkedHashMap<Int, (AudioVoz?) -> Unit>()
        val encargos = mutableListOf<Int>()
        val cancelados = mutableListOf<Int>()
        val sonados = mutableListOf<Pair<Int, Float>>()
        val sucesos = mutableListOf<String>()
        var permitido = true
        private var alFin: ((Boolean) -> Unit)? = null
        val sonando get() = alFin != null
        val lectura = LecturaTitans(partes, { texto, numero, alTerminar ->
            assertEquals(partes[numero], texto)
            encargos += numero
            pedidos[numero] = alTerminar
            CancelarNube { if (pedidos.remove(numero) != null) cancelados += numero }
        }, this, { permitido }, this)

        /** El audio de la parte n mide n + 1 bytes, para reconocerla. */
        fun llega(n: Int, bien: Boolean = true) = pedidos.remove(n)!!(if (bien) AudioVoz(ByteArray(n + 1), 24_000, 1) else null)
        fun acaba(bien: Boolean = true) { val f = alFin!!; alFin = null; f(bien) }

        override fun tocar(audio: AudioVoz, velocidad: Float, alFin: (Boolean) -> Unit) {
            sonados += audio.pcm.size - 1 to velocidad
            this.alFin = alFin
        }
        override fun parar() { alFin = null }
        val preparados = mutableListOf<Pair<Int, Float>>()
        override fun preparar(audio: AudioVoz, velocidad: Float) { preparados += audio.pcm.size - 1 to velocidad }
        override fun suena(parte: Int) { sucesos += "suena $parte" }
        override fun termino() { sucesos += "termino" }
        override fun fallo(parte: Int) { sucesos += "fallo $parte" }
        override fun noPermitido() { sucesos += "no" }
    }

    @Test fun pideLasSiguientesMientrasSuenaUna() {
        val m = Montaje(List(5) { "p$it" })
        m.lectura.leer(0, 1f)
        assertEquals(listOf(0, 1, 2), m.encargos)
        assertFalse(m.sonando)
        // Aunque la segunda llegue antes, suena en orden.
        m.llega(1)
        assertFalse(m.sonando)
        m.llega(0)
        assertEquals(listOf("suena 0"), m.sucesos)
        m.acaba()
        assertEquals(listOf("suena 0", "suena 1"), m.sucesos)
        assertEquals(listOf(0, 1, 2, 3), m.encargos)
        m.llega(2); m.acaba(); m.llega(3); m.acaba(); m.acaba(); m.llega(4); m.acaba()
        assertEquals(listOf("suena 0", "suena 1", "suena 2", "suena 3", "suena 4", "termino"), m.sucesos)
        assertEquals(listOf(0, 1, 2, 3, 4), m.sonados.map { it.first })
    }

    @Test fun siUnaParteFallaElTelefonoSigueDesdeAhi() {
        val m = Montaje(List(4) { "p$it" })
        m.lectura.leer(0, 1f)
        m.llega(0)
        m.llega(1, bien = false)
        // La que está sonando termina; el fallo se dice cuando le toca, no antes.
        assertEquals(listOf("suena 0"), m.sucesos)
        m.acaba()
        assertEquals(listOf("suena 0", "fallo 1"), m.sucesos)
        // Ya no se pide nada más.
        assertTrue(m.pedidos.isEmpty())
        assertEquals(listOf(2, 3), m.cancelados.sorted())
    }

    @Test fun siElAltavozFallaTambienSigueElTelefono() {
        val m = Montaje(listOf("p0"))
        m.lectura.leer(0, 1f); m.llega(0); m.acaba(bien = false)
        assertEquals(listOf("suena 0", "fallo 0"), m.sucesos)
    }

    @Test fun laPausaCallaCancelaYReanudaSinCrearloOtraVez() {
        val m = Montaje(List(3) { "p$it" })
        m.lectura.leer(0, 1f)
        m.llega(0)
        m.lectura.parar()
        assertFalse(m.sonando)
        assertEquals(listOf(1, 2), m.cancelados.sorted())
        assertTrue(m.lectura.lista(0))
        // Otra velocidad: la parte ya creada suena enseguida; solo se piden las que faltaban.
        m.lectura.leer(0, 1.5f)
        assertEquals(listOf(0 to 1f, 0 to 1.5f), m.sonados)
        assertEquals(listOf(0, 1, 2, 1, 2), m.encargos)
        m.lectura.cerrar()
        assertFalse(m.lectura.lista(0))
    }

    @Test fun loQueSigueSeVaPoniendoASuVelocidadMientrasSuenaOtro() {
        val m = Montaje(List(4) { "p$it" })
        m.lectura.leer(0, 1.12f)
        m.llega(0)
        m.llega(1); m.llega(2)
        assertEquals(listOf(1 to 1.12f, 2 to 1.12f), m.preparados)
        // Al cambiar de velocidad, el siguiente se prepara otra vez con la nueva.
        m.lectura.leer(0, 1.4f)
        assertEquals(1 to 1.4f, m.preparados.last())
    }

    @Test fun rapidoSeMultiplicaConLaVelocidadDeLectura() {
        assertEquals(listOf(1.12f, 1.12f, 1.10f, 1.10f), VozTitans.entries.map { it.rapido })
        for (v in listOf(.75f, 1f, 1.25f, 1.5f)) {
            assertEquals(v, ReglasVozTitans.ritmo(VozTitans.ATLAS, v, rapido = false), 0f)
            assertEquals(v * 1.12f, ReglasVozTitans.ritmo(VozTitans.ATLAS, v, rapido = true), 0f)
        }
        // La del teléfono sigue solo con la velocidad de lectura, y de fábrica es «Normal».
        val lector = codigo("LectorLocal.kt")
        assertTrue("motor.setSpeechRate(velocidad)" in lector && "getBoolean(VozTitans.CLAVE_RAPIDO, false)" in lector)
    }

    @Test fun saltarDejaDePedirLoLejano() {
        val m = Montaje(List(9) { "p$it" })
        m.lectura.leer(0, 1f)
        m.lectura.leer(6, 1f)
        assertEquals(listOf(0, 1, 2), m.cancelados.sorted())
        assertEquals(setOf(6, 7, 8), m.pedidos.keys)
    }

    @Test fun siDejaDeEstarPermitidaNoSuena() {
        val m = Montaje(listOf("p0", "p1"))
        m.lectura.leer(0, 1f)
        m.permitido = false
        m.llega(0)
        assertEquals(listOf("no"), m.sucesos)
        assertTrue(m.sonados.isEmpty())
        assertTrue(m.pedidos.isEmpty())
    }

    /**
     * 1.6.0 · Un teléfono de mentira: crea los trozos de uno en uno ([crear] ms por letra más [fijo]) y los hace sonar a
     * [durar] ms por letra, como si cada uno trajera [deMas] letras más. Dice cuándo empezó a sonar cada uno y cuándo acabó.
     */
    private class Telefono(letras: List<Int>, val crear: Double, val durar: Double = 66.0, val fijo: Long = 0, retiene: Boolean = true, deMas: Int = 0) : Altavoz, LecturaTitans.Oyente {
        var ahora = 0L
        private val agenda = java.util.PriorityQueue<Triple<Long, Int, () -> Unit>>(compareBy({ it.first }, { it.second }))
        private var orden = 0
        private var libreEn = 0L
        private var turno = 0
        val empezo = mutableListOf<Long>()
        val acabo = mutableListOf<Long>()
        val velocidades = mutableListOf<Float>()
        var fallo: Int? = null
        var falla: Int? = null
        val partes = letras.map { "a".repeat(it) }
        val lectura = LecturaTitans(partes, { texto, numero, alTerminar ->
            var vivo = true
            val costo = fijo + ((texto.length + deMas) * crear).toLong()
            libreEn = maxOf(ahora, libreEn) + costo
            val audio = AudioVoz(ByteArray(2 * ((texto.length + deMas) * durar * 24).toInt()), 24_000, 1, costo)
            en(libreEn) { if (vivo) alTerminar(audio.takeIf { numero != falla }) }
            CancelarNube { vivo = false }
        }, this, { true }, this, if (retiene) ({ ahora }) else null, { ms, hacer -> en(ahora + ms, hacer) })

        fun en(cuando: Long, hacer: () -> Unit) { agenda += Triple(cuando, orden++, hacer) }
        fun hasta(ms: Long) {
            while (agenda.isNotEmpty() && agenda.peek()!!.first <= ms) agenda.poll()!!.let { ahora = maxOf(ahora, it.first); it.third() }
            ahora = maxOf(ahora, ms)
        }
        fun todo() = apply { hasta(1_000_000) }
        /** El silencio entre cada trozo y el siguiente. */
        fun cortes() = empezo.drop(1).zip(acabo) { a, b -> a - b }

        override fun tocar(audio: AudioVoz, velocidad: Float, alFin: (Boolean) -> Unit) {
            val este = ++turno
            empezo += ahora
            velocidades += velocidad
            en(ahora + (audio.pcm.size / 48 / velocidad).toLong() + RESPIRO_MS) { if (este == turno) { acabo += ahora; alFin(true) } }
        }
        override fun parar() { turno++ }
        override fun suena(parte: Int) = Unit
        override fun termino() = Unit
        override fun fallo(parte: Int) { fallo = parte }
        override fun noPermitido() = Unit
    }

    private val mensaje = listOf(30, 40, 54, 72, 97)

    @Test fun siElTelefonoCreaMasRapidoDeLoQueHablaNoEspera() {
        val t = Telefono(mensaje, crear = 30.0).apply { lectura.leer(0, 1f) }.todo()
        assertEquals(900L, t.empezo.first()) // en cuanto llegó
        assertTrue(t.cortes().all { it == 0L })
        assertEquals(5, t.acabo.size)
    }

    @Test fun siHabraCorteEmpiezaUnPocoDespuesYNoSeCorta() {
        fun leer(retiene: Boolean) = Telefono(mensaje, crear = 60.0, retiene = retiene, deMas = 10).apply { lectura.leer(0, 1f) }.todo()
        val antes = leer(false)
        val ahora = leer(true)
        assertTrue(antes.cortes().toString(), antes.cortes().max() > 300)
        val espera = ahora.empezo.first() - antes.empezo.first()
        assertTrue("$espera", espera in 1L..ESPERA_MAXIMA_MS)
        assertTrue(ahora.cortes().toString(), ahora.cortes().take(2).all { it <= CORTE_TOLERADO_MS + 60 })
    }

    @Test fun laEsperaTieneTopeAunqueElTelefonoSeaMuyLento() {
        val t = Telefono(mensaje, crear = 200.0).apply { lectura.leer(0, 1f) }.todo()
        assertEquals(6_000L + ESPERA_MAXIMA_MS, t.empezo.first())
        assertEquals(5, t.acabo.size)
    }

    @Test fun conUnSoloTrozoNoEspera() {
        assertEquals(6_000L, Telefono(listOf(30), crear = 200.0).apply { lectura.leer(0, 1f) }.todo().empezo.first())
    }

    @Test fun masRapidoDuraMenosYPorEsoEsperaMas() {
        fun inicio(v: Float) = Telefono(mensaje, crear = 50.0).apply { lectura.leer(0, v) }.todo().empezo.first()
        assertEquals(1_500L, inicio(1f))
        assertTrue(inicio(1.5f * 1.12f) > inicio(1.25f))
        assertTrue(inicio(1.25f) > inicio(1f))
    }

    @Test fun siLosQueFaltanLleganAntesDeLoCalculadoEmpiezaYa() {
        // Casi todo el costo es fijo: por letras, el segundo (el doble de largo) se calcula en 4,3 s y llega en 2,7.
        val t = Telefono(listOf(20, 40), crear = 5.0, fijo = 2_500, durar = 20.0).apply { lectura.leer(0, 1f) }.todo()
        assertEquals(2_600L + ESPERA_MAXIMA_MS, t.empezo.first())
        val u = Telefono(listOf(20, 40), crear = 5.0, fijo = 1_000, durar = 20.0).apply { lectura.leer(0, 1f) }.todo()
        assertEquals(2_143L, u.empezo.first())
    }

    @Test fun pararSaltarYCambiarLaVelocidadDuranteLaEspera() {
        // Llega a los 6 s y se retiene hasta los 8.
        fun esperando() = Telefono(mensaje, crear = 200.0).apply { lectura.leer(0, 1f); hasta(6_500); assertTrue(empezo.isEmpty()) }
        esperando().run {
            lectura.parar(); hasta(20_000)
            assertTrue(empezo.isEmpty())
            // Reanudar: ya está creada, suena al tocar.
            lectura.leer(0, 1f)
            assertEquals(listOf(20_000L), empezo)
        }
        esperando().run {
            lectura.leer(0, 1.5f)
            assertTrue(empezo.isEmpty()) // la espera sigue, con el mismo tope
            hasta(8_000)
            assertEquals(listOf(8_000L) to listOf(1.5f), empezo to velocidades)
        }
        esperando().run {
            lectura.leer(2, 1f)
            hasta(8_000)
            assertTrue(empezo.isEmpty()) // la espera vieja no hace sonar nada
            todo()
            assertEquals(3, acabo.size)
        }
        esperando().run { lectura.cerrar(); todo(); assertTrue(empezo.isEmpty()) }
    }

    @Test fun siElSegundoFallaNoSeEsperaPorEl() {
        val t = Telefono(mensaje, crear = 60.0).apply { falla = 1; lectura.leer(0, 1f) }.todo()
        assertEquals(1, t.fallo)
        assertEquals(1, t.acabo.size)
        assertEquals(1_800L, inicioSinCorte(1_800, 1_800, listOf(TrozoListo(30, 1_800, 2_000)), emptyList()))
    }

    /** Revisión · Medido con el modelo real: 20 letras duran 2,26 s y 42 duran 2,78. Creando a 0,7 no hay corte: casi no se espera. */
    @Test fun trasUnSaludoCortoNoEsperaDeMas() {
        val saludo = TrozoListo(20, 1_580, 2_260L + RESPIRO_MS)
        assertTrue(.7 * 2_780 < saludo.duraMs)
        val espera = inicioSinCorte(1_580, 1_580, listOf(saludo), listOf(42)) - 1_580
        assertTrue("$espera", espera in 0..100) // por letras a secas serían 668
    }

    @Test fun sinSaberLoQueCostoNoSeEspera() {
        assertEquals(500L, inicioSinCorte(500, 500, listOf(TrozoListo(30, 0, 2_000)), listOf(300)))
        assertEquals(500L, inicioSinCorte(500, 500, emptyList(), listOf(300)))
    }

    @Test fun mideSoloElSilencioTrasElPrimerTrozo() {
        var ahora = 0L
        val tardo = mutableListOf<Long>()
        val pausa = mutableListOf<Long>()
        val t = TiemposLectura({ ahora }, { tardo += it }, { pausa += it })
        t.pide(0); t.corta()
        ahora = 2_000; t.suena()
        ahora = 4_000; t.acaba()
        ahora = 4_600; t.suena()
        ahora = 6_000; t.acaba()
        ahora = 9_000; t.suena()
        assertEquals(listOf(2_000L) to listOf(600L + RESPIRO_MS), tardo to pausa)
        // Con una pausa o un salto en medio no se mide.
        t.pide(9_000); t.suena(); t.acaba(); t.corta(); ahora = 20_000; t.suena()
        t.pide(ahora); t.olvida(); t.suena()
        assertEquals(1, pausa.size)
        assertEquals(2, tardo.size)
    }

    @Test fun elOrbeYLaGuiaNoRetienenElInicio() {
        for (ruta in listOf("hablar/VozHablar.kt", "guia/ControlGuia.kt")) assertFalse(ruta, "evitarCorte" in codigo(ruta))
        assertTrue("private val evitarCorte: Boolean = false" in codigo("LectorLocal.kt"))
        for (ruta in listOf("TitansInputMethodService.kt", "PanelRevision.kt")) assertTrue(ruta, "evitarCorte = true" in codigo(ruta))
    }

    @Test fun elFinalDeCadaTrozoNoEsperaDeMas() {
        // Una pista de mentira: suenan 24 cuadros por ms, y solo si ya tiene llena la mitad del búfer (12.000).
        var ahora = 0L
        var escritos = 6_000L
        var suenan = 0L
        fun esperar(sigue: () -> Boolean = { true }, seMueve: Boolean = true): Long {
            val desde = ahora
            esperarFinal(6_000L, { suenan }, { escritos += 2_048 }, sigue, ahoraMs = { ahora }, dormir = { ms ->
                ahora += ms
                if (seMueve && escritos >= 12_000) suenan = minOf(escritos, suenan + ms * 24)
            })
            return ahora - desde
        }
        assertTrue(esperar() in 200L..400L) // un trozo de un cuarto de segundo, no los 3 s del tope
        suenan = 0
        assertTrue(esperar(seMueve = false) in 3_000L..3_010L) // salida trabada: nunca se cuelga
        assertEquals(0L, esperar(sigue = { false }))
        // Con la pista detenida Android contesta posición 0: AudioTrack.stop() no puede ir antes de esperar.
        assertFalse("pista.stop()" in codigo("AltavozTitans.kt"))
    }

    private fun codigo(ruta: String) = File("src/main/java/com/titanskeyboard/keyboard/$ruta").readText()

    @Test fun loQueSeLeeNoSaleAInternetYLaDelTelefonoNoSeEscoge() {
        val lector = codigo("LectorLocal.kt")
        assertTrue("private fun voces()" in lector && "!it.isNetworkConnectionRequired" in lector)
        assertFalse("VozInstalada.clave" in lector)
        // Un aviso corto (bajar el volumen) no corta la lectura, como en la v0.2.4.
        assertTrue("AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) return" in lector)
        // Sin nada que leer también termina: si no, el teclado se quedaría sin teclas.
        assertTrue("if (partes.isEmpty()) return alConcluir(\"\")" in lector)
        assertEquals("AudioVoz(9600 bytes, 24000 Hz, 1 canal(es))", AudioVoz(ByteArray(9600), 24_000, 1).toString())
    }

    @Test fun seCallaAntesDeAbrirElMicrofono() {
        // En los cuatro sitios que abren el micrófono, y siempre antes de reservarlo.
        for (ruta in listOf("TitansInputMethodService.kt", "guia/ServicioOidoVivo.kt", "guia/EscucharMetaActivity.kt", "hablar/OidoHablar.kt")) {
            val texto = codigo(ruta)
            val callar = texto.indexOf("ReglasVozTitans.alEscuchar(")
            assertTrue(ruta, callar >= 0 && callar < texto.indexOf("CoordinadorAudio.compartido.reservar("))
        }
        assertTrue("alEscuchar(this, soltar = true)" in codigo("TitansInputMethodService.kt"))
    }

    @Test fun elTextoYElAudioNoVanADiscoNiARegistros() {
        for (ruta in listOf("VozTitans.kt", "LecturaTitans.kt", "AltavozTitans.kt", "LectorLocal.kt")) {
            assertFalse(ruta, Regex("""\bLog\.|println|printStackTrace|FileOutputStream|cacheDir|filesDir|openFileOutput""").containsMatchIn(codigo(ruta)))
        }
    }
}
