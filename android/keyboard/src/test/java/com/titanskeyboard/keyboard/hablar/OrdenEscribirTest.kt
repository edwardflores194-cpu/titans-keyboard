package com.titanskeyboard.keyboard.hablar

import com.titanskeyboard.keyboard.Idioma
import org.junit.Assert.*
import org.junit.Test

/** 1.5.0 · «Escribe…» es literal, «genera un mensaje…» se redacta y una pregunta sigue siendo pregunta. Datos inventados. */
class OrdenEscribirTest {
    private fun literal(t: String, borrador: Boolean = false) = OrdenEscribir.literal(t, borrador)?.texto

    @Test fun loLiteralEsExactamenteLoDichoTrasLaOrden() {
        val casos = mapOf(
            "Escribe voy llegando tarde" to "Voy llegando tarde",
            "escribe: Hola, Ana, ¿cómo estás?" to "Hola, Ana, ¿cómo estás?",
            "Oye, escribe lo siguiente: mañana no abrimos." to "Mañana no abrimos.",
            "Escribe lo siguiente ya salí para allá" to "Ya salí para allá",
            "Anota comprar leche, pan y café" to "Comprar leche, pan y café",
            "Pon ya voy en camino" to "Ya voy en camino",
            "Por favor, escribe la carta llegó ayer" to "La carta llegó ayer",
            "Necesito que escribas ya terminé el trabajo" to "Ya terminé el trabajo",
            "Escribe esto es una prueba" to "Esto es una prueba",
            "Escribe esto: es una prueba" to "Es una prueba",
            "Escribe este mensaje, ya voy en camino" to "Ya voy en camino",
            "Escribe Juan es muy profesional" to "Juan es muy profesional",
            "Escribe un mensaje que diga ya salí de la casa" to "Ya salí de la casa",
            "Escribe un mensaje para Ana que diga: te llamo luego" to "Te llamo luego",
            "Escribe www.ejemplo.com" to "www.ejemplo.com",
            "Escribe ¿vienes hoy?" to "¿Vienes hoy?",
            "Escribe a las cinco llego" to "A las cinco llego",
            "Write I am on my way" to "I am on my way",
            "Type see you tomorrow" to "See you tomorrow",
        )
        for ((dicho, esperado) in casos) assertEquals(dicho, esperado, literal(dicho))
    }

    @Test fun revisionElTextoNoSeTomaPorUnaOrden() {
        val casos = mapOf(
            "Escribe gracias por tu respuesta amable" to "Gracias por tu respuesta amable",
            "Escribe te mando la carta formal mañana" to "Te mando la carta formal mañana",
            "Escribe lo siguiente: recibí tu correo formal de ayer" to "Recibí tu correo formal de ayer",
            "Escribe exactamente: necesito un mensaje profesional" to "Necesito un mensaje profesional",
            "Escribe esto tal cual: hazlo profesionalmente" to "Hazlo profesionalmente",
            "Ok, escribe, necesito que me envíes un mensaje cuando llegues" to "Necesito que me envíes un mensaje cuando llegues",
            "Escribe un mensaje: ya voy en camino" to "Ya voy en camino",
            "Escribe un mensaje, ya voy en camino" to "Ya voy en camino",
            "Escribe el mensaje: ya voy" to "Ya voy",
            "Escribe lo que te voy a decir ya voy en camino" to "Ya voy en camino",
            "Escribe que tengas buen día" to "Que tengas buen día",
            "Escribe algo" to "",
        )
        for ((dicho, esperado) in casos) assertEquals(dicho, esperado, literal(dicho))
        for (t in listOf("escribe un mensaje, que sea corto, diciendo que ya voy", "escribe un correo, de manera profesional, avisando que no voy", "escribe un mensaje para Ana, dile que ya voy",
            "escribe un mensaje, dile que ya voy", "escribe un mensaje profesional: llego tarde", "escribe lo siguiente de manera profesional: no puedo ir", "escribe lo siguiente, no puedo ir, de manera profesional",
            "pon el volumen más alto", "pon las noticias", "put on some music")) assertNull(t, literal(t))
        for (t in listOf("pon también que llevo la comida", "escribe al final gracias", "pon que llego a las 5 en vez de las 4")) {
            assertNotNull(t, literal(t))
            assertNull("con un borrador es un cambio", literal(t, true))
            assertTrue(t, ReglasHablar.pideCambio(t))
        }
        assertFalse(ReglasHablar.pideCambio("¿también abren los domingos?"))
    }

