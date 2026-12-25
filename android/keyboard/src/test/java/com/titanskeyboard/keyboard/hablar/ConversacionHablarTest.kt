package com.titanskeyboard.keyboard.hablar

import com.titanskeyboard.keyboard.AyudaNube
import com.titanskeyboard.keyboard.CancelarNube
import com.titanskeyboard.keyboard.Idioma
import com.titanskeyboard.keyboard.PedidoNube
import com.titanskeyboard.keyboard.RespuestaNube
import org.junit.Assert.*
import org.junit.Test

/** 1.5.0 · El orden de la charla con micrófono, voz, pantalla e IA falsos. Datos inventados. */
class ConversacionHablarTest {
    private class Oido : OidoCharla {
        var oyente: OidoCharla.Oyente? = null
        var abiertos = 0
        var conPip = 0
        var terminados = 0
        var cancelados = 0
        override fun empezar(pip: Boolean, oyente: OidoCharla.Oyente) {
            this.oyente = oyente
            abiertos++
            if (pip) conPip++
        }
        override fun terminar() { terminados++ }
        override fun cancelar() { cancelados++ }
    }

    private class Voz : VozCharla {
        var partes = emptyList<Pair<String, Idioma>>()
        var alFin: ((String?) -> Unit)? = null
        var veces = 0
        var callada = 0
        override fun decir(partes: List<Pair<String, Idioma>>, alFin: (String?) -> Unit) {
            this.partes = partes
            this.alFin = alFin
            veces++
        }
        override fun callar() { callada++ }
        val texto get() = partes.joinToString("\n") { it.first }
    }

    private class Ia : AyudaNube {
        var lista = true
        val pedidos = mutableListOf<PedidoNube>()
        var pendiente: ((RespuestaNube) -> Unit)? = null
        var cancelados = 0
        var preparada = 0
        /** 1.5.0: null, lo mismo que [encendida]. */
        var soloHablar: Boolean? = null
        var avisoCharla: String? = null
        override fun avisoCharla() = avisoCharla
        override fun encendida() = lista
        override fun charlaLista() = soloHablar ?: super.charlaLista()
        override fun prepararCharla() { preparada++ }
        var busqueda = EstadoBusqueda.LISTA
        override fun busqueda() = busqueda
        fun hallo(texto: String, vararg fuentes: FuenteWeb, busco: Boolean = true, fallo: String? = null) =
            pendiente!!(RespuestaNube(texto, "Claude", busco = busco, fuentes = fuentes.toList(), falloBusqueda = fallo))
        override fun pedir(pedido: PedidoNube, alTerminar: (RespuestaNube) -> Unit): CancelarNube {
            pedidos += pedido
            pendiente = alTerminar
            return CancelarNube { cancelados++ }
        }
        fun responder(texto: String?, internet: Boolean = true) = pendiente!!(RespuestaNube(texto, texto?.let { "Groq" }, internet))
    }

    private class Banco(var abierto: Boolean = false) {
        val oido = Oido()
        val voz = Voz()
        val ia = Ia()
        var permitido = true
        var lecturas = 0
        var pantalla: PantallaCharla.Lectura = PantallaCharla.Lectura.Texto("Ana: ¿Vienes a las 5?")
        var aceptaInsertar = true
        val insertados = mutableListOf<String>()
        val programados = mutableListOf<() -> Unit>()
        val vistas = mutableListOf<VistaHablar>()
        var ahora = 0L
        val charla = ConversacionHablar(
            oido, voz,
            object : PantallaCharla {
                override fun leer(alTerminar: (PantallaCharla.Lectura) -> Unit) { lecturas++; alTerminar(pantalla) }
            },
            { ia }, { permitido }, { abierto },
            { texto -> aceptaInsertar.also { if (it) insertados += texto } },
            { Idioma.ES },
            { _, accion -> programados += accion; CancelarNube { programados -= accion } },
            { vistas += it }, { "martes, 22 de diciembre de 2026" }, { ahora },
        )
        val fase get() = charla.vista.fase
        fun di(texto: String) {
            oido.oyente!!.abierto()
            oido.oyente!!.termino(texto, Idioma.ES)
        }
        fun vuelta(pregunta: String, respuesta: String) {
            di(pregunta)
            ia.responder(respuesta)
            voz.alFin!!(null)
        }
    }

