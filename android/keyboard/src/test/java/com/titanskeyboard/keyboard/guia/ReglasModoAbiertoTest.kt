package com.titanskeyboard.keyboard.guia

import com.titanskeyboard.keyboard.PreferenciasDePrueba
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Modo abierto: apagado de fábrica y se vuelve a pedir el aviso en cada versión «mayor.menor» (desde 1.2.0). */
class ReglasModoAbiertoTest {
    @Test fun versionMayor() {
        assertEquals("0.2", ReglasModoAbierto.versionMayor("0.2.12-experimental"))
        assertEquals("0.2", ReglasModoAbierto.versionMayor("0.2.13"))
        assertEquals("0.3", ReglasModoAbierto.versionMayor("0.3.0-experimental"))
        assertEquals("1.4", ReglasModoAbierto.versionMayor("1.4.0"))
        assertEquals("1.2", ReglasModoAbierto.versionMayor("1.2.0-beta"))
        assertEquals("1.1", ReglasModoAbierto.versionMayor("1.1.0-beta"))
        assertEquals("2.0", ReglasModoAbierto.versionMayor("2.0"))
        assertEquals("3", ReglasModoAbierto.versionMayor("3"))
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

    // ---------------- 1.2.0 · Actualizar desde la 1.1.x ----------------

    /** Lo que deja guardado la 1.1.x: guía encendida, aviso visto y Modo abierto aceptado (la 1.1 guardaba «1»). */
    private fun preferencias11() = PreferenciasDePrueba().apply {
        edit().putBoolean(AjustesGuia.GUIA, true).putBoolean(AjustesGuia.AVISO, true)
            .putBoolean(AjustesGuia.ABIERTO, true).putString(AjustesGuia.ACEPTO, "1").apply()
    }

    @Test fun elModoAbiertoAceptadoEnLa11NoValeEnLa12() {
        assertFalse(ReglasModoAbierto.vigente(true, "1", "1.2.0-beta")) // lo que guardó la 1.1 (versión «1»)
        assertFalse(ReglasModoAbierto.vigente(true, "1.1", "1.2.0-beta"))
        assertTrue(ReglasModoAbierto.vigente(true, "1.2", "1.2.0-beta"))
        assertTrue(ReglasModoAbierto.vigente(true, "1.2", "1.2.1")) // un arreglo no lo vuelve a pedir
        assertFalse(ReglasModoAbierto.vigente(true, "1.2", "1.3.0-beta"))
    }

    @Test fun alActualizarDe11A12LaGuiaYElModoAbiertoQuedanApagados() {
        val p = preferencias11()
        val ajustes = AjustesGuia(p) // la migración corre al crear los ajustes
        assertFalse("la guía se vuelve a encender con su «¿Seguro?»", ajustes.guiaEncendida)
        assertFalse("el aviso se vuelve a pedir", ajustes.avisoGuiaVisto)
        assertFalse(ajustes.modoAbiertoGuardado)
        assertFalse(ajustes.modoAbierto("1.2.0-beta"))
        assertEquals("", ajustes.aceptoRiesgoVersion)
        assertTrue(p.getBoolean(AjustesGuia.MIGRADO_120, false))
    }

    @Test fun laMigracionCorreUnaSolaVez() {
        val p = preferencias11()
        val ajustes = AjustesGuia(p)
        assertFalse("ya migró al crearlos", ajustes.migrar())
        // La persona la vuelve a encender pasando por la ventana: eso se respeta después.
        ajustes.avisoGuiaVisto = true
        ajustes.guiaEncendida = true
        ajustes.encenderModoAbierto("1.2.0-beta")
        val otra = AjustesGuia(p)
        assertTrue(otra.guiaEncendida)
        assertTrue(otra.avisoGuiaVisto)
        assertTrue(otra.modoAbierto("1.2.0-beta"))
        assertEquals("1.2", otra.aceptoRiesgoVersion)
    }

    @Test fun deFabricaLaGuiaYLaBurbujaVienenApagadas() {
        val ajustes = AjustesGuia(PreferenciasDePrueba())
        assertFalse(ajustes.guiaEncendida)
        assertFalse(ajustes.burbujaGuia)
        assertFalse(ajustes.modoAbierto("1.2.0-beta"))
    }

    // ---------------- 1.3.0 ----------------

    private fun preferencias12() = PreferenciasDePrueba().apply {
        edit().putBoolean(AjustesGuia.GUIA, true).putBoolean(AjustesGuia.AVISO, true)
            .putBoolean(AjustesGuia.ABIERTO, true).putString(AjustesGuia.ACEPTO, "1.2")
            .putBoolean(AjustesGuia.VIVA, true) // por si acaso: la 1.2 no tenía este ajuste
            .putBoolean(AjustesGuia.MIGRADO_120, true).apply()
    }

    @Test fun alActualizarDe12A13ElModoLiveYElModoAbiertoQuedanApagados() {
        val p = preferencias12()
        val ajustes = AjustesGuia(p)
        assertFalse("«Escuchar entre tareas» se vuelve a encender con su «¿Seguro?»", ajustes.escuchaViva)
        assertFalse(ajustes.modoAbiertoGuardado)
        assertFalse(ajustes.modoAbierto("1.3.0-beta"))
        assertEquals("", ajustes.aceptoRiesgoVersion)
        assertTrue("la guía de la 1.2 ya pasó por su «¿Seguro?»: no se apaga", ajustes.guiaEncendida)
        assertTrue(ajustes.avisoGuiaVisto)
        assertTrue(p.getBoolean(AjustesGuia.MIGRADO_130, false))
    }

    @Test fun laMigracionDe13CorreUnaSolaVez() {
        val p = preferencias12()
        val ajustes = AjustesGuia(p)
        assertFalse("ya migró al crearlos", ajustes.migrar())
        ajustes.escuchaViva = true
        ajustes.encenderModoAbierto("1.3.0-beta")
        val otra = AjustesGuia(p)
        assertTrue(otra.escuchaViva)
        assertTrue(otra.modoAbierto("1.3.0-beta"))
    }

    @Test fun enUnaInstalacionNuevaElModoLiveVieneApagado() {
        val ajustes = AjustesGuia(PreferenciasDePrueba())
        assertFalse(ajustes.escuchaViva)
        assertFalse(ajustes.modoAbierto("1.3.0-beta"))
    }
}
