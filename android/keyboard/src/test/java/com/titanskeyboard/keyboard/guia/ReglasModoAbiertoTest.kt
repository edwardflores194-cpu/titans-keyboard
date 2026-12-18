package com.titanskeyboard.keyboard.guia

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.2.12 · Modo abierto: apagado de fábrica y se vuelve a pedir el aviso en cada versión mayor. */
class ReglasModoAbiertoTest {
    @Test fun versionMayor() {
        assertEquals("0.2", ReglasModoAbierto.versionMayor("0.2.12-experimental"))
        assertEquals("0.2", ReglasModoAbierto.versionMayor("0.2.13"))
        assertEquals("0.3", ReglasModoAbierto.versionMayor("0.3.0-experimental"))
        assertEquals("1", ReglasModoAbierto.versionMayor("1.4.0"))
        assertEquals("2", ReglasModoAbierto.versionMayor("2.0"))
        assertEquals("", ReglasModoAbierto.versionMayor(""))
        assertEquals("", ReglasModoAbierto.versionMayor("experimental"))
    }

    @Test fun apagadoDeFabricaYSinAvisoNoVale() {
        assertFalse(ReglasModoAbierto.vigente(false, "", "0.2.12-experimental"))
        assertFalse(ReglasModoAbierto.vigente(true, "", "0.2.12-experimental"))
        assertFalse(ReglasModoAbierto.vigente(false, "0.2", "0.2.12-experimental"))
    }

    @Test fun vigenteEnLaMismaVersionMayorYSeCaeAlCambiar() {
        assertTrue(ReglasModoAbierto.vigente(true, "0.2", "0.2.12-experimental"))
        assertTrue(ReglasModoAbierto.vigente(true, "0.2", "0.2.15"))
        assertFalse(ReglasModoAbierto.vigente(true, "0.2", "0.3.0"))
        assertFalse(ReglasModoAbierto.vigente(true, "0.2", "1.0.0"))
        assertFalse(ReglasModoAbierto.vigente(true, "0.2", ""))
    }

    @Test fun servicioEnLaListaDeAndroid() {
        val pkg = "com.titanskeyboard.app"
        val clase = "com.titanskeyboard.keyboard.guia.GuiaAccesibilidad"
        val completo = "$pkg/$clase"
        assertTrue(ReglasModoAbierto.servicioEnLista("com.otro/.X:$completo", completo, pkg, clase))
        assertFalse(ReglasModoAbierto.servicioEnLista("com.otro/.X", completo, pkg, clase))
        assertFalse(ReglasModoAbierto.servicioEnLista(null, completo, pkg, clase))
        assertFalse(ReglasModoAbierto.servicioEnLista("", completo, pkg, clase))
        // Forma corta cuando la clase está dentro del paquete.
        assertTrue(ReglasModoAbierto.servicioEnLista("a.b/.guia.G", "a.b/a.b.guia.G", "a.b", "a.b.guia.G"))
    }
}