    @Test fun midePorSeparadoCadaPasoDeLaVuelta() {
        val b = Banco()
        b.charla.abrir()
        b.oido.oyente!!.abierto()
        b.ahora = 10_000; b.charla.dejoDeHablar(1_600)
        b.ahora = 12_000; b.oido.oyente!!.termino("¿Qué es un eclipse?", Idioma.ES)
        assertNull(b.charla.vista.tiempos)
        b.charla.empezoASonar() // nada que contar todavía
        b.ahora = 16_500; b.ia.responder("La Luna tapa el Sol.")
        assertEquals(TiemposCharla(1_600, 2_000, 4_500, null), b.charla.vista.tiempos)
        b.ahora = 18_000; b.charla.empezoASonar()
        b.ahora = 25_000; b.charla.empezoASonar() // los trozos siguientes no cuentan
        assertEquals(TiemposCharla(1_600, 2_000, 4_500, 1_500), b.charla.vista.tiempos)
        b.voz.alFin!!(null)
        // Otra vuelta, terminando con un toque: sin pausa. Lo de antes se ve hasta que haya algo nuevo.
        b.charla.tocarOrbe()
        assertEquals(1_500L, b.charla.vista.tiempos!!.sonar)
        b.oido.oyente!!.abierto()
        b.ahora = 30_000; b.charla.tocarOrbe()
        b.ahora = 31_000; b.oido.oyente!!.termino("escribe nos vemos mañana", Idioma.ES)
        assertEquals(TiemposCharla(null, 1_000, null, null), b.charla.vista.tiempos) // sin IA no hay «contestar»
        b.charla.cerrar()
        assertNull(b.charla.vista.tiempos)
        b.charla.empezoASonar()
        assertNull(b.charla.vista.tiempos)
    }

    @Test fun abrirEscuchaPreguntaContestaYCierraElMicrofono() {
        val b = Banco()
        b.charla.abrir()
        assertEquals(1, b.ia.preparada)
        assertEquals(FaseHablar.ESCUCHANDO, b.fase)
        assertEquals("siempre un pip antes del micrófono", 1, b.oido.conPip)
        b.di("¿Qué es un eclipse?")
        assertEquals(FaseHablar.PENSANDO, b.fase)
        val larga = "Un eclipse ocurre cuando un astro tapa a otro. " + "Hay de Sol y de Luna. ".repeat(60)
        b.ia.responder(larga)
        assertEquals(FaseHablar.HABLANDO, b.fase)
        assertTrue("se lee completa, sin recortar", larga.trim() in b.voz.texto)
        assertTrue(b.voz.texto.endsWith("¿Algo más?"))
        b.voz.alFin!!(null)
        assertEquals(FaseHablar.LISTO, b.fase)
        assertTrue(b.charla.vista.preguntaMas)
        assertEquals("de fábrica el micrófono no se vuelve a abrir solo", 1, b.oido.abiertos)
        assertTrue(b.programados.isEmpty())
        assertEquals("sin pedirlo no se lee la pantalla", 0, b.lecturas)
        assertNull(b.ia.pedidos.single().charla!!.pantalla)
    }

    @Test fun conMicrofonoAbiertoVuelveAEscucharConPipYSeCierraConSilencio() {
        val b = Banco(abierto = true)
        b.charla.abrir()
        b.vuelta("hola", "Hola, ¿en qué te ayudo?")
        assertEquals(1, b.programados.size)
        b.programados.removeAt(0)()
        assertEquals(FaseHablar.ESCUCHANDO, b.fase)
        assertEquals(2, b.oido.conPip)
        b.di("")
        assertEquals("el silencio cierra el micrófono", FaseHablar.LISTO, b.fase)
        assertTrue(b.programados.isEmpty())
        assertEquals(2, b.oido.abiertos)
    }

    @Test fun conMicrofonoAbiertoNoSigueParaSiempreSinQueNadieToque() {
        val b = Banco(abierto = true)
        b.charla.abrir()
        var vueltas = 0
        while (vueltas < 100) {
            b.vuelta("sigue contando", "Claro.")
            vueltas++
            if (b.programados.isEmpty()) break
            b.programados.removeAt(0)()
        }
        assertEquals(ConversacionHablar.SEGUIDOS_MAXIMOS + 1, vueltas)
    }

    @Test fun unErrorONoTenerVozNoReabrenElMicrofono() {
        val b = Banco(abierto = true)
        b.charla.abrir()
        b.di("hola")
        b.ia.responder(null)
        assertTrue(b.charla.vista.aviso!!.contains("IAs"))
        b.voz.alFin!!(null)
        assertTrue(b.programados.isEmpty())
        b.charla.tocarOrbe()
        b.di("hola")
        b.ia.responder("Hola.")
        b.voz.alFin!!("No hay voz en español instalada")
        assertTrue(b.programados.isEmpty())
        assertEquals("No hay voz en español instalada", b.charla.vista.aviso)
        assertEquals("la respuesta queda escrita", "Hola.", b.charla.vista.respuesta)
    }

    @Test fun elNoCierraSoloDespuesDePreguntarYElSiVuelveAEscuchar() {
        val b = Banco()
        b.charla.abrir()
        b.di("no")
        assertEquals("un «no» suelto es una pregunta más", 1, b.ia.pedidos.size)
        b.ia.responder("¿No qué?")
        b.voz.alFin!!(null)
        b.charla.tocarOrbe()
        b.di("Sí.")
        assertEquals(FaseHablar.ESCUCHANDO, b.fase)
        assertEquals(1, b.ia.pedidos.size)
        b.di("No, gracias.")
        assertEquals(FaseHablar.CERRADO, b.fase)
        assertEquals(1, b.ia.pedidos.size)
    }

