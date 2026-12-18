package com.titanskeyboard.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.0.3 · «Mejorar el corrector con IA»: cuándo sale, qué sale, cómo se lee la respuesta y cómo se corta. */
class CorrectorConIATest {
    private class AyudaFalsa(var encendida: Boolean = true, var interruptor: Boolean = true) : AyudaNube {
        val pedidos = mutableListOf<PedidoNube>()
        var pendiente: ((RespuestaNube) -> Unit)? = null
        var cancelados = 0
        var inmediata: RespuestaNube? = null
        override fun encendida() = encendida
        override fun corregirPalabras() = interruptor
        override fun pedir(pedido: PedidoNube, alTerminar: (RespuestaNube) -> Unit): CancelarNube {
            pedidos += pedido
            inmediata?.let { alTerminar(it); return CancelarNube { } }
            pendiente = alTerminar
            return CancelarNube { cancelados++ }
        }
    }

    private class Reloj {
        var ahora = 0L
        val programados = mutableListOf<Pair<Long, () -> Unit>>()
        var cancelados = 0
        fun programar(ms: Long, accion: () -> Unit): CancelarNube {
            val entrada = (ahora + ms) to accion
            programados += entrada
            return CancelarNube { if (programados.remove(entrada)) cancelados++ }
        }
        fun avanzar(ms: Long) {
            ahora += ms
            programados.filter { it.first <= ahora }.forEach { programados.remove(it); it.second() }
        }
    }

    private fun montar(ayuda: AyudaFalsa = AyudaFalsa(), permitida: () -> Boolean = { true }): Triple<CorrectorConIA, AyudaFalsa, Reloj> {
        val reloj = Reloj()
        return Triple(CorrectorConIA({ ayuda }, permitida, reloj::programar, { reloj.ahora }), ayuda, reloj)
    }

    // ---------- Cuándo sale ----------

    @Test fun soloSaleConTodoEncendidoYPermitido() {
        val ayuda = AyudaFalsa()
        assertEquals(ReglasCorrectorIA.Decision.ENVIAR, ReglasCorrectorIA.decidir("cmo", "hola cmo", true, ayuda))
        assertEquals(ReglasCorrectorIA.Decision.NO, ReglasCorrectorIA.decidir("cmo", "hola cmo", false, ayuda))
        assertEquals(ReglasCorrectorIA.Decision.NO, ReglasCorrectorIA.decidir("cmo", "hola cmo", true, null))
        ayuda.interruptor = false
        assertEquals(ReglasCorrectorIA.Decision.NO, ReglasCorrectorIA.decidir("cmo", "hola cmo", true, ayuda))
        ayuda.interruptor = true
        ayuda.encendida = false
        assertEquals(ReglasCorrectorIA.Decision.NO, ReglasCorrectorIA.decidir("cmo", "hola cmo", true, ayuda))
    }

    @Test fun soloPalabrasDeLetras() {
        assertTrue(ReglasCorrectorIA.esPalabra("cmo"))
        assertTrue(ReglasCorrectorIA.esPalabra("Canción"))
        assertTrue(ReglasCorrectorIA.esPalabra("dont"))
        assertTrue(ReglasCorrectorIA.esPalabra("don't"))
        assertFalse(ReglasCorrectorIA.esPalabra("a"))
        assertFalse(ReglasCorrectorIA.esPalabra("abc123"))
        assertFalse(ReglasCorrectorIA.esPalabra("correo@x"))
        assertFalse(ReglasCorrectorIA.esPalabra("x".repeat(31)))
        assertEquals(ReglasCorrectorIA.Decision.NO, ReglasCorrectorIA.decidir("ab12", "ab12", true, AyudaFalsa()))
    }

    @Test fun nadaQueParezcaUnDatoPrivado() {
        val ayuda = AyudaFalsa()
        for (frase in listOf(
            "mi tarjeta es 4111 1111 1111 1111 y el codigo es sgeuro",
            "el pin es cuatro ocho dos nueve uno tres y sgeuro",
            "la clave es sk-abcdefghijklmnop1234 sgeuro",
        )) {
            assertEquals(frase, ReglasCorrectorIA.Decision.PRIVADO, ReglasCorrectorIA.decidir("sgeuro", frase, true, ayuda))
        }
        val (corrector, falsa, _) = montar()
        assertFalse(corrector.mejorar("sgeuro", listOf("seguro"), "mi tarjeta es 4111 1111 1111 1111 sgeuro", Idioma.ES) { })
        assertTrue(falsa.pedidos.isEmpty())
    }

