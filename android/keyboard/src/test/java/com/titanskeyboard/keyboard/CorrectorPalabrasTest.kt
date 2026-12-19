package com.titanskeyboard.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v1.0.3 · Corrector de palabras sin Internet ni IA, con los diccionarios de verdad del teclado. */
class CorrectorPalabrasTest {
    private companion object {
        val carpeta = File("src/main/assets/diccionario")
        val es: LexicoCorrector by lazy { LexicoCorrector.desdeTexto(File(carpeta, "palabras-es.txt").readText()) }
        val en: LexicoCorrector by lazy { LexicoCorrector.desdeTexto(File(carpeta, "palabras-en.txt").readText()) }
        val ambos by lazy { mapOf("es" to es, "en" to en) }
    }

    private fun corregir(
        palabra: String,
        idioma: String = "es",
        anterior: String? = null,
        propias: Set<String> = emptySet(),
        pares: (String) -> List<String> = { SiguientesBase.para(it, if (idioma == "en") Idioma.EN else Idioma.ES) },
        alInicio: Boolean = false,
    ) = CorrectorPalabras.corregir(palabra, anterior, idioma, ambos, propias, pares, alInicio)

    private fun primera(palabra: String, idioma: String = "es") = corregir(palabra, idioma).mejor?.palabra

    @Test fun calculadoaSeCorrigeAcalculadora() {
        val r = corregir("calculadoa")
        assertEquals("calculadora", r.mejor?.palabra)
        assertTrue(r.segura)
        val may = corregir("Calculadoa", anterior = "mi")
        assertEquals("Calculadora", may.mejor?.palabra)
        assertFalse(may.segura) // mayúscula a mitad de frase: se sugiere, no se cambia sola
        assertEquals("Calculadora", corregir("Calculadoa", alInicio = true).mejor?.palabra)
    }

    @Test fun corrigeErroresComunesEnEspanol() {
        val kasa = corregir("kasa")
        assertEquals("casa", kasa.mejor?.palabra)
        assertTrue(kasa.segura)
        assertFalse(kasa.palabraValida)
        val trabjo = corregir("trabjo")
        assertEquals("trabajo", trabjo.mejor?.palabra)
        assertTrue(trabjo.segura)
        assertEquals("gracias", primera("grasias"))
        assertEquals("ciudad", primera("ciudda"))
    }

    @Test fun poneLaTildeQueFaltaAunqueLaListaTraigaLaFormaSinTilde() {
        val r = corregir("tambien")
        assertTrue(r.palabraValida) // la lista de frecuencias trae «tambien» (mal escrita)
        assertEquals("también", r.mejor?.palabra)
        assertTrue(r.segura)
        assertEquals("mañana", primera("manana"))
        assertEquals("después", primera("despues"))
        assertTrue(corregir("informacion").segura)
    }

    @Test fun noCambiaSoloLosParesConYSinTildeQueSonPalabrasDistintas() {
        for (p in listOf("esta", "como", "solo", "publico", "trabajo", "termino", "mas", "tu")) {
            assertFalse("«$p» no debe corregirse solo", corregir(p).segura)
        }
    }

    @Test fun ingles() {
        val teh = corregir("teh", "en")
        assertEquals("the", teh.mejor?.palabra)
        assertTrue(teh.segura)
        assertEquals("because", primera("becuase", "en"))
        assertEquals("their", primera("thier", "en"))
        assertTrue(corregir("thier", "en").segura)
        assertEquals("receive", primera("recieve", "en")) // la lista trae «recieve» (rarísima): se arregla igual
        assertTrue(corregir("recieve", "en").segura)
        assertEquals("definitely", primera("definately", "en"))
        assertFalse(corregir("definately", "en").segura) // solo propuesta
    }

    @Test fun palabrasDeCreditoEnEspanolEIngles() {
        assertEquals("crédito", primera("credito"))
        assertTrue(corregir("credito").segura)
        assertEquals("cliente", primera("clinete"))
        assertEquals("reporte", primera("reprote"))
        assertEquals("payment", primera("pyment", "en"))
    }