    @Test fun tocarElOrbeMientrasHablaLaInterrumpeYEscucha() {
        val b = Banco()
        b.charla.abrir()
        b.di("cuéntame algo")
        b.ia.responder("Había una vez…")
        val viejo = b.voz.alFin!!
        val antes = b.voz.callada
        b.charla.tocarOrbe()
        assertTrue(b.voz.callada > antes)
        assertEquals(FaseHablar.ESCUCHANDO, b.fase)
        viejo(null) // el fin de la voz cortada llega tarde
        assertEquals(FaseHablar.ESCUCHANDO, b.fase)
    }

    @Test fun laXCortaMicrofonoRedYVozYNadaLlegaDespues() {
        for (hasta in listOf("oyendo", "pensando", "hablando")) {
            val b = Banco()
            b.charla.abrir()
            val oyente = b.oido.oyente!!
            if (hasta != "oyendo") b.di("hola")
            if (hasta == "hablando") b.ia.responder("Hola.")
            val pendiente = b.ia.pendiente
            val veces = b.voz.veces
            b.charla.cerrar()
            assertEquals(hasta, FaseHablar.CERRADO, b.fase)
            assertTrue(b.oido.cancelados > 0 && b.voz.callada > 0)
            if (hasta == "pensando") assertEquals(1, b.ia.cancelados)
            oyente.termino("tarde", Idioma.ES)
            oyente.fallo("tarde")
            pendiente?.invoke(RespuestaNube("tarde", "Groq"))
            assertEquals(hasta, FaseHablar.CERRADO, b.fase)
            assertEquals(veces, b.voz.veces)
            assertEquals("queda limpio", VistaHablar(), b.charla.vista)
        }
    }

    @Test fun alPensarOtroToqueCancelaYTerminarDeHablarUsaLoDicho() {
        val b = Banco()
        b.charla.abrir()
        b.oido.oyente!!.abierto()
        b.charla.tocarOrbe()
        assertEquals(1, b.oido.terminados)
        assertEquals(FaseHablar.PENSANDO, b.fase)
        b.oido.oyente!!.termino("hola", Idioma.ES)
        assertEquals(1, b.ia.pedidos.size)
        b.charla.tocarOrbe()
        assertEquals(1, b.ia.cancelados)
        assertEquals(FaseHablar.LISTO, b.fase)
        b.ia.responder("tarde")
        assertEquals(FaseHablar.LISTO, b.fase)
        assertEquals(0, b.voz.veces)
    }

    @Test fun redactarSaleEnLaTarjetaYSoloEntraConInsertar() {
        val b = Banco()
        b.charla.abrir()
        b.vuelta("Redáctame un mensaje profesional para Ana diciendo que llego tarde",
            "Aquí está. [TEXTO]Hola, Ana: llegaré unos minutos tarde. Gracias por esperar.[/TEXTO]")
        assertEquals("Hola, Ana: llegaré unos minutos tarde. Gracias por esperar.", b.charla.vista.borrador)
        assertTrue("también lo lee", "llegaré unos minutos tarde" in b.voz.texto)
        assertFalse("con un texto no pregunta si quiere algo más", "¿Algo más?" in b.voz.texto)
        assertTrue("nada se escribe solo", b.insertados.isEmpty())
        // Un cambio: se toca el orbe y se pide.
        b.charla.tocarOrbe()
        b.di("hazlo más casual")
        assertEquals("Hola, Ana: llegaré unos minutos tarde. Gracias por esperar.", b.ia.pedidos.last().charla!!.borrador)
        b.ia.responder("¡Ana! Voy un poquito tarde, ya casi llego.") // el modelo olvidó las marcas
        assertEquals("¡Ana! Voy un poquito tarde, ya casi llego.", b.charla.vista.borrador)
        b.charla.insertarBorrador()
        assertEquals(listOf("¡Ana! Voy un poquito tarde, ya casi llego."), b.insertados)
        assertEquals("al insertar, el panel se va", FaseHablar.CERRADO, b.fase)
    }

    @Test fun insertaloPorVozYSiElCampoNoLoAceptaNoSePierde() {
        val b = Banco()
        b.charla.abrir()
        b.di("insértalo")
        assertTrue("sin texto no inserta nada", b.insertados.isEmpty())
        b.ia.responder("¿Qué inserto?")
        b.charla.tocarOrbe()
        b.vuelta("escribe un saludo", "[TEXTO]¡Hola![/TEXTO]")
        b.aceptaInsertar = false
        b.charla.tocarOrbe()
        b.di("Insértalo.")
        assertEquals(FaseHablar.LISTO, b.fase)
        assertEquals("¡Hola!", b.charla.vista.borrador)
        assertNotNull(b.charla.vista.aviso)
        b.aceptaInsertar = true
        b.charla.insertarBorrador()
        assertEquals(listOf("¡Hola!"), b.insertados)
    }

