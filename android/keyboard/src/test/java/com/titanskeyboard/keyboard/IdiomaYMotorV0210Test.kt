package com.titanskeyboard.keyboard

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.2.10 · Idioma por defecto, textos en inglés y motor de dictado de fábrica (sin teléfono). */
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

    @Test fun canaryDeFabricaSoloEnInstalacionesNuevasConMemoria() {
        val seis = 5_600_000_000L
        val cuatro = 3_700_000_000L
        assertEquals(MotorLocal.CANARY, MotorLocal.deFabrica(4096L, seis, pocaMemoria = false, instalacionNueva = true))
        // Quien ya tenía la app sigue como antes (Vosk; Whisper en teléfonos de 16 KiB).
        assertEquals(MotorLocal.VOSK, MotorLocal.deFabrica(4096L, seis, pocaMemoria = false, instalacionNueva = false))
        assertEquals(MotorLocal.WHISPER, MotorLocal.deFabrica(16384L, seis, pocaMemoria = false, instalacionNueva = false))
        // Poca memoria: lo de antes.
        assertEquals(MotorLocal.VOSK, MotorLocal.deFabrica(4096L, cuatro, pocaMemoria = false, instalacionNueva = true))
        assertEquals(MotorLocal.VOSK, MotorLocal.deFabrica(4096L, seis, pocaMemoria = true, instalacionNueva = true))
        assertEquals(MotorLocal.WHISPER, MotorLocal.deFabrica(16384L, cuatro, pocaMemoria = false, instalacionNueva = true))
    }

    @Test fun conElTecladoEnInglesVoskNoSeUsa() {
        assertEquals(MotorLocal.CANARY, MotorLocal.efectivo(MotorLocal.VOSK, "en", memoriaSuficiente = true, hayProveedor = true))
        assertEquals(MotorLocal.WHISPER, MotorLocal.efectivo(MotorLocal.VOSK, "en", memoriaSuficiente = false, hayProveedor = true))
        // 1.3.0: con «Motor para español» en «El de Motor local», en español manda lo escogido.
        assertEquals(MotorLocal.VOSK, MotorLocal.efectivo(MotorLocal.VOSK, "es", memoriaSuficiente = true, hayProveedor = true, MotorEspanol.ELEGIDO))
        // Lo que la persona escogió no cambia.
        for (motor in listOf(MotorLocal.WHISPER, MotorLocal.CANARY, MotorLocal.NEMOTRON)) {
            assertEquals(motor, MotorLocal.efectivo(motor, "en", memoriaSuficiente = true, hayProveedor = true))
            assertEquals(motor, MotorLocal.efectivo(motor, "es", memoriaSuficiente = false, hayProveedor = true))
        }
        // Sin la app autónoma solo hay Vosk.
        assertEquals(MotorLocal.VOSK, MotorLocal.efectivo(MotorLocal.CANARY, "en", memoriaSuficiente = true, hayProveedor = false))
    }

    @Test fun siCanaryNoAbreHayRespaldo() {
        assertEquals(MotorLocal.VOSK, MotorLocal.respaldo(MotorLocal.CANARY, "es", 4096L))
        assertEquals(MotorLocal.WHISPER, MotorLocal.respaldo(MotorLocal.CANARY, "en", 4096L))
        assertEquals(MotorLocal.WHISPER, MotorLocal.respaldo(MotorLocal.CANARY, "es", 16384L))
        assertNull(MotorLocal.respaldo(MotorLocal.WHISPER, "es", 4096L))
        assertNull(MotorLocal.respaldo(MotorLocal.VOSK, "es", 4096L))
        // «Motor ocupado» no cambia de motor; cualquier otro fallo de Canary sí pasa al respaldo.
        assertNull(MotorLocal.trasFallo(MotorOcupadoException(), MotorLocal.CANARY, "es", 4096L, null))
        assertEquals(MotorLocal.VOSK, MotorLocal.trasFallo(OutOfMemoryError(), MotorLocal.CANARY, "es", 4096L, null))
        assertEquals(MotorLocal.WHISPER, MotorLocal.trasFallo(UnsatisfiedLinkError(), MotorLocal.CANARY, "en", 4096L, null))
        assertNull(MotorLocal.trasFallo(OutOfMemoryError(), MotorLocal.WHISPER, "es", 4096L, null))
    }

    @Test fun memoriaSuficiente() {
        assertTrue(MotorLocal.memoriaSuficiente(MotorLocal.MEMORIA_CANARY, pocaMemoria = false))
        assertFalse(MotorLocal.memoriaSuficiente(MotorLocal.MEMORIA_CANARY - 1, pocaMemoria = false))
        assertFalse(MotorLocal.memoriaSuficiente(12_000_000_000L, pocaMemoria = true))
    }

    @Test fun laEleccionGuardadaDelMotorNoCambia() {
        var calculado = 0
        for (motor in MotorLocal.entries) {
            assertEquals(motor, MotorLocal.guardadoOFabrica(motor.name) { calculado++; MotorLocal.CANARY })
        }
        assertEquals(0, calculado)
        assertEquals(MotorLocal.CANARY, MotorLocal.guardadoOFabrica(null) { calculado++; MotorLocal.CANARY })
        assertEquals(MotorLocal.WHISPER, MotorLocal.guardadoOFabrica("raro") { calculado++; MotorLocal.WHISPER })
        assertEquals(2, calculado)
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
        assertEquals(R.string.tk_fallo_memoria_vosk, AvisoMotor.de(FalloDictado.MEMORIA, MotorLocal.VOSK, false))
        assertEquals(R.string.tk_fallo_motor_whisper, AvisoMotor.de(FalloDictado.MOTOR_NO_FUNCIONA, MotorLocal.WHISPER, false))
        // Canary falló y su respaldo también: se nombran los dos.
        assertEquals(R.string.tk_fallo_canary_y_vosk, AvisoMotor.de(FalloDictado.MEMORIA, MotorLocal.VOSK, true))
        assertEquals(R.string.tk_fallo_canary_y_whisper, AvisoMotor.de(FalloDictado.MOTOR_NO_FUNCIONA, MotorLocal.WHISPER, true))
        assertEquals(R.string.tk_fallo_vosk_pagina, AvisoMotor.de(FalloDictado.VOSK_PAGINA_16K, MotorLocal.VOSK, true))
        assertEquals(R.string.tk_fallo_motor_ocupado, AvisoMotor.de(FalloDictado.MOTOR_OCUPADO, MotorLocal.CANARY, false))
        assertNull(AvisoMotor.de(FalloDictado.OTRO, MotorLocal.CANARY, false))
        assertNull(AvisoMotor.de(null, MotorLocal.CANARY, false))
    }

    @Test fun elIntentoRecuerdaQueMotorSeProbo() {
        val intento = IntentoMotor(MotorLocal.CANARY)
        assertEquals(MotorLocal.CANARY, intento.culpable)
        assertFalse(intento.canaryYRespaldo)
        // Canary no abrió y se probó Vosk: si Vosk falla, se nombran los dos.
        intento.canaryFallo = true
        intento.probado = MotorLocal.VOSK
        assertEquals(MotorLocal.VOSK, intento.culpable)
        assertTrue(intento.canaryYRespaldo)
    }

    @Test fun canaryNoSeReintentaEnLaMismaSesion() {
        assertEquals(MotorLocal.CANARY, MotorLocal.aAbrir(MotorLocal.CANARY, canaryFallo = false, "es", 4096L))
        assertEquals(MotorLocal.VOSK, MotorLocal.aAbrir(MotorLocal.CANARY, canaryFallo = true, "es", 4096L))
        assertEquals(MotorLocal.WHISPER, MotorLocal.aAbrir(MotorLocal.CANARY, canaryFallo = true, "en", 4096L))
        assertEquals(MotorLocal.WHISPER, MotorLocal.aAbrir(MotorLocal.WHISPER, canaryFallo = true, "es", 4096L))
        // Se olvida al escoger motor en Ajustes (también «Motor para español»), no con otros ajustes.
        assertTrue(MotorLocal.reintentaCanary("motor_local"))
        assertTrue(MotorLocal.reintentaCanary(MotorEspanol.CLAVE))
        assertFalse(MotorLocal.reintentaCanary("modo_dictado"))
        assertFalse(MotorLocal.reintentaCanary(null))
    }
}
