package com.titanskeyboard.app

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ImportacionRealTest {
    @get:Rule val temporal = TemporaryFolder()

    @Test fun paqueteOficialSeValidaYSeExtraenSoloLosCuatroPesos() {
        val ruta = System.getProperty("titansPruebaNemotron")
        assumeNotNull(ruta)
        val base = temporal.root
        val progreso = mutableListOf<Int>()
        File(requireNotNull(ruta)).inputStream().buffered().use { archivo ->
            ModeloNemotron.instalar(base, archivo) { progreso.add(it) }
        }
        assertEquals(100, progreso.last())
        assertTrue(progreso.zipWithNext().all { (a, b) -> a < b })
        val carpeta = File(base, ModeloNemotron.VERSION)
        assertEquals(setOf("decoder.int8.onnx", "encoder.int8.onnx", "joiner.int8.onnx", "tokens.txt"),
            carpeta.list().orEmpty().toSet())
        assertFalse(File(base, "nemotron-en-preparacion").exists())
    }
}