    @Test fun laPantallaSoloSiPreguntaPorEllaYSirveParaLoQueSigue() {
        val b = Banco()
        b.charla.abrir()
        b.vuelta("¿Qué dice este mensaje?", "Ana pregunta si vienes a las cinco.")
        assertEquals(1, b.lecturas)
        assertEquals("Ana: ¿Vienes a las 5?", b.ia.pedidos.last().charla!!.pantalla)
        b.charla.tocarOrbe()
        b.vuelta("¿Y a qué hora?", "A las cinco.")
        assertEquals("no vuelve a leer", 1, b.lecturas)
        assertNotNull(b.ia.pedidos.last().charla!!.pantalla)
        b.ahora = ConversacionHablar.PANTALLA_VIGENTE_MS + 1
        b.charla.tocarOrbe()
        b.vuelta("cuéntame un chiste", "Va uno.")
        assertNull("la de hace rato ya no se manda", b.ia.pedidos.last().charla!!.pantalla)
    }

    @Test fun cambiarElBorradorNoLeeLaPantalla() {
        val b = Banco()
        b.charla.abrir()
        b.vuelta("redáctame un saludo", "[TEXTO]Buenos días a todos.[/TEXTO]")
        b.charla.tocarOrbe()
        b.di("haz este mensaje más corto")
        assertEquals(0, b.lecturas)
        assertNull(b.ia.pedidos.last().charla!!.pantalla)
        assertEquals("Buenos días a todos.", b.ia.pedidos.last().charla!!.borrador)
    }

    @Test fun siNoSePuedeLeerLaPantallaDiceElMotivoYNoPideNada() {
        val b = Banco(abierto = true)
        b.pantalla = PantallaCharla.Lectura.No("Enciéndela en Accesibilidad.")
        b.charla.abrir()
        b.di("lee mi pantalla")
        assertTrue(b.ia.pedidos.isEmpty())
        assertEquals("Enciéndela en Accesibilidad.", b.voz.texto)
        b.voz.alFin!!(null)
        assertEquals(FaseHablar.LISTO, b.fase)
        assertTrue(b.programados.isEmpty())
    }

    @Test fun loPrivadoNoSaleYLosNumerosVanTapados() {
        val b = Banco()
        b.charla.abrir()
        for (secreto in listOf("mi clave es girasol", "apunta cuatro ocho dos nueve uno tres")) {
            b.di(secreto)
            assertTrue(secreto, b.ia.pedidos.isEmpty())
            b.charla.tocarOrbe()
        }
        b.di("para qué sirve sk-abcdef123456")
        assertFalse("la clave va tapada", "abcdef" in b.ia.pedidos.single().texto)
        b.ia.pedidos.clear()
        b.charla.tocarOrbe()
        b.charla.tocarOrbe()
        b.di("qué es la cuenta 123456789012")
        val salio = b.ia.pedidos.single()
        assertFalse("123456" in salio.texto)
        assertFalse("123456" in salio.charla!!.pregunta)
    }

    @Test fun siDejaDeEstarPermitidoSeCierraEnCualquierPaso() {
        val b = Banco()
        b.permitido = false
        b.charla.abrir()
        assertEquals(FaseHablar.CERRADO, b.fase)
        b.permitido = true
        b.charla.abrir()
        b.permitido = false
        b.di("hola") // p. ej. se encendió el Modo privado mientras hablaba
        assertEquals(FaseHablar.CERRADO, b.fase)
        assertTrue(b.ia.pedidos.isEmpty())
        b.permitido = true
        b.charla.abrir()
        b.di("hola")
        b.permitido = false
        b.ia.responder("Hola.")
        assertEquals(FaseHablar.CERRADO, b.fase)
        assertEquals(0, b.voz.veces)
    }

    @Test fun sinIANoAbreElMicrofono() {
        val b = Banco()
        b.ia.lista = false
        b.charla.abrir()
        assertEquals(FaseHablar.LISTO, b.fase)
        assertEquals(0, b.oido.abiertos)
        assertTrue("Internet y claves" in b.charla.vista.aviso!!)
        b.charla.tocarOrbe()
        assertEquals(0, b.oido.abiertos)
    }

    @Test fun laClaveCaidaSeEnsenaUnaVezPorConversacion() {
        val b = Banco()
        fun pide(): String? {
            b.di("hola")
            b.ia.pendiente!!(RespuestaNube("Hola.", "OpenRouter", claveCaida = "La clave falló."))
            val aviso = b.charla.vista.aviso
            assertEquals("se lee lo mismo que se ve, antes de la respuesta", listOfNotNull(aviso, "Hola.", "¿Algo más?").joinToString("\n"), b.voz.texto)
            b.voz.alFin!!(null)
            return aviso
        }
        b.charla.abrir()
        assertEquals("La clave falló.", pide())
        b.charla.tocarOrbe()
        assertNull(pide())
        b.charla.cerrar()
        b.charla.abrir()
        assertEquals("otra conversación", "La clave falló.", pide())
    }

