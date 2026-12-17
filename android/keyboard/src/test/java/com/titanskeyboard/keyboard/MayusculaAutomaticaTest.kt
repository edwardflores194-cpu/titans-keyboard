package com.titanskeyboard.keyboard

import android.text.InputType
import org.junit.Assert.*
import org.junit.Test

/** Pruebas de la v0.2.1 (auditoría del 16 de diciembre de 2026): M-6. */
class MayusculaAutomaticaTest {
    private val texto = InputType.TYPE_CLASS_TEXT

    // ---------- M-6: mayúscula automática ----------

    @Test fun mayusculaAlEmpezarOracionEnCamposQueLaPiden() {
        val oraciones = texto or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        for (antes in listOf("", "Hola. ", "¿Vienes? ", "¡Qué bien! ", "Fin.\n", "Línea\n", "Listo…  ", "Dijo «ya.» ", "Fin.)  ", "   ")) {
            assertTrue("«$antes»", MayusculaAutomatica.aplica(oraciones, antes))
        }
        for (antes in listOf("Hola", "Hola ", "Hola, ", "3.5", "Sr.", "a.b", "Hola.")) {
            assertFalse("«$antes»", MayusculaAutomatica.aplica(oraciones, antes))
        }
        assertFalse(MayusculaAutomatica.aplica(oraciones, null as CharSequence?))
        // Mensajes cortos y largos lo piden aunque la app no ponga la bandera.
        assertTrue(MayusculaAutomatica.aplica(texto or InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE, ""))
        assertTrue(MayusculaAutomatica.aplica(texto or InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE, "ok. "))
        // Sin bandera y sin ser mensaje: se respeta el campo.
        assertFalse(MayusculaAutomatica.aplica(texto, ""))
    }

    @Test fun mayusculaNuncaEnContrasenasCorreosNiDirecciones() {
        val todas = InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_CAP_WORDS or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
        for (variacion in listOf(InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_URI)) {
            var leido = false
            assertFalse(MayusculaAutomatica.aplica(texto or variacion or todas) { leido = true; "" })
            assertFalse("No debe leer el campo", leido)
        }
        assertFalse(MayusculaAutomatica.aplica(InputType.TYPE_CLASS_NUMBER or todas, ""))
        assertFalse(MayusculaAutomatica.aplica(InputType.TYPE_CLASS_PHONE, ""))
    }

    @Test fun mayusculaPorPalabraYTodoEnMayusculas() {
        val palabras = texto or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        assertTrue(MayusculaAutomatica.aplica(palabras, "Juan "))
        assertFalse(MayusculaAutomatica.aplica(palabras, "Juan"))
        assertTrue(MayusculaAutomatica.aplica(texto or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS, "ABC"))
    }

    @Test fun mayusculaAutomaticaSeQuitaSolaPeroRespetaLaManual() {
        val teclas = Teclas()
        assertTrue(teclas.mayusculaAutomatica(true))
        assertEquals("A", teclas.rotulo("a"))
        assertTrue(teclas.mayusculaAutomatica(false))
        assertEquals("a", teclas.rotulo("a"))
        // Automática y luego una letra: se gasta.
        teclas.mayusculaAutomatica(true)
        assertTrue(teclas.escribioLetra())
        assertFalse(teclas.mayusculaAutomatica(false))
        // Manual: la automática no la quita.
        teclas.cambiarMayusculas()
        assertFalse(teclas.mayusculaAutomatica(false))
        assertEquals("A", teclas.rotulo("a"))
        // Bloqueo: nunca se toca.
        teclas.bloquearMayusculas()
        assertFalse(teclas.mayusculaAutomatica(false))
        assertFalse(teclas.mayusculaAutomatica(true))
        assertEquals("A", teclas.rotulo("a"))
    }
}