    // ---------- Qué sale ----------

    @Test fun soloLaOracionEnCurso() {
        assertEquals("Mañana vamos a la plya", ReglasCorrectorIA.fraseActual("Hola, Ana. Te escribo luego.\nMañana vamos a la plya"))
        assertEquals("¿Cómo estas tú, qeu", ReglasCorrectorIA.fraseActual("Bien. Y dime ¿Cómo estas tú, qeu"))
        assertEquals("primera frase sin punto qeu", ReglasCorrectorIA.fraseActual("primera frase sin punto qeu  "))
        // Más de 200 caracteres: se corta por delante sin dejar media palabra.
        val larga = (1..60).joinToString(" ") { "palabra$it" } + " qeu"
        val frase = ReglasCorrectorIA.fraseActual(larga)
        assertTrue(frase.length <= ReglasCorrectorIA.MAXIMO_FRASE)
        assertTrue(frase.endsWith(" qeu"))
        assertTrue(frase.startsWith("palabra"))
        assertTrue(larga.contains(" $frase"))
    }

    @Test fun elPedidoLlevaSoloOracionPalabraYOpciones() {
        val (corrector, ayuda, _) = montar()
        assertTrue(corrector.mejorar("cmo", listOf("como", "cómo", "cmo"), "Ya llegué. Dime cmo", Idioma.ES) { })
        val pedido = ayuda.pedidos.single()
        assertEquals("Frase: Dime cmo\nPalabra escrita: cmo\nOpciones: como | cómo | cmo", pedido.texto)
        assertTrue(pedido.corregirPalabra)
        assertFalse(pedido.traducir)
        assertFalse(pedido.corregirDictado)
        assertEquals(Idioma.ES, pedido.origen)
        assertFalse("Ya llegué" in pedido.texto)
    }

    @Test fun maximoCincoOpciones() {
        val (corrector, ayuda, _) = montar()
        corrector.mejorar("ccasa", listOf("casa", "cosa", "caza", "casa", "cada", "cama", "capa"), "la ccasa", Idioma.ES) { }
        assertEquals("Opciones: casa | cosa | caza | cada | cama", ayuda.pedidos.single().texto.lines().last())
    }

    // ---------- Cómo se lee la respuesta ----------

    @Test fun reordenaEntreLosCandidatos() {
        val candidatos = listOf("como", "cómo", "coma")
        assertEquals(listOf("cómo", "como", "coma"), ReglasCorrectorIA.interpretar("cómo | como | coma", "cmo", candidatos))
        assertEquals(listOf("cómo", "como", "coma"), ReglasCorrectorIA.interpretar("Cómo", "cmo", candidatos))
        assertEquals(listOf("coma", "como", "cómo"), ReglasCorrectorIA.interpretar("1. coma\n2. como", "cmo", candidatos))
        assertEquals(listOf("cómo", "como", "coma"), ReglasCorrectorIA.interpretar("«cómo».", "cmo", candidatos))
        // El mismo orden de antes: la barra no cambia.
        assertNull(ReglasCorrectorIA.interpretar("como | cómo | coma", "cmo", candidatos))
    }

    @Test fun sinAcentoSoloSiNoHayDuda() {
        // «esta» puede ser «esta» o «está»: sin acento solo vale la igual.
        assertEquals(listOf("está", "esta"), ReglasCorrectorIA.interpretar("ESTÁ", "esra", listOf("esta", "está")))
        assertEquals(listOf("canción", "camión"), ReglasCorrectorIA.interpretar("cancion", "cancoin", listOf("camión", "canción")))
    }