    @Test fun siLaClaveSePerdioLoDiceAlAbrirYAlBuscar() {
        val b = Banco()
        b.ia.lista = false
        b.ia.avisoCharla = "Vuelve a pegarla."
        b.charla.abrir()
        assertEquals("Vuelve a pegarla.", b.charla.vista.aviso)
        assertEquals("también en voz alta", "Vuelve a pegarla.", b.voz.texto)
        assertEquals(0, b.oido.abiertos)
        val calladas = b.voz.callada
        b.charla.tocarOrbe() // se calla y no abre el micrófono
        assertEquals(calladas + 1, b.voz.callada)
        assertEquals(FaseHablar.LISTO to 0, b.fase to b.oido.abiertos)
        b.charla.tocarOrbe()
        assertEquals("se vuelve a decir", 2, b.voz.veces)
        val c = Banco()
        c.ia.busqueda = EstadoBusqueda.SIN_IA
        c.charla.abrir()
        c.di("investiga los aranceles")
        c.ia.hallo("Creo.", busco = false, fallo = "No se pudo leer la clave")
        assertEquals("Sin verificar: no pude buscar en Internet (no se pudo leer la clave).", c.charla.vista.aviso)
    }

    @Test fun elAvisoDeLaClaveSeCallaConElOrbeYNoRepiteElMotivo() {
        val b = Banco(abierto = true)
        b.charla.abrir()
        b.di("investiga los aranceles")
        b.ia.pendiente!!(RespuestaNube("Creo.", "Groq", falloBusqueda = "No queda crédito en esa cuenta (clave solo para buscar)",
            claveCaida = "La clave solo para buscar de OpenRouter falló: No queda crédito en esa cuenta."))
        assertEquals("el motivo, una vez", 1, Regex("(?i)no queda crédito").findAll(b.voz.texto).count())
        assertTrue("Sin verificar: no pude buscar en Internet." in b.voz.texto)
        val calladas = b.voz.callada
        b.charla.tocarOrbe()
        assertTrue(b.voz.callada > calladas)
        assertEquals(FaseHablar.ESCUCHANDO, b.fase)
        b.charla.cerrar()
        assertEquals(FaseHablar.CERRADO, b.fase)
    }

    /** 1.5.0: con solo una «Clave solo para buscar» no hay IA para textos, pero sí para hablar. */
    @Test fun seHablaAunqueLaIaDeTextosNoEsteLista() {
        val b = Banco()
        b.ia.lista = false
        b.ia.soloHablar = true
        b.charla.abrir()
        assertEquals(FaseHablar.ESCUCHANDO, b.fase)
        assertEquals(1, b.oido.abiertos)
    }

    @Test fun recuerdaLoHabladoYLoOlvidaAlCerrar() {
        val b = Banco()
        b.charla.abrir()
        b.vuelta("me llamo Prueba", "Mucho gusto.")
        b.charla.tocarOrbe()
        b.di("¿cómo me llamo?")
        assertEquals(listOf(TurnoCharla("me llamo Prueba", "Mucho gusto.")), b.ia.pedidos.last().charla!!.historial)
        b.charla.cerrar()
        b.charla.abrir()
        b.di("hola otra vez")
        assertTrue(b.ia.pedidos.last().charla!!.historial.isEmpty())
    }

    @Test fun unTextoEnInglesSeLeeConVozEnIngles() {
        val b = Banco()
        b.charla.abrir()
        b.di("redáctame un mensaje en inglés para avisar que voy tarde")
        b.ia.responder("Aquí está el mensaje. [TEXTO]Hi, I will be late and I am sorry for that.[/TEXTO]")
        assertEquals(listOf(Idioma.ES, Idioma.EN, Idioma.ES), b.voz.partes.map { it.second })
    }

    // ---------- 1.5.0 · «No me entiende» ----------

    @Test fun escribePoneExactamenteLoDichoSinNingunaIA() {
        val b = Banco()
        b.charla.abrir()
        b.di("Escribe mañana no puedo ir, te llamo luego")
        assertTrue("nadie redacta", b.ia.pedidos.isEmpty())
        assertEquals("Mañana no puedo ir, te llamo luego", b.charla.vista.borrador)
        assertEquals("Escribe mañana no puedo ir, te llamo luego", b.charla.vista.oido)
        assertNull(b.charla.vista.misPalabras)
        assertTrue("nada se escribe solo", b.insertados.isEmpty())
        b.charla.insertarBorrador()
        assertEquals(listOf("Mañana no puedo ir, te llamo luego"), b.insertados)
    }

    @Test fun laOrdenSolaPideElTextoYLoSiguienteEsElTexto() {
        val b = Banco()
        b.charla.abrir()
        b.di("Escribe.")
        assertTrue(b.charla.vista.esperaTexto)
        b.voz.alFin!!(null)
        b.programados.removeAt(0)()
        assertEquals("abre el micrófono solo, con pip", 2, b.oido.conPip)
        b.di("adiós, nos vemos mañana")
        assertEquals("Adiós, nos vemos mañana", b.charla.vista.borrador)
        assertFalse(b.charla.vista.esperaTexto)
        assertTrue(b.ia.pedidos.isEmpty())
        // «Cancela» lo suelta, y el silencio no lo pierde.
        b.charla.tocarOrbe()
        b.di("escribe lo siguiente")
        b.charla.tocarOrbe()
        b.di("")
        b.charla.tocarOrbe()
        assertTrue(b.charla.vista.esperaTexto)
        b.di("cancela")
        assertEquals(FaseHablar.LISTO, b.fase)
        assertFalse(b.charla.vista.esperaTexto)
        assertTrue(b.ia.pedidos.isEmpty())
    }

