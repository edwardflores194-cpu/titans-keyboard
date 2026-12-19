package com.titanskeyboard.keyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.2.0 · Código copiado: solo un código de 4 a 8 dígitos, copiado hace 2 minutos o menos y no privado. */
class CodigoCopiadoTest {
    @Test fun aceptaFormatosDeCodigo() {
        assertEquals("1234", CodigoCopiado.formato("1234"))
        assertEquals("123456", CodigoCopiado.formato("123456"))
        assertEquals("12345678", CodigoCopiado.formato("12345678"))
        assertEquals("123456", CodigoCopiado.formato("123 456"))
        assertEquals("123456", CodigoCopiado.formato("123-456"))
        assertEquals("1234", CodigoCopiado.formato("12 34"))
        assertEquals("12345678", CodigoCopiado.formato("1234-5678"))
        assertEquals("123456", CodigoCopiado.formato("G-123456"))
        assertEquals("123456", CodigoCopiado.formato("  123456\n"))
    }

    @Test fun rechazaLoQueNoEsSoloUnCodigo() {
        listOf(
            null, "", "   ", "123", "123456789", "5551234567", "(555) 123-4567", "+1 555 123 4567",
            "555-1234", // teléfono local: mitades distintas
            "12 345", "1 2 3 4", "12-34-56", "123--456", "123 - 456",
            "$1234", "1,234", "12.50", "1234.00", "1.234", "-1234", "#123456",
            "https://a.co/123456", "www.123456.com", "123456 es tu código", "Tu código es 123456",
            "código 123456", "G-123", "g-123456", "GG-123456", "G 123456", "ABC123", "12a456",
            "١٢٣٤٥٦", // dígitos que no son 0-9
        ).forEach { assertNull("debió rechazar «$it»", CodigoCopiado.formato(it)) }
    }

    // Relojes reales: pared ≈ 1.7e12 (System.currentTimeMillis) y arranque ≈ 3e8 (elapsedRealtime, ~3.5 días).
    private val pared = 1_734_600_000_000L
    private val arranque = 300_000_000L

    @Test fun relojDePared() {
        assertEquals("123456", CodigoCopiado.extraer("123456", false, pared, pared, arranque))
        assertEquals("123456", CodigoCopiado.extraer("123456", false, pared - 119_999, pared, arranque))
        assertEquals("123456", CodigoCopiado.extraer("123456", false, pared - 120_000, pared, arranque))
        assertNull(CodigoCopiado.extraer("123456", false, pared - 120_001, pared, arranque))
        assertNull(CodigoCopiado.extraer("123456", false, pared - 3_600_000, pared, arranque))
        assertEquals("123456", CodigoCopiado.extraer("123456", false, pared + 5_000, pared, arranque)) // holgura
        assertNull(CodigoCopiado.extraer("123456", false, pared + 5_001, pared, arranque)) // del futuro
        assertEquals(20_000L, CodigoCopiado.restante(pared - 100_000, pared, arranque))
        assertEquals(120_000L, CodigoCopiado.restante(pared + 3_000, pared, arranque))
    }

    @Test fun relojDeArranque() {
        assertEquals("123456", CodigoCopiado.extraer("123456", false, arranque - 30_000, pared, arranque))
        assertNull(CodigoCopiado.extraer("123456", false, arranque - 120_001, pared, arranque))
        assertNull(CodigoCopiado.extraer("123456", false, arranque + 60_000, pared, arranque))
        assertEquals(90_000L, CodigoCopiado.restante(arranque - 30_000, pared, arranque))
    }

    @Test fun lasBasesNoSeMezclan() {
        // Una hora de pared vieja no vale por parecerse al arranque, ni al revés.
        assertNull(CodigoCopiado.restante(pared - 200_000, pared, arranque))
        assertNull(CodigoCopiado.restante(arranque - 200_000, pared, arranque))
        assertNull(CodigoCopiado.restante(1_000_000_000L, pared, arranque))
    }

    @Test fun sinHoraNoSeMuestra() {
        assertNull(CodigoCopiado.extraer("123456", false, null, pared, arranque))
        assertNull(CodigoCopiado.extraer("123456", false, 0L, pared, arranque))
        assertNull(CodigoCopiado.restante(null, pared, arranque))
    }

    @Test fun privadoNoSeLee() {
        assertNull(CodigoCopiado.extraer("123456", true, pared - 1_000, pared, arranque))
        assertNull(CodigoCopiado.extraer("123456", true, arranque - 1_000, pared, arranque))
    }
}

