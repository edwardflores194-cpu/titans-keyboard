package com.titanskeyboard.keyboard

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.4.0 · Aviso «No hay voz en español instalada» con «Instalar voz», y el filtro de voces locales. */
class VozInstaladaTest {
    @Test fun elAvisoDiceQueFaltaLaVozEnElIdiomaDelTelefono() {
        Interfaz.ingles = false
        assertEquals("No hay voz en español instalada", VozInstalada.sinVoz(Idioma.ES))
        assertEquals(Idioma.ES, VozInstalada.idiomaSinVoz(VozInstalada.sinVoz(Idioma.ES)))
        assertEquals(R.string.tk_voz_falta_es, VozInstalada.aviso(VozInstalada.sinVoz(Idioma.ES)))
        Interfaz.ingles = true
        try {
            assertEquals("No Spanish voice is installed", VozInstalada.sinVoz(Idioma.ES))
            assertEquals(R.string.tk_voz_falta_en, VozInstalada.aviso(VozInstalada.sinVoz(Idioma.EN)))
            // Sigue siendo un fallo de lectura (FinLectura), con el aviso claro.
            assertEquals(FinLectura.FALLO, FinLectura.de(VozInstalada.sinVoz(Idioma.ES)))
        } finally {
            Interfaz.ingles = false
        }
        assertNull(VozInstalada.idiomaSinVoz("Lectura interrumpida"))
        assertEquals(R.string.tk_lectura_fallo, VozInstalada.aviso("Lectura interrumpida"))
        assertTrue(R.string.tk_lectura_fallo in VozInstalada.AVISOS)
    }

    @Test fun instalarVozPruebaTresPantallasEnOrden() {
        assertEquals(
            listOf("android.speech.tts.engine.INSTALL_TTS_DATA", "com.android.settings.TTS_SETTINGS", "android.settings.SETTINGS"),
            VozInstalada.DESTINOS,
        )
    }

    @Test fun soloVocesLocalesEInstaladasDelIdioma() {
        val voces = listOf(
            VozInstalada.Opcion("es-us-x-b", "es", "US", pideRed = false, sinInstalar = false),
            VozInstalada.Opcion("es-es-x-a", "es", "ES", pideRed = false, sinInstalar = false),
            VozInstalada.Opcion("es-us-x-red", "es", "US", pideRed = true, sinInstalar = false),
            VozInstalada.Opcion("es-mx-x-falta", "es", "MX", pideRed = false, sinInstalar = true),
            VozInstalada.Opcion("en-us-x-a", "en", "US", pideRed = false, sinInstalar = false),
        )
        assertEquals(listOf("es-es-x-a", "es-us-x-b"), VozInstalada.locales(voces, Idioma.ES).map { it.nombre })
        assertEquals(listOf("en-us-x-a"), VozInstalada.locales(voces, Idioma.EN).map { it.nombre })
        assertEquals("voz_ES", VozInstalada.clave(Idioma.ES))
    }

    @Test fun lasCadenasExistenEnLosTresIdiomas() {
        for (carpeta in listOf("values", "values-es", "values-en")) {
            val texto = File("src/main/res/$carpeta/strings.xml").readText()
            for (n in listOf("tk_voz_falta_es", "tk_voz_falta_en", "tk_voz_instalar")) assertTrue("$carpeta/$n", "name=\"$n\"" in texto)
        }
    }
}
