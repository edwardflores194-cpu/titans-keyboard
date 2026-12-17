package com.titanskeyboard.keyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.Assert.*
import org.junit.Test

/** v0.2.8 (diseño «Opción C» con la mayúscula de la «Opción A»): filas, mayúscula, Intro y Ajustes. */
class DisenoV028Test {
    private val texto = InputType.TYPE_CLASS_TEXT
    private val oraciones = texto or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES

    // ---------- Mayúscula: tres estados visibles ----------

    @Test fun mayusculaTieneTresEstadosYSeApagaTrasUnaLetra() {
        val teclas = Teclas()
        assertEquals(EstadoMayuscula.APAGADA, teclas.estadoMayuscula)
        teclas.cambiarMayusculas()
        assertEquals(EstadoMayuscula.UNA_VEZ, teclas.estadoMayuscula)
        assertTrue(teclas.escribioLetra())
        assertEquals(EstadoMayuscula.APAGADA, teclas.estadoMayuscula)
        teclas.bloquearMayusculas()
        assertEquals(EstadoMayuscula.FIJA, teclas.estadoMayuscula)
        assertFalse(teclas.escribioLetra())
        assertEquals(EstadoMayuscula.FIJA, teclas.estadoMayuscula)
        teclas.bloquearMayusculas()
        assertEquals(EstadoMayuscula.APAGADA, teclas.estadoMayuscula)
    }

    @Test fun mayusculaAutomaticaSeVeComoUnaVezYNoTocaLasFijas() {
        val teclas = Teclas()
        assertTrue(teclas.mayusculaAutomatica(true))
        assertEquals(EstadoMayuscula.UNA_VEZ, teclas.estadoMayuscula)
        assertTrue(teclas.mayusculaAutomatica(false))
        assertEquals(EstadoMayuscula.APAGADA, teclas.estadoMayuscula)
        teclas.bloquearMayusculas()
        assertFalse(teclas.mayusculaAutomatica(false))
        assertEquals(EstadoMayuscula.FIJA, teclas.estadoMayuscula)
    }

    // ---------- Mayúscula automática al empezar la frase ----------

    @Test fun signosDeAperturaNoCambianLaMayuscula() {
        for (antes in listOf("¿", "¡", "Hola. ¿", "Ya! ¡", "Fin.\n¿", "¿¡")) {
            assertTrue("«$antes»", MayusculaAutomatica.aplica(oraciones, antes))
        }
        for (antes in listOf("hola ¿", "dijo ¡", "y¿")) {
            assertFalse("«$antes»", MayusculaAutomatica.aplica(oraciones, antes))
        }
    }

    @Test fun respaldoDelCampoSoloCuandoNoSePuedeLeerYNuncaEnSecretos() {
        assertTrue(MayusculaAutomatica.aplica(oraciones, respaldo = true) { null })
        assertFalse(MayusculaAutomatica.aplica(oraciones, respaldo = false) { null })
        // Si se pudo leer, manda el texto, no el respaldo.
        assertFalse(MayusculaAutomatica.aplica(oraciones, respaldo = true) { "hola " })
        val todas = InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        for (variacion in listOf(InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_URI)) {
            assertFalse(MayusculaAutomatica.aplica(texto or variacion or todas, respaldo = true) { null })
        }
        assertFalse(MayusculaAutomatica.aplica(InputType.TYPE_CLASS_NUMBER or todas, respaldo = true) { null })
        assertFalse(MayusculaAutomatica.aplica(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD,
            respaldo = true) { null })
        // Un campo que no pide mayúsculas tampoco las recibe por el respaldo.
        assertFalse(MayusculaAutomatica.aplica(texto, respaldo = true) { null })
    }

    // ---------- Intro ----------