    @Test fun revisionSoloSeQuitaElQueQueSobra() {
        for (t in listOf("Qué tal, cómo estás", "Qué bueno verte", "Que tengas buen día", "Que Dios te bendiga", "Que te vaya bien", "That is fine")) assertEquals(t, OrdenEscribir.sinQue(t))
        assertEquals("Ya voy", OrdenEscribir.sinQue("que ya voy"))
        assertEquals("I am late", OrdenEscribir.sinQue("that I am late"))
        assertEquals("solo se quita la presentación", "Aquí está mi número: llámame", PromptHablar.interpretar("Aquí está mi número: llámame", true).borrador)
    }

    @Test fun laOrdenSolaEsperaElTexto() {
        for (t in listOf("Escribe", "Escribe.", "escribe lo siguiente", "Escribe lo siguiente:", "Anota esto", "Escribe, por favor", "Write"))
            assertEquals(t, "", literal(t))
    }

    @Test fun siPideRedactarOUnTonoNoEsLiteral() {
        for (t in listOf(
            "Escribe un mensaje profesional diciendo que llego tarde", "escribe un correo para mi jefe", "escríbele a Ana que ya voy",
            "escribe un poema", "escribe un saludo", "escribe de manera profesional que no puedo ir", "escribe que no puedo ir de forma amable",
            "escribe un mensaje profesional que diga no puedo ir", "escribe en inglés buenos días", "escribe algo bonito para mi mamá",
            "escribe un mensaje que diga que ya salí", "write a message to Ana", "write me a text",
        )) assertNull(t, literal(t))
        for (t in listOf("¿Cómo se escribe hoy?", "¿Quién escribe esas novelas?", "¿Puedes escribir en árabe?", "pon una alarma a las cinco", "¿qué es un eclipse?", "how do you write that"))
            assertNull(t, literal(t))
    }

    @Test fun conUnBorradorPonMasCortoHablaDeEl() {
        assertNull(literal("pon más corto", true))
        assertNull(literal("escribe más formal", true))
        assertEquals("Ya voy en camino", literal("escribe ya voy en camino", true))
    }

    @Test fun reconoceLosPedidosQueAntesNoReconocia() {
        for (t in listOf(
            "Genera un mensaje profesional diciendo que llego tarde", "genérame un mensaje", "créame un mensaje para Ana", "crea un mensaje corto para un cliente",
            "Necesito un mensaje que diga que ya salí", "necesito que me envíes un mensaje que diga que ya salí", "quiero que me generes un mensaje profesional",
            "quiero un mensaje para mi cliente", "hazme un mensaje", "envíale a Ana que ya voy", "dile a mi jefe que llego tarde", "pregúntale a Ana si viene",
            "generate a professional message", "I need a text for my boss", "tell him that I am late",
        )) assertTrue(t, ReglasHablar.pideRedactar(t))
        for (t in listOf("¿qué genera un mensaje de error?", "¿cómo hacer una carta de presentación?", "¿quién creó la bandera?", "necesito entender una carta del banco",
            "quiero saber cuánto pesa la Luna", "¿cómo se escribe hoy?", "crea que sí")) assertFalse(t, ReglasHablar.pideRedactar(t))
    }