    @Test fun noCambiaSoloAUnaPalabraPocoComunDelOtroIdioma() {
        // Con las teclas en español, «colection» propone «collection» (inglés) pero no la cambia sola.
        val r = corregir("colection")
        assertEquals("collection", r.mejor?.palabra)
        assertFalse(r.segura)
        // «fdcpa» está en la lista fija: ni se propone nada (REVISIÓN 2).
        assertTrue(corregir("fdcpa").candidatos.isEmpty())
    }

    @Test fun separaDosPalabrasPegadasConParConocido() {
        val r = corregir("porfavor")
        assertEquals("por favor", r.mejor?.palabra)
        assertTrue(r.segura)
    }

    @Test fun noTocaPalabrasQueExisten() {
        for (p in listOf("hola", "casa", "gracias", "mañana", "también", "trabajo", "pasa")) {
            val r = corregir(p)
            assertTrue("«$p» es válida", r.palabraValida)
            assertFalse("«$p» no se corrige solo", r.segura)
        }
        assertFalse(corregir("house", "en").segura)
    }

    @Test fun noCorrigeLasDelOtroIdiomaAlMezclar() {
        // Teclado en español, palabras en inglés (p. ej. «collection», «charge»…).
        for (p in listOf("collection", "charge", "late", "payment", "please", "the", "report")) {
            val r = corregir(p, "es")
            assertTrue("«$p» existe en inglés", r.palabraValida)
            assertFalse("«$p» no se corrige", r.segura)
        }
        for (p in listOf("gracias", "casa", "hola")) assertFalse(corregir(p, "en").segura)
    }

    @Test fun nombresPropiosSiglasAbreviaturasYRisasNoSeTocan() {
        // 0.2.12: con mayúscula en medio de la oración se sugiere (conservando la mayúscula) pero nunca se corrige sola.
        val kasaMedio = corregir("Kasa")
        assertEquals("Casa", kasaMedio.mejor?.palabra)
        assertFalse(kasaMedio.segura)
        assertTrue(corregir("Equifax").candidatos.isEmpty())
        assertTrue(corregir("CFPB").candidatos.isEmpty())
        assertTrue(corregir("IRS").candidatos.isEmpty())
        assertTrue(corregir("iPhone").candidatos.isEmpty())
        for (p in listOf("xq", "tqm", "pls", "lol", "jajaja", "jejeje", "holaaa", "ok")) {
            assertTrue("«$p»", corregir(p).candidatos.isEmpty())
        }
        // Al empezar la oración se propone con la mayúscula, pero solo se cambia sola si no puede ser un nombre.
        val inicio = corregir("Kasa", alInicio = true)
        assertEquals("Casa", inicio.mejor?.palabra)
        assertFalse(inicio.segura)
        assertTrue(corregir("Equifax", "en", alInicio = true).candidatos.isEmpty()) // lista fija (REVISIÓN 2)
        assertFalse(corregir("Yanet", "es", alInicio = true).segura)
        val tambien = corregir("Tambien", alInicio = true)
        assertEquals("También", tambien.mejor?.palabra)
        assertTrue(tambien.segura)
    }

    @Test fun noCorrigeLoQueNoSonSoloLetrasNiLoMuyCorto() {
        for (p in listOf("ab", "a", "h0la", "user@mail", "www", "123", "co-op")) {
            assertFalse("«$p»", corregir(p).segura)
        }
        assertTrue(corregir("h0la").candidatos.isEmpty())
    }

    @Test fun lasPalabrasPropiasNoSeCorrigenYSubenComoCandidatas() {
        val propias = setOf("Rosales", "Yanet", "titans")
        val r = corregir("titans", propias = propias)
        assertTrue(r.palabraValida)
        assertTrue(r.candidatos.isEmpty())
        // «titnas» se arregla con la propia (letras cruzadas).
        assertEquals("titans", corregir("titnas", propias = propias).mejor?.palabra)
    }