    @Test fun introPalomitaDeFabricaRetornoEnVariasLineasYPalabraEnAcciones() {
        assertEquals(IconoIntro.PALOMITA, IconoIntro.de(DecisionIntro.de(texto, EditorInfo.IME_ACTION_DONE, false)))
        assertEquals(IconoIntro.PALOMITA, IconoIntro.de(DecisionIntro.de(texto, EditorInfo.IME_ACTION_UNSPECIFIED, false)))
        // Enviar nunca se ejecuta (la tecla esconde el teclado): palomita, como hoy sin palabra.
        assertEquals(IconoIntro.PALOMITA, IconoIntro.de(DecisionIntro.de(texto, EditorInfo.IME_ACTION_SEND, false)))
        val variasLineas = texto or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        assertEquals(IconoIntro.RETORNO, IconoIntro.de(DecisionIntro.de(variasLineas, EditorInfo.IME_ACTION_SEND, false)))
        assertEquals(IconoIntro.RETORNO, IconoIntro.de(DecisionIntro.de(texto, EditorInfo.IME_ACTION_DONE, true)))
        for (accion in listOf(EditorInfo.IME_ACTION_SEARCH, EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_NEXT)) {
            assertEquals(IconoIntro.PALABRA, IconoIntro.de(DecisionIntro.de(texto, accion, false)))
        }
    }

    // ---------- Pantalla grande (en Ajustes) ----------

    @Test fun pantallaGrandeMuestraLaFilaDeEdicionSoloFueraDeLaRevision() {
        assertTrue(AjustesBarra.ampliadoVisible(ampliado = false, pantallaGrande = true, enRevision = false))
        assertFalse(AjustesBarra.ampliadoVisible(ampliado = false, pantallaGrande = true, enRevision = true))
        assertTrue(AjustesBarra.ampliadoVisible(ampliado = true, pantallaGrande = false, enRevision = true))
        assertFalse(AjustesBarra.ampliadoVisible(ampliado = false, pantallaGrande = false, enRevision = false))
        assertNotEquals(AjustesBarra.PANTALLA_GRANDE, AjustesBarra.PRIVADO)
    }

    // ---------- Pastilla de estilo corta ----------

    @Test fun pastillaDeEstiloTieneTextoCortoDistintoDelNombreCompleto() {
        val cortas = ModoEscritura.entries.map(EstiloRapido::etiquetaCorta)
        assertEquals(3, cortas.distinct().size)
        ModoEscritura.entries.forEach { assertNotEquals(EstiloRapido.etiqueta(it), EstiloRapido.etiquetaCorta(it)) }
    }

    // ---------- Revisión ampliada sola (pantalla baja): las teclas siempre pueden volver ----------

    @Test fun revisionAmpliadaSinTeclasMuestraElBotonTecladoQueLasDevuelve() {
        // Escuchar o Responder en pantalla baja amplían la Revisión: las teclas se esconden...
        assertFalse(ModoVoz.teclasVisibles(vozActiva = false, enRevision = true, ampliado = true))
        // ...y entonces sale «Teclado», que sí las devuelve aunque no haya dictado sin teclas.
        assertTrue(ModoVoz.botonTecladoEnRevision(vozActiva = false, enRevision = true, ampliado = true))
        assertTrue(ModoVoz.puedeDevolverTeclas(sinTeclas = false, enRevision = true, ampliado = true))
        // Lo de antes sigue: dictado sin teclas en la Revisión.
        assertTrue(ModoVoz.botonTecladoEnRevision(vozActiva = true, enRevision = true, ampliado = false))
        assertTrue(ModoVoz.puedeDevolverTeclas(sinTeclas = true, enRevision = false, ampliado = false))
        // Con las teclas a la vista no hace falta el botón.
        assertFalse(ModoVoz.botonTecladoEnRevision(vozActiva = false, enRevision = true, ampliado = false))
        assertFalse(ModoVoz.botonTecladoEnRevision(vozActiva = false, enRevision = false, ampliado = true))
        assertFalse(ModoVoz.puedeDevolverTeclas(sinTeclas = false, enRevision = false, ampliado = true))
        // Regla general: si la Revisión esconde las teclas, el botón está.
        for (voz in listOf(false, true)) for (amp in listOf(false, true)) {
            if (!ModoVoz.teclasVisibles(voz, enRevision = true, ampliado = amp)) {
                assertTrue(ModoVoz.botonTecladoEnRevision(voz, enRevision = true, ampliado = amp))
            }
        }
    }
}
