package com.titanskeyboard.app

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 1.6.0 · Al actualizar se van los modelos de Vosk y Nemotron, y nada más. */
class LimpiezaViejaTest {
    @get:Rule val temporal = TemporaryFolder()

    private fun poner(base: File, ruta: String) = File(base, ruta).apply { parentFile!!.mkdirs(); writeText("dato inventado") }

    @Test fun borraSoloLoSuyoYSePuedeRepetir() {
        val files = temporal.newFolder("files")
        val sinRespaldo = temporal.newFolder("no_backup")
        val viejos = LimpiezaVieja.VOSK.map { poner(files, "$it/am/final.mdl") } + LimpiezaVieja.NEMOTRON.map { poner(sinRespaldo, "$it/tokens.txt") }
        val quedan = listOf(poner(files, "gifs/uno.gif"), poner(sinRespaldo, "neutts/aria.mtv"), poner(sinRespaldo, "parakeet/tokens.txt"))
        repeat(2) { LimpiezaVieja.carpetas(files, sinRespaldo) }
        assertTrue(viejos.none { it.parentFile!!.exists() })
        assertTrue(quedan.all { it.isFile })
        assertEquals(setOf("gifs"), files.list()!!.toSet())
    }

    @Test fun olvidaElMotorViejoYConservaCanary() {
        for (viejo in listOf("VOSK", "WHISPER", "NEMOTRON", "raro")) assertTrue(viejo, LimpiezaVieja.olvidaMotor(viejo))
        assertFalse(LimpiezaVieja.olvidaMotor("CANARY"))
        assertFalse(LimpiezaVieja.olvidaMotor(null))
    }

    @Test fun correFueraDelHiloPrincipalYNoEnElProcesoDeVoz() {
        val app = File("src/main/java/com/titanskeyboard/app/MotoresAplicacion.kt").readText()
        assertTrue(app.indexOf("if (soloVoz) return") in 0 until app.indexOf("Thread({ try { LimpiezaVieja.hacer(this) }"))
    }

    /** Ni el motor, ni el modelo, ni la pantalla de prueba vuelven sin querer. */
    @Test fun noQuedaRastroEnLoQueSeArma() {
        for (ruta in listOf("build.gradle.kts", "../keyboard/build.gradle.kts", "src/main/AndroidManifest.xml")) {
            val texto = File(ruta).readText().lowercase()
            for (algo in listOf("vosk", "nemotron", "laboratorio")) assertFalse("$ruta: $algo", algo in texto)
        }
    }
}
