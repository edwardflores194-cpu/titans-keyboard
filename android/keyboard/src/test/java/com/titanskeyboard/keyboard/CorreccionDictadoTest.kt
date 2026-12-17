package com.titanskeyboard.keyboard

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.2.10 · «Corregir el dictado con IA»: cuándo sale, cuándo se acepta y cómo se corta, sin teléfono ni red. */
class CorreccionDictadoTest {
    private class AyudaFalsa(var encendida: Boolean = true, var interruptor: Boolean = true) : AyudaNube {
        val pedidos = mutableListOf<PedidoNube>()
        var cancelados = 0
        override fun encendida() = encendida
        override fun corregirDictado() = interruptor
        override fun pedir(pedido: PedidoNube, alTerminar: (RespuestaNube) -> Unit): CancelarNube {
            pedidos += pedido
            return CancelarNube { cancelados++ }
        }
    }

    private val dictado = "Quiero el teclado con Paltillo y dime si tenemos que crear un reponuevo para crear la vela una vección pública"

    @Test fun soloSaleConTodoEncendidoYPermitido() {
        val texto = "hola cómo estás"
        assertEquals(CorreccionDictado.Decision.ENVIAR, CorreccionDictado.decidir(texto, true, AyudaFalsa()))
        assertTrue(CorreccionDictado.puedeSalir(texto, true, AyudaFalsa()))
        // Campo de contraseña o sensible, modo privado, teléfono bloqueado o Revisión cerrada.
        assertEquals(CorreccionDictado.Decision.NO, CorreccionDictado.decidir(texto, false, AyudaFalsa()))
        // Otra app que aloje el teclado (sin ayuda de Internet).
        assertEquals(CorreccionDictado.Decision.NO, CorreccionDictado.decidir(texto, true, null))
        // «Usar Internet» apagado o sin ninguna clave ni ChatGPT (encendida() es falso).
        assertEquals(CorreccionDictado.Decision.NO, CorreccionDictado.decidir(texto, true, AyudaFalsa(encendida = false)))
        // El interruptor «Corregir el dictado con IA» apagado.
        assertEquals(CorreccionDictado.Decision.NO, CorreccionDictado.decidir(texto, true, AyudaFalsa(interruptor = false)))
        // Nada que corregir.
        assertEquals(CorreccionDictado.Decision.NO, CorreccionDictado.decidir("   ", true, AyudaFalsa()))
    }

    @Test fun respetaElLimiteDeCaracteresDeLaNube() {
        val largo = "palabra ".repeat(ReglasNube.MAXIMO / 8 + 1)
        assertTrue(largo.length > ReglasNube.MAXIMO)
        assertEquals(CorreccionDictado.Decision.LARGO, CorreccionDictado.decidir(largo, true, AyudaFalsa()))
        val justo = "hola ".repeat(ReglasNube.MAXIMO / 5)
        assertEquals(CorreccionDictado.Decision.ENVIAR, CorreccionDictado.decidir(justo, true, AyudaFalsa()))
    }

    @Test fun losDatosPrivadosNoSalen() {
        val ayuda = AyudaFalsa()
        for (texto in listOf(
            "mi tarjeta es 4111 1111 1111 1111",
            "el seguro social 123-45-6789",
            "la contraseña es perro123",
            "el código es 482913",
            "la clave sk-abcdefghijklmnop1234",
        )) assertEquals(texto, CorreccionDictado.Decision.PRIVADO, CorreccionDictado.decidir(texto, true, ayuda))
    }

    @Test fun otraAppQueAlojeElTecladoNoCorrigeDeFabrica() {
        val ayuda = object : AyudaNube {
            override fun encendida() = true
            override fun pedir(pedido: PedidoNube, alTerminar: (RespuestaNube) -> Unit) = CancelarNube { }
        }
        assertFalse(ayuda.corregirDictado())
        assertEquals(CorreccionDictado.Decision.NO, CorreccionDictado.decidir("hola", true, ayuda))
    }

