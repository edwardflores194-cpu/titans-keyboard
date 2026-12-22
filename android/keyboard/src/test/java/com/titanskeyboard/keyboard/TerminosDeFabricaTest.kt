package com.titanskeyboard.keyboard

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.4.0 · Términos de fábrica en «Mi manera de escribir» (sin ocupar los topes ni pisar lo de la persona). */
class TerminosDeFabricaTest {
    private val lista = listOf(
        TerminoFabrica("YouTube"),
        TerminoFabrica("check-in"),
        TerminoFabrica("YouTube", "you tube"),
        TerminoFabrica("Spotify", "spoti fai"),
        TerminoFabrica("Zoom", "zum"),
        TerminoFabrica("W-2"), // cifras: la Memoria no lo acepta
        TerminoFabrica("Algo", "de"), // origen prohibido
    )
    private val fabrica = TerminosDeFabrica.entradas(lista)
    private val base = DiccionarioEscritura(corregir = true, fabrica = fabrica)

    @After fun limpiar() = TerminosDeFabrica.limpiar()

    @Test fun soloEntranLosValidos() {
        assertEquals(5, fabrica.size)
        assertEquals(listOf(TerminoFabrica("W-2"), TerminoFabrica("Algo", "de")), TerminosDeFabrica.noValidos(lista))
        assertTrue(fabrica.none { it.texto == "W-2" })
    }

    @Test fun sugiereYCorrigeElDictado() {
        assertTrue("YouTube" in base.sugerencias("yout", "es"))
        assertTrue("check-in" in base.sugerencias("chec", "en"))
        assertEquals("llamé a YouTube y a Spotify", base.corregirDictado("llamé a you tube y a spoti fai", "es"))
        assertEquals("mi Zoom subió", base.corregirDictado("mi zum subió", "es"))
    }

    @Test fun noOcupanElTopeNiSeGuardanComoDeLaPersona() {
        assertTrue(base.entradas.isEmpty())
        val llena = base.copy(entradas = List(DiccionarioEscritura.LIMITE - 1) { i ->
            EntradaEscritura(ClaseEntrada.PROFESIONAL, "es", "Termino" + "abcdefghijklmnopqrstuvwxyz"[i % 26] + "abcdefghijklmnopqrstuvwxyz"[(i / 26) % 26])
        })
        // Aún cabe una más de la persona aunque haya términos de fábrica.
        val otra = llena.guardar(null, EntradaEscritura(ClaseEntrada.PROFESIONAL, "es", "Telegram"))
        assertEquals(DiccionarioEscritura.LIMITE, otra.entradas.size)
    }

    @Test fun loDeLaPersonaGana() {
        val propia = EntradaEscritura(ClaseEntrada.CORRECCION, "ambos", "You Tube", "you tube")
        val d = base.guardar(null, propia)
        assertEquals("llamé a You Tube", d.corregirDictado("llamé a you tube", "es"))
        assertFalse(d.fabricaVigente.any { it.origen == "you tube" })
    }

    @Test fun quitarUnoNoVuelveYElInterruptorApagaTodos() {
        val spotify = fabrica.first { it.origen == "spoti fai" }
        val sinUno = base.quitarFabrica(spotify)
        assertEquals("a spoti fai", sinUno.corregirDictado("a spoti fai", "es"))
        // Apagar y volver a encender: el quitado sigue fuera.
        val otraVez = sinUno.copy(fabricaActiva = false).copy(fabricaActiva = true)
        assertEquals("a spoti fai", otraVez.corregirDictado("a spoti fai", "es"))
        assertEquals("a YouTube", otraVez.corregirDictado("a you tube", "es"))
        // Al recargar la Memoria (fábrica nueva en memoria) lo quitado sigue quitado.
        val recargada = DiccionarioEscritura(corregir = true, fabricaQuitadas = otraVez.fabricaQuitadas, fabrica = TerminosDeFabrica.entradas(lista))
        assertEquals("a spoti fai", recargada.corregirDictado("a spoti fai", "es"))
        val apagada = base.copy(fabricaActiva = false)
        assertTrue(apagada.fabricaVigente.isEmpty())
        assertEquals("a you tube", apagada.corregirDictado("a you tube", "es"))
        assertTrue(apagada.sugerencias("youtu", "es").none { it == "YouTube" })
    }

    @Test fun lasCorreccionesSoloConAplicarCorreccionesEncendido() {
        val sinCorregir = base.copy(corregir = false)
        assertEquals("a you tube", sinCorregir.corregirDictado("a you tube", "es"))
    }

    @Test fun sinRegistroNoHayNada() {
        TerminosDeFabrica.limpiar()
        assertTrue(TerminosDeFabrica.entradas().isEmpty())
        assertEquals(0, TerminosDeFabrica.titulo)
        TerminosDeFabrica.registrar(7, lista)
        assertEquals(5, TerminosDeFabrica.entradas().size)
        assertEquals(7, TerminosDeFabrica.titulo)
        assertEquals(lista.size, TerminosDeFabrica.cantidad)
    }
}
