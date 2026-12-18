package com.titanskeyboard.keyboard.guia

import com.titanskeyboard.keyboard.guia.PoliticaPantalla.Campo
import com.titanskeyboard.keyboard.guia.PoliticaPantalla.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.2.12 · Guía de pantalla: qué apps, campos y textos se leen en Modo seguro y en Modo abierto. */
class PoliticaPantallaTest {
    private val propio = "com.titanskeyboard.app"

    @Test fun modoSeguroNoLeeBancosNiPagos() {
        for (p in listOf("com.pnc.ecommerce.mobile", "com.chase.sig.android", "com.infonow.bofa", "com.wf.wellsfargomobile",
            "com.squareup.cash", "com.venmo", "com.zellepay.zelle", "com.paypal.android.p2pmobile", "com.current.app",
            "com.konylabs.capitalone", "com.citi.citimobile", "com.coinbase.android", "com.robinhood.android")) {
            assertEquals(p, Decision.APP_SENSIBLE, PoliticaPantalla.ventana(p, modoAbierto = false, propio = propio))
        }
    }

    @Test fun modoSeguroReconoceBancosPorElNombre() {
        assertEquals(Decision.APP_SENSIBLE, PoliticaPantalla.ventana("com.mibanco.app", false))
        assertEquals(Decision.APP_SENSIBLE, PoliticaPantalla.ventana("com.popular.banking", false))
        assertEquals(Decision.APP_SENSIBLE, PoliticaPantalla.ventana("com.acme.wallet", false))
        assertEquals(Decision.APP_SENSIBLE, PoliticaPantalla.ventana("com.firstbank.mobile", false))
        // Palabras que solo se parecen no bloquean.
        assertEquals(Decision.LEER, PoliticaPantalla.ventana("com.whatsapp", false))
        assertEquals(Decision.LEER, PoliticaPantalla.ventana("com.android.chrome", false))
        assertEquals(Decision.LEER, PoliticaPantalla.ventana("com.google.android.gm", false))
    }

    @Test fun modoSeguroNoLeeAjustesNiClaves() {
        for (p in listOf("com.android.settings", "com.android.permissioncontroller", "com.google.android.permissioncontroller",
            "com.android.systemui", "com.x8bit.bitwarden", "com.lastpass.lpandroid", "me.proton.android.pass", "com.google.android.gms")) {
            assertEquals(p, Decision.SISTEMA_O_CLAVES, PoliticaPantalla.ventana(p, false, propio))
        }
        assertEquals(Decision.SISTEMA_O_CLAVES, PoliticaPantalla.ventana(null, false))
    }

    @Test fun listaPropiaDelUsuario() {
        assertEquals(Decision.APP_SENSIBLE, PoliticaPantalla.ventana("com.mi.trabajo", false, propio, setOf(" COM.MI.TRABAJO ")))
        assertEquals(Decision.LEER, PoliticaPantalla.ventana("com.mi.trabajo", true, propio, setOf("com.mi.trabajo")))
    }

    @Test fun modoAbiertoLeeTodoMenosLaPropiaApp() {
        assertEquals(Decision.LEER, PoliticaPantalla.ventana("com.chase.sig.android", modoAbierto = true, propio = propio))
        assertEquals(Decision.LEER, PoliticaPantalla.ventana("com.android.settings", true, propio))
        assertEquals(Decision.LEER, PoliticaPantalla.ventana("com.mibanco.app", true, propio))
        assertEquals(Decision.PROPIA_APP, PoliticaPantalla.ventana(propio, true, propio))
        assertEquals(Decision.PROPIA_APP, PoliticaPantalla.ventana(propio, false, propio))
        assertEquals(Decision.PROPIA_APP, PoliticaPantalla.ventana("com.titanskeyboard.app", true, propio))
    }

    @Test fun camposEnModoSeguro() {
        assertEquals(Campo.CONTRASENA, PoliticaPantalla.campo(true, "Correo", false))
        assertEquals(Campo.PRIVADO, PoliticaPantalla.campo(false, "Contraseña", false))
        assertEquals(Campo.PRIVADO, PoliticaPantalla.campo(false, "Social Security Number", false))
        assertEquals(Campo.PRIVADO, PoliticaPantalla.campo(false, "Fecha de nacimiento", false))
        assertEquals(Campo.PRIVADO, PoliticaPantalla.campo(false, "Card number", false))
        assertEquals(Campo.PRIVADO, PoliticaPantalla.campo(false, "Verification code", false))
        assertEquals(Campo.PRIVADO, PoliticaPantalla.campo(false, "Mother's maiden name", false))
        assertEquals(Campo.NORMAL, PoliticaPantalla.campo(false, "Search or type web address", false))
        assertEquals(Campo.NORMAL, PoliticaPantalla.campo(false, "Escribe un mensaje", false))
        assertEquals(Campo.NORMAL, PoliticaPantalla.campo(false, "", false))
    }

