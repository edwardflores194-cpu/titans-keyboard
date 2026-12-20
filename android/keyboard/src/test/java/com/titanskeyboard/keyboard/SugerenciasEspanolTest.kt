package com.titanskeyboard.keyboard

import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** 1.3.0 · Paquete 1 de sugerencias en español (puntos A a F). */
class SugerenciasEspanolTest {
    private val carpeta = File("src/main/assets/diccionario")
    private val es by lazy { LexicoGrande.desdeTexto(File(carpeta, "palabras-es.txt").readText()) }

    // ---------- A · Pares base y aprendizaje sin tildes ----------

    @Test fun paresBaseSinTildeDanLoMismoQueConTilde() {
        assertEquals(SiguientesBase.para("cómo", Idioma.ES), SiguientesBase.para("como", Idioma.ES))
        assertTrue(SiguientesBase.para("como", Idioma.ES).contains("estás"))
        assertTrue(SiguientesBase.para("que", Idioma.ES).contains("tal"))
        assertTrue(SiguientesBase.para("esta", Idioma.ES).contains("bien"))
        assertTrue(SiguientesBase.para("Como", Idioma.ES).isNotEmpty())
        assertTrue(SiguientesBase.para("ESTA", Idioma.ES).isNotEmpty())
        // El inglés sigue igual.
        assertTrue(SiguientesBase.para("thank", Idioma.EN).contains("you"))
        assertTrue(SiguientesBase.para("I", Idioma.EN).isNotEmpty())
    }

    @Test fun aprendizajeJuntaComoYCómo() {
        val m = ManeraDeEscribir(umbral = 3, umbralPar = 2)
        m.registrar("como", null, false, 100)
        m.registrar("cómo", null, false, 100)
        m.registrar("como", null, false, 100)
        assertEquals(1, m.cantidadPalabras)
        assertEquals(listOf("como"), m.completar("co"))
        // Los pares también se juntan: «cómo estás» y «como estás» cuentan igual.
        m.registrar("estás", "cómo", false, 100)
        m.registrar("estás", "como", false, 100)
        assertEquals(listOf("estás"), m.siguientes("como"))
        assertEquals(listOf("estás"), m.siguientes("cómo"))
    }

    @Test fun loGuardadoAntesConYSinTildeSeJuntaAlLeer() {
        val texto = "manera v1\nP\tcómo\t5\t10\nP\tcomo\t2\t12\nD\tcómo\testás\t2\t10\nD\tcomo\testás\t1\t11\n"
        val m = ManeraDeEscribir.desdeTexto(texto)
        assertEquals(1, m.cantidadPalabras)
        val p = m.aprendidas().single()
        assertEquals("cómo", p.forma)
        assertEquals(7, p.conteo)
        assertEquals(12, p.dia)
        // Dos líneas de pares («cómo → estás» y «como → estás»), que se suman al buscar sin tilde.
        assertEquals(2, m.cantidadPares)
        assertEquals(listOf("estás"), m.siguientes("como"))
    }

    @Test fun laEñeSigueSiendoOtraPalabraAlAprender() {
        val m = ManeraDeEscribir(umbral = 1)
        m.registrar("año", null, false, 1)
        m.registrar("ano", null, false, 1)
        assertEquals(2, m.cantidadPalabras)
    }

    // ---------- B · n y ñ al buscar por prefijo ----------

    @Test fun sinEscribirLaEñeTambiénEncuentraPalabrasConEñe() {
        assertTrue(es.completar("manan").contains("mañana"))
        assertTrue(es.completar("ano").contains("año"))
        assertTrue(es.completar("espan").any { it.startsWith("españ") })
    }

    @Test fun conEñeEscritaSoloPalabrasConEñe() {
        val lista = es.completar("añ")
        assertTrue(lista.isNotEmpty())
        assertTrue(lista.all { ManeraDeEscribir.plegar(it).startsWith("añ") })
        assertTrue(es.completar("mañan").contains("mañana"))
    }

    @Test fun contieneDistingueAñoDeAno() {
        assertTrue(es.contiene("año"))
        assertTrue(es.contiene("mañana"))
        assertTrue(es.contiene("MAÑANA"))
        assertFalse(es.contiene("mañanx"))
        val chico = LexicoGrande.desdeTexto("año\nmañana\n")
        assertFalse(chico.contiene("ano"))
        assertTrue(chico.contiene("año"))
        assertEquals(listOf("año"), chico.completar("an"))
    }