/** 1.2.0 · ¿Dónde salen las sugerencias del gestor y el chip del código? */
class ReglasAutollenadoTest {
    private val apto = ReglasAutollenado.Estado(encendido = true, privado = false, visible = true, bloqueado = false)
    private val texto = InputType.TYPE_CLASS_TEXT
    private val correo = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
    private val clave = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    private val claveWeb = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
    private val claveVisible = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
    private val numero = InputType.TYPE_CLASS_NUMBER
    private val pin = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
    private val telefono = InputType.TYPE_CLASS_PHONE

    @Test fun gestorEnCorreoUsuarioYContrasena() {
        for (tipo in listOf(texto, correo, clave, claveWeb, numero, pin)) {
            assertTrue(ReglasAutollenado.sugerenciasGestor(apto, tipo))
        }
    }

    @Test fun nadaEnModoPrivadoApagadoOcultoOBloqueado() {
        val casos = listOf(
            apto.copy(privado = true), apto.copy(encendido = false), apto.copy(visible = false), apto.copy(bloqueado = true),
        )
        for (estado in casos) {
            assertFalse(ReglasAutollenado.sugerenciasGestor(estado, clave))
            assertFalse(ReglasAutollenado.chipCodigo(estado, numero, "smsOTPCode"))
            assertFalse(ReglasAutollenado.chipCodigo(estado, texto, ""))
        }
    }

    @Test fun campoSinTipoNoCuenta() {
        assertFalse(ReglasAutollenado.sugerenciasGestor(apto, InputType.TYPE_NULL))
        assertFalse(ReglasAutollenado.chipCodigo(apto, InputType.TYPE_NULL, "code"))
    }

    @Test fun chipNuncaEnContrasenaNiPin() {
        for (tipo in listOf(clave, claveWeb, claveVisible, pin)) {
            assertFalse(ReglasAutollenado.chipCodigo(apto, tipo, "verification code"))
            assertTrue(ReglasAutollenado.esClave(tipo))
        }
        assertFalse(ReglasAutollenado.esClave(texto))
        assertFalse(ReglasAutollenado.esClave(numero))
    }

    @Test fun chipEnCamposDeCodigo() {
        for (pista in listOf("smsOTPCode", "one-time-code", "Código de verificación", "Verification code", "OTP",
            "Enter code", "Ingresa el código", "2FA", "confirmation_code")) {
            assertTrue(pista, ReglasAutollenado.esCampoCodigo(pista))
            assertTrue(pista, ReglasAutollenado.chipCodigo(apto, numero, pista))
            assertTrue(pista, ReglasAutollenado.chipCodigo(apto, texto, pista))
            assertTrue(pista, ReglasAutollenado.chipCodigo(apto, telefono, pista))
        }
    }

    @Test fun chipEnTextoONumeroComunPeroNoEnSensibles() {
        assertTrue(ReglasAutollenado.chipCodigo(apto, texto, ""))
        assertTrue(ReglasAutollenado.chipCodigo(apto, numero, ""))
        assertTrue(ReglasAutollenado.chipCodigo(apto, correo, "Email"))
        assertTrue(ReglasAutollenado.chipCodigo(apto, texto or InputType.TYPE_TEXT_FLAG_MULTI_LINE, "Mensaje"))
        assertFalse(ReglasAutollenado.chipCodigo(apto, numero, "Card number"))
        assertFalse(ReglasAutollenado.chipCodigo(apto, texto, "Social Security"))
        assertFalse(ReglasAutollenado.chipCodigo(apto, numero, "Número de cuenta"))
        // Un teléfono sin pista de código no lleva chip.
        assertFalse(ReglasAutollenado.chipCodigo(apto, telefono, "Phone"))
        assertFalse(ReglasAutollenado.esCampoCodigo(""))
        assertFalse(ReglasAutollenado.esCampoCodigo("Nombre"))
        assertFalse(ReglasAutollenado.esCampoCodigo("Zip"))
    }

    @Test fun incognitoNoBloqueaElGestorNiElChip() {
        // El incógnito solo apaga el aprendizaje; el teclado no aprende nada de esto.
        assertTrue(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0)
        assertTrue(ReglasAutollenado.sugerenciasGestor(apto, texto))
        assertTrue(ReglasAutollenado.chipCodigo(apto, numero, "otp"))
    }
}

/** Revisión 1.2.0 · Lista dura, montos y otros «code» (postal, cupón…) sin chip. */
class ReglasAutollenadoRevisionTest {
    private val apto = ReglasAutollenado.Estado(encendido = true, privado = false, visible = true, bloqueado = false)
    private val texto = InputType.TYPE_CLASS_TEXT
    private val numero = InputType.TYPE_CLASS_NUMBER