    @Test fun siNoDijoQueDebeDecirSePregunta() {
        for (t in listOf("Genera un mensaje", "hazme un mensaje profesional", "Necesito que me envíes un mensaje.", "créame un mensaje para Ana", "genera un mensaje profesional para mi jefe",
            "escribe un mensaje", "redáctame un correo profesional", "write a message")) assertTrue(t, OrdenEscribir.faltaQueDecir(t))
        for (t in listOf("genera un mensaje diciendo que llego tarde", "hazme un mensaje para felicitar a mi hermano", "un mensaje para Ana que ya voy", "escribe un poema sobre el mar",
            "hazlo más corto", "redáctame un saludo", "¿qué es un eclipse?", "genera un mensaje profesional para mi jefe que llego tarde mañana")) assertFalse(t, OrdenEscribir.faltaQueDecir(t))
        assertTrue(OrdenEscribir.ordenLiteral("escribe un mensaje"))
        assertFalse(OrdenEscribir.ordenLiteral("escribe un mensaje profesional"))
        assertFalse(OrdenEscribir.ordenLiteral("genera un mensaje"))
    }

    @Test fun misPalabrasSonLoDichoSinLaOrden() {
        val casos = mapOf(
            "Genera un mensaje profesional diciendo que llego tarde" to "Llego tarde",
            "Necesito un mensaje que diga que ya salí, de manera profesional" to "Ya salí",
            "Hazme un mensaje para mi jefe: mañana no puedo ir" to "Mañana no puedo ir",
            "Dile a mi jefe que llego tarde" to "Llego tarde",
            "Generate a message saying that I am late" to "I am late",
        )
        for ((dicho, esperado) in casos) assertEquals(dicho, esperado, OrdenEscribir.misPalabras(dicho))
        assertEquals("si no se distingue, todo", "Escríbele a Ana", OrdenEscribir.misPalabras("escríbele a Ana"))
    }

    @Test fun loQueDebeDecirElMensajeNoPideLeerLaPantalla() {
        for (t in listOf("escribe un mensaje profesional que diga que la pantalla se rompió", "genera un mensaje diciendo que no entiendo este mensaje"))
            assertFalse(t, ReglasHablar.pideVerPantalla(t))
        for (t in listOf("redacta una respuesta a este mensaje", "contéstale que sí", "redacta una respuesta a este correo que diga que sí"))
            assertTrue(t, ReglasHablar.pideVerPantalla(t))
    }

    @Test fun elPromptProhibeInventarYQuitaLaPresentacion() {
        val pide = PedidoCharla("genera un mensaje", Idioma.ES, redactar = true)
        for (s in listOf(PromptHablar.sistema(pide), PromptHablar.sistemaCorto(pide))) {
            assertTrue(s, "SOLO lo que la persona dijo" in s)
            for (cosa in listOf("datos", "motivos", "promesas", "detalles")) assertTrue(cosa, cosa in s)
        }
        assertTrue("Ejemplo" in PromptHablar.sistema(pide))
        assertFalse("en una pregunta normal no hace falta", "Ejemplo" in PromptHablar.sistema(pide.copy(redactar = false)))
        assertEquals("Hola, Ana: ya salí.", PromptHablar.interpretar("Claro, aquí tienes el mensaje:\nHola, Ana: ya salí.", true).borrador)
        assertEquals("Hola, Ana: ya salí.", PromptHablar.interpretar("Hola, Ana: ya salí.", true).borrador)
    }

    @Test fun losDosBotonesCabenSinTaparse() {
        for (w in 300..1300 step 20) for (h in listOf(150, 190, 250, 310, 400)) for (texto in listOf(false, true)) {
            val d = DisposicionHablar.calcular(w.toFloat(), h.toFloat(), 44f, texto, true, true)
            val (a, b) = d.boton!! to d.boton2!!
            assertFalse("$w x $h", a.toca(b))
            for (c in listOf(a, b)) assertTrue("$w x $h $c", c.x >= 0f && c.derecha <= w && c.abajo <= h && (c.ancho >= 90f || w < 400 && w >= 1.5f * h))
            d.texto?.takeIf { it.alto > 0 }?.let { assertFalse(it.toca(a) || it.toca(b)) }
            if (!texto) continue
            assertFalse("$w x $h orbe", Caja(d.orbeX - d.radio, d.orbeY - d.radio, d.radio * 2, d.radio * 2).let { it.toca(a) || it.toca(b) })
        }
    }
}