    @Test fun lasPalabrasAprendidasTambiénIgualanNyEñe() {
        val m = ManeraDeEscribir(umbral = 1)
        m.registrar("mañana", null, false, 1)
        assertEquals(listOf("mañana"), m.completar("manan"))
        assertEquals(listOf("mañana"), m.completar("mañ"))
        m.registrar("manantial", null, false, 1)
        assertEquals(listOf("mañana"), m.completar("mañ"))
    }

    // ---------- C · La palabra en curso tras más signos ----------

    private fun palabra(antes: String) = PalabraActual.obtener(antes, null, antes.length)?.texto

    @Test fun palabraTrasRayaComillasYCorchete() {
        assertEquals("hola", palabra("dijo—hola"))
        assertEquals("hola", palabra("dijo –hola"))
        assertEquals("hola", palabra("“hola"))
        assertEquals("hola", palabra("[hola"))
        assertEquals("hola", palabra("¿hola"))
        assertEquals("hola", palabra("«hola"))
        assertEquals("hola", palabra("x 'hola"))
        assertEquals("hola", palabra("‘hola"))
        assertEquals("hola", palabra("- hola"))
        assertEquals("hola", palabra("lista: -hola"))
    }

    @Test fun noRompePalabrasConApóstrofoNiGuionNiPunto() {
        assertNull(palabra("don't"))
        assertNull(palabra("it’s"))
        assertNull(palabra("e-mail"))
        assertNull(palabra("hola.mundo"))
        assertNull(palabra("a/b"))
        assertNull(palabra("hora:min"))
        assertEquals("mañana", palabra("hasta mañana"))
        assertEquals("don", palabra("I don"))
        // Texto cortado al inicio (no se sabe qué va antes del apóstrofo): no se sugiere.
        assertNull(PalabraActual.obtener("'hola", null, 50))
        assertNull(PalabraActual.obtener("hola", 'x', 4))
    }

    @Test fun aprenderAceptaLosMismosSignosDeApertura() {
        assertEquals("hola", ExtraerPalabras.alSeparar("—hola ")?.palabra)
        assertEquals("hola", ExtraerPalabras.alSeparar("“hola ")?.palabra)
        assertNull(ExtraerPalabras.alSeparar("e-mail "))
        assertNull(ExtraerPalabras.alSeparar("don't "))
    }

    // ---------- E · Sugerencias con la memoria sin leer ----------

    @Test fun conMemoriaFallidaSiguenSaliendoSugerenciasSegunLaCopia() {
        val falloEncendidas = EstadoMemoriaSugerencias.de(sugerir = null, fallo = true, copia = true)
        assertEquals(EstadoMemoriaSugerencias.ENCENDIDAS, falloEncendidas)
        assertNull(ReglaSugerencias.bloqueo(true, true, false, falloEncendidas))
        val falloApagadas = EstadoMemoriaSugerencias.de(null, true, false)
        assertEquals(MotivoSinSugerencia.APAGADAS, ReglaSugerencias.bloqueo(true, true, false, falloApagadas))
    }

    @Test fun conMemoriaFallidaYSinCopiaNoSeSugiere() {
        val estado = EstadoMemoriaSugerencias.de(sugerir = null, fallo = true, copia = null)
        assertEquals(EstadoMemoriaSugerencias.FALLO_SIN_COPIA, estado)
        assertEquals(MotivoSinSugerencia.MEMORIA_FALLO, ReglaSugerencias.bloqueo(true, true, false, estado))
    }