    @Test fun elContextoDecideEntreDosCandidatos() {
        // «vasa» queda a una letra de «casa», «pasa», «masa», «vaca»…
        val casa = corregir("vasa", anterior = "mi", pares = { if (it == "mi") listOf("casa") else emptyList() })
        assertEquals("casa", casa.mejor?.palabra)
        val pasa = corregir("vasa", anterior = "que", pares = { if (it == "que") listOf("pasa") else emptyList() })
        assertEquals("pasa", pasa.mejor?.palabra)
        // Con los pares de fábrica: «buenas nocjes» → «noches».
        assertEquals("noches", corregir("nocjes", anterior = "buenas").mejor?.palabra)
    }

    @Test fun palabrasLargasADosLetras() {
        assertEquals("información", primera("imformasion"))
        assertEquals("necesitamos", primera("nesesitamos"))
    }

    @Test fun teclasVecinasPesanMenos() {
        assertTrue(Distancia.costo("cada", "cass") > Distancia.costo("casa", "cass"))
        assertTrue(Distancia.vecinas('s', 'a'))
        assertTrue(Distancia.vecinas('g', 'h'))
        assertFalse(Distancia.vecinas('q', 'p'))
        assertEquals(0.7, Distancia.costo("teh", "the"), 1e-9)
        assertEquals(1, Distancia.osa("kasa", "casa", 2))
        assertEquals(3, Distancia.osa("abc", "xyz", 2))
    }

    // ---------- REVISIÓN 2 ----------

    @Test fun revision2NoPoneTildesEspanolasAPalabrasInglesas() {
        val inglesas = listOf("area", "decision", "union", "version", "region", "opinion", "television", "vision",
            "extension", "conclusion", "reunion", "regimen", "frances", "jose", "peru", "nina")
        for (p in inglesas) for (idioma in listOf("es", "en")) {
            assertFalse("«$p» con teclas $idioma no se cambia sola", corregir(p, idioma).segura)
        }
        assertFalse(CorrectorPalabras.corregir("decision", null, "en", ambos).segura)
        // Con teclas en inglés basta con que esté en la lista inglesa.
        assertFalse(corregir("inversion", "en").segura)
        // Se sigue proponiendo la tilde en la barra.
        assertEquals("decisión", corregir("decision", "es").mejor?.palabra)
    }

    @Test fun revision2VerbosQueFaltanEnLaListaNoSeCambianSolos() {
        val verbos = listOf("elimino", "autorizo", "organizo", "colaboro", "califico", "instalo", "adopto", "otorgo",
            "finalizo", "determino", "revelo", "enfrento", "opero", "edito", "alego", "embarco", "insto", "ubico")
        for (p in verbos) for (idioma in listOf("es", "en")) {
            assertFalse("«$p» ($idioma)", corregir(p, idioma).segura)
        }
        assertEquals("eliminó", corregir("elimino").mejor?.palabra) // pero se propone
    }

    @Test fun revision2TerminosDeCreditoYNombresFijosNuncaSeTocan() {
        val fijas = listOf("transunion", "equifax", "experian", "titans", "croa", "fcra",
            "fdcpa", "cfpb", "tsr", "glba", "zelle", "venmo", "delaware", "collection", "chargeoff", "late", "payment",
            "hard", "inquiry", "repossession", "bankruptcy")
        for (p in fijas) for (forma in listOf(p, p.replaceFirstChar { it.uppercase() }, p.uppercase())) for (idioma in listOf("es", "en")) {
            for (alInicio in listOf(false, true)) {
                val r = corregir(forma, idioma, alInicio = alInicio)
                assertTrue("«$forma» ($idioma) sin propuestas", r.candidatos.isEmpty())
                assertFalse(r.segura)
            }
        }
        assertTrue("transunion" in CorrectorPalabras.NUNCA_CORREGIR)
        // La lista solo lleva el nombre del teclado, burós, leyes y términos de crédito (ninguna marca ajena).
        assertTrue("titans" in CorrectorPalabras.NUNCA_CORREGIR)
    }

