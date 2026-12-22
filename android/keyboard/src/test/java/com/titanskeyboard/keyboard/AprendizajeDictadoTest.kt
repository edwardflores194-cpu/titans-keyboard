package com.titanskeyboard.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.4.0 · Aprender correcciones del dictado desde la Revisión. */
class AprendizajeDictadoTest {
    /** Todo encendido, como queda tras aceptar el «¿Seguro?». */
    private val encendido = DiccionarioEscritura(aprender = true, corregir = true, aprenderCorrecciones = true)

    @Test fun yuTubSeVuelveYouTube() {
        val pares = AprendizajeDictado.pares("mañana llamo a yu tub por la cuenta", "Mañana llamo a YouTube por la cuenta.")
        assertEquals(listOf(ParCorreccion("yu tub", "YouTube")), pares)
    }

    @Test fun cheQuinSeVuelveCheckIn() {
        val pares = AprendizajeDictado.pares("tengo un che quin en mi agenda", "Tengo un check-in en mi agenda.")
        assertEquals(listOf(ParCorreccion("che quin", "check-in")), pares)
    }

    @Test fun soloPuntuacionMayusculasOAcentosNoSeAprende() {
        assertTrue(AprendizajeDictado.pares("hola como estas", "Hola, ¿cómo estás?").isEmpty())
        assertTrue(AprendizajeDictado.pares("youtube me contesto", "YouTube me contestó.").isEmpty())
    }

    @Test fun fraseMuyCambiadaNoSeAprende() {
        assertTrue(AprendizajeDictado.pares(
            "mañana tengo cita con el banco a las diez de la mañana",
            "Te escribo luego porque ahora estoy manejando hacia la casa",
        ).isEmpty())
    }

    @Test fun clavesNumerosYCorreosNoSeAprenden() {
        // Cifras: el lado con números no sirve.
        assertTrue(AprendizajeDictado.pares("el código es dos tres", "El código es 23").isEmpty())
        // Algo con pinta de dato privado en el texto: nada.
        assertTrue(AprendizajeDictado.pares("mi tarjeta cuatro ocho dos nueve uno tres", "Mi tarjeta 482913").isEmpty())
        // Correo: el token con @ no sirve.
        assertTrue(AprendizajeDictado.pares("escribe a juan arroba gmail", "Escribe a juan@gmail.com").isEmpty())
        // Una clave pegada como corrección.
        assertTrue(AprendizajeDictado.pares("la clave es perro", "La clave es sk-abcDEF123456789xyz").isEmpty())
    }

    @Test fun cambiosDeMasDeTresPalabrasNoSeAprenden() {
        val pares = AprendizajeDictado.pares(
            "uno dos tres cuatro cinco seis siete ocho nueve diez once doce trece catorce quince dieciseis la casa de pepe grande y bonita",
            "uno dos tres cuatro cinco seis siete ocho nueve diez once doce trece catorce quince dieciseis el apartamento nuevo del vecino y bonita",
        )
        assertTrue(pares.isEmpty())
    }

    @Test fun origenDePalabrasDeEnlaceNoSeAprende() {
        // «de» → «del» cambiaría casi todos los dictados.
        assertTrue(AprendizajeDictado.pares("voy a la casa de pedro", "Voy a la casa del Pedro").none { it.origen == "de" })
    }

    @Test fun aprendeSoloALaSegundaVez() {
        val una = encendido.aprenderDeRevision("llamo a yu tub", "llamo a yu tub", "Llamo a YouTube.", "es")
        assertTrue(una.aprendidas.isEmpty())
        assertEquals(1, una.candidatas.size)
        assertEquals("yu tub", una.candidatas.single().origen)
        val dos = una.aprenderDeRevision("escribí a yu tub ayer", "escribí a yu tub ayer", "Escribí a YouTube ayer.", "es")
        assertEquals(1, dos.aprendidas.size)
        val regla = dos.aprendidas.single()
        assertEquals(ClaseEntrada.CORRECCION, regla.clase)
        assertEquals("es", regla.idioma)
        assertEquals("yu tub", regla.origen)
        assertEquals("YouTube", regla.texto)
        assertTrue(dos.candidatas.isEmpty())
        // Y ya corrige el dictado siguiente.
        assertEquals("hablé con YouTube hoy", dos.corregirDictado("hablé con yu tub hoy", "es"))
    }

    @Test fun laMismaCorreccionDosVecesEnUnMensajeCuentaUna() {
        val una = encendido.aprenderDeRevision(
            "hoy hablé con yu tub y mañana otra vez con yu tub para la carta", "",
            "Hoy hablé con YouTube y mañana otra vez con YouTube para la carta.", "es",
        )
        assertTrue(una.aprendidas.isEmpty())
        assertEquals(1, una.candidatas.single().veces)
    }

