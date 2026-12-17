package com.titanskeyboard.keyboard

import android.text.InputType
import org.junit.Assert.*
import org.junit.Test

class IntegralTest {
    @Test fun revisionRespetaCursorUnicodeYDeshacer() {
        val doc = TextoEnRevision("ñ😀.")
        doc.situar(2)
        assertEquals(1, doc.cursor)
        doc.mover(true)
        assertEquals(3, doc.cursor)
        doc.borrar()
        doc.escribir("ú")
        assertEquals("ñú.", doc.texto)
        doc.sustituir("Texto editado")
        doc.deshacer()
        assertEquals("ñú.", doc.texto)
        doc.deshacer()
        assertEquals("Texto editado", doc.texto)
        doc.situar(-9)
        doc.borrar()
        assertEquals(0, doc.cursor)
    }

    @Test fun dosSeleccionesIgualesEnLugaresDistintosNoSonElMismoDestino() {
        assertNotEquals(DestinoRevision("sí", 0..2), DestinoRevision("sí", 3..5))
        assertNotEquals(DestinoRevision("", 1..1), DestinoRevision("", 2..2))
        assertEquals(DestinoRevision("sí", 2..4), DestinoRevision("sí", 2..4))
    }

    @Test fun sugiereSoloAlFinalDeUnaPalabraAislada() {
        val actual = PalabraActual.obtener("¿Cuán", ' ', 12)!!
        assertEquals("Cuán", actual.texto)
        assertEquals(8, actual.inicio)
        for (antes in listOf("1a", "a@dom", "/api", "a_en", "abc1", "correo.com", "a".repeat(41))) {
            assertNull(PalabraActual.obtener(antes, null, antes.length))
        }
        for (despues in "a1@_/-") assertNull(PalabraActual.obtener("abc", despues, 3))
        assertNull(PalabraActual.obtener("cortada", null, 17))
    }

    @Test fun lecturaSeparaFrasesYNoRompeElParSuplente() {
        val inicio = "a".repeat(799)
        val partes = frasesLectura(inicio + "😀.\nDos palabras. Tres.")
        assertEquals(listOf(inicio, "😀.", "Dos palabras.", "Tres."), partes)
        assertTrue(frasesLectura("  \n  ").isEmpty())
    }

    @Test fun bloqueoMayusculasPermaneceHastaLiberarlo() {
        val t = Teclas()
        t.bloquearMayusculas()
        assertFalse(t.escribioLetra())
        assertEquals("Ñ", t.rotulo("ñ"))
        t.cambiarMayusculas()
        assertEquals("ñ", t.rotulo("ñ"))
        assertTrue(t.variantes("-").contains("—"))
    }

    @Test fun privacidadParaIdentificadoresDeCamposDeCodigo() {
        for (pista in listOf("otp_code", "smsOtpCode", "pinInput", "security_code", "verificationCode", "cvv2",
            "Código de verificación", "password", "authCode")) {
            assertFalse(pista, PoliticaEditor.de(InputType.TYPE_CLASS_TEXT, 0, pista).permiteDictado)
        }
        assertTrue(PoliticaEditor.de(InputType.TYPE_CLASS_TEXT, 0, "Escribir mensaje").permiteDictado)
    }

    @Test fun recuperaSoloConfirmacionesCuandoSePierdeAudio() {
        val sesion = SesionDictado()
        val captura = sesion.iniciar(true)!!
        sesion.graba(captura, 1L)
        sesion.confirmar(captura, SegmentoDictado(0, "Una frase")) { error("No insertar") }
        sesion.parcial(captura, "todavía")
        assertEquals(SesionDictado.Fin.RECUPERADO, sesion.terminado(captura, false, recuperar = true))
        assertEquals("Una frase", sesion.texto)
        assertEquals(SesionDictado.Estado.BORRADOR, sesion.estado)
        sesion.invalidar()
        assertTrue(sesion.texto.isEmpty())
    }

    @Test fun cancelarImpideCualquierRecuperacion() {
        val sesion = SesionDictado()
        val captura = sesion.iniciar(true)!!
        sesion.graba(captura, 1L)
        sesion.confirmar(captura, SegmentoDictado(0, "prueba")) { error("No insertar") }
        sesion.invalidar()
        assertNull(sesion.terminado(captura, false, recuperar = true))
        assertTrue(sesion.texto.isEmpty())
    }

    @Test fun elPredeterminadoConsideraElTamanoDePagina() {
        assertEquals(MotorLocal.VOSK, MotorLocal.predeterminado(4096))
        assertEquals(MotorLocal.WHISPER, MotorLocal.predeterminado(16384))
    }
}
