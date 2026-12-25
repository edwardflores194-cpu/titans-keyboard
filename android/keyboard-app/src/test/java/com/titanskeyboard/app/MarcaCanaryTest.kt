package com.titanskeyboard.app

import com.titanskeyboard.app.nube.MarcaEnArchivo
import com.titanskeyboard.app.nube.MarcaEnMemoria
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 1.6.0 (revisión) · Si Canary cerró el teclado al cargar, el dictado siguiente usa Whisper en vez de volver a cerrarse. */
class MarcaCanaryTest {
    @get:Rule val temporal = TemporaryFolder()

    @Test fun laMarcaSoloExisteMientrasCarga() {
        val archivo = File(temporal.root, "canary-abriendo")
        assertEquals("abierto", abrirMarcado(MarcaEnArchivo(archivo)) { assertTrue(archivo.isFile); "abierto" })
        assertFalse(archivo.exists())
        // Un error normal también la quita: ese ya lo atiende el respaldo.
        assertThrows(OutOfMemoryError::class.java) { abrirMarcado(MarcaEnArchivo(archivo)) { throw OutOfMemoryError() } }
        assertFalse(archivo.exists())
    }

    @Test fun trasUnCierreEntraWhisperUnaVezYLuegoSeReintenta() {
        val marca = MarcaEnMemoria(puesta = true) // lo que deja un proceso que se cerró cargando
        var intentos = 0
        // No es «motor ocupado»: el teclado pasa a Whisper (ver MotorLocalTest.siCanaryNoAbreEntraWhisper).
        assertThrows(IllegalStateException::class.java) { abrirMarcado(marca) { intentos++ } }
        assertEquals(0, intentos)
        abrirMarcado(marca) { intentos++ }
        assertEquals(1, intentos)
    }
}
