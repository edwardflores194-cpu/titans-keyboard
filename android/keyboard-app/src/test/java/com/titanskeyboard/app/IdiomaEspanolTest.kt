package com.titanskeyboard.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 1.2.0 · Con los idiomas del teléfono en [es-US, en-US], Android saltaba la carpeta `values/` y caía al inglés.
 * Por eso cada texto traducido a inglés tiene también su copia en `values-es`, igual a la de `values/`.
 */
class IdiomaEspanolTest {
    private val modulos = listOf(File("src/main/res"), File("../keyboard/src/main/res"))
    private val elemento = Regex("""<(string|plurals|string-array)\b[^>]*?name="([^"]+)"[^>]*?(?:/>|>(.*?)</\1>)""", RegexOption.DOT_MATCHES_ALL)

    private fun leer(carpeta: File): Map<String, String> = carpeta.listFiles { f -> f.extension == "xml" }.orEmpty()
        .flatMap { archivo -> elemento.findAll(archivo.readText()).map { "${it.groupValues[1]}:${it.groupValues[2]}" to it.groupValues[3].trim() }.toList() }
        .toMap()

    @Test fun cadaTextoEnInglesTieneSuCopiaEnEspanol() {
        for (res in modulos) {
            assertTrue(res.path, res.isDirectory)
            val ingles = leer(File(res, "values-en"))
            val base = leer(File(res, "values"))
            val espanol = leer(File(res, "values-es"))
            assertTrue(res.path, ingles.isNotEmpty())
            for (clave in ingles.keys) {
                assertTrue("${res.path}: falta $clave en values-es", clave in espanol)
                assertEquals("${res.path}: $clave", base[clave], espanol[clave])
            }
        }
    }
}
