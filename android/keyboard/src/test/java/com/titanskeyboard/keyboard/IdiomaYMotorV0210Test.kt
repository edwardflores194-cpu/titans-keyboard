package com.titanskeyboard.keyboard

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.2.10 · Idioma por defecto, textos en inglés (sin teléfono). */
class IdiomaYMotorV0210Test {
    @Test fun elIdiomaDeLasTeclasSigueAlTelefonoSiNadieEscogio() {
        assertEquals(Idioma.EN, Idioma.inicial(null, "en"))
        assertEquals(Idioma.EN, Idioma.inicial(null, "EN"))
        assertEquals(Idioma.ES, Idioma.inicial(null, "es"))
        // Cualquier otro idioma del teléfono: español.
        assertEquals(Idioma.ES, Idioma.inicial(null, "pt"))
        assertEquals(Idioma.ES, Idioma.inicial(null, "fr"))
        assertEquals(Idioma.ES, Idioma.inicial(null, null))
        assertEquals(Idioma.ES, Idioma.inicial("otro", "es"))
    }

    @Test fun laEleccionGuardadaSeRespeta() {
        assertEquals(Idioma.ES, Idioma.inicial("ES", "en"))
        assertEquals(Idioma.EN, Idioma.inicial("EN", "es"))
    }

    @Test fun losAvisosEnCodigoSiguenElIdiomaDeLasPantallas() {
        assertTrue(Interfaz.esIngles("en"))
        assertTrue(Interfaz.esIngles("en-US"))
        assertFalse(Interfaz.esIngles("es"))
        assertFalse(Interfaz.esIngles(null))
        try {
            Interfaz.ingles = true
            assertEquals("English", Idioma.EN.visible)
            assertEquals("Spanish", Idioma.ES.visible)
            assertEquals("Faces", CategoriaEmoji.CARAS.etiqueta)
            assertTrue(ReglasNube.AVISO_LARGO.startsWith("Text too long"))
            Interfaz.ingles = false
            assertEquals("Español", Idioma.ES.visible)
            assertEquals("Caras", CategoriaEmoji.CARAS.etiqueta)
        } finally {
            Interfaz.ingles = false
        }
    }

    @Test fun cambiarElIdiomaConLaTeclaLoGuarda() {
        val servicio = File("src/main/java/com/titanskeyboard/keyboard/TitansInputMethodService.kt").readText()
        assertTrue("teclas.cambiarIdioma(); guardarIdiomaTeclas()" in servicio)
        assertTrue("Idioma.inicial(preferencias.getString(IDIOMA_TECLAS, null), Interfaz.lenguaDe(this))" in servicio)
    }

    /** Todas las cadenas traducibles del teclado tienen su versión en inglés (y nada sobra). */
    @Test fun noFaltanTraduccionesAlIngles() {
        assertEquals(emptySet<String>(), faltantes(File("src/main/res")))
    }

    companion object {
        /** Nombres traducibles de values/ que no están en values-en/, y los de values-en/ que no existen en values/. */
        fun faltantes(res: File): Set<String> {
            fun nombres(carpeta: File): Set<String> {
                val salida = mutableSetOf<String>()
                val fabrica = DocumentBuilderFactory.newInstance()
                carpeta.listFiles { f -> f.name.endsWith(".xml") }.orEmpty().forEach { archivo ->
                    val doc = fabrica.newDocumentBuilder().parse(archivo)
                    for (etiqueta in listOf("string", "plurals", "string-array")) {
                        val lista = doc.getElementsByTagName(etiqueta)
                        for (i in 0 until lista.length) {
                            val e = lista.item(i) as org.w3c.dom.Element
                            if (e.getAttribute("translatable") == "false") continue
                            salida += e.getAttribute("name")
                        }
                    }
                }
                return salida
            }
            val base = nombres(File(res, "values"))
            val ingles = nombres(File(res, "values-en"))
            return (base - ingles).map { "falta en inglés: $it" }.toSet() + (ingles - base).map { "sobra en inglés: $it" }
        }
    }
}

/** v0.2.10 (revisión): aviso con el motor que falló y Canary recordado durante la sesión. */
class AvisoMotorV0210Test {
    @Test fun elAvisoNombraElMotorQueFallo() {
        assertEquals(R.string.tk_fallo_memoria_canary, AvisoMotor.de(FalloDictado.MEMORIA, MotorLocal.CANARY, false))
        assertEquals(R.string.tk_fallo_motor_whisper, AvisoMotor.de(FalloDictado.MOTOR_NO_FUNCIONA, MotorLocal.WHISPER, false))
        // Canary falló y su respaldo también: se nombran los dos.
        assertEquals(R.string.tk_fallo_canary_y_whisper, AvisoMotor.de(FalloDictado.MOTOR_NO_FUNCIONA, MotorLocal.WHISPER, true))
        assertEquals(R.string.tk_fallo_motor_ocupado, AvisoMotor.de(FalloDictado.MOTOR_OCUPADO, MotorLocal.CANARY, false))
        assertNull(AvisoMotor.de(FalloDictado.OTRO, MotorLocal.CANARY, false))
        assertNull(AvisoMotor.de(null, MotorLocal.CANARY, false))
    }

    @Test fun elIntentoRecuerdaQueMotorSeProbo() {
        val intento = IntentoMotor(MotorLocal.CANARY)
        assertEquals(MotorLocal.CANARY, intento.culpable)
        assertFalse(intento.canaryYRespaldo)
        // Canary no abrió y se probó Whisper: si Whisper falla, se nombran los dos.
        intento.canaryFallo = true
        intento.probado = MotorLocal.WHISPER
        assertEquals(MotorLocal.WHISPER, intento.culpable)
        assertTrue(intento.canaryYRespaldo)
    }
}