    @Test fun unaPalabraNuevaSoloSiSeParece() {
        val candidatos = listOf("plaza", "playa")
        // Ningún candidato: una palabra a distancia 1 o 2 de lo tecleado entra primero.
        assertEquals(listOf("plata", "plaza", "playa"), ReglasCorrectorIA.interpretar("plata", "plsta", candidatos))
        // Respeta la mayúscula inicial de la persona.
        assertEquals(listOf("Plata", "plaza", "playa"), ReglasCorrectorIA.interpretar("plata", "Plsta", candidatos))
        // Muy distinta: se ignora.
        assertNull(ReglasCorrectorIA.interpretar("dinero", "plsta", candidatos))
        // Varias palabras nuevas, una frase o signos raros: se ignora.
        assertNull(ReglasCorrectorIA.interpretar("plata | plato", "plsta", candidatos))
        assertNull(ReglasCorrectorIA.interpretar("la plata", "plsta", candidatos))
        assertNull(ReglasCorrectorIA.interpretar("pl4ta", "plsta", candidatos))
        // La misma palabra tecleada (ya estaba bien), «ninguna» o vacío: la barra se queda.
        assertNull(ReglasCorrectorIA.interpretar("plsta", "plsta", candidatos))
        assertNull(ReglasCorrectorIA.interpretar("Ninguna", "plsta", candidatos))
        assertNull(ReglasCorrectorIA.interpretar("", "plsta", candidatos))
        assertNull(ReglasCorrectorIA.interpretar(null, "plsta", candidatos))
        // Sin candidatos locales también puede proponer una.
        assertEquals(listOf("hola"), ReglasCorrectorIA.interpretar("hola", "hloa", emptyList()))
    }

    @Test fun quitaEncabezadosYCercos() {
        val candidatos = listOf("como", "cómo")
        assertEquals(listOf("cómo", "como"), ReglasCorrectorIA.interpretar("Aquí está: cómo | como", "cmo", candidatos))
        assertEquals(listOf("cómo", "como"), ReglasCorrectorIA.interpretar("```\ncómo\n```", "cmo", candidatos))
    }

    @Test fun distanciaDeEdicion() {
        assertEquals(0, ReglasCorrectorIA.distancia("casa", "casa"))
        assertEquals(1, ReglasCorrectorIA.distancia("cancion", "canción"))
        assertEquals(1, ReglasCorrectorIA.distancia("qeu", "que")) // dos letras cambiadas de lugar
        assertEquals(2, ReglasCorrectorIA.distancia("plsta", "plato"))
        assertEquals(3, ReglasCorrectorIA.distancia("", "abc"))
    }

    // ---------- Turnos, plazo, memoria y tope ----------

    @Test fun laRespuestaActualizaLaBarraUnaVez() {
        val (corrector, ayuda, reloj) = montar()
        val recibidas = mutableListOf<List<String>>()
        corrector.mejorar("cmo", listOf("como", "cómo"), "dime cmo", Idioma.ES) { recibidas += it }
        assertTrue(corrector.esperando)
        assertEquals(1, reloj.programados.size)
        ayuda.pendiente!!(RespuestaNube("cómo", "Groq"))
        assertEquals(listOf(listOf("cómo", "como")), recibidas)
        assertFalse(corrector.esperando)
        assertEquals(0, reloj.programados.size) // el plazo se cancela al llegar
    }

    @Test fun pasadosDosSegundosSeCortaYLaBarraSeQueda() {
        val (corrector, ayuda, reloj) = montar()
        val recibidas = mutableListOf<List<String>>()
        corrector.mejorar("cmo", listOf("como", "cómo"), "dime cmo", Idioma.ES) { recibidas += it }
        reloj.avanzar(ReglasCorrectorIA.ESPERA_MS - 1)
        assertEquals(0, ayuda.cancelados)
        reloj.avanzar(1)
        assertEquals(1, ayuda.cancelados)
        assertFalse(corrector.esperando)
        ayuda.pendiente!!(RespuestaNube("cómo", "Groq")) // llega tarde
        assertTrue(recibidas.isEmpty())
    }

    @Test fun unPedidoNuevoOCancelarCortanElAnterior() {
        val (corrector, ayuda, reloj) = montar()
        val recibidas = mutableListOf<List<String>>()
        corrector.mejorar("cmo", listOf("como", "cómo"), "dime cmo", Idioma.ES) { recibidas += it }
        val primera = ayuda.pendiente!!
        corrector.mejorar("qeu", listOf("que", "qué"), "dime qeu", Idioma.ES) { recibidas += it }
        assertEquals(1, ayuda.cancelados)
        primera(RespuestaNube("cómo", "Groq"))
        assertTrue(recibidas.isEmpty())
        corrector.cancelar()
        assertEquals(2, ayuda.cancelados)
        assertEquals(0, reloj.programados.size)
    }