    @Test fun revision2ADosLetrasSoloSePropone() {
        // «imformasion» queda a dos cambios de «información»: se propone, pero no se cambia sola.
        val r = corregir("imformasion")
        assertEquals("información", r.mejor?.palabra)
        assertFalse(r.segura)
    }

    @Test fun revision2NombresYPaisesSinTildeSoloSeProponen() {
        for (p in listOf("jose", "Jose", "mexico", "Mexico", "peru", "Peru", "maria", "raul", "Rodriguez", "Gonzalez")) {
            for (idioma in listOf("es", "en")) assertFalse("«$p» ($idioma)", corregir(p, idioma, alInicio = true).segura)
        }
    }

    @Test fun revision2LaTildeVaPrimera() {
        val r = corregir("buro")
        assertEquals("buró", r.mejor?.palabra)
        assertEquals("duro", r.candidatos.getOrNull(1)?.palabra)
    }

    @Test fun esRapido() {
        es; en
        val palabras = listOf("kasa", "trabjo", "tambien", "nesesitamos", "imformasion", "porfavor", "hola", "grasias",
            "ciudda", "quiero", "desafortunadamante", "responsabilidaz")
        repeat(30) { palabras.forEach { corregir(it) } } // calentar (JIT)
        val vueltas = 20
        var peor = 0.0
        var total = 0.0
        for (p in palabras) {
            val inicio = System.nanoTime()
            repeat(vueltas) { corregir(p) }
            val ms = (System.nanoTime() - inicio) / 1e6 / vueltas
            total += ms
            if (ms > peor) peor = ms
        }
        println("Corrector: %.3f ms por palabra (peor %.3f ms)".format(total / palabras.size, peor))
        assertTrue("$peor ms en la peor palabra", peor < 10.0)
    }

    @Test fun sesionDeshaceUnaSolaVezYBloqueaLaPalabra() {
        val s = SesionCorrector()
        s.corregida("teh", "the", " ", cursor = 10)
        assertNull(s.deshacer(11, "hello the ")) // el cursor se movió
        s.corregida("teh", "the", " ", cursor = 10)
        val d = s.deshacer(10, "hello the ")
        assertNotNull(d)
        assertEquals(Deshacer(4, "teh"), d)
        assertTrue(s.bloqueada("teh"))
        assertTrue(s.bloqueada("TEH"))
        assertNull(s.deshacer(10, "hello the ")) // vale una sola vez
        s.corregida("kasa", "casa", " ", 5)
        s.olvidarPendiente()
        assertNull(s.deshacer(5, "casa "))
        s.corregida("kasa", "casa", " ", 5)
        assertNull(s.deshacer(5, "cosa ")) // el texto cambió
        s.reiniciar()
        assertFalse(s.bloqueada("teh"))
    }
}

/** v1.0.3 · Cómo entra la corrección en la barra de 3 sugerencias (sin Android). */
class BarraConCorreccionTest {
    private fun resultado(palabra: String, segura: Boolean, valida: Boolean) =
        ResultadoCorreccion(listOf(Candidato(palabra, 0.0, 1.0, Motivo.ERROR)), segura, valida)

    @Test fun sinPropuestaLaListaQuedaIgual() {
        val lista = listOf("casa", "caso", "casi")
        assertEquals(lista, Prediccion.conCorreccion(lista, null, "cas", false))
        assertEquals(lista, Prediccion.conCorreccion(lista, ResultadoCorreccion.NADA, "cas", false))
    }

