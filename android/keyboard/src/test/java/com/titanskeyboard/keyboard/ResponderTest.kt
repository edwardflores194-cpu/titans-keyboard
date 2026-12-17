package com.titanskeyboard.keyboard

import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** v0.2.7 · Constructor 2: Responder un mensaje de punta a punta (solo «Insertar» escribe; lo copiado no sale). */
class ResponderTest {
    private var ahora = 0L
    private fun asistente() = AsistenteRespuesta { ahora }

    @Test fun mensajeCortoSeLeeCompletoYPreguntaComoContestar() {
        val a = asistente()
        val inicio = a.empezar("Hola, ¿puedes venir mañana a las 3?", Idioma.ES)
        assertEquals("Mensaje: Hola, ¿puedes venir mañana a las 3?", inicio.mostrar)
        assertTrue(inicio.decir.endsWith("¿Cómo quieres contestar?"))
        assertEquals(Idioma.ES, inicio.idioma)
        assertTrue(a.esperandoIdea())
        val ingles = asistente().empezar("Hi, are you available tomorrow for the meeting?", Idioma.ES)
        assertEquals(Idioma.EN, ingles.idioma)
        assertTrue(ingles.decir.endsWith("How would you like to reply?"))
    }

    @Test fun mensajeLargoDaElResumen() {
        val largo = "Hola Ana. " + "Te escribo para contarte varias cosas del proyecto. ".repeat(8) +
            "Necesito que me confirmes la cita del viernes a las 10."
        val inicio = asistente().empezar(largo, Idioma.ES)
        assertTrue(inicio.mostrar.startsWith("Resumen: "))
        assertTrue(inicio.mostrar.length < largo.length)
    }

    @Test fun aInternetSoloVaLaIdeaNuncaElMensaje() {
        val a = asistente()
        a.empezar("Mensaje privado con datos del cliente", Idioma.ES)
        val pedido = a.pedido("dile que sí, que llego a las 3")
        assertEquals("dile que sí, que llego a las 3", pedido.texto)
        assertEquals(AccionTexto.PREPARAR_RESPUESTA, pedido.accion)
        assertFalse(pedido.traducir)
        assertFalse(pedido.texto.contains("Mensaje privado"))
        // Una idea que parece una clave no sale.
        assertFalse(a.puedeEnviar("mi clave es sk-proj-abcdefghijklmnop1234"))
        assertTrue(a.puedeEnviar("dile que mañana le mando los papeles"))
        // Sin Internet: la idea con mayúscula y punto.
        val local = a.local("dile que sí, que llego a las 3")
        assertTrue(local, local.startsWith("Dile que") && local.endsWith("."))
    }

    @Test fun elDictadoSoloSeTomaUnaVezYCaducaALosDiezMinutos() {
        val a = asistente()
        val dictado = Any()
        assertFalse(a.tomarDictado(dictado))
        a.empezar("¿Vienes?", Idioma.ES)
        assertFalse(a.tomarDictado(dictado))
        a.alDictar(dictado)
        assertTrue(a.tomarDictado(dictado))
        assertFalse(a.tomarDictado(dictado))
        a.preparada()
        assertFalse(a.esperandoIdea())
        a.empezar("¿Vienes?", Idioma.ES)
        ahora += AsistenteRespuesta.VIGENCIA_MS + 1
        assertFalse(a.esperandoIdea())
        assertNull(a.resumen)
        a.empezar("¿Vienes?", Idioma.ES)
        a.olvidar()
        assertFalse(a.esperandoIdea())
        assertNull(a.resumen)
    }

    @Test fun soloInsertarEscribeEnElCampo() {
        val ruta = "src/main/java/com/titanskeyboard/keyboard/"
        // El asistente no tiene cómo escribir en el campo.
        val asistente = File(ruta + "AsistenteRespuesta.kt").readText()
        for (prohibido in listOf("InputConnection", "commitText", "insertar(", "currentInputConnection")) {
            assertFalse(prohibido, asistente.contains(prohibido))
        }
        // En el panel, la única llamada que escribe en el campo es la del botón «Insertar».
        val panel = File(ruta + "PanelRevision.kt").readText()
        assertEquals(1, Regex("""ime\.insertarRevision\(""").findAll(panel).count())
        val botonInsertar = panel.substringAfter("private val insertar = Button(contexto)").substringBefore("private val audio")
        assertTrue(botonInsertar.contains("ime.insertarRevision("))
        val responder = panel.substringAfter("private fun responder()").substringBefore("private fun traducir(")
        assertFalse(responder.contains("insertarRevision"))
        assertFalse(responder.contains("commitText"))
        // En el teclado, Responder solo mira lo copiado y abre el dictado; no escribe nada.
        val servicio = File(ruta + "TitansInputMethodService.kt").readText()
        val bloque = servicio.substringAfter("internal val respuesta = AsistenteRespuesta()").substringBefore("internal fun aceptarSugerencia(")
        assertFalse(bloque.contains("editor.insertar"))
        assertFalse(bloque.contains("commitText"))
        // La idea dictada siempre va a la revisión, nunca directo al campo.
        assertTrue(servicio.contains("!respuesta.esperandoIdea() && modoEscritura == ModoEscritura.NATURAL"))
        // Cancelar, cambiar de campo o insertar (que cancela) olvidan el mensaje.
        assertTrue(servicio.substringAfter("internal fun cancelar() {").substringBefore("}").contains("respuesta.olvidar()"))
    }