    @Test fun aceptaArreglarPalabrasMalOidasPuntuacionYMayusculas() {
        val corregido = "Quiero el teclado con Pastillo, y dime si tenemos que crear un repositorio nuevo para crear la versión pública."
        assertTrue(CorreccionDictado.aceptable(dictado, corregido))
        // Solo puntuación, mayúsculas y acentos: cero cambios de palabras.
        assertTrue(CorreccionDictado.aceptable("hola como estas", "Hola, ¿cómo estás?"))
        assertEquals(0, CorreccionDictado.cambios(CorreccionDictado.palabras("hola como estas"), CorreccionDictado.palabras("Hola, ¿cómo estás?")))
        // Texto de 3 palabras o más: hasta 2 cambios se aceptan («reponuevo» → «repositorio nuevo»).
        assertTrue(CorreccionDictado.aceptable("crea un reponuevo", "crea un repositorio nuevo"))
        // v0.2.10 (revisión): en 1 o 2 palabras, a lo sumo 1 palabra nueva.
        assertFalse(CorreccionDictado.aceptable("un reponuevo", "un repositorio nuevo"))
        assertTrue(CorreccionDictado.aceptable("ola amigo", "Hola, amigo."))
        assertFalse(CorreccionDictado.aceptable("hola", "hola mi amigo"))
    }

    @Test fun descartaSiCambiaDemasiado() {
        // Reescritura completa.
        assertFalse(CorreccionDictado.aceptable(dictado, "Me gustaría saber si debemos abrir un proyecto distinto para lanzar la edición abierta al público con el teclado."))
        // Respuesta al texto en vez de corregirlo.
        assertFalse(CorreccionDictado.aceptable("dime si tenemos que crear un repositorio", "Sí, te recomiendo crear un repositorio nuevo porque así separas el código privado del público y es más fácil."))
        // Agrega o quita ideas (largo muy distinto).
        assertFalse(CorreccionDictado.aceptable(dictado, "Quiero el teclado."))
        // Vacío o nada.
        assertFalse(CorreccionDictado.aceptable(dictado, ""))
        assertFalse(CorreccionDictado.aceptable(dictado, null))
    }

    @Test fun elUmbralEsDel35PorCiento() {
        val veinte = (1..20).joinToString(" ") { "palabra$it" }
        val siete = veinte.split(" ").mapIndexed { i, p -> if (i < 7) "otra$i" else p }.joinToString(" ")
        val ocho = veinte.split(" ").mapIndexed { i, p -> if (i < 8) "otra$i" else p }.joinToString(" ")
        assertTrue(CorreccionDictado.aceptable(veinte, siete)) // 7 de 20 = 35 %
        assertFalse(CorreccionDictado.aceptable(veinte, ocho)) // 8 de 20 = 40 %
        assertEquals(0.35, CorreccionDictado.UMBRAL_CAMBIOS, 0.0)
        assertEquals(15_000L, CorreccionDictado.ESPERA_MS)
    }

    @Test fun limpiaComillasAlrededor() {
        assertEquals("Hola, mundo.", CorreccionDictado.limpiar("  \"Hola, mundo.\" "))
        assertEquals("Hola", CorreccionDictado.limpiar("«Hola»"))
        assertNull(CorreccionDictado.limpiar("   "))
        assertNull(CorreccionDictado.limpiar(null))
    }

    @Test fun cancelarCortaLaConexionYOlvidaLaRespuesta() {
        val ayuda = AyudaFalsa()
        val pedido = PedidoCorreccion()
        val turno = pedido.empezar()
        pedido.fijar(ayuda.pedir(PedidoNube("hola", Idioma.ES, traducir = false, corregirDictado = true)) { })
        assertTrue(pedido.pendiente)
        // Insertar, Atrás, Teclado o editar.
        pedido.cortar()
        assertEquals(1, ayuda.cancelados)
        assertFalse(pedido.pendiente)
        // La respuesta que llega tarde se ignora.
        assertFalse(pedido.tomar(turno))
        // Cortar otra vez no vuelve a cancelar nada.
        pedido.cortar()
        assertEquals(1, ayuda.cancelados)
    }

    @Test fun laRespuestaSeTomaUnaSolaVezYSoloLaDelTurnoVigente() {
        val pedido = PedidoCorreccion()
        val primero = pedido.empezar()
        val segundo = pedido.empezar() // un pedido nuevo deja viejo al anterior
        assertFalse(pedido.tomar(primero))
        assertTrue(pedido.tomar(segundo))
        assertFalse(pedido.tomar(segundo))
    }