    @Test fun palabraMalEscritaSinCompletadosVaPrimera() {
        assertEquals(listOf("casa"), Prediccion.conCorreccion(emptyList(), resultado("casa", false, false), "kasa", false))
        assertEquals(listOf("trabajo", "trabajos"), Prediccion.conCorreccion(listOf("trabajos"), resultado("trabajo", true, false), "trabjo", false))
    }

    @Test fun conCompletadosPorPrefijoVaSegundaSalvoQueSeaSegura() {
        val lista = listOf("trabajo", "trabajar", "trabaja")
        assertEquals(listOf("trabajo", "trabajan", "trabajar"), Prediccion.conCorreccion(lista, resultado("trabajan", false, false), "trabaj", false))
        assertEquals(listOf("trabajan", "trabajo", "trabajar"), Prediccion.conCorreccion(lista, resultado("trabajan", true, false), "trabaj", false))
    }

    @Test fun laCorreccionGuardadaSigueSiendoPrimera() {
        assertEquals(listOf("Titans", "casa", "x"), Prediccion.conCorreccion(listOf("Titans", "x", "y"), resultado("casa", true, false), "kasa", true))
    }

    @Test fun palabraValidaSoloEntraSiEsSeguraOHaySitio() {
        val llena = listOf("esta", "estas", "estaba")
        assertEquals(llena, Prediccion.conCorreccion(llena, resultado("está", false, true), "esta", false))
        assertEquals(listOf("estas", "está"), Prediccion.conCorreccion(listOf("estas"), resultado("está", false, true), "esta", false))
        assertEquals(listOf("también", "tambien", "x"), Prediccion.conCorreccion(listOf("tambien", "x", "y"), resultado("también", true, true), "tambien", false))
    }
}

/** v1.0.3 · Reglas de la integración que se pueden revisar sin teléfono (lectura del código, como ResponderTest). */
class CorrectorIntegracionTest {
    private val ruta = "src/main/java/com/titanskeyboard/keyboard/"

    @Test fun elMotorEsPuroYNoUsaLaRed() {
        val motor = File(ruta + "CorrectorPalabras.kt").readText()
        for (prohibido in listOf("import android", "java.net", "okhttp", "URL(", "Socket", "HttpURLConnection")) {
            assertFalse(prohibido, motor.contains(prohibido))
        }
    }

    @Test fun soloCorrigeSoloDondeHaySugerenciasConElAjusteYSinPalabrasDeshechas() {
        val servicio = File(ruta + "TitansInputMethodService.kt").readText()
        val puede = servicio.substringAfter("private fun puedeCorregir()").substringBefore("/**")
        for (regla in listOf("AjustesCorrector.encendido(preferencias)", "mostrarSugerencias", "revisionPermitida()", "!editor.seleccion", "!editor.composicion")) {
            assertTrue(regla, puede.contains(regla))
        }
        val auto = servicio.substringAfter("private fun autocorregirAlEspacio(").substringBefore("private fun deshacerCorreccion(")
        assertTrue(auto.contains("puedeCorregir()"))
        assertTrue(auto.contains("PoliticaAprendizaje.pistaSinAprender("))
        assertTrue(auto.contains("sesionCorrector.bloqueada(palabra.texto)"))
        assertTrue(auto.contains("resultado.segura"))
        assertTrue(auto.contains("sesionCorrector.corregida("))
        // Cambiar de campo olvida el deshacer y la lista de «no corregir».
        assertTrue(servicio.substringAfter("private fun cerrarEditor() {").substringBefore("\n    }").contains("sesionCorrector.reiniciar()"))
    }

    @Test fun elAjusteVieneEncendidoDeFabricaYTieneTextosEnLosDosIdiomas() {
        assertTrue(File(ruta + "AjustesCorrector.kt").readText().contains("getBoolean(CLAVE, true)"))
        for (carpeta in listOf("values", "values-en")) {
            val textos = File("src/main/res/$carpeta/strings.xml").readText()
            assertTrue(carpeta, textos.contains("name=\"tk_corrector\"") && textos.contains("name=\"tk_corrector_info\""))
        }
    }
}