    @Test fun siYaNoSePermiteLaRespuestaSeIgnora() {
        var permitida = true
        val (corrector, ayuda, _) = montar(permitida = { permitida })
        val recibidas = mutableListOf<List<String>>()
        corrector.mejorar("cmo", listOf("como", "cómo"), "dime cmo", Idioma.ES) { recibidas += it }
        permitida = false // p. ej. se pasó a un campo de contraseña o se encendió el modo privado
        ayuda.pendiente!!(RespuestaNube("cómo", "Groq"))
        assertTrue(recibidas.isEmpty())
    }

    @Test fun sinRespuestaNoSeRecuerdaYConRespuestaSi() {
        val (corrector, ayuda, _) = montar()
        val recibidas = mutableListOf<List<String>>()
        corrector.mejorar("cmo", listOf("como", "cómo"), "dime cmo", Idioma.ES) { recibidas += it }
        ayuda.pendiente!!(RespuestaNube(null, null)) // fallaron todos
        corrector.mejorar("cmo", listOf("como", "cómo"), "dime cmo", Idioma.ES) { recibidas += it }
        assertEquals(2, ayuda.pedidos.size)
        ayuda.pendiente!!(RespuestaNube("cómo", "Groq"))
        corrector.mejorar("cmo", listOf("como", "cómo"), "dime cmo", Idioma.ES) { recibidas += it }
        assertEquals(2, ayuda.pedidos.size) // la tercera vez viene de la memoria
        assertEquals(listOf(listOf("cómo", "como"), listOf("cómo", "como")), recibidas)
    }

    @Test fun respuestaInmediataNoDejaNadaPendiente() {
        val ayuda = AyudaFalsa().apply { inmediata = RespuestaNube(null, null) }
        val (corrector, _, reloj) = montar(ayuda)
        assertTrue(corrector.mejorar("cmo", listOf("como"), "dime cmo", Idioma.ES) { })
        assertFalse(corrector.esperando)
        assertEquals(0, reloj.programados.size)
    }

    @Test fun topeDePedidosPorMinuto() {
        val (corrector, ayuda, reloj) = montar()
        repeat(ReglasCorrectorIA.PEDIDOS_POR_MINUTO) { i ->
            assertTrue(corrector.mejorar("cmo", listOf("como"), "dime cmo $i cmo", Idioma.ES) { })
        }
        assertFalse(corrector.mejorar("cmo", listOf("como"), "otra cmo", Idioma.ES) { })
        assertEquals(ReglasCorrectorIA.PEDIDOS_POR_MINUTO, ayuda.pedidos.size)
        reloj.ahora += 60_000L
        assertTrue(corrector.mejorar("cmo", listOf("como"), "otra cmo", Idioma.ES) { })
    }

    @Test fun otraAppQueAlojeElTecladoNoLoTiene() {
        val ayuda = object : AyudaNube {
            override fun encendida() = true
            override fun pedir(pedido: PedidoNube, alTerminar: (RespuestaNube) -> Unit) = CancelarNube { }
        }
        assertFalse(ayuda.corregirPalabras())
        assertEquals(ReglasCorrectorIA.Decision.NO, ReglasCorrectorIA.decidir("cmo", "dime cmo", true, ayuda))
    }

    @Test fun laAutocorreccionNuncaUsaLaIA() {
        val servicio = java.io.File("src/main/java/com/titanskeyboard/keyboard/TitansInputMethodService.kt").readText()
        val auto = servicio.substringAfter("private fun autocorregirAlEspacio(").substringBefore("private fun deshacerCorreccion(")
        assertFalse(auto.contains("correctorIA"))
        assertFalse(auto.contains("CorrectorConIA"))
        // La IA solo pregunta donde el corrector puede actuar, y solo por palabras mal escritas sin corrección guardada.
        assertTrue(servicio.contains("CorrectorConIA({ ReglasNube.de(this) }, { puedeCorregir() }"))
        val mejorar = servicio.substringAfter("private fun mejorarConIA(").substringBefore("\n    }\n")
        assertTrue(mejorar.contains("corregida.palabraValida"))
        assertTrue(mejorar.contains("guardada"))
        assertTrue(mejorar.contains("ReglasCorrectorIA.PAUSA_TECLAS_MS"))
    }

    // ---------- v1.0.3 (revisión) ----------

    @Test fun apellidoDeSolteraYPreguntasDeSeguridadSonSensibles() {
        for (pista in listOf("mothersMaidenName", "mother's maiden name", "maiden_name", "apellido_de_soltera", "Apellido de la madre", "nombreMadre")) {
            assertTrue(pista, PoliticaEditor.esSensible(pista))
        }
        assertFalse(PoliticaEditor.esSensible("mensaje"))
        assertFalse(PoliticaEditor.esSensible("comentario"))
    }

