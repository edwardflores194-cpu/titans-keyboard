package com.titanskeyboard.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RedaccionLocalTest {
    @Test fun naturalPreservaEspaciosSaltosYRepeticiones() {
        val original = "  Hola, hola  😊\nLa frase es «teh the».\n"
        assertEquals(original, RedaccionLocal.aplicar(original, ModoEscritura.NATURAL, Idioma.ES))
    }

    @Test fun inteligenteRespetaNombresCodigosImportesYNegaciones() {
        val entrada = "no no cobres el el importe de €1.234,50 a Mika Ríos porfavor"
        val salida = RedaccionLocal.aplicar(entrada, ModoEscritura.INTELIGENTE, Idioma.ES)
        assertEquals("No no cobres el importe de €1.234,50 a Mika Ríos por favor.", salida)
        assertEquals("ABC-004", RedaccionLocal.aplicar("ABC-004", ModoEscritura.NATURAL, Idioma.EN))
    }

    @Test fun inteligenteCorrigeSinReformularElContenidoDeUnaCita() {
        val original = "recieved the the mesage from iCraft «teh adress»"
        assertEquals(
            "Received the message from iCraft «teh adress»",
            RedaccionLocal.procesar(original, AccionTexto.CORREGIR, Idioma.EN),
        )
    }

    @Test fun conservaEnlacesYCorreosInclusoSiHayErratasAparentes() {
        val contenido = "https://dir.invalid/teh ejemplo@adress.invalid"
        assertEquals(contenido, RedaccionLocal.aplicar(contenido, ModoEscritura.PROFESIONAL, Idioma.EN))
    }

    @Test fun profesionalEstructuraSaludoPeticionYCierre() {
        val original = "hola, porfa revisa el documento de Sol. gracias"
        assertEquals(
            "Hola,\n\nPor favor, revisa el documento de Sol.\n\nGracias.",
            RedaccionLocal.procesar(original, AccionTexto.REESCRIBIR, Idioma.ES),
        )
    }

    @Test fun puntuarConservaPalabrasYAgregaInterrogacionDoble() {
        assertEquals("¿A qué hora es la cita?", RedaccionLocal.puntuar("a qué hora es la cita", Idioma.ES))
        assertEquals("Can you check it?", RedaccionLocal.puntuar("can you check it", Idioma.EN))
        assertEquals("iPhone 14.", RedaccionLocal.puntuar("iPhone 14", Idioma.EN))
    }

    @Test fun resumenExtraeLasFrasesConRestriccionesEnElOrdenOriginal() {
        val texto = "Hola. Cambió la reunión. Te escribo de nuevo. No vengas a las 9. ¿Puedes llegar a las 11? Gracias."
        assertEquals(
            "Cambió la reunión. No vengas a las 9. ¿Puedes llegar a las 11?",
            RedaccionLocal.procesar(texto, AccionTexto.RESUMIR, Idioma.ES),
        )
    }

    @Test fun borradorNoConfirmaLaCitaPorElUsuario() {
        val pregunta = "¿Aceptas la cita del lunes?"
        val resultado = RedaccionLocal.procesar(pregunta, AccionTexto.RESPONDER, Idioma.ES)
        assertTrue(resultado.contains("horarios"))
        assertFalse(resultado.contains("acepto", ignoreCase = true))
    }

    @Test fun explicacionDistingueSiglasYCifras() {
        val resultado = RedaccionLocal.procesar("ETA 17:35. ¿Quién pasa?", AccionTexto.EXPLICAR, Idioma.ES)
        assertTrue(resultado.contains("Hora estimada de llegada"))
        assertTrue(resultado.contains("17:35"))
        assertTrue(resultado.contains("¿Quién pasa?"))
    }

    @Test fun traduceLaReferenciaVisualConHoraYDireccionEnAmbosSentidos() {
        val ingles = "The project meeting is on Thursday at 10:00 at the main office."
        val espanol = "La reunión del proyecto es el jueves a las 10:00 en la oficina principal."
        assertEquals(espanol, FrasesBilingues.traducir(ingles, Idioma.EN).texto)
        assertEquals(ingles, FrasesBilingues.traducir(espanol, Idioma.ES).texto)
    }

    @Test fun respetaLosSignosDePreguntaSegunElDestino() {
        assertEquals("How are you?", FrasesBilingues.traducir("¿Cómo estás?", Idioma.ES).texto)
        assertEquals("¿Cómo estás?", FrasesBilingues.traducir("How are you?", Idioma.EN).texto)
    }

    @Test fun noSeInventaUnaTraduccionAlFaltarVocabulario() {
        val resultado = FrasesBilingues.traducir("Hola, Mariela!", Idioma.ES)
        assertEquals("Hello, Mariela!", resultado.texto)
        assertTrue(resultado.aviso.contains("parcial"))
        assertNull(FrasesBilingues.traducir("orografía", Idioma.ES).texto)
    }

    @Test fun descartaTraduccionesQueCambianCifrasEnlacesODirecciones() {
        assertTrue(TraductorLocal.conservaDatos("Precio 5,50", "Price 5,50"))
        assertFalse(TraductorLocal.conservaDatos("Precio 5,50", "Price 55"))
        assertFalse(TraductorLocal.conservaDatos("hola@correo.invalid", "hello@correo.invalid"))
        assertFalse(TraductorLocal.conservaDatos("https://enlace.invalid", "https://link.invalid"))
    }
}