    // ---------- v0.2.7 (corrección del revisor) ----------

    @Test fun datosPrivadosDictadosNoSalenAInternet() {
        val a = asistente()
        a.empezar("¿Me pasas los datos?", Idioma.ES)
        for (idea in listOf(
            "mi tarjeta es 4111 1111 1111 1111",
            "mi tarjeta es 4111-1111-1111-1111",
            "mi seguro social es 123-45-6789",
            "mi seguro social es 123 45 6789",
            "123456789",
            "el código es 482913",
            "la clave es Perro2024",
            "mi contraseña es perro",
            "la cuenta 000123456789 del banco",
            "mi clave es sk-proj-abcdefghijklmnop1234",
        )) {
            assertFalse("no debería salir «$idea»", a.puedeEnviar(idea))
        }
        for (idea in listOf(
            "dile que sí, que llego a las 3",
            "dile que mañana le mando los papeles",
            "nos vemos a las 10am en la oficina 12",
            "cuesta 250 dólares y llego el 15 de enero",
            "llámame al rato",
        )) {
            assertTrue("debería salir «$idea»", a.puedeEnviar(idea))
        }
    }

    @Test fun soloElDictadoDeDictarRespuestaPreparaLaRespuesta() {
        val a = asistente()
        val deRespuesta = Any()
        val normal = Any()
        a.empezar("¿Vienes?", Idioma.ES)
        a.alDictar(deRespuesta)
        // Otro dictado (uno normal) nunca se toma como la idea de la respuesta.
        assertFalse(a.esDictadoDe(normal))
        assertFalse(a.tomarDictado(normal))
        assertFalse(a.tomarDictado(null))
        assertTrue(a.esDictadoDe(deRespuesta))
        assertTrue(a.tomarDictado(deRespuesta))
        // Ya preparado: el siguiente dictado, aunque sea el mismo objeto, no vuelve a preparar nada.
        a.preparada()
        assertFalse(a.tomarDictado(deRespuesta))
    }

    @Test fun alRestaurarNoQuedaUnDictadoVivo() {
        val a = asistente()
        val dictado = Any()
        a.empezar("¿Vienes?", Idioma.ES)
        a.alDictar(dictado)
        val copia = a.copiar()
        a.olvidar()
        a.restaurar(copia)
        // Tras recrear la vista o cancelar, hay que volver a tocar «Dictar respuesta».
        assertFalse(a.tomarDictado(dictado))
        assertTrue(a.esperandoIdea())
    }

    @Test fun elResumenTambienCaducaAunqueYaSeHayaPreparado() {
        val a = asistente()
        a.empezar("¿Vienes?", Idioma.ES)
        a.preparada()
        assertNotNull(a.resumenVigente())
        ahora += AsistenteRespuesta.VIGENCIA_MS + 1
        assertNull(a.resumenVigente())
    }

    @Test fun elTecladoOlvidaResponderSiElDictadoFallaOAlRecrearLaVista() {
        val servicio = File("src/main/java/com/titanskeyboard/keyboard/TitansInputMethodService.kt").readText()
        val vista = servicio.substringAfter("override fun onCreateInputView()").substringBefore("override fun onEvaluateFullscreenMode")
        assertTrue(vista.contains("respuesta.olvidar()"))
        val dictar = servicio.substringAfter("internal fun dictarRespuesta()").substringBefore("internal fun aceptarSugerencia(")
        assertTrue(dictar.contains("respuesta.alDictar(nuevo)"))
        assertTrue(dictar.contains("respuesta.olvidar()"))
        val fin = servicio.substringAfter("private fun avisarFin(").substringBefore("private fun eventosDe(")
        assertTrue(fin.contains("respuesta.esDictadoDe(captura)"))
        assertTrue(fin.contains("if (deRespuesta && !llevoRespuesta) respuesta.olvidar()"))
        assertTrue(fin.contains("dictado = captura"))
        val panel = File("src/main/java/com/titanskeyboard/keyboard/PanelRevision.kt").readText()
        assertTrue(panel.contains("ime.respuesta.tomarDictado(dictado)"))
    }
}