    @Test fun olvidarVaciaLaMemoriaDeOraciones() {
        val (corrector, ayuda, _) = montar()
        corrector.mejorar("cmo", listOf("como", "cómo"), "dime cmo", Idioma.ES) { }
        ayuda.pendiente!!(RespuestaNube("cómo", "Groq"))
        corrector.mejorar("cmo", listOf("como", "cómo"), "dime cmo", Idioma.ES) { }
        assertEquals(1, ayuda.pedidos.size) // de la memoria
        corrector.olvidar()
        corrector.mejorar("cmo", listOf("como", "cómo"), "dime cmo", Idioma.ES) { }
        assertEquals(2, ayuda.pedidos.size) // ya no estaba en memoria
    }

    @Test fun elServicioCumpleLasReglasDeLaRevision() {
        val servicio = java.io.File("src/main/java/com/titanskeyboard/keyboard/TitansInputMethodService.kt").readText()
        val puede = servicio.substringAfter("private fun puedeCorregir()").substringBefore("/**")
        assertTrue(puede.contains("PoliticaAprendizaje.pistaSinAprender("))
        assertTrue(servicio.substringAfter("private fun aplicarPrivado(").substringBefore("\n").contains("correctorIA.olvidar()"))
        assertTrue(servicio.substringAfter("private fun cerrarEditor() {").substringBefore("\n    }").contains("correctorIA.olvidar()"))
        val auto = servicio.substringAfter("private fun autocorregirAlEspacio(").substringBefore("private fun deshacerCorreccion(")
        assertTrue(auto.contains("primeraDeIA != null && primeraDeIA != nueva"))
        assertTrue(auto.contains("editor.actualizaSeleccion(palabra.inicio, palabra.fin)"))
        val deshacer = servicio.substringAfter("private fun deshacerCorreccion(").substringBefore("/**")
        assertTrue(deshacer.contains("editor.actualizaSeleccion(cursor - cambio.borrar, cursor)"))
        val seleccion = servicio.substringAfter("override fun onUpdateSelection(").substringBefore("override fun onUpdateCursorAnchorInfo(")
        assertTrue(seleccion.contains("sesionCorrector.olvidarPendiente()"))
    }

    @Test fun laContinuidadEsperaElFinalRealTrasReemplazar() {
        // «porfavor» (cursor en 8) → «por favor »: se selecciona 0..8 y se escriben 10 caracteres.
        val continuidad = ContinuidadCursor { 0L }
        continuidad.abrir(8, 8)
        continuidad.seleccion(0, 8)
        continuidad.escribio("por favor ".length)
        assertTrue(continuidad.continua(10, 10))
        assertFalse(continuidad.continua(18, 18))
    }

    @Test fun siAlgoFallaConLaPalabraSeleccionadaElCursorVuelve() {
        val servicio = java.io.File("src/main/java/com/titanskeyboard/keyboard/TitansInputMethodService.kt").readText()
        val ayuda = servicio.substringAfter("private fun devolverCursor(").substringBefore("\n    }\n")
        assertTrue(ayuda.contains("try {") && ayuda.contains("conexion.setSelection(pos, pos)"))
        for ((inicio, fin) in listOf(
            "private fun autocorregirAlEspacio(" to "private fun deshacerCorreccion(",
            "private fun deshacerCorreccion(" to "/** La fila con sugerencias",
            "internal fun aceptarSugerencia(" to "private fun aceptarSiguiente(",
        )) {
            val bloque = servicio.substringAfter(inicio).substringBefore(fin)
            val captura = bloque.substringAfter("} catch (_: RuntimeException) {").substringBefore("} finally {")
            assertTrue(inicio, captura.contains("if (seleccionada) devolverCursor(conexion, id,"))
        }
        // Y el aviso de privacidad de la app nombra la ayuda de la IA al corrector.
        for (carpeta in listOf("values", "values-en")) {
            val textos = java.io.File("../keyboard-app/src/main/res/$carpeta/strings.xml").readText()
            val info = textos.substringAfter("name=\"tka_privacidad_info\"").substringBefore("</string>")
            assertTrue(carpeta, "200" in info)
        }
    }
}
