package com.titanskeyboard.keyboard

import android.text.InputType
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** v0.2.7 (corrección del revisor): solo se aprende lo tecleado, filtro más estricto, créditos y rendimiento. */
class CorreccionesManeraTest {
    private val texto = InputType.TYPE_CLASS_TEXT

    // ---------- D) Solo lo que el usuario formó con las teclas ----------

    @Test fun soloSeAprendeLaPalabraFormadaConTeclas() {
        val t = PalabraTecleada()
        "hola".forEach { t.escribio(it.toString()) }
        assertEquals("hola", t.tomar(ExtraerPalabras.alSeparar("hola "))?.palabra)
        // Tras separar se vacía: borrar el espacio y volver a ponerlo no cuenta otra vez.
        assertNull(t.tomar(ExtraerPalabras.alSeparar("hola ")))
    }

    @Test fun loPegadoOLoDictadoNoSeAprende() {
        val t = PalabraTecleada()
        // Pegado: no pasó por las teclas.
        assertNull(t.tomar(ExtraerPalabras.alSeparar("Kalindra ")))
        // Medio tecleado y medio pegado: no coincide.
        "Des".forEach { t.escribio(it.toString()) }
        assertNull(t.tomar(ExtraerPalabras.alSeparar("Kalindra ")))
        // Dictado o cursor movido: el teclado vacía la palabra en curso.
        "hola".forEach { t.escribio(it.toString()) }
        t.reiniciar()
        assertNull(t.tomar(ExtraerPalabras.alSeparar("hola ")))
    }

    @Test fun borrarUnaLetraYCorregirSigueSiendoTecleado() {
        val t = PalabraTecleada()
        "holz".forEach { t.escribio(it.toString()) }
        t.borroUna()
        t.escribio("a")
        assertEquals("hola", t.tomar(ExtraerPalabras.alSeparar("hola,"))?.palabra)
        // Una sugerencia tocada cuenta como tecleada.
        t.reemplazar("canción")
        assertEquals("canción", t.tomar(ExtraerPalabras.alSeparar("canción "))?.palabra)
        // Un signo o una cifra cortan la palabra.
        t.escribio("ab")
        t.escribio("1")
        assertEquals("", t.actual)
    }

    @Test fun elTecladoUsaLaPalabraTecleadaAlSeparar() {
        val servicio = File("src/main/java/com/titanskeyboard/keyboard/TitansInputMethodService.kt").readText()
        val aprender = servicio.substringAfter("private fun aprenderAlSeparar()").substringBefore("internal val respuesta")
        assertTrue(aprender.contains("tecleada.tomar("))
        assertTrue(servicio.contains("tecleada.escribio(texto)"))
        assertTrue(servicio.substringAfter("private fun insertarSegmento(").substringBefore("val ancla").contains("tecleada.reiniciar()"))
        assertTrue(servicio.substringAfter("internal fun cancelar() {").substringBefore("}").contains("tecleada.reiniciar()"))
        assertTrue(servicio.substringAfter("internal fun insertarFrase(").substringBefore("internal fun abrirFrases").contains("tecleada.reiniciar()"))
        assertTrue(servicio.substringAfter("override fun onUpdateSelection(").substringBefore("override fun onUpdateCursorAnchorInfo").contains("tecleada.reiniciar()"))
    }

    // ---------- E) Filtro y campos donde no se aprende ----------

    @Test fun noAprendeSiglasLargasSinVocalNiClavesComunes() {
        for (p in listOf("XKCDQ", "QWRTP", "BCDFG", "password", "Password", "qwerty", "QWERTY", "hunter", "Hunter",
            "contraseña", "Contrasena", "letmein", "iloveyou", "asdfgh")) {
            assertFalse("no debería aceptar «$p»", FiltroAprendizaje.palabraSegura(p))
        }
        // Se siguen bloqueando las mezclas raras y las cifras.
        for (p in listOf("GmailPass", "Tr0ub4dor", "abc123", "123456")) assertFalse(p, FiltroAprendizaje.palabraSegura(p))
        // Lo normal sigue pasando (siglas de 4 o menos, como CFPB o IRS).
        for (p in listOf("hola", "CFPB", "IRS", "mañana", "Kalindra", "hunting")) assertTrue(p, FiltroAprendizaje.palabraSegura(p))
    }

