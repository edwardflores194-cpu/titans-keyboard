package com.titanskeyboard.app

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 1.4.0 · Optativa: el paquete real de Parakeet (`-PtitansPruebaParakeet=ruta`) pasa las huellas fijadas. */
class ParakeetRealTest {
    @get:Rule val temporal = TemporaryFolder()

    @Test fun paqueteRealSeCompruebaYSeInstala() {
        val ruta = System.getProperty("titansPruebaParakeet")
        assumeNotNull(ruta)
        val base = temporal.newFolder("base")
        val copia = File(base, ModeloParakeet.PARCIAL)
        File(requireNotNull(ruta)).copyTo(copia)
        ModeloParakeet.instalar(base, copia)
        val carpeta = ModeloParakeet.lista(base)
        assertNotNull(carpeta)
        assertEquals(setOf("encoder.int8.onnx", "decoder.int8.onnx", "joiner.int8.onnx", "tokens.txt", ModeloParakeet.MARCA),
            carpeta!!.list()!!.toSet())
        assertFalse(copia.exists())
    }
}
