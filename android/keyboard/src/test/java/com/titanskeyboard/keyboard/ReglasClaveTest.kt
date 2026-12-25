package com.titanskeyboard.keyboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lo que parece una clave no sale del teléfono (lo usan IA, el dictado corregido, la guía y «Hablar con la IA»). */
class ReglasClaveTest {
    @Test fun reconoceClavesYNoMolestaConLoNormal() {
        for (clave in listOf("sk-proj-abcdefghijklmnop1234", "AIzaSyA1b2C3d4E5f6G7h8I9j0", "gsk_ABCdef1234567890xyz", "xoxb-1234-abcd-efgh",
            "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.abc", "Q2xhdmUgZGUgcHJ1ZWJhIDEyMzQ1Njc4OTAxMjM0NTY3OA")) {
            assertTrue(clave, ReglasClave.pareceClave(clave))
        }
        for (normal in listOf("Hola, ¿cómo estás? Nos vemos a las 3.", "Te llamo al 555-123-4567 mañana",
            "Mira https://www.ejemplo.com/noticias", "Calle 42 #15-30, apartamento 201")) {
            assertFalse(normal, ReglasClave.pareceClave(normal))
        }
    }
}
