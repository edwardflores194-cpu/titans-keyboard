package com.titanskeyboard.keyboard

import org.junit.Assert.*
import org.junit.Test

/** v0.2.2 · Punto 3: nombres propios del usuario y correcciones de varias palabras al dictar. */
class NombresPropiosTest {
    private val claude = EntradaEscritura(ClaseEntrada.CORRECCION, "ambos", "Claude", "lo de")
    private val titans = EntradaEscritura(ClaseEntrada.CORRECCION, "es", "Titans", "titanes")
    private val activa = DiccionarioEscritura(entradas = listOf(claude, titans), corregir = true)

    @Test fun corrigeUnaFraseDelMotorPorElNombre() {
        assertEquals("le escribí a Claude ayer", activa.corregirDictado("le escribí a lo de ayer", "es"))
        assertEquals("Claude, ayúdame", activa.corregirDictado("lo de, ayúdame", "es"))
        assertEquals("Claude ayúdame", activa.corregirDictado("Lo de ayúdame", "es"))
        assertEquals("Hola Claude", activa.corregirDictado("Hola lo  de", "en"))
        assertEquals("los Titans y Claude", activa.corregirDictado("los titanes y lo de", "es"))
    }

    @Test fun respetaLasMayusculasDeLaFrase() {
        assertEquals("LO DE MAÑANA", activa.corregirDictado("LO DE MAÑANA", "es"))
        assertEquals("lo DE mañana", activa.corregirDictado("lo DE mañana", "es"))
        val exacta = DiccionarioEscritura(
            entradas = listOf(EntradaEscritura(ClaseEntrada.CORRECCION, "es", "Titans Keyboard", "Tight Ans Keyboard")),
            corregir = true,
        )
        assertEquals("abre Titans Keyboard", exacta.corregirDictado("abre Tight Ans Keyboard", "es"))
        assertEquals("abre tight ans", exacta.corregirDictado("abre tight ans", "es"))
    }

    @Test fun avisaAntesDeGuardarPalabrasComunes() {
        assertEquals(DiccionarioEscritura.RiesgoOrigen.COMUN, DiccionarioEscritura.riesgoOrigen("lo de"))
        assertEquals(DiccionarioEscritura.RiesgoOrigen.COMUN, DiccionarioEscritura.riesgoOrigen("Lo De"))
        assertEquals(DiccionarioEscritura.RiesgoOrigen.COMUN, DiccionarioEscritura.riesgoOrigen("hola"))
        assertEquals(DiccionarioEscritura.RiesgoOrigen.COMUN, DiccionarioEscritura.riesgoOrigen("de la mañana"))
        assertEquals(DiccionarioEscritura.RiesgoOrigen.COMUN, DiccionarioEscritura.riesgoOrigen("the meeting"))
        assertEquals(DiccionarioEscritura.RiesgoOrigen.PROHIBIDO, DiccionarioEscritura.riesgoOrigen("de"))
        assertEquals(DiccionarioEscritura.RiesgoOrigen.PROHIBIDO, DiccionarioEscritura.riesgoOrigen("LA"))
        assertEquals(DiccionarioEscritura.RiesgoOrigen.PROHIBIDO, DiccionarioEscritura.riesgoOrigen("the"))
        assertEquals(DiccionarioEscritura.RiesgoOrigen.NINGUNO, DiccionarioEscritura.riesgoOrigen("titanes"))
        assertEquals(DiccionarioEscritura.RiesgoOrigen.NINGUNO, DiccionarioEscritura.riesgoOrigen("clod"))
        assertEquals(DiccionarioEscritura.RiesgoOrigen.NINGUNO, DiccionarioEscritura.riesgoOrigen("tight ans"))
    }

    @Test fun juntaLosEspaciosAlGuardar() {
        assertEquals("lo de", DiccionarioEscritura.normalizarOrigen("  lo   de "))
        assertTrue(claude.copy(origen = DiccionarioEscritura.normalizarOrigen("lo  de")).valida())
    }

    @Test fun nuncaCambiaDentroDeOtraPalabra() {
        assertEquals("palo dedo", activa.corregirDictado("palo dedo", "es"))
        assertEquals("lo dejo", activa.corregirDictado("lo dejo", "es"))
        assertEquals("titanesco", activa.corregirDictado("titanesco", "es"))
    }

    @Test fun soloConLasCorreccionesAutorizadas() {
        val apagada = activa.copy(corregir = false)
        assertEquals("a lo de", apagada.corregirDictado("a lo de", "es"))
        assertEquals("a lo de", activa.copy(personalizar = false).corregirDictado("a lo de", "es"))
        // Una regla solo en español no toca el inglés.
        assertEquals("titanes", activa.corregirDictado("titanes", "en"))
    }

    @Test fun unNombreSeSugiereAlEscribir() {
        val nombres = DiccionarioEscritura(
            entradas = listOf(EntradaEscritura(ClaseEntrada.NOMBRE, "ambos", "Claude")),
        )
        assertEquals("Claude", nombres.sugerencias("cla", "es").first())
        assertEquals("Claude", nombres.sugerencias("Cla", "en").first())
    }

    @Test fun laFraseNoEsCorreccionAlEscribirPalabraPorPalabra() {
        // Al teclear se corrige palabra por palabra; una frase solo aplica al dictar.
        assertNull(activa.correccion("lo", "es"))
        assertNull(activa.correccion("de", "es"))
        assertEquals("Titans", activa.correccion("titanes", "es"))
    }
}