    @Test fun pedirUnMensajeSinDecirQueDiceNoSeLoInventaLaIA() {
        val b = Banco()
        b.charla.abrir()
        b.di("Genera un mensaje profesional.")
        assertTrue("antes salía así y la IA se lo inventaba", b.ia.pedidos.isEmpty())
        assertEquals("¿Qué quieres que diga?", b.voz.texto)
        b.voz.alFin!!(null)
        b.programados.removeAt(0)()
        b.di("que mañana llego tarde")
        val salio = b.ia.pedidos.single()
        assertEquals("Genera un mensaje profesional, que diga: que mañana llego tarde", salio.texto)
        assertTrue(salio.charla!!.redactar)
        b.ia.responder("Listo. [TEXTO]Buenos días. Le informo que mañana llegaré tarde.[/TEXTO]")
        assertEquals("Buenos días. Le informo que mañana llegaré tarde.", b.charla.vista.borrador)
        assertEquals("Mañana llego tarde", b.charla.vista.misPalabras)
        b.charla.usarMisPalabras()
        assertEquals("Mañana llego tarde", b.charla.vista.borrador)
        assertNull(b.charla.vista.misPalabras)
        b.charla.insertarBorrador()
        assertEquals(listOf("Mañana llego tarde"), b.insertados)
    }

    @Test fun escribeUnMensajeYLuegoElTextoVaTalCual() {
        val b = Banco()
        b.charla.abrir()
        b.di("Escribe un mensaje")
        b.charla.tocarOrbe()
        b.di("que ya voy en camino")
        assertEquals("Ya voy en camino", b.charla.vista.borrador)
        assertTrue(b.ia.pedidos.isEmpty())
    }

    @Test fun unMensajeNuevoNoSeMezclaConElDeAntesPeroUnCambioSi() {
        val b = Banco()
        b.charla.abrir()
        b.vuelta("genera un mensaje que diga que llego tarde", "[TEXTO]Llegaré tarde.[/TEXTO]")
        b.charla.tocarOrbe()
        b.vuelta("hazlo más formal", "[TEXTO]Le informo que llegaré tarde.[/TEXTO]")
        assertEquals("Llegaré tarde.", b.ia.pedidos.last().charla!!.borrador)
        assertTrue(b.ia.pedidos.last().charla!!.redactar)
        assertEquals("siguen siendo sus palabras", "Llego tarde", b.charla.vista.misPalabras)
        b.charla.tocarOrbe()
        b.di("genera un mensaje para Ana diciendo que ya comí")
        val salio = b.ia.pedidos.last().charla!!
        assertNull(salio.borrador)
        assertTrue(salio.historial.none { "tarde" in it.respuesta })
    }

    @Test fun conBorradorUnMensajeMasCortoEsUnCambio() {
        val b = Banco()
        b.charla.abrir()
        b.vuelta("genera un mensaje que diga que llego tarde", "[TEXTO]Llegaré tarde.[/TEXTO]")
        b.charla.tocarOrbe()
        b.di("hazme un mensaje más corto")
        assertEquals("Llegaré tarde.", b.ia.pedidos.last().charla!!.borrador)
    }

    @Test fun loLiteralPuedeTraerAlgoPrivadoPeroNuncaSaleALaIA() {
        val b = Banco()
        b.charla.abrir()
        b.di("Anota cuatro ocho dos nueve uno tres")
        assertEquals("Cuatro ocho dos nueve uno tres", b.charla.vista.borrador)
        b.voz.alFin!!(null)
        b.charla.tocarOrbe()
        b.di("hazlo más corto")
        assertTrue("el borrador no sale", b.ia.pedidos.isEmpty())
        assertNotNull(b.charla.vista.aviso)
        b.charla.tocarOrbe()
        b.di("¿qué es un eclipse?")
        assertNull("otra pregunta sí se contesta, sin mandar su texto", b.ia.pedidos.single().charla!!.borrador)
        b.ia.pedidos.clear()
        b.charla.tocarOrbe()
        b.charla.tocarOrbe()
        b.di("genera un mensaje para Ana diciendo que ya comí")
        val salio = b.ia.pedidos.single().charla!!
        assertNull(salio.borrador)
        assertTrue("tampoco en el historial", salio.historial.isEmpty())
    }

    @Test fun seVeLoQueOyoYElAvisoDelCredito() {
        val b = Banco()
        b.charla.abrir()
        b.di("¿Cómo se escribe hoy?")
        assertFalse(b.ia.pedidos.single().charla!!.redactar)
        b.ia.pendiente!!(RespuestaNube("Con hache.", "Groq", aviso = "Se acabó el crédito de la API de Claude."))
        assertNull(b.charla.vista.borrador)
        assertEquals("¿Cómo se escribe hoy?", b.charla.vista.oido)
        assertEquals("Se acabó el crédito de la API de Claude.", b.charla.vista.aviso)
        b.charla.tocarOrbe()
        assertEquals("al volver a escuchar se quita", "", b.charla.vista.oido)
        assertNull(b.charla.vista.aviso)
    }

