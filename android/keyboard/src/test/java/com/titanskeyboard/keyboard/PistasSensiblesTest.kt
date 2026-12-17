package com.titanskeyboard.keyboard

import android.text.InputType
import org.junit.Assert.*
import org.junit.Test

/** Pruebas de la v0.2.1 (auditoría del 16 de diciembre de 2026): Seguridad. */
class PistasSensiblesTest {
    private val texto = InputType.TYPE_CLASS_TEXT

    // ---------- Seguridad: pistas de campos sensibles ----------

    @Test fun pistasSensiblesEnEspanolEInglesActivanPrivado() {
        val sensibles = listOf(
            "Clave", "Clave de acceso", "Contraseña", "contrasena", "CONTRASEÑA", "Password", "passcode", "PIN", "NIP",
            "Token", "token_sms", "CVC", "CVV", "cvv2", "Número de tarjeta", "numero de tarjeta", "Card number",
            "cardNumber", "credit card", "cc-number", "cc-csc", "SSN", "Seguro Social", "Número de Seguro Social",
            "Social Security Number", "Secreto", "Pregunta secreta", "Respuesta secreta", "secret", "OTP",
            "Código de verificación", "codigo de verificacion", "Código de seguridad", "Código SMS",
            "Número de cuenta", "account_number", "Routing number", "Fecha de nacimiento", "DOB", "date of birth",
            "pinInput", "userPin", "security answer",
            // R-6
            "ITIN", "Número ITIN", "EIN", "ein_number", "Tax ID", "taxId", "Pasaporte", "Número de pasaporte",
            "Passport number", "Licencia de conducir", "Licencia de manejo", "Número de licencia",
            "Driver's license", "Driver’s License", "driverLicense", "Drivers license number",
            "Cuenta bancaria", "Bank account", "IBAN", "Pregunta de seguridad", "Security question",
        )
        for (pista in sensibles) {
            val politica = PoliticaEditor.de(texto, 0, pista)
            assertFalse(pista, politica.permiteDictado)
        }
    }

    @Test fun pistasComunesNoSonSensibles() {
        val normales = listOf(
            "Escribir mensaje", "Mensaje", "Buscar", "Buscar por palabra clave", "Palabras clave", "Keywords",
            "Nombre", "Correo", "Dirección", "Spinner", "Opinión", "Pinterest", "Comentario", "Asunto",
            "Secretaría de Salud", "Tokyo", "Cuenta tu historia", "",
            // R-6: palabras parecidas que no son secretas.
            "Einstein", "Reina", "Pasar a la siguiente", "Licencia del software", "Driver", "Pasaportes del viaje",
            "Taxi", "Tintorería", "Banco más cercano",
        )
        for (pista in normales) {
            assertTrue(pista, PoliticaEditor.de(texto, 0, pista).permiteDictado)
        }
    }
}