    @Test fun elTiempoMaximoCortaSoloSiSigueEsperando() {
        val ayuda = AyudaFalsa()
        val pedido = PedidoCorreccion()
        val turno = pedido.empezar()
        pedido.fijar(ayuda.pedir(PedidoNube("hola", Idioma.ES, traducir = false, corregirDictado = true)) { })
        assertTrue(pedido.vencer(turno))
        assertEquals(1, ayuda.cancelados)
        assertFalse(pedido.tomar(turno))
        // Si ya respondió, el tiempo máximo no hace nada.
        val otro = pedido.empezar()
        assertTrue(pedido.tomar(otro))
        assertFalse(pedido.vencer(otro))
    }

    @Test fun solosSignosOEmojisNoSalen() {
        assertEquals(CorreccionDictado.Decision.NO, CorreccionDictado.decidir("¿?!… 😀👍", true, AyudaFalsa()))
        assertEquals(CorreccionDictado.Decision.ENVIAR, CorreccionDictado.decidir("ok 👍", true, AyudaFalsa()))
    }

    @Test fun cifrasDichasConPalabrasOEnGruposSonPrivadas() {
        val privados = listOf(
            "el código es cuatro ocho dos nueve uno tres",
            "mi pin es cero oh siete siete dos uno",
            "the code is four eight two nine one three",
            "call me at five five five oh one two",
            "el número es 482 913",
            "son 48-29-13 los de la cuenta",
            "cuatro ocho 2 nueve 1 3",
            "302 555 1234",
        )
        for (t in privados) {
            assertTrue(t, CorreccionDictado.pareceDatoPrivado(t))
            assertEquals(t, CorreccionDictado.Decision.PRIVADO, CorreccionDictado.decidir(t, true, AyudaFalsa()))
        }
        val normales = listOf(
            "nos vemos el 15 de marzo de 2024",
            "tengo tres cosas que decirte",
            "one of the two options is fine",
            "son las 10 30 y llego en 5 minutos",
            "uno dos tres probando",
            "meet me on December 17, 2026",
        )
        for (t in normales) assertFalse(t, CorreccionDictado.pareceDatoPrivado(t))
    }

    @Test fun responderSigueIgual() {
        // La regla de Responder no cambió: cifras dichas con palabras no la frenan (solo la de corregir dictado).
        assertTrue(AsistenteRespuesta().puedeEnviar("cuatro ocho dos nueve uno tres"))
    }

    @Test fun agregarOQuitarUnaNegacionSeDescarta() {
        assertFalse(CorreccionDictado.aceptable("mañana voy a la reunión con Pedro", "Mañana no voy a la reunión con Pedro."))
        assertFalse(CorreccionDictado.aceptable("no quiero el teclado nuevo hoy", "Quiero el teclado nuevo hoy."))
        assertFalse(CorreccionDictado.aceptable("I can come to the meeting today", "I can't come to the meeting today."))
        assertFalse(CorreccionDictado.aceptable("I do want that version", "I don’t want that version."))
        assertFalse(CorreccionDictado.aceptable("ya lo hice ayer en la tarde", "Nunca lo hice ayer en la tarde."))
        // La misma negación, bien escrita, sí se acepta.
        assertTrue(CorreccionDictado.aceptable("no quiero el reponuevo hoy", "No quiero el repositorio nuevo hoy."))
        assertTrue(CorreccionDictado.aceptable("I dont want it now", "I don't want it now."))
    }

    @Test fun insertarEsperaUnMomentoTrasLaCorreccion() {
        assertTrue(CorreccionDictado.insertarPermitido(1_000L, null))
        assertFalse(CorreccionDictado.insertarPermitido(1_000L, 900L))
        assertFalse(CorreccionDictado.insertarPermitido(1_599L, 1_000L))
        assertTrue(CorreccionDictado.insertarPermitido(1_600L, 1_000L))
    }