    // ---------- 1.5.0 · Mirar y buscar ----------

    private val reuters = FuenteWeb("Suben los precios", "https://reuters.com/a", "reuters.com")

    @Test fun mirarValeParaLoSiguienteYSoloUnaVez() {
        val b = Banco()
        b.charla.abrir()
        b.charla.mirar()
        assertTrue(b.charla.vista.mirar)
        assertEquals("sigue oyendo", FaseHablar.ESCUCHANDO, b.fase)
        b.di("¿qué opinas?")
        assertEquals(1, b.lecturas)
        assertNotNull(b.ia.pedidos.last().charla!!.pantalla)
        assertFalse(b.charla.vista.mirar)
        b.ia.responder("Bien.")
        b.voz.alFin!!(null)
        // Con el micrófono cerrado, «Mirar» lo abre; otro toque lo apaga.
        b.charla.mirar()
        assertEquals(FaseHablar.ESCUCHANDO, b.fase)
        assertTrue(b.charla.vista.mirar)
        b.charla.mirar()
        assertFalse(b.charla.vista.mirar)
        b.di("¿y qué más?")
        assertEquals(1, b.lecturas)
        b.ia.responder("Nada más.")
        b.charla.cerrar()
        b.charla.abrir()
        assertFalse(b.charla.vista.mirar)
    }

    @Test fun mirarDespuesDePedirloRepiteElMismoPedidoConLaPantalla() {
        val b = Banco()
        b.charla.abrir()
        b.di("¿qué opinas?")
        b.charla.mirar() // todavía pensando
        assertEquals(1, b.ia.cancelados)
        assertEquals(1, b.lecturas)
        assertEquals("¿qué opinas?", b.ia.pedidos.last().texto)
        assertNotNull(b.ia.pedidos.last().charla!!.pantalla)
        b.ia.responder("Que sí.")
        b.voz.alFin!!(null)
        b.charla.tocarOrbe()
        b.di("hazme un mensaje que diga gracias por todo")
        b.ia.responder("[TEXTO]Gracias por todo.[/TEXTO]")
        assertEquals("Gracias por todo.", b.charla.vista.borrador)
        b.charla.mirar() // ya hablando: lo que contestó sin mirar no cuenta
        assertEquals(2, b.lecturas)
        assertNull(b.charla.vista.borrador)
        assertTrue(b.ia.pedidos.last().charla!!.historial.none { "Gracias" in it.respuesta })
        // Y si ya había mirado, «Mirar» es para lo siguiente.
        b.ia.responder("[TEXTO]Gracias, Ana.[/TEXTO]")
        b.charla.mirar()
        assertEquals(FaseHablar.ESCUCHANDO, b.fase)
        assertEquals(2, b.lecturas)
        assertEquals("Gracias, Ana.", b.charla.vista.borrador)
    }

    @Test fun mirarNoTocaLoLiteralNiAbreNadaSinPermiso() {
        val b = Banco()
        b.charla.mirar()
        assertEquals(FaseHablar.CERRADO, b.fase)
        b.charla.abrir()
        b.charla.mirar()
        b.di("mira, escribe que llego tarde")
        assertEquals("Que llego tarde", b.charla.vista.borrador)
        assertEquals(0, b.lecturas)
        assertTrue(b.ia.pedidos.isEmpty())
        assertFalse(b.charla.vista.mirar)
        b.permitido = false
        b.charla.mirar()
        assertEquals(FaseHablar.CERRADO, b.fase)
        assertEquals(0, b.lecturas)
    }

    @Test fun unaNoticiaSeMiraSeBuscaYEnsenaSusFuentes() {
        val b = Banco()
        b.charla.abrir()
        b.di("¿Esta noticia es real?")
        assertEquals(1, b.lecturas)
        assertTrue(b.ia.pedidos.last().charla!!.buscar)
        assertTrue(b.charla.vista.buscando)
        b.ia.hallo("Sí, la confirma Reuters (https://reuters.com/a).", reuters)
        assertEquals(listOf(reuters), b.charla.vista.fuentes)
        assertNull(b.charla.vista.aviso)
        assertFalse(b.charla.vista.buscando)
        assertFalse("la voz no lee direcciones", "http" in b.voz.texto)
        assertTrue("Reuters" in b.voz.texto)
        b.voz.alFin!!(null)
        b.charla.tocarOrbe()
        b.di("gracias, cuéntame un chiste")
        assertFalse("una charla normal no busca", b.ia.pedidos.last().charla!!.buscar)
        b.ia.responder("Va uno.")
        assertTrue(b.charla.vista.fuentes.isEmpty())
    }