    @Test fun memoriaLeidaMandaYMientrasSeLeeNoSeMuestra() {
        assertEquals(EstadoMemoriaSugerencias.ENCENDIDAS, EstadoMemoriaSugerencias.de(true, false, false))
        assertEquals(EstadoMemoriaSugerencias.APAGADAS, EstadoMemoriaSugerencias.de(false, false, true))
        val leyendo = EstadoMemoriaSugerencias.de(null, false, null)
        assertEquals(MotivoSinSugerencia.MEMORIA_SIN_LEER, ReglaSugerencias.bloqueo(true, true, false, leyendo))
        val ok = EstadoMemoriaSugerencias.ENCENDIDAS
        assertEquals(MotivoSinSugerencia.CAMPO_TIPO, ReglaSugerencias.bloqueo(false, true, false, ok))
        assertEquals(MotivoSinSugerencia.PISTA_SENSIBLE, ReglaSugerencias.bloqueo(true, false, false, ok))
        assertEquals(MotivoSinSugerencia.PRIVADO, ReglaSugerencias.bloqueo(true, true, true, ok))
    }

    @Test fun modoPrivadoYContrasenaNoAnotanNada() {
        val ok = EstadoMemoriaSugerencias.ENCENDIDAS
        val clave = PoliticaEditor.de(
            android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD, 0,
        )
        // Una contraseña no permite sugerencias ni dictado.
        val enClave = ReglaSugerencias.bloqueo(false, clave.permiteDictado, false, ok)
        assertEquals(MotivoSinSugerencia.PISTA_SENSIBLE, enClave)
        // Modo privado manda primero, también en una contraseña y con la memoria sin leer.
        val privadoEnClave = ReglaSugerencias.bloqueo(false, clave.permiteDictado, true, EstadoMemoriaSugerencias.de(null, false, null))
        assertEquals(MotivoSinSugerencia.PRIVADO, privadoEnClave)
        val politica = PoliticaDiagnostico()
        for (campo in 1L..5L) repeat(10) {
            assertFalse(politica.debeAnotar(enClave, campo))
            assertFalse(politica.debeAnotar(privadoEnClave, campo))
        }
    }

    // ---------- Revisión: tildes que cambian el sentido ----------

    @Test fun siguienteRespetaEstaYEstá() {
        val m = ManeraDeEscribir(umbral = 1, umbralPar = 2)
        repeat(2) { m.registrar("bien", "está", false, 10) }
        repeat(2) { m.registrar("casa", "esta", false, 10) }
        assertEquals(listOf("bien"), m.siguientes("está"))
        assertEquals(listOf("casa"), m.siguientes("esta"))
        // Sin pares propios de esa forma exacta, se usan los de sus otras formas («Está» en mayúscula, igual).
        assertEquals(listOf("bien"), m.siguientes("Está"))
    }

    @Test fun siguienteGuardaLaFormaRealSiYSí() {
        val m = ManeraDeEscribir(umbral = 1, umbralPar = 2)
        repeat(3) { m.registrar("sí", "claro", false, 10) }
        m.registrar("si", "claro", false, 10)
        assertEquals(listOf("sí"), m.siguientes("claro"))
        repeat(2) { m.registrar("qué", "por", false, 10) }
        repeat(3) { m.registrar("que", "para", false, 10) }
        assertEquals(listOf("qué"), m.siguientes("por"))
        assertEquals(listOf("que"), m.siguientes("para"))
    }

    @Test fun completarDaLaFormaMasEscritaOLaDeLaTildeTecleada() {
        val m = ManeraDeEscribir(umbral = 1)
        repeat(5) { m.registrar("que", null, false, 10) }
        repeat(2) { m.registrar("qué", null, false, 10) }
        assertEquals(listOf("que"), m.completar("qu"))
        repeat(4) { m.registrar("mas", null, false, 10) }
        m.registrar("más", null, false, 10)
        assertEquals(listOf("mas"), m.completar("ma"))
        // Al escribir la tilde, la forma con tilde aunque sea la menos escrita.
        assertEquals(listOf("más"), m.completar("má"))
        val p = m.aprendidas().first { it.plegada == "que" }
        assertEquals("que", p.forma)
        assertEquals(7, p.conteo)
    }