    @Test fun noAprendeEnUsuarioSolteraNiPreguntaDeSeguridad() {
        for (pistas in listOf("Username", "user", "Nombre de usuario", "Login", "Mother's maiden name", "Apellido de soltera",
            "Nombre de la madre", "Pregunta de seguridad", "Respuesta secreta", "Security answer", "Secret question")) {
            assertFalse(pistas, PoliticaAprendizaje.puede(texto, 0, pistas, false, true))
        }
        for (pistas in listOf("", "Mensaje", "Escribe un comentario", "Asunto")) {
            assertTrue(pistas, PoliticaAprendizaje.puede(texto, 0, pistas, false, true))
        }
    }

    // ---------- G) Rendimiento sin cambiar resultados ----------

    @Test fun laBusquedaRapidaDaLoMismoQueRecorrerEnOrden() {
        for (idioma in listOf("es", "en")) {
            val lineas = File("src/main/assets/diccionario/palabras-$idioma.txt").readText().lines().map { it.trim() }
                .filter { Regex("""^\p{L}{1,24}$""").matches(it) }
            val lexico = LexicoGrande.desdeTexto(lineas.joinToString("\n"))
            val claves = lineas.map { ManeraDeEscribir.plegar(it) }
            fun lento(prefijo: String, maximo: Int = 3): List<String> {
                val buscar = ManeraDeEscribir.plegar(prefijo)
                return lineas.indices.filter { claves[it].startsWith(buscar) && !lineas[it].equals(prefijo, ignoreCase = true) }
                    .take(maximo).map { lineas[it] }
            }
            val prefijos = listOf("a", "gra", "cancion", "Cancion", "tha", "the", "zzzz", "ñ", "est", "q", "Mañ", "x") +
                lineas.filterIndexed { i, _ -> i % 997 == 0 }.map { it.take(2) }
            for (p in prefijos) {
                assertEquals("«$p» ($idioma)", lento(p), lexico.completar(p))
                assertEquals("«$p» ($idioma) 5", lento(p, 5), lexico.completar(p, 5))
            }
            assertTrue(lexico.contiene(lineas[10]))
            assertFalse(lexico.contiene("qqqzzzxx"))
        }
    }

    @Test fun lasPalabrasAprendidasGuardanSuFormaSinTildes() {
        val m = ManeraDeEscribir()
        repeat(3) { m.registrar("Canción", null, false, 100) }
        assertEquals("cancion", m.aprendidas().single().plegada)
        assertEquals(listOf("Canción"), m.completar("canc"))
        val codigo = File("src/main/java/com/titanskeyboard/keyboard/ManeraDeEscribir.kt").readText()
        val completar = codigo.substringAfter("fun completar(").substringBefore("fun siguientes(")
        assertFalse(completar.contains("plegar(it.forma)"))
    }

    // ---------- F) Créditos del diccionario en la app ----------

    @Test fun losCreditosDelDiccionarioSeVenEnAjustes() {
        val pantalla = File("src/main/java/com/titanskeyboard/keyboard/ManeraActivity.kt").readText()
        assertTrue(pantalla.contains("assets.open(\"diccionario/LICENCIA.txt\")"))
        assertTrue(pantalla.contains("R.string.tk_creditos_diccionario"))
        assertFalse(pantalla.contains("java.net"))
        val licencia = File("src/main/assets/diccionario/LICENCIA.txt").readText()
        assertTrue(licencia.contains("https://creativecommons.org/licenses/by-sa/4.0/"))
    }
}