    @Test fun modoAbiertoNuncaLeeContrasenas() {
        assertEquals(Campo.CONTRASENA, PoliticaPantalla.campo(true, "", true))
        assertEquals(Campo.NORMAL, PoliticaPantalla.campo(false, "Contraseña", true))
    }

    @Test fun limpiarQuitaClavesEnLosDosModos() {
        val clave = "sk-proj-" + "a1B2c3D4e5F6g7H8i9J0".repeat(2)
        for (abierto in listOf(false, true)) {
            val t = PoliticaPantalla.limpiar("Tu clave: $clave guárdala", abierto)
            assertFalse(t, t.contains("a1B2c3"))
            assertTrue(t, t.contains(PoliticaPantalla.OCULTO_CLAVE))
            assertTrue(t.contains("guárdala"))
            val grok = PoliticaPantalla.limpiar("xai key gsk_" + "Zx9".repeat(12), abierto)
            assertFalse(grok, grok.contains("Zx9Zx9"))
            val google = PoliticaPantalla.limpiar("AIzaSyD" + "x1".repeat(16), abierto)
            assertEquals(PoliticaPantalla.OCULTO_CLAVE, google)
        }
    }

    @Test fun limpiarQuitaDatosPrivadosEnModoSeguro() {
        val seguro = PoliticaPantalla.limpiar("SSN 123-45-6789, tarjeta 4111 1111 1111 1111, código 482913", false)
        assertFalse(seguro, seguro.contains("6789"))
        assertFalse(seguro, seguro.contains("4111"))
        assertFalse(seguro, seguro.contains("482913"))
        val nacimiento = PoliticaPantalla.limpiar("Fecha de nacimiento: 03/14/1988", false)
        assertFalse(nacimiento, nacimiento.contains("1988"))
        assertTrue(nacimiento.startsWith("Fecha de nacimiento"))
        val dob = PoliticaPantalla.limpiar("DOB 1988-03-14", false)
        assertFalse(dob, dob.contains("1988"))
        // Lo normal se queda: horas, precios, fechas que no son de nacimiento, números cortos.
        val normal = "Cita el 12/20/2026 a las 10:30 am, total \$45.99, 3 mensajes"
        assertEquals(normal, PoliticaPantalla.limpiar(normal, false))
    }

    @Test fun modoAbiertoDejaLosDatosPeroNoLasClaves() {
        val t = PoliticaPantalla.limpiar("SSN 123-45-6789 y código 482913", true)
        assertTrue(t.contains("123-45-6789"))
        assertTrue(t.contains("482913"))
    }

    @Test fun textoSensibleSoloEnModoSeguro() {
        assertTrue(PoliticaPantalla.textoSensible("Tu contraseña es Perro2024", false))
        assertTrue(PoliticaPantalla.textoSensible("Your PIN: 1234", false))
        assertFalse(PoliticaPantalla.textoSensible("Olvidé mi contraseña", false))
        assertFalse(PoliticaPantalla.textoSensible("Tu contraseña es Perro2024", true))
    }

    @Test fun escrituraSoloDireccionesYBusquedas() {
        assertTrue(PoliticaPantalla.escrituraPermitida("annualcreditreport.com", Campo.NORMAL, editable = true))
        assertTrue(PoliticaPantalla.escrituraPermitida("cómo disputar un late payment", Campo.NORMAL, true))
        assertFalse(PoliticaPantalla.escrituraPermitida("hola", Campo.PRIVADO, true))
        assertFalse(PoliticaPantalla.escrituraPermitida("hola", Campo.CONTRASENA, true))
        assertFalse(PoliticaPantalla.escrituraPermitida("hola", Campo.NORMAL, editable = false))
        assertFalse(PoliticaPantalla.escrituraPermitida("", Campo.NORMAL, true))
        assertFalse(PoliticaPantalla.escrituraPermitida("línea 1\nlínea 2", Campo.NORMAL, true))
        assertFalse(PoliticaPantalla.escrituraPermitida("x".repeat(2_001), Campo.NORMAL, true))
        assertFalse(PoliticaPantalla.escrituraPermitida("4111 1111 1111 1111", Campo.NORMAL, true))
        assertFalse(PoliticaPantalla.escrituraPermitida("123-45-6789", Campo.NORMAL, true))
        assertFalse(PoliticaPantalla.escrituraPermitida("mi clave es Perro2024", Campo.NORMAL, true))
        assertFalse(PoliticaPantalla.escrituraPermitida("gsk_" + "Zx9".repeat(12), Campo.NORMAL, true))
    }
}