    @Test fun leerGuardarLeerDosVecesDaLoMismo() {
        val m = ManeraDeEscribir(umbral = 1, umbralPar = 1)
        repeat(3) { m.registrar("está", "bien", false, 10) }
        m.registrar("esta", "bien", false, 11)
        repeat(2) { m.registrar("Marisol", "hola", false, 12) }
        m.registrar("sí", "claro", false, 12)
        val uno = m.aTexto()
        val dos = ManeraDeEscribir.desdeTexto(uno, 1, 1).aTexto()
        val tres = ManeraDeEscribir.desdeTexto(dos, 1, 1).aTexto()
        assertEquals(uno.lines().toSet(), dos.lines().toSet())
        assertEquals(dos.lines().toSet(), tres.lines().toSet())
        val leida = ManeraDeEscribir.desdeTexto(tres, 1, 1)
        assertEquals(m.cantidadPalabras, leida.cantidadPalabras)
        assertEquals(m.cantidadPares, leida.cantidadPares)
        assertEquals(m.siguientes("bien"), leida.siguientes("bien"))
        assertTrue(leida.aprendidas().any { it.forma == "Marisol" })
    }

    @Test fun archivoDeLa03xConservaCadaFormaYRespetaElTope() {
        val viejo = buildString {
            append("manera v1\n")
            append("P\testa\t4\t10\nP\testá\t9\t10\n")
            for (i in 0 until 60) append("P\tpala").append(('a' + i / 26)).append(('a' + i % 26)).append("o\t1\t10\n")
        }
        val m = ManeraDeEscribir.desdeTexto(viejo)
        assertEquals("está", m.aprendidas().first { it.plegada == "esta" }.forma)
        assertEquals(13, m.aprendidas().first { it.plegada == "esta" }.conteo)
        assertTrue(m.aTexto().contains("P\testa\t4\t10"))
    }

    @Test fun elTopeCuentaFormasYPares() {
        val m = ManeraDeEscribir(maxPalabras = 20, maxPares = 10)
        val letras = "bcdfglmnprst"
        for (a in letras) for (b in letras) m.registrar("pa${a}o${b}e", "la", false, 20)
        assertTrue(m.cantidadPalabras <= 20)
        assertTrue(m.cantidadPares <= 10)
    }

    // ---------- Revisión: el diagnóstico nunca cuenta por tecla en campos delicados ----------

    @Test fun enCamposSensiblesYModoPrivadoNoSeCuentaNada() {
        val p = PoliticaDiagnostico()
        repeat(20) { assertFalse(p.debeAnotar(MotivoSinSugerencia.PRIVADO, 1)) }
        repeat(20) { assertFalse(p.debeAnotar(MotivoSinSugerencia.PISTA_SENSIBLE, 1)) }
        // Contraseña: una sola vez por campo abierto, nunca una por tecla.
        assertTrue(p.debeAnotar(MotivoSinSugerencia.CAMPO_TIPO, 2))
        repeat(20) { assertFalse(p.debeAnotar(MotivoSinSugerencia.CAMPO_TIPO, 2)) }
        assertTrue(p.debeAnotar(MotivoSinSugerencia.CAMPO_TIPO, 3))
        assertTrue(p.debeAnotar(MotivoSinSugerencia.MEMORIA_FALLO, 3))
        assertFalse(p.debeAnotar(MotivoSinSugerencia.MEMORIA_FALLO, 3))
        // En un campo normal sí se cuenta cada vez.
        assertTrue(p.debeAnotar(null, 3))
        assertTrue(p.debeAnotar(null, 3))
        assertTrue(p.debeAnotar(MotivoSinSugerencia.SIN_COINCIDENCIAS, 3))
        assertTrue(p.debeAnotar(MotivoSinSugerencia.SIN_COINCIDENCIAS, 3))
    }

    @Test fun signoPegadoSoloConApostrofoOGuionTrasLetra() {
        assertTrue(PalabraActual.pegadaASigno("don't", null))
        assertTrue(PalabraActual.pegadaASigno("it’s", ' '))
        assertTrue(PalabraActual.pegadaASigno("e-mail", null))
        assertFalse(PalabraActual.pegadaASigno("hola.mundo", null))
        assertFalse(PalabraActual.pegadaASigno("x 'hola", null))
        assertFalse(PalabraActual.pegadaASigno("don't", 'x'))
        assertFalse(PalabraActual.pegadaASigno("a-" + "b".repeat(41), null))
        assertFalse(PalabraActual.pegadaASigno("hola", null))
    }

    @Test fun aprenderNoTomaPedazosConApostrofo() {
        assertNull(ExtraerPalabras.alSeparar("I'm "))
        assertNull(ExtraerPalabras.alSeparar("don't "))
        assertNull(ExtraerPalabras.alSeparar("rock 'n' "))
        assertNull(ExtraerPalabras.alSeparar("'n' "))
        assertNull(PalabraActual.obtener("rock 'n'", null, 8))
    }

