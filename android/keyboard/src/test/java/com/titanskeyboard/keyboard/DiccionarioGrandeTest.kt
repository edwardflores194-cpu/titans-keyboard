package com.titanskeyboard.keyboard

import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** v0.2.7 · Constructor 2: el diccionario grande (licencia, tamaño y búsqueda). */
class DiccionarioGrandeTest {
    private val carpeta = File("src/main/assets/diccionario")

    @Test fun lasListasExistenSonGrandesYSoloLetras() {
        for (idioma in listOf("es", "en")) {
            val texto = File(carpeta, "palabras-$idioma.txt").readText()
            val lexico = LexicoGrande.desdeTexto(texto)
            assertTrue("$idioma tiene ${lexico.tamano}", lexico.tamano >= 30_000)
            assertEquals(texto.trim().lines().size, lexico.tamano)
            assertTrue(texto.lines().filter { it.isNotEmpty() }.all { Regex("""^\p{L}+$""").matches(it) })
        }
        val licencia = File(carpeta, "LICENCIA.txt").readText()
        assertTrue(licencia.contains("CC BY-SA 4.0"))
        assertTrue(licencia.contains("wordfreq"))
        assertTrue(licencia.contains("SUBTLEX"))
    }

    @Test fun buscaPorPrefijoEnOrdenDeFrecuenciaYSinTildes() {
        val es = LexicoGrande.desdeTexto(File(carpeta, "palabras-es.txt").readText())
        val gra = es.completar("gra")
        assertEquals(3, gra.size)
        assertTrue(gra.contains("gracias"))
        assertTrue(es.completar("cancion").contains("canción"))
        assertTrue(es.completar("q").first().startsWith("q"))
        assertTrue(es.completar("").isEmpty())
        assertTrue(es.completar("abc1").isEmpty())
        val en = LexicoGrande.desdeTexto(File(carpeta, "palabras-en.txt").readText())
        assertTrue(en.contiene("Monday"))
        assertTrue(en.completar("tha").contains("that"))
    }

    @Test fun noTraePalabrasOfensivasComunes() {
        val es = File(carpeta, "palabras-es.txt").readLines().toSet()
        val en = File(carpeta, "palabras-en.txt").readLines().toSet()
        for (p in listOf("puta", "pendejo", "mierda")) assertFalse(p in es)
        for (p in listOf("fuck", "shit", "bitch")) assertFalse(p in en)
    }

    @Test fun ignoraLineasRaras() {
        val l = LexicoGrande.desdeTexto("hola\nabc123\n\n  mundo  \nhttp://x\n")
        assertEquals(2, l.tamano)
        assertEquals(listOf("hola"), l.completar("ho"))
    }
}