    @Test fun palabrasEnInglesDentroDelEspanolUsanElIdiomaDelDictado() {
        var d = encendido
        repeat(2) { d = d.aprenderDeRevision("me pusieron un lait mode", "", "Me pusieron un light mode.", "es") }
        assertEquals("es", d.aprendidas.single().idioma)
        assertEquals("un light mode", d.corregirDictado("un lait mode", "es"))
        // En inglés no se aplica (la regla es del dictado en español).
        assertEquals("a lait mode", d.corregirDictado("a lait mode", "en"))
    }

    @Test fun sinLosInterruptoresNoAprendeNada() {
        val texto = Triple("llamo a yu tub", "", "Llamo a YouTube.")
        for (apagado in listOf(
            encendido.copy(aprenderCorrecciones = false),
            encendido.copy(aprender = false),
            encendido.copy(personalizar = false),
            encendido.copy(sugerir = false),
        )) {
            assertSame(apagado, apagado.aprenderDeRevision(texto.first, texto.second, texto.third, "es"))
        }
        // De fábrica viene apagado.
        assertFalse(DiccionarioEscritura().aprenderCorrecciones)
    }

    @Test fun olvidarYOlvidarTodo() {
        var d = encendido
        repeat(2) { d = d.aprenderDeRevision("llamo a yu tub", "", "Llamo a YouTube.", "es") }
        repeat(2) { d = d.aprenderDeRevision("tengo un che quin", "", "Tengo un check-in", "es") }
        d = d.aprenderDeRevision("hablé con espotifai", "", "Hablé con Spotify", "es")
        assertEquals(2, d.aprendidas.size)
        assertEquals(1, d.candidatas.size)
        val manual = EntradaEscritura(ClaseEntrada.CORRECCION, "es", "Telegram", "telegran")
        d = d.guardar(null, manual)
        val sinUna = d.olvidar(d.aprendidas.first { it.origen == "yu tub" })
        assertEquals(1, sinUna.aprendidas.size)
        assertEquals("hablé con yu tub", sinUna.corregirDictado("hablé con yu tub", "es"))
        val vacia = d.olvidarTodo()
        assertTrue(vacia.aprendidas.isEmpty())
        assertTrue(vacia.candidatas.isEmpty())
        assertTrue(manual in vacia.entradas) // lo escrito a mano se queda
    }

    @Test fun topeDeCandidatasSacaLasMasViejas() {
        val letras = "abcdefghijklmnopqrstuvwxyz"
        var d = encendido
        // 205 correcciones distintas, cada una vista una vez.
        for (i in 0 until 205) {
            val origen = "zq" + letras[i % 26] + letras[(i / 26) % 26] + "x"
            d = AprendizajeDictado.registrar(d, listOf(ParCorreccion(origen, "Palabra")), "es")
        }
        assertEquals(AprendizajeDictado.TOPE_CANDIDATAS, d.candidatas.size)
        // Las 5 primeras salieron.
        assertFalse(d.candidatas.any { it.origen == "zqaax" })
        assertTrue(d.candidatas.any { it.origen == "zq" + letras[204 % 26] + letras[(204 / 26) % 26] + "x" })
    }

    @Test fun noPisaUnaReglaDeLaPersona() {
        var d = encendido.guardar(null, EntradaEscritura(ClaseEntrada.CORRECCION, "es", "Yu Tub", "yu tub"))
        repeat(2) { d = d.aprenderDeRevision("llamo a yu tub", "", "Llamo a YouTube.", "es") }
        assertTrue(d.aprendidas.isEmpty())
        assertTrue(d.candidatas.isEmpty())
    }

    @Test fun respetaElTopeDeLaMemoria() {
        val llena = encendido.copy(entradas = List(DiccionarioEscritura.LIMITE) { i ->
            EntradaEscritura(ClaseEntrada.PROFESIONAL, "es", "Termino" + "abcdefghijklmnopqrstuvwxyz"[i % 26] + "abcdefghijklmnopqrstuvwxyz"[(i / 26) % 26])
        })
        var d = llena
        repeat(2) { d = d.aprenderDeRevision("llamo a yu tub", "", "Llamo a YouTube.", "es") }
        assertEquals(DiccionarioEscritura.LIMITE, d.entradas.size)
        assertTrue(d.aprendidas.isEmpty())
    }

    @Test fun cuentaLosUsosDeLoAprendido() {
        var d = encendido
        repeat(2) { d = d.aprenderDeRevision("llamo a yu tub", "", "Llamo a YouTube.", "es") }
        assertEquals(0, d.aprendidas.single().usos)
        // El motor oyó «yu tub», la regla lo arregló y se insertó «YouTube».
        d = d.aprenderDeRevision("escribo a YouTube", "escribo a yu tub", "Escribo a YouTube.", "es")
        assertEquals(1, d.aprendidas.single().usos)
    }

    @Test fun tramosDeLaAlineacion() {
        val t = AprendizajeDictado.tramos(listOf("a", "b", "c", "d"), listOf("a", "x", "y", "d"))
        assertEquals(listOf((1..2) to (1..2)), t)
        // Solo puestas o quitadas: nada.
        assertTrue(AprendizajeDictado.tramos(listOf("a", "b"), listOf("a", "b", "c")).isEmpty())
    }
}