    @Test fun tarjetaSsnYCuentaNuncaLlevanChipAunqueDigaCode() {
        for (pista in listOf("Security code", "CVV", "cvc", "Card verification code", "Verify SSN",
            "Verify account number", "Código de seguridad", "Número de tarjeta", "Card number", "Routing number",
            "Tax ID", "Fecha de nacimiento", "Date of birth", "DOB", "Seguro social", "cardCvc", "ccCsc", "PIN")) {
            assertTrue(pista, ReglasAutollenado.pistaSinChip(pista))
            assertFalse(pista, ReglasAutollenado.chipCodigo(apto, numero, pista))
            assertFalse(pista, ReglasAutollenado.chipCodigo(apto, texto, pista))
        }
    }

    @Test fun otrosCodigosNoSonDeVerificacion() {
        for (pista in listOf("ZIP code", "Postal code", "Promo code", "Area code", "Country code", "Coupon",
            "Código postal", "Cupón", "Discount code", "zipCode", "Gift code")) {
            assertFalse(pista, ReglasAutollenado.esCampoCodigo(pista))
            assertFalse(pista, ReglasAutollenado.chipCodigo(apto, numero, pista))
        }
    }

    @Test fun aceptaOtpCode() {
        for (pista in listOf("otp code", "otpcode", "otpCode", "OTP_CODE", "smsOTPCode", "Verification code")) {
            assertTrue(pista, ReglasAutollenado.esCampoCodigo(pista))
            assertTrue(pista, ReglasAutollenado.chipCodigo(apto, numero, pista))
        }
    }

    @Test fun montosSinChip() {
        val decimal = numero or InputType.TYPE_NUMBER_FLAG_DECIMAL
        val signo = numero or InputType.TYPE_NUMBER_FLAG_SIGNED
        assertFalse(ReglasAutollenado.chipCodigo(apto, decimal, ""))
        assertFalse(ReglasAutollenado.chipCodigo(apto, signo, ""))
        for (pista in listOf("Amount", "Monto", "Importe", "Cantidad", "Precio", "Price", "Total", "$", "Pago")) {
            assertTrue(pista, ReglasAutollenado.esCampoMonto(numero, pista))
            assertFalse(pista, ReglasAutollenado.chipCodigo(apto, numero, pista))
            assertFalse(pista, ReglasAutollenado.chipCodigo(apto, texto, pista))
        }
        // Un campo de código de verdad no es monto.
        assertTrue(ReglasAutollenado.chipCodigo(apto, numero, "One-time code"))
        assertFalse(ReglasAutollenado.esCampoMonto(numero, "Código"))
    }
}

/** Revisión 1.2.0 · El portapapeles para el chip se lee en un solo lugar y solo después de chipPermitido(). */
class LecturaCodigoUnaVezTest {
    @Test fun unaSolaLlamadaYDespuesDeLasReglas() {
        val servicio = java.io.File("src/main/java/com/titanskeyboard/keyboard/TitansInputMethodService.kt").readText()
        assertEquals(1, Regex("""PortapapelesCodigo\.leer\(""").findAll(servicio).count())
        val cuerpo = servicio.substringAfter("private fun revisarCodigoCopiado() {").substringBefore("\n    }")
        val reglas = cuerpo.indexOf("if (!chipPermitido()) return")
        assertTrue(reglas >= 0)
        assertTrue(reglas < cuerpo.indexOf("PortapapelesCodigo.leer("))
        // El servicio declara que sabe mostrar sugerencias del gestor.
        val metodo = java.io.File("src/main/res/xml/titans_keyboard.xml").readText()
        assertTrue(metodo.contains("""android:supportsInlineSuggestions="true""""))
    }
}

/** 1.2.0 · Las claves del estilo deben ser las de androidx.autofill 1.1.0 (si no, el gestor no dibuja en la barra). */
class EstiloAutollenadoTest {
    @Test fun clavesDeAndroidx() {
        assertEquals("androidx.autofill.inline.ui.version:key", EstiloAutollenado.CLAVE_VERSIONES)
        assertEquals("androidx.autofill.inline.ui.version:v1", EstiloAutollenado.VERSION_1)
        assertEquals("style_v1", EstiloAutollenado.ESTILO_V1)
        assertEquals("chip_style", EstiloAutollenado.ESTILO_CHIP)
        assertEquals("title_style", EstiloAutollenado.ESTILO_TITULO)
        assertEquals("subtitle_style", EstiloAutollenado.ESTILO_SUBTITULO)
        assertEquals("view_style", EstiloAutollenado.VISTA)
        assertEquals("text_view_style", EstiloAutollenado.TEXTO)
        assertEquals("background_color", EstiloAutollenado.FONDO)
        assertEquals("text_color", EstiloAutollenado.COLOR_TEXTO)
    }
}
