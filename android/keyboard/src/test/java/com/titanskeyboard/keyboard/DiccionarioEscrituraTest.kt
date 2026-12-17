package com.titanskeyboard.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DiccionarioEscrituraTest {
    private val nombre = EntradaEscritura(ClaseEntrada.NOMBRE, "ambos", "María Luna")
    private val termino = EntradaEscritura(ClaseEntrada.PROFESIONAL, "es", "Revisión técnica")
    private val regla = EntradaEscritura(ClaseEntrada.CORRECCION, "es", "mañana", "manana")
    private val memoria = DiccionarioEscritura(entradas = listOf(nombre, termino, regla))

    @Test fun sugierePorIdiomaConAcentosYMayusculas() {
        assertTrue("teléfono" in memoria.sugerencias("telef", "es"))
        assertTrue("Thanks" in memoria.sugerencias("Than", "en"))
        assertTrue("HOLA" in memoria.sugerencias("HOL", "es"))
        assertFalse("mañana" in DiccionarioEscritura().sugerencias("man", "es"))
        assertTrue(memoria.sugerencias("m", "en").size <= 3)
    }

    @Test fun consultaNombresYTecnicosSoloEnIdiomasHabilitados() {
        assertEquals("María Luna", memoria.sugerencias("maria", "en").first())
        assertEquals("Revisión técnica", memoria.sugerencias("revis", "es").first())
        assertFalse("Revisión técnica" in memoria.sugerencias("revis", "en"))
    }

    @Test fun errorSimilarSeSugiereSinCambiarLaPalabra() {
        assertTrue("gracias" in memoria.sugerencias("grcaias", "es"))
        assertTrue("thanks" in memoria.sugerencias("thnks", "en"))
        assertNull(memoria.copy(corregir = true).correccion("grcaias", "es"))
    }

    @Test fun soloAplicaParesActivadosEnPalabrasAisladas() {
        assertNull(memoria.correccion("manana", "es"))
        val activa = memoria.copy(corregir = true)
        assertNull(activa.correccion("manana", "en"))
        assertNull(activa.correccion("MANANA", "es"))
        assertEquals("Mañana", activa.correccion("Manana", "es"))
        val entrada = "Manana, manana. manana123 https://manana.es manana@ejemplo.invalid"
        val esperada = "Mañana, mañana. manana123 https://manana.es manana@ejemplo.invalid"
        assertEquals(esperada, activa.corregirDictado(entrada, "es"))
    }

    @Test fun aprenderExigeConsentimientoYSugerenciaReal() {
        assertSame(memoria, memoria.aceptar("hola", "es"))
        val activa = memoria.copy(aprender = true)
        assertSame(activa, activa.aceptar("Desconocida", "es"))
        assertSame(activa, activa.aceptar("x1", "es"))
        val aprendida = activa.aceptar("HOLA", "es").aceptar("Hola", "es")
        assertEquals(2, aprendida.entradas.single { it.texto == "hola" }.usos)
        assertEquals("hola", aprendida.sugerencias("ho", "es").first())
        assertEquals("Hola", aprendida.sugerencias("Ho", "es").first())
        assertEquals("HOLA", aprendida.sugerencias("HO", "es").first())
        assertEquals("María Luna", aprendida.sugerencias("MARIA", "es").first())
        assertEquals("hola", aprendida.entradas.last().texto)
    }

    @Test fun pausarPersonalizacionBloqueaAprendizajeCorreccionesYTerminos() {
        val pausa = memoria.copy(aprender = true, corregir = true, personalizar = false)
        assertFalse("María Luna" in pausa.sugerencias("maria", "en"))
        assertNull(pausa.correccion("manana", "es"))
        assertSame(pausa, pausa.aceptar("hola", "es"))
        assertTrue(memoria.copy(sugerir = false).sugerencias("ho", "es").isEmpty())
    }

    @Test fun puedeEditarYEliminarSinDuplicarReglasNiCruzarIdiomas() {
        val nueva = regla.copy(texto = "mañanas")
        val editada = memoria.guardar(regla, nueva)
        assertEquals("mañanas", editada.copy(corregir = true).correccion("manana", "es"))
        assertThrows(IllegalArgumentException::class.java) { editada.guardar(null, regla.copy(idioma = "ambos")) }
        assertThrows(IllegalArgumentException::class.java) { editada.quitar(regla) }
        val borrada = editada.quitar(nueva)
        assertNull(borrada.copy(corregir = true).correccion("manana", "es"))
    }

    @Test fun rechazaDatosCompuestosNoLexicos() {
        listOf("123", "Alias1", "hola@ejemplo.com", "Frase\nLarga", "X".repeat(65), " ").forEach {
            assertFalse(nombre.copy(texto = it).valida())
        }
        // v0.2.2: el origen de una corrección admite de 1 a 3 palabras, no 4 ni signos.
        assertTrue(regla.copy(origen = "de la").valida())
        assertFalse(regla.copy(origen = "uno dos tres cuatro").valida())
        assertFalse(regla.copy(origen = "lo  de").valida())
        assertFalse(regla.copy(origen = "lo-de").valida())
        assertFalse(regla.copy(origen = "x").valida())
        assertFalse(regla.copy(origen = regla.texto).valida())
        assertTrue(nombre.copy(texto = "O’Luna").valida())
    }

    @Test fun elLimiteNoDesplazaTerminosDelUsuario() {
        val lista = List(DiccionarioEscritura.LIMITE) { indice ->
            nombre.copy(texto = "Alias " + ('a' + indice / 26) + ('a' + indice % 26))
        }
        val llena = DiccionarioEscritura(entradas = lista, aprender = true)
        assertSame(llena, llena.aceptar("hola", "es"))
        assertThrows(IllegalArgumentException::class.java) { llena.guardar(null, regla) }
        val editada = llena.guardar(lista.first(), regla)
        assertEquals(lista.size, editada.entradas.size)
        assertTrue(regla in editada.entradas)
        assertTrue(lista.last() in editada.entradas)
    }

    @Test fun respetaElIdiomaYNoEncadenaDosCorrecciones() {
        val uno = regla.copy(origen = "luna", texto = "Luna")
        val dos = regla.copy(origen = "luna", texto = "moon", idioma = "en")
        val tres = regla.copy(origen = "moon", texto = "Moon", idioma = "en")
        val activa = DiccionarioEscritura(corregir = true).guardar(null, uno).guardar(null, dos).guardar(null, tres)
        assertEquals("Luna y luna-azul", activa.corregirDictado("luna y luna-azul", "es"))
        assertEquals("moon and Moon", activa.corregirDictado("luna and moon", "en"))
        assertEquals("LUNA", activa.corregirDictado("LUNA", "es"))
    }
}