    @Test fun diccionarioCargandoYLuegoSeVuelveALlenarLaBarra() {
        DiccionarioGrande.olvidarParaPruebas(Idioma.EN)
        val puerta = java.util.concurrent.CountDownLatch(1)
        assertNull(DiccionarioGrande.pedir(Idioma.EN) { puerta.await(); "hello\nhelp\nhelmet\n" })
        assertFalse(DiccionarioGrande.listo(Idioma.EN))
        val motivo = ReglaSugerencias.sinOpciones(DiccionarioGrande.listo(Idioma.EN))
        assertEquals(MotivoSinSugerencia.DICCIONARIO_CARGANDO, motivo)
        val relleno = java.util.concurrent.CountDownLatch(1)
        var rellenar = false
        DiccionarioGrande.despues {
            rellenar = ReglaSugerencias.rellenarAlCargar(motivo, MotivoSinSugerencia.DICCIONARIO_CARGANDO) &&
                DiccionarioGrande.listo(Idioma.EN)
            relleno.countDown()
        }
        puerta.countDown()
        assertTrue(relleno.await(5, java.util.concurrent.TimeUnit.SECONDS))
        assertTrue(rellenar)
        assertEquals(listOf("hello", "help", "helmet"), DiccionarioGrande.pedir(Idioma.EN) { "" }!!.completar("hel"))
        assertEquals(MotivoSinSugerencia.SIN_COINCIDENCIAS, ReglaSugerencias.sinOpciones(true))
        assertFalse(ReglaSugerencias.rellenarAlCargar(MotivoSinSugerencia.SIN_COINCIDENCIAS, MotivoSinSugerencia.DICCIONARIO_CARGANDO))
        DiccionarioGrande.olvidarParaPruebas(Idioma.EN)
    }

    // ---------- F · Contadores del diagnóstico ----------

    @Test fun contadoresSoloGuardanNúmerosPorIdiomaYMotivo() {
        val c = ContadoresSugerencias()
        c.sumar(Idioma.ES, null)
        c.sumar(Idioma.ES, null)
        c.sumar(Idioma.ES, MotivoSinSugerencia.SIN_COINCIDENCIAS)
        c.sumar(Idioma.EN, MotivoSinSugerencia.DICCIONARIO_CARGANDO)
        assertEquals(2, c.conteo(Idioma.ES, null))
        assertEquals(3, c.total(Idioma.ES))
        val mapa = c.aMapa()
        assertEquals(mapOf("es.MOSTRADAS" to 2, "es.SIN_COINCIDENCIAS" to 1, "en.DICCIONARIO_CARGANDO" to 1), mapa)
        val nombres = MotivoSinSugerencia.entries.map { it.name } + ContadoresSugerencias.MOSTRADAS
        assertTrue(mapa.keys.all { Regex("""^(es|en)\.[A-Z_]+$""").matches(it) && it.substringAfter('.') in nombres })
        // Lo guardado vuelve igual, y lo que no es un contador conocido se ignora.
        val otro = ContadoresSugerencias()
        otro.cargar(mapa + mapOf("es.hola mundo" to 5, "texto" to "secreto", "en.SIN_COINCIDENCIAS" to -3))
        assertEquals(mapa, otro.aMapa())
        otro.borrar()
        assertTrue(otro.aMapa().isEmpty())
    }

    @Test fun elDiagnósticoNoRecibeTexto() {
        // La única forma de anotar es con un idioma y un motivo: ninguna firma acepta un String.
        val metodos = ContadoresSugerencias::class.java.declaredMethods.filter { it.name.startsWith("sumar") }
        assertTrue(metodos.isNotEmpty())
        assertTrue(metodos.all { m -> m.parameterTypes.none { it == String::class.java || it == CharSequence::class.java } })
        val anotar = DiagnosticoSugerencias::class.java.declaredMethods.filter { it.name.startsWith("anotar") }
        assertTrue(anotar.all { m -> m.parameterTypes.none { it == String::class.java || it == CharSequence::class.java } })
    }
}