    @Test fun elResultadoDeLaRespuesta() {
        val texto = "quiero que crees un reponuevo para la vela una vección pública del teclado hoy mismo"
        assertEquals(CorreccionDictado.Resultado.Fallo, CorreccionDictado.resultado(texto, null))
        // Vacía o solo encabezado: la IA no respondió (no «cambió demasiado»).
        assertEquals(CorreccionDictado.Resultado.Fallo, CorreccionDictado.resultado(texto, "   "))
        assertEquals(CorreccionDictado.Resultado.Fallo, CorreccionDictado.resultado(texto, "```\n```"))
        assertEquals(CorreccionDictado.Resultado.Demasiado, CorreccionDictado.resultado(texto, "Hola, ¿en qué te ayudo hoy con tu proyecto de software?"))
        assertEquals(CorreccionDictado.Resultado.SinCambios, CorreccionDictado.resultado(texto, texto))
        assertEquals(
            CorreccionDictado.Resultado.Corregido("Quiero que crees un repositorio nuevo para la versión pública del teclado hoy mismo."),
            CorreccionDictado.resultado(texto, "Texto corregido: Quiero que crees un repositorio nuevo para la versión pública del teclado hoy mismo."),
        )
    }

    @Test fun limpiaEncabezadosYCercos() {
        assertEquals("Hola, ¿cómo estás?", CorreccionDictado.limpiar("Texto corregido: Hola, ¿cómo estás?"))
        assertEquals("Hello, how are you?", CorreccionDictado.limpiar("Corrected text:\nHello, how are you?"))
        assertEquals("Hola.", CorreccionDictado.limpiar("Aquí está el texto corregido:\n\nHola."))
        assertEquals("Hi there.", CorreccionDictado.limpiar("Here is the corrected text: Hi there."))
        assertEquals("Te veo mañana.", CorreccionDictado.limpiar("Claro, aquí tienes:\nTe veo mañana."))
        assertEquals("Hola, mundo.", CorreccionDictado.limpiar("```text\nHola, mundo.\n```"))
        assertEquals("Hola", CorreccionDictado.limpiar("```\n\"Hola\"\n```"))
        // Si el dictado empezaba igual, no se quita (es parte de lo que dijo la persona).
        assertEquals("Claro, te aviso: mañana voy.", CorreccionDictado.limpiar("Claro, te aviso: mañana voy.", "claro te aviso mañana voy"))
    }

    @Test fun flujoCompletoDelPedidoSinTelefono() {
        // Lo mismo que hace el panel: decidir, pedir, recibir, decidir qué hacer con la respuesta.
        val ayuda = AyudaFalsa()
        val texto = "quiero que crees un reponuevo para la vela una vección pública del teclado hoy mismo"
        assertEquals(CorreccionDictado.Decision.ENVIAR, CorreccionDictado.decidir(texto, true, ayuda))
        val pedido = PedidoCorreccion()
        val turno = pedido.empezar()
        var llego: String? = null
        pedido.fijar(ayuda.pedir(PedidoNube(texto, Idioma.ES, traducir = false, corregirDictado = true)) { llego = it.texto })
        assertTrue(ayuda.pedidos.single().corregirDictado)
        assertEquals(texto, ayuda.pedidos.single().texto)
        // Llega la respuesta: se toma una vez y se acepta.
        assertTrue(pedido.tomar(turno))
        assertTrue(CorreccionDictado.resultado(texto, "Quiero que crees un repositorio nuevo para la versión pública del teclado hoy mismo.") is CorreccionDictado.Resultado.Corregido)
        // Insertar mientras esperaba otro pedido: corta y la respuesta tardía se ignora.
        val otro = pedido.empezar()
        pedido.cortar()
        assertFalse(pedido.tomar(otro))
        assertNull(llego)
    }

    @Test fun elPanelEstaConectadoALaLogica() {
        // Lo que no se puede probar sin Android (vistas): solo que el panel llama a la lógica probada arriba.
        val panel = File("src/main/java/com/titanskeyboard/keyboard/PanelRevision.kt").readText()
        assertTrue("CorreccionDictado.decidir(" in panel)
        assertTrue("CorreccionDictado.resultado(texto, respuesta.texto)" in panel)
        assertTrue("CorreccionDictado.insertarPermitido(" in panel)
        assertTrue("correccion.vencer(turno)" in panel)
        assertTrue("correccion.cortar() // v0.2.10" in panel)
        assertTrue("else if (accion == null && dictado != null && texto.isNotBlank()) corregirConIA()" in panel)
    }
}
