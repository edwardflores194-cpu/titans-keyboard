package com.titanskeyboard.app

import com.titanskeyboard.app.nube.TextoRoto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 1.4.0 · Letras rotas («usÃ³» → «usó»): se reparan solo si el resultado es UTF-8 válido; lo bueno no se toca. */
class TextoRotoTest {
    @Test fun reparaLasLetrasVistasEnElTelefono() {
        assertEquals("usó", TextoRoto.reparar("usÃ³"))
        assertEquals("esté", TextoRoto.reparar("estÃ©"))
        assertEquals("mañana", TextoRoto.reparar("maÃ±ana"))
        assertEquals("¿Qué?", TextoRoto.reparar("Â¿QuÃ©?"))
        assertEquals("¡Ánimo, niño!", TextoRoto.reparar("Â¡Ã\u0081nimo, niÃ±o!"))
        assertEquals("pingüino", TextoRoto.reparar("pingÃ¼ino"))
    }

    @Test fun reparaComillasGuionesYEurosDeWindows1252() {
        assertEquals("It’s", TextoRoto.reparar("Itâ€™s"))
        assertEquals("“hola”", TextoRoto.reparar("â€œholaâ€\u009D"))
        assertEquals("uno – dos", TextoRoto.reparar("uno â€“ dos"))
        assertEquals("€5", TextoRoto.reparar("â‚¬5"))
        assertEquals("😀", TextoRoto.reparar("ðŸ˜€"))
    }

    @Test fun reparaTextoQueSeRompioDosVeces() {
        assertEquals("é", TextoRoto.reparar("ÃƒÂ©"))
    }

    @Test fun textoMixtoSoloReparaLoRoto() {
        val roto = "Mañana usÃ³ el día y será bonito, que estÃ© la casa limpia."
        assertEquals("Mañana usó el día y será bonito, que esté la casa limpia.", TextoRoto.reparar(roto))
    }

    @Test fun textoLimpioNoSeToca() {
        val limpios = listOf(
            "Mañana van a arreglar la casa porque será un día bonito.",
            "Ñandú, pingüino, acción, ¿qué tal? ¡Hola!",
            "It’s “fine” — really – ok… don't worry",
            "😀 👍🏽 ❤️ 🇵🇷",
            "The quick brown fox jumps over the lazy dog.",
            "Nº 5, 2ª vez, 30 °C, ½ taza, © 2026, «comillas»",
            "São Tomé, Ærø, Øresund, Łódź, Çağrı",
            "",
        )
        for (t in limpios) {
            assertEquals(t, TextoRoto.reparar(t))
            assertEquals(0, TextoRoto.marcas(t))
            assertEquals(t, TextoRoto.revisar(t, t))
        }
    }

    @Test fun unaÃLegitimaSueltaNoSeToca() {
        for (t in listOf("Ã", "SÃO PAULO", "La letra Ã existe en portugués", "Ãngel", "Â es una letra")) {
            assertEquals(t, TextoRoto.reparar(t))
            // Si la persona la escribió, la respuesta que la conserva no se descarta.
            assertEquals(t, TextoRoto.revisar(t, t))
        }
    }

    @Test fun mayusculasConAcentoPegadasASignosNoSeTocan() {
        // Forman UTF-8 válido por casualidad, pero darían letras de otros alfabetos.
        val buenos = listOf(
            "«NO SÉ»", "«PERÚ»", "“SÍ”", "«Sí…»", "CAFÉ™", "«Ñ…»", "ÁÉÍÓÚÑ»", "AÑO°", "Nº 2ª ½ ©",
            "¿QUÉ?» «DÓNDE…»", "ß«", "Ó’", "Í“hola”",
        )
        for (t in buenos) {
            assertEquals(t, TextoRoto.reparar(t))
            assertEquals(t, TextoRoto.revisar(t, t))
        }
    }

    @Test fun laSegundaVueltaNoReparaFueraDeRango() {
        // «Ã‰» es «É» roto; la segunda vuelta no debe juntar «É» con «»» y sacar «ɻ».
        assertEquals("«ESTÉ»", TextoRoto.reparar("«ESTÃ‰»"))
    }

    @Test fun unaÃQueSeColoSinSuSignoSeDescarta() {
        assertNull(TextoRoto.revisar("Ãnimo", "hola"))
        assertNull(TextoRoto.revisar("Â hola", "hola"))
        assertEquals("SÃO PAULO ok", TextoRoto.revisar("SÃO PAULO ok", "SÃO PAULO"))
    }

    @Test fun tablaDeGpt2ComoLaDeQwen() {
        // bytes_to_unicode de GPT-2: 0xAD → U+0143, 0x8D → U+012F, 0x81 → U+0123, 0x80 → U+0122, 0xA0 → U+0142.
        assertEquals('\u0143', TextoRoto.gpt2De(0xAD))
        assertEquals('\u012F', TextoRoto.gpt2De(0x8D))
        assertEquals('\u0123', TextoRoto.gpt2De(0x81))
        assertEquals('\u0122', TextoRoto.gpt2De(0x80))
        assertEquals('\u0142', TextoRoto.gpt2De(0xA0))
        assertNull(TextoRoto.gpt2De(0xA9)) // imprimible: se queda como «©»
        // «í» = C3 AD se escribe «ÃŃ».
        assertEquals("\u00C3\u0143", "\u00C3" + TextoRoto.gpt2De(0xAD))
    }

    @Test fun reparaLasLetrasRotasDelTokenizadorGpt2() {
        assertEquals("día", TextoRoto.reparar("dÃŃa"))
        assertEquals("Ángel", TextoRoto.reparar("Ãģngel"))
        assertEquals("Índice", TextoRoto.reparar("Ãįndice"))
        assertEquals("aquí", TextoRoto.reparar("aquÃŃ"))
        assertEquals("aquí", TextoRoto.revisar("aquÃŃ", "aqui"))
    }

    @Test fun letrasDeOtrosIdiomasDelRangoDeGpt2NoSeTocan() {
        for (t in listOf("Łódź", "Ąę ćń ł", "Ģirts", "Ŀ", "İstanbul")) {
            assertEquals(t, TextoRoto.reparar(t))
        }
    }

    @Test fun loIrreparableSeDescarta() {
        // Carácter de reemplazo, comilla a la que le falta un byte y un control escondido: no se insertan.
        assertNull(TextoRoto.revisar("est\uFFFD bien", "esta bien"))
        assertNull(TextoRoto.revisar("dijo â€ hola", "dijo hola"))
        assertNull(TextoRoto.revisar("raro Â\u0085 aquí", "raro aqui"))
    }

    @Test fun reparableSeDevuelveReparado() {
        assertEquals("Queremos que mañana la casa esté limpia.", TextoRoto.revisar("Queremos que maÃ±ana la casa estÃ© limpia.", "queremos que manana la casa este limpia"))
    }

    @Test fun siLaPersonaYaTraiaLetrasRotasNoSeCuentaContraLaIA() {
        // Si el original ya tenía el carácter de reemplazo, la IA puede dejarlo sin que se descarte.
        assertEquals("hola \uFFFD amigo", TextoRoto.revisar("hola \uFFFD amigo", "hola \uFFFD amigo"))
    }
}