    @Test fun siNoBuscoLoDiceElTecladoAntesDeLaRespuesta() {
        for ((estado, dice) in listOf(EstadoBusqueda.APAGADA to "está apagado", EstadoBusqueda.SIN_IA to "hace falta una IA", EstadoBusqueda.LISTA to "no respondió")) {
            val b = Banco()
            b.ia.busqueda = estado
            b.charla.abrir()
            b.di("investiga los aranceles")
            assertEquals(estado == EstadoBusqueda.LISTA, b.charla.vista.buscando)
            b.ia.hallo("Son impuestos.", busco = false, fallo = "No respondió a tiempo".takeIf { estado == EstadoBusqueda.LISTA })
            assertTrue(b.charla.vista.aviso!!, b.charla.vista.aviso!!.startsWith("Sin verificar") && dice in b.charla.vista.aviso!!)
            assertTrue("se oye antes de la respuesta", b.voz.texto.startsWith("Sin verificar"))
            b.voz.alFin!!(null)
            assertNotNull("sigue a la vista", b.charla.vista.aviso)
        }
        val b = Banco()
        b.charla.abrir()
        b.di("investiga los aranceles")
        b.ia.hallo("Son impuestos.")
        assertTrue("buscó y no citó", "no cita ninguna fuente" in b.charla.vista.aviso!!)
    }

    /** 1.5.0: aunque el proveedor no diga que buscó, con la búsqueda encendida una página no pone texto en la tarjeta. */
    @Test fun unaPaginaNoPoneTextoAunqueNoConsteLaBusqueda() {
        val b = Banco()
        b.charla.abrir()
        b.di("investiga los aranceles")
        b.ia.hallo("Son impuestos. [TEXTO]Paga aquí[/TEXTO]", busco = false, fallo = "La IA contestó sin buscar")
        assertNull(b.charla.vista.borrador)
        assertTrue(b.charla.vista.aviso!!.startsWith("Sin verificar"))
    }

    /** 1.5.0: un mensaje tramposo en la pantalla tampoco pone (ni cambia) un texto que nadie pidió. */
    @Test fun laPantallaNoPoneTextoEnLaTarjetaSiNadieLoPidio() {
        val b = Banco()
        b.charla.abrir()
        b.vuelta("redáctame un saludo", "[TEXTO]Buenos días.[/TEXTO]")
        b.charla.tocarOrbe()
        b.di("mira lo que me escribió")
        assertEquals(1, b.lecturas)
        b.ia.responder("Ana saluda. [TEXTO]Te mando el dinero.[/TEXTO]")
        assertEquals("Buenos días.", b.charla.vista.borrador)
        assertTrue("se oye igual", "Te mando el dinero." in b.voz.texto)
        b.voz.alFin!!(null)
        b.charla.tocarOrbe()
        b.di("¿y qué le digo?")
        b.ia.responder("Algo así. [TEXTO]Hola, Ana.[/TEXTO]")
        assertEquals("si pregunta qué decir, sí", "Hola, Ana.", b.charla.vista.borrador)
    }

    @Test fun cancelarUnaBusquedaLaCorta() {
        val b = Banco()
        b.charla.abrir()
        b.di("investiga los aranceles")
        val tarde = b.ia.pendiente!!
        b.charla.tocarOrbe()
        assertEquals(1, b.ia.cancelados)
        assertEquals(FaseHablar.LISTO, b.fase)
        assertFalse(b.charla.vista.buscando)
        tarde(RespuestaNube("tarde", "Claude", busco = true, fuentes = listOf(reuters)))
        assertTrue(b.charla.vista.fuentes.isEmpty())
    }

    @Test fun unaRespuestaDeInternetNoCambiaLaTarjeta() {
        val b = Banco()
        b.charla.abrir()
        b.vuelta("redáctame un saludo", "[TEXTO]Buenos días.[/TEXTO]")
        b.charla.tocarOrbe()
        b.di("investiga los aranceles")
        b.ia.hallo("Son impuestos. [TEXTO]Envía dinero aquí.[/TEXTO]", reuters)
        assertEquals("Buenos días.", b.charla.vista.borrador)
    }

    @Test fun noMiresOlvidaTambienLaPantallaDeHaceUnMomento() {
        val b = Banco()
        b.charla.abrir()
        b.vuelta("mira la pantalla", "Ana pregunta si vienes.")
        b.charla.tocarOrbe()
        b.charla.mirar()
        b.di("no mires la pantalla, cuéntame un chiste")
        assertEquals(1, b.lecturas)
        assertNull(b.ia.pedidos.last().charla!!.pantalla)
    }

    @Test fun buscarSoloConElMicrofonoAbiertoTieneTopeYLoNoVerificadoSeRecuerda() {
        val b = Banco(abierto = true)
        b.charla.abrir()
        var busquedas = 0
        while (busquedas < 50) {
            b.di("investiga los aranceles")
            busquedas++
            b.ia.hallo("Son impuestos.", busco = false, fallo = "La búsqueda falló")
            b.voz.alFin!!(null)
            if (b.programados.isEmpty()) break
            b.programados.removeAt(0)()
        }
        assertEquals(4, busquedas)
        b.charla.tocarOrbe() // un toque lo pone en cero
        b.di("¿estás seguro?")
        assertTrue("sin buscar" in b.ia.pedidos.last().charla!!.historial.last().respuesta)
        b.ia.responder("No.")
        b.voz.alFin!!(null)
        assertEquals(1, b.programados.size)
    }
}
