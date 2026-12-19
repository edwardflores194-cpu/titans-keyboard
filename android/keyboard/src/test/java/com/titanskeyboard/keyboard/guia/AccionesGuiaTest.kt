package com.titanskeyboard.keyboard.guia

import com.titanskeyboard.keyboard.AyudaNube
import com.titanskeyboard.keyboard.CancelarNube
import com.titanskeyboard.keyboard.Idioma
import com.titanskeyboard.keyboard.Interfaz
import com.titanskeyboard.keyboard.PedidoNube
import com.titanskeyboard.keyboard.RespuestaNube
import com.titanskeyboard.keyboard.guia.PoliticaAcciones.Motivo
import com.titanskeyboard.keyboard.guia.PoliticaAcciones.Permiso
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 1.2.0 · La guía que actúa: política (delicado y bloqueado), apps, órdenes, respuesta de la IA, ritmo y el bucle. */
class AccionesGuiaTest {
    @Before fun espanol() { Interfaz.ingles = false }

    private val whatsapp = ContextoPantalla("com.whatsapp", modoAbierto = false)
    private val whatsappAbierto = ContextoPantalla("com.whatsapp", modoAbierto = true)

    private fun boton(i: Int, t: String) = Visible(i, t, tocable = true, esCampo = false)
    private val chat = listOf(
        Visible(0, "Juan", false, false),
        boton(1, "Juan Pérez, hola, ¿cómo estás? Te mando la foto mañana temprano antes de salir", ),
        Visible(2, "Mensaje", true, true),
        boton(3, "Enviar"),
        boton(4, "Adjuntar"),
    )

    // ---------------- Política: delicado ----------------

    @Test fun lasCosasNormalesSeTocanSinPreguntar() {
        assertEquals(Permiso.LIBRE, PoliticaAcciones.tocar(chat[4], chat, whatsapp).permiso)
        assertEquals(Permiso.LIBRE, PoliticaAcciones.tocar(chat[2], chat, whatsapp).permiso) // el campo del mensaje
    }

    @Test fun enviarPreguntaEnModoSeguroYNoEnAbierto() {
        assertEquals(PoliticaAcciones.Veredicto(Permiso.PREGUNTAR, Motivo.DELICADO), PoliticaAcciones.tocar(chat[3], chat, whatsapp))
        assertEquals(Permiso.LIBRE, PoliticaAcciones.tocar(chat[3], chat, whatsappAbierto).permiso)
        for (t in listOf("Eliminar", "Borrar chat", "Confirmar", "Aceptar", "Permitir", "Cerrar sesión", "Publicar",
            "Llamar", "Send", "Delete", "Allow", "Log out", "Post", "Videollamada")) {
            assertEquals(t, Permiso.PREGUNTAR, PoliticaAcciones.porRotulo(t, false, modoAbierto = false).permiso)
        }
    }

    @Test fun unaFilaLargaDeChatNoEsUnBotonDelicado() {
        val fila = boton(1, "Ana: envíame el archivo cuando puedas, lo necesito para la reunión de mañana a las nueve")
        assertEquals(Permiso.LIBRE, PoliticaAcciones.tocar(fila, listOf(fila), whatsapp).permiso)
    }

    // ---------------- Política: siempre bloqueado (también en Modo abierto) ----------------

    @Test fun dineroSiempreBloqueado() {
        for (abierto in listOf(false, true)) {
            for (t in listOf("Pagar $20.00", "Comprar ahora", "Buy now", "Transferir", "Enviar dinero", "Send money",
                "Realizar pedido", "Donar")) {
                val v = PoliticaAcciones.porRotulo(t, false, abierto)
                assertEquals(t, PoliticaAcciones.Veredicto(Permiso.BLOQUEADO, Motivo.DINERO), v)
            }
        }
        // Una fila larga que menciona un pago también se bloquea (mejor equivocarse a favor de no tocar).
        assertEquals(Permiso.BLOQUEADO, PoliticaAcciones.porRotulo("Juan: mañana te hago el pago de la renta del mes", false, true).permiso)
    }

    @Test fun appsDeDineroSistemaYPropiaBloqueadasEnLosDosModos() {
        val algo = listOf(boton(0, "Continuar"))
        for (abierto in listOf(false, true)) {
            assertEquals(Motivo.DINERO, PoliticaAcciones.tocar(algo[0], algo, ContextoPantalla("com.chase.sig.android", abierto)).motivo)
            assertEquals(Motivo.DINERO, PoliticaAcciones.tocar(algo[0], algo, ContextoPantalla("com.squareup.cash", abierto)).motivo)
            assertEquals(Motivo.DINERO, PoliticaAcciones.tocar(algo[0], algo, ContextoPantalla("com.mibanco.app", abierto)).motivo)
            assertEquals(Motivo.SISTEMA, PoliticaAcciones.tocar(algo[0], algo, ContextoPantalla("com.android.settings", abierto)).motivo)
            assertEquals(Motivo.SISTEMA, PoliticaAcciones.tocar(algo[0], algo, ContextoPantalla("com.google.android.permissioncontroller", abierto)).motivo)
            assertEquals(Motivo.PROPIA_APP, PoliticaAcciones.tocar(algo[0], algo, ContextoPantalla("com.titanskeyboard.keyboard.app", abierto)).motivo)
            assertEquals(Permiso.BLOQUEADO, PoliticaAcciones.tocar(algo[0], algo, ContextoPantalla("", abierto)).permiso) // app desconocida
        }
        val propia = ContextoPantalla("com.otra.app", false, extra = setOf("com.otra.app"))
        assertEquals(Motivo.DINERO, PoliticaAcciones.tocar(algo[0], algo, propia).motivo) // la lista propia del usuario
    }

    @Test fun pantallasDeClaveOCodigoNuncaSeTocan() {
        val login = listOf(Visible(0, "[campo de contraseña]", true, true, sensible = true), boton(1, "Siguiente"))
        assertEquals(PoliticaAcciones.Veredicto(Permiso.BLOQUEADO, Motivo.CLAVE), PoliticaAcciones.tocar(login[1], login, whatsappAbierto))
        val codigo = listOf(Visible(0, "Ingresa el código de verificación que te enviamos", false, false), boton(1, "Verificar"))
        assertEquals(Motivo.CLAVE, PoliticaAcciones.tocar(codigo[1], codigo, whatsappAbierto).motivo)
        val pin = listOf(Visible(0, "Enter your PIN", false, false), boton(1, "OK"))
        assertEquals(Motivo.CLAVE, PoliticaAcciones.tocar(pin[1], pin, whatsapp).motivo)
        // «Pin» suelto (fijar un chat) no es una pantalla de clave.
        val fijar = listOf(boton(0, "Pin"), boton(1, "Archivo"))
        assertEquals(Permiso.LIBRE, PoliticaAcciones.tocar(fijar[1], fijar, whatsapp).permiso)
    }

    @Test fun unaPantallaDePagoBloqueaTodosSusBotones() {
        val caja = listOf(Visible(0, "Método de pago", false, false), Visible(1, "Visa", false, false), boton(2, "Continuar"))
        assertEquals(Motivo.DINERO, PoliticaAcciones.tocar(caja[2], caja, ContextoPantalla("com.amazon.mShop.android.shopping", true)).motivo)
    }

    @Test fun desinstalarYAjustesDeSeguridadBloqueados() {
        assertEquals(Motivo.DESINSTALAR, PoliticaAcciones.porRotulo("Desinstalar", false, true).motivo)
        assertEquals(Motivo.DESINSTALAR, PoliticaAcciones.porRotulo("Uninstall", false, true).motivo)
        assertEquals(Motivo.SISTEMA, PoliticaAcciones.porRotulo("Accesibilidad", false, true).motivo)
        assertEquals(Motivo.SISTEMA, PoliticaAcciones.porRotulo("Modo abierto", false, true).motivo)
        assertEquals(Motivo.CLAVE, PoliticaAcciones.porRotulo("Cualquier cosa", true, true).motivo)
    }

    @Test fun desplazarSoloDondeSePuedeTocar() {
        assertEquals(Permiso.LIBRE, PoliticaAcciones.desplazar(whatsapp).permiso)
        assertEquals(Permiso.BLOQUEADO, PoliticaAcciones.desplazar(ContextoPantalla("com.venmo", true)).permiso)
        assertEquals(Permiso.BLOQUEADO, PoliticaAcciones.desplazar(ContextoPantalla("com.android.settings", true)).permiso)
    }

    // ---------------- Apps ----------------

    private val apps = listOf(
        AppInstalada("WhatsApp", "com.whatsapp"),
        AppInstalada("WhatsApp Business", "com.whatsapp.w4b"),
        AppInstalada("Mensajes", "com.samsung.android.messaging"),
        AppInstalada("Teléfono", "com.samsung.android.dialer"),
        AppInstalada("Gmail", "com.google.android.gm"),
        AppInstalada("Titans Keyboard", "com.titanskeyboard.keyboard.app"),
    )

    @Test fun buscaLaAppPorSuNombre() {
        assertEquals("com.whatsapp", BuscarApp.mejor("WhatsApp", apps)?.paquete)
        assertEquals("com.whatsapp", BuscarApp.mejor("la app de whatsapp", apps)?.paquete)
        assertEquals("com.whatsapp", BuscarApp.mejor("wasap", apps)?.paquete)
        assertEquals("com.whatsapp.w4b", BuscarApp.mejor("WhatsApp Business", apps)?.paquete)
        assertEquals("com.samsung.android.messaging", BuscarApp.mejor("mensajes", apps)?.paquete)
        assertEquals("com.samsung.android.messaging", BuscarApp.mejor("messages", apps)?.paquete)
        assertEquals("com.samsung.android.dialer", BuscarApp.mejor("telefono", apps)?.paquete)
        assertEquals("com.google.android.gm", BuscarApp.mejor("correo", apps)?.paquete)
        assertNull(BuscarApp.mejor("Instagram", apps))
        assertNull(BuscarApp.mejor("x", apps))
        assertNull(BuscarApp.mejor("Titans Keyboard", apps, propio = "com.titanskeyboard.keyboard.app"))
    }

    // ---------------- Órdenes de voz ----------------

    @Test fun ordenesQueActuan() {
        assertEquals(OrdenesGuia.Orden.AbrirApp("whatsapp"), OrdenesGuia.de("Abre WhatsApp"))
        assertEquals(OrdenesGuia.Orden.AbrirApp("whatsapp"), OrdenesGuia.de("entra WhatsApp"))
        assertEquals(OrdenesGuia.Orden.AbrirApp("mensajes"), OrdenesGuia.de("Entra a mensajes."))
        assertEquals(OrdenesGuia.Orden.AbrirApp("app de whatsapp"), OrdenesGuia.de("Ok Titans, abre la app de WhatsApp"))
        assertEquals(OrdenesGuia.Orden.ATRAS, OrdenesGuia.de("Titans, atrás"))
        assertEquals(OrdenesGuia.Orden.INICIO, OrdenesGuia.de("Ve al inicio"))
        assertEquals(OrdenesGuia.Orden.Desplazar(true), OrdenesGuia.de("baja"))
        assertEquals(OrdenesGuia.Orden.Desplazar(false), OrdenesGuia.de("Sube más"))
        assertEquals(OrdenesGuia.Orden.Tocar("enviar"), OrdenesGuia.de("Toca el botón Enviar"))
        assertEquals(OrdenesGuia.Orden.Tocar("adjuntar"), OrdenesGuia.de("dale a adjuntar"))
        assertEquals(OrdenesGuia.Orden.SI, OrdenesGuia.de("Sí, tócalo"))
        assertEquals(OrdenesGuia.Orden.NO, OrdenesGuia.de("No"))
        assertEquals(OrdenesGuia.Orden.PARAR, OrdenesGuia.de("ya"))
        assertNull(OrdenesGuia.de("ok")) // «ok» por costumbre no es un «sí»
        assertNull(OrdenesGuia.de("gracias"))
        assertNull(OrdenesGuia.de("abre"))
        assertNull(OrdenesGuia.de("abre " + "x".repeat(70)))
        assertTrue(OrdenesGuia.Orden.ATRAS.actua)
        assertFalse(OrdenesGuia.Orden.SI.actua)
    }

    @Test fun buscaElElementoPorSuTexto() {
        assertEquals(3, BuscarElemento.de("enviar", chat)?.indice)
        assertEquals(2, BuscarElemento.de("Mensaje", chat)?.indice)
        assertNull(BuscarElemento.de("Juan", listOf(Visible(0, "Juan", false, false)))) // un texto que no se toca
        assertNull(BuscarElemento.de("Llamar", chat))
    }

    // ---------------- Respuesta de la IA (estricta) ----------------

    private val pantalla = listOf(boton(1, "Reportes"), Visible(2, "Buscar", true, true))

    @Test fun pasosNuevosDeLaIA() {
        val abrir = PromptGuia.interpretar("""{"accion":"abrir_app","app":"WhatsApp","dilo":"Abre WhatsApp."}""", pantalla)
        assertEquals(PasoGuia(AccionGuia.ABRIR_APP, null, "Abre WhatsApp.", app = "WhatsApp"), abrir)
        assertEquals(AccionGuia.ATRAS, PromptGuia.interpretar("""{"accion":"atras","dilo":"Vuelve."}""", pantalla).accion)
        assertEquals(AccionGuia.INICIO, PromptGuia.interpretar("""{"accion":"inicio"}""", pantalla).accion)
        val baja = PromptGuia.interpretar("""{"accion":"desplazar","direccion":"abajo","dilo":"Baja."}""", pantalla)
        assertEquals(true, baja.abajo)
        assertEquals(false, PromptGuia.interpretar("""{"accion":"desplazar","direccion":"up"}""", pantalla).abajo)
    }

    @Test fun laIANoPuedeColarOtraCosa() {
        val no = AccionGuia.NO_PUEDO
        assertEquals(no, PromptGuia.interpretar("""{"accion":"abrir_app","app":"https://malo.com"}""", pantalla).accion)
        assertEquals(no, PromptGuia.interpretar("""{"accion":"abrir_app","app":"${"a".repeat(41)}"}""", pantalla).accion)
        assertEquals(no, PromptGuia.interpretar("""{"accion":"abrir_app"}""", pantalla).accion)
        assertEquals(no, PromptGuia.interpretar("""{"accion":"abrir_app","app":"WhatsApp","elemento":1}""", pantalla).accion)
        assertEquals(no, PromptGuia.interpretar("""{"accion":"desplazar","direccion":"izquierda"}""", pantalla).accion)
        assertEquals(no, PromptGuia.interpretar("""{"accion":"desplazar"}""", pantalla).accion)
        assertEquals(no, PromptGuia.interpretar("""{"accion":"atras","app":"WhatsApp"}""", pantalla).accion)
        assertEquals(no, PromptGuia.interpretar("""{"accion":"tocar","elemento":1,"direccion":"abajo"}""", pantalla).accion)
        assertEquals(no, PromptGuia.interpretar("""{"accion":"tocar","elemento":1,"x":100,"y":200}""", pantalla).accion)
        assertEquals(no, PromptGuia.interpretar("""{"accion":"gesto","elemento":1}""", pantalla).accion)
        assertEquals(no, PromptGuia.interpretar("""{"accion":"inicio","texto":"hola"}""", pantalla).accion)
    }

    // ---------------- Ritmo ----------------

    @Test fun ritmoUnaPorSegundoTreintaPorGuiaYSinInsistir() {
        var ahora = 0L
        val r = RitmoAcciones { ahora }
        assertEquals(0, r.esperaMs())
        r.registrar()
        ahora = 400
        assertEquals(600, r.esperaMs())
        ahora = 1_000
        assertEquals(0, r.esperaMs())
        repeat(RitmoAcciones.MAXIMO_POR_GUIA - 1) { r.registrar() }
        assertTrue(r.agotado)
        assertTrue(r.puedeIntentar("t:enviar"))
        r.noCambio("t:enviar")
        assertTrue(r.puedeIntentar("t:enviar")) // un intento más
        r.noCambio("t:enviar")
        assertFalse(r.puedeIntentar("t:enviar"))
        r.reiniciar()
        assertFalse(r.agotado)
        assertTrue(r.puedeIntentar("t:enviar"))
    }

    // ---------------- El bucle que actúa ----------------

    private class Nube : AyudaNube {
        val pedidos = mutableListOf<PedidoNube>()
        var pendiente: ((RespuestaNube) -> Unit)? = null
        override fun encendida() = true
        override fun pedir(pedido: PedidoNube, alTerminar: (RespuestaNube) -> Unit): CancelarNube {
            pedidos += pedido
            pendiente = alTerminar
            return CancelarNube { }
        }
        fun responder(texto: String) = checkNotNull(pendiente).invoke(RespuestaNube(texto, "Groq"))
    }

    private class Pantalla(var lectura: Lectura) : PantallaGuia {
        val acciones = mutableListOf<Pair<AccionPantalla, Boolean>>()
        var resultado = ResultadoAccion.HECHO
        /** Si no es nulo, decide el resultado según la acción y el «sí». */
        var decidir: ((AccionPantalla, Boolean) -> ResultadoAccion)? = null
        val resaltados = mutableListOf<Int>()
        override val puedeActuar = true
        override fun leer(alTerminar: (Lectura) -> Unit) = alTerminar(lectura)
        override fun resaltar(indice: Int) { resaltados += indice }
        override fun quitarResalte() = Unit
        override fun actuar(accion: AccionPantalla, confirmado: Boolean, alTerminar: (ResultadoAccion) -> Unit) {
            acciones += accion to confirmado
            alTerminar(decidir?.invoke(accion, confirmado) ?: resultado)
        }
    }

    private class Salida : SalidaGuia {
        val dichos = mutableListOf<String>()
        override fun decir(texto: String, idioma: Idioma) { dichos += texto }
        override fun callar() = Unit
        override fun estado(estado: EstadoGuia) = Unit
        override fun mostrarTexto(texto: String) = Unit
    }

    private class Reloj {
        var ahora = 0L
        val programados = mutableListOf<Pair<Long, () -> Unit>>()
        fun programar(ms: Long, accion: () -> Unit): CancelarNube {
            val entrada = (ahora + ms) to accion
            programados += entrada
            return CancelarNube { programados.remove(entrada) }
        }
        fun avanzar(ms: Long) {
            val fin = ahora + ms
            while (true) {
                val siguiente = programados.filter { it.first <= fin }.minByOrNull { it.first } ?: break
                programados.remove(siguiente)
                ahora = siguiente.first
                siguiente.second()
            }
            ahora = fin
        }
    }

    private inner class Montaje(lista: List<Visible> = chat, contexto: ContextoPantalla = whatsapp) {
        val nube = Nube()
        val pantalla = Pantalla(Lectura.Elementos(lista, contexto))
        val salida = Salida()
        val reloj = Reloj()
        var impedimento: Impedimento? = null
        val bucle = BucleGuia({ pantalla }, { nube }, salida, reloj::programar, { reloj.ahora }, { Idioma.ES }, { impedimento })
    }

    @Test fun tocaLoLibreTrasUnInstanteYParaLoCorta() {
        val m = Montaje()
        m.bucle.empezar("adjunta una foto")
        m.nube.responder("""{"accion":"tocar","elemento":4,"dilo":"Toca Adjuntar."}""")
        assertEquals(FaseGuia.ACTUANDO, m.bucle.fase)
        assertEquals("Toco «Adjuntar».", m.salida.dichos.last())
        assertEquals(listOf(4), m.pantalla.resaltados)
        assertTrue(m.pantalla.acciones.isEmpty())
        m.reloj.avanzar(BucleGuia.DEMORA_TOQUE_MS)
        assertEquals(listOf<Pair<AccionPantalla, Boolean>>(AccionPantalla.Tocar(4, "Adjuntar") to false), m.pantalla.acciones)
        assertEquals(FaseGuia.ESPERA_TOQUE, m.bucle.fase)

        val p = Montaje()
        p.bucle.empezar("adjunta una foto")
        p.nube.responder("""{"accion":"tocar","elemento":4,"dilo":"Toca Adjuntar."}""")
        assertTrue(p.bucle.orden("para"))
        p.reloj.avanzar(10_000)
        assertTrue(p.pantalla.acciones.isEmpty())
        assertEquals(FaseGuia.DETENIDA, p.bucle.fase)
    }

    @Test fun enModoSeguroLoDelicadoEsperaElSi() {
        val m = Montaje()
        m.bucle.empezar("manda el mensaje")
        m.nube.responder("""{"accion":"tocar","elemento":3,"dilo":"Toca Enviar."}""")
        assertEquals(FaseGuia.ESPERA_SI, m.bucle.fase)
        assertTrue(m.bucle.esperandoSi)
        assertTrue(m.salida.dichos.last().contains("¿Lo toco?"))
        m.reloj.avanzar(5_000)
        assertTrue(m.pantalla.acciones.isEmpty())
        assertTrue(m.bucle.orden("sí"))
        assertEquals(listOf<Pair<AccionPantalla, Boolean>>(AccionPantalla.Tocar(3, "Enviar") to true), m.pantalla.acciones)

        val n = Montaje()
        n.bucle.empezar("manda el mensaje")
        n.nube.responder("""{"accion":"tocar","elemento":3,"dilo":"Toca Enviar."}""")
        assertTrue(n.bucle.orden("no"))
        n.reloj.avanzar(60_000)
        assertTrue(n.pantalla.acciones.isEmpty())
        assertEquals(FaseGuia.ESPERA_TOQUE, n.bucle.fase)

        val t = Montaje()
        t.bucle.empezar("manda el mensaje")
        t.nube.responder("""{"accion":"tocar","elemento":3,"dilo":"Toca Enviar."}""")
        t.reloj.avanzar(BucleGuia.ESPERA_SI_MS)
        assertFalse(t.bucle.esperandoSi)
        assertFalse(t.bucle.confirmar(true)) // un «sí» tarde ya no toca
        assertTrue(t.pantalla.acciones.isEmpty())
    }

    @Test fun enModoAbiertoLoDelicadoSeHaceSinPreguntar() {
        val m = Montaje(contexto = whatsappAbierto)
        m.bucle.empezar("manda el mensaje")
        m.nube.responder("""{"accion":"tocar","elemento":3,"dilo":"Toca Enviar."}""")
        m.reloj.avanzar(BucleGuia.DEMORA_TOQUE_MS)
        assertEquals(listOf<Pair<AccionPantalla, Boolean>>(AccionPantalla.Tocar(3, "Enviar") to false), m.pantalla.acciones)
    }

    @Test fun loBloqueadoNoSeTocaNiEnModoAbiertoNiConSi() {
        val caja = listOf(Visible(0, "Total $25.00", false, false), boton(1, "Pagar ahora"))
        val m = Montaje(caja, ContextoPantalla("com.algunatienda.app", modoAbierto = true))
        m.bucle.empezar("paga la orden")
        m.nube.responder("""{"accion":"tocar","elemento":1,"dilo":"Toca Pagar ahora."}""")
        assertEquals(FaseGuia.ESPERA_TOQUE, m.bucle.fase)
        assertTrue(m.salida.dichos.last().contains("Por tu seguridad"))
        assertEquals(listOf(1), m.pantalla.resaltados) // el círculo se queda: lo toca la persona
        m.bucle.orden("sí") // no hay nada esperando el «sí»: no hace nada
        m.reloj.avanzar(10_000)
        assertTrue(m.pantalla.acciones.isEmpty())
    }

    @Test fun unaOrdenDirectaNoUsaLaIA() {
        val m = Montaje()
        m.pantalla.resultado = ResultadoAccion(ResultadoAccion.Estado.HECHO, "WhatsApp")
        m.bucle.empezar("Abre WhatsApp")
        assertTrue(m.nube.pedidos.isEmpty())
        m.reloj.avanzar(BucleGuia.DEMORA_ACCION_MS)
        assertEquals(listOf<Pair<AccionPantalla, Boolean>>(AccionPantalla.AbrirApp("whatsapp") to false), m.pantalla.acciones)
        assertEquals("Abrí WhatsApp.", m.salida.dichos.last())
        assertEquals(FaseGuia.LISTA, m.bucle.fase)

        val n = Montaje()
        n.pantalla.resultado = ResultadoAccion.NO_ENCONTRADA
        n.bucle.empezar("entra a la configuración de WhatsApp")
        n.reloj.avanzar(BucleGuia.DEMORA_ACCION_MS)
        // No es una app: sigue como una guía normal con la IA.
        assertEquals(1, n.nube.pedidos.size)
        assertTrue(n.nube.pedidos.single().texto.contains("META: entra a la configuración de WhatsApp"))

        val t = Montaje()
        t.bucle.empezar("toca adjuntar")
        t.reloj.avanzar(BucleGuia.DEMORA_TOQUE_MS)
        assertEquals(listOf<Pair<AccionPantalla, Boolean>>(AccionPantalla.Tocar(4, "Adjuntar") to false), t.pantalla.acciones)
        assertTrue(t.nube.pedidos.isEmpty())
    }

    @Test fun ordenesDeVozDentroDeUnaGuia() {
        val m = Montaje()
        m.bucle.empezar("busca el chat de Ana")
        assertTrue(m.bucle.orden("atrás"))
        m.reloj.avanzar(BucleGuia.DEMORA_ACCION_MS)
        assertEquals(AccionPantalla.Atras, m.pantalla.acciones.single().first)
        assertTrue(m.bucle.orden("baja"))
        m.reloj.avanzar(BucleGuia.DEMORA_ACCION_MS + RitmoAcciones.MINIMO_MS)
        assertEquals(AccionPantalla.Desplazar(true), m.pantalla.acciones.last().first)
        // Una por segundo como mucho: la segunda esperó.
        assertEquals(2, m.pantalla.acciones.size)
    }

    @Test fun bloqueadoPrivadoOLlamadaNoHacenNada() {
        for (motivo in Impedimento.values()) {
            val m = Montaje()
            m.bucle.empezar("adjunta una foto")
            m.nube.responder("""{"accion":"tocar","elemento":4,"dilo":"Toca Adjuntar."}""")
            m.impedimento = motivo
            m.reloj.avanzar(BucleGuia.DEMORA_TOQUE_MS)
            assertTrue(motivo.name, m.pantalla.acciones.isEmpty())
            assertEquals(FaseGuia.DETENIDA, m.bucle.fase)
        }
        val b = Montaje()
        b.impedimento = Impedimento.BLOQUEADO
        b.bucle.empezar("abre WhatsApp")
        b.reloj.avanzar(5_000)
        assertTrue(b.pantalla.acciones.isEmpty())
        assertTrue(b.salida.dichos.isEmpty()) // bloqueado: en silencio
        val p = Montaje()
        p.impedimento = Impedimento.PRIVADO
        p.bucle.empezar("adjunta una foto")
        assertTrue(p.nube.pedidos.isEmpty()) // en privado tampoco se usa la IA
    }

    @Test fun siLaPantallaNoCambiaLoDiceYSoloInsisteUnaVez() {
        val m = Montaje()
        val toca = """{"accion":"tocar","elemento":4,"dilo":"Toca Adjuntar."}"""
        m.bucle.empezar("adjunta una foto")
        m.nube.responder(toca)
        m.reloj.avanzar(BucleGuia.DEMORA_TOQUE_MS + BucleGuia.ESPERA_VERIFICAR_MS)
        assertTrue(m.salida.dichos.any { it == "La pantalla no cambió." })
        assertEquals(2, m.nube.pedidos.size)
        assertTrue(m.nube.pedidos[1].texto.contains("(la pantalla no cambió)"))
        m.nube.responder(toca)
        m.reloj.avanzar(BucleGuia.DEMORA_TOQUE_MS + BucleGuia.ESPERA_VERIFICAR_MS)
        assertEquals(2, m.pantalla.acciones.size)
        assertTrue(m.salida.dichos.last().contains("sigue igual"))
        assertTrue(m.bucle.orden("continúa"))
        m.nube.responder(toca)
        m.reloj.avanzar(BucleGuia.DEMORA_TOQUE_MS)
        assertEquals(2, m.pantalla.acciones.size) // la tercera ya no
        assertTrue(m.salida.dichos.last().contains("Ya lo intenté"))
    }

    @Test fun siLaPantallaCambiaSigueConLaIA() {
        val m = Montaje()
        m.bucle.empezar("adjunta una foto")
        m.nube.responder("""{"accion":"tocar","elemento":4,"dilo":"Toca Adjuntar."}""")
        m.reloj.avanzar(BucleGuia.DEMORA_TOQUE_MS)
        m.pantalla.lectura = Lectura.Elementos(listOf(boton(0, "Galería"), boton(1, "Cámara")), whatsapp)
        m.reloj.avanzar(BucleGuia.ESPERA_VERIFICAR_MS)
        assertEquals(2, m.nube.pedidos.size)
        assertFalse(m.salida.dichos.any { it.contains("no cambió") })
    }

    @Test fun tresAccionesNuevasDeLaIA() {
        val m = Montaje()
        m.pantalla.resultado = ResultadoAccion(ResultadoAccion.Estado.HECHO, "Mensajes")
        m.bucle.empezar("quiero ver mis mensajes")
        m.nube.responder("""{"accion":"abrir_app","app":"Mensajes","dilo":"Abre Mensajes."}""")
        m.reloj.avanzar(BucleGuia.DEMORA_ACCION_MS)
        assertEquals(AccionPantalla.AbrirApp("Mensajes", porIA = true), m.pantalla.acciones.single().first)
        assertEquals("Abrí Mensajes.", m.salida.dichos.last())
        assertEquals(FaseGuia.ESPERA_TOQUE, m.bucle.fase) // sigue la guía cuando cambie la pantalla
    }

    @Test fun treintaAccionesComoMucho() {
        val m = Montaje()
        m.bucle.empezar("busca el chat de Ana")
        repeat(RitmoAcciones.MAXIMO_POR_GUIA + 3) {
            m.bucle.orden(if (it % 2 == 0) "baja" else "sube")
            m.reloj.avanzar(BucleGuia.DEMORA_ACCION_MS + RitmoAcciones.MINIMO_MS)
            if (m.bucle.fase == FaseGuia.DETENIDA) return@repeat
        }
        assertEquals(RitmoAcciones.MAXIMO_POR_GUIA, m.pantalla.acciones.size)
        assertTrue(m.salida.dichos.last().contains("tope de 30 acciones"))
    }

    @Test fun lasFrasesDichasVanTapadas() {
        val raro = listOf(boton(0, "Cuenta 4111 1111 1111 1111"))
        val m = Montaje(raro)
        m.bucle.empezar("quiero ver la cuenta")
        m.nube.responder("""{"accion":"tocar","elemento":0,"dilo":"Toca la cuenta."}""")
        assertFalse(m.salida.dichos.any { it.contains("1111") })
    }

    @Test fun sinServicioLaGuiaSoloMarcaComoAntes() {
        val e = ElementoPantalla(3, "Enviar", tocable = true, limites = Limites(0, 0, 10, 10), esCampo = false, sensible = true)
        assertTrue(e.visible().sensible)
    }

    // ---------------- Revisión independiente (1.2.0, segunda vuelta) ----------------

    @Test fun botonSinNombreNoSeTocaEnModoSeguro() {
        for (t in listOf("➤", "✓", "🗑", "[botón sin texto]", "[unlabeled button]", "X")) {
            assertEquals(t, PoliticaAcciones.Veredicto(Permiso.BLOQUEADO, Motivo.SIN_NOMBRE), PoliticaAcciones.porRotulo(t, false, false))
            assertEquals(t, Permiso.LIBRE, PoliticaAcciones.porRotulo(t, false, true).permiso) // Modo abierto (documentado)
        }
        val m = Montaje(listOf(boton(0, "Mensaje para Ana"), boton(1, "➤")))
        m.bucle.empezar("manda el mensaje")
        m.nube.responder("""{"accion":"tocar","elemento":1,"dilo":"Toca la flecha."}""")
        m.reloj.avanzar(10_000)
        assertTrue(m.pantalla.acciones.isEmpty())
        assertTrue(m.salida.dichos.last().contains("no tiene nombre"))
    }

    @Test fun okOSiEnUnDialogoDeEliminarPregunta() {
        val dialogo = listOf(Visible(0, "¿Eliminar 3 conversaciones?", false, false), boton(1, "Cancelar"), boton(2, "OK"), boton(3, "Sí"))
        assertEquals(PoliticaAcciones.Veredicto(Permiso.PREGUNTAR, Motivo.DELICADO), PoliticaAcciones.tocar(dialogo[2], dialogo, whatsapp))
        assertEquals(Permiso.PREGUNTAR, PoliticaAcciones.tocar(dialogo[3], dialogo, whatsapp).permiso)
        assertEquals(Permiso.LIBRE, PoliticaAcciones.tocar(dialogo[2], dialogo, whatsappAbierto).permiso)
        // Sin un texto delicado a la vista, «Siguiente» es libre.
        val normal = listOf(Visible(0, "Elige un fondo", false, false), boton(1, "Siguiente"))
        assertEquals(Permiso.LIBRE, PoliticaAcciones.tocar(normal[1], normal, whatsapp).permiso)
    }

    @Test fun verbosDelicadosNuevos() {
        for (t in listOf("Mover a la papelera", "Move to trash", "Reenviar", "Reenviar mensaje", "Forward", "Submit",
            "Descartar", "Discard", "Salir del grupo", "Leave group", "Exit group", "Instalar", "Install", "Desactivar",
            "Turn off")) {
            assertEquals(t, Permiso.PREGUNTAR, PoliticaAcciones.porRotulo(t, false, modoAbierto = false).permiso)
        }
    }

    @Test fun viajesYComidaConPrecioEsDinero() {
        val uber = listOf(Visible(0, "UberX", false, false), Visible(1, "$18.45", false, false), boton(2, "Confirmar UberX"))
        for (abierto in listOf(false, true)) {
            assertEquals(Motivo.DINERO, PoliticaAcciones.tocar(uber[2], uber, ContextoPantalla("com.ubercab", abierto)).motivo)
            assertEquals(Motivo.DINERO, PoliticaAcciones.tocar(uber[2], uber, ContextoPantalla("com.otra.app", abierto)).motivo)
        }
        val lyft = listOf(Visible(0, "Lyft · 4 min", false, false), Visible(1, "US$ 12.30", false, false), boton(2, "Request Lyft"))
        assertEquals(Motivo.DINERO, PoliticaAcciones.tocar(lyft[2], lyft, ContextoPantalla("me.lyft.android", true)).motivo)
        val reserva = listOf(Visible(0, "Total 240 USD", false, false), boton(1, "Reservar"))
        assertEquals(Motivo.DINERO, PoliticaAcciones.tocar(reserva[1], reserva, ContextoPantalla("com.hotel.app", true)).motivo)
        // En la app de viajes, «Solicitar» sin precio a la vista también.
        val sinPrecio = listOf(boton(0, "Solicitar"))
        assertEquals(Motivo.DINERO, PoliticaAcciones.tocar(sinPrecio[0], sinPrecio, ContextoPantalla("com.ubercab", true)).motivo)
        for (t in listOf("Propina", "Add tip", "Recargar", "Top up", "Renovar", "Order now")) {
            assertEquals(t, Motivo.DINERO, PoliticaAcciones.porRotulo(t, false, true).motivo)
        }
        // Un precio en un chat no bloquea botones que no piden ni confirman.
        val chatConPrecio = listOf(Visible(0, "Te debo $20", false, false), boton(1, "Adjuntar"))
        assertEquals(Permiso.LIBRE, PoliticaAcciones.tocar(chatConPrecio[1], chatConPrecio, whatsapp).permiso)
    }

    @Test fun abrirAppDeDineroOSistemaPorLaIAPideElSi() {
        assertEquals(Permiso.PREGUNTAR, PoliticaAcciones.abrir("com.chase.sig.android", porIA = true).permiso)
        assertEquals(Permiso.PREGUNTAR, PoliticaAcciones.abrir("com.android.settings", porIA = true).permiso)
        assertEquals(Permiso.PREGUNTAR, PoliticaAcciones.abrir("com.x8bit.bitwarden", porIA = true).permiso)
        assertEquals(Permiso.LIBRE, PoliticaAcciones.abrir("com.chase.sig.android", porIA = false).permiso) // la voz de la persona
        assertEquals(Permiso.LIBRE, PoliticaAcciones.abrir("com.whatsapp", porIA = true).permiso)

        val m = Montaje()
        m.pantalla.decidir = { accion, si ->
            if (accion is AccionPantalla.AbrirApp && accion.porIA && !si) ResultadoAccion(ResultadoAccion.Estado.FALTA_SI, "Chase")
            else ResultadoAccion(ResultadoAccion.Estado.HECHO, "Chase")
        }
        m.bucle.empezar("revisa mi saldo")
        m.nube.responder("""{"accion":"abrir_app","app":"Chase","dilo":"Abre Chase."}""")
        m.reloj.avanzar(BucleGuia.DEMORA_ACCION_MS)
        assertEquals(FaseGuia.ESPERA_SI, m.bucle.fase)
        assertTrue(m.salida.dichos.last().contains("quiere abrir «Chase»"))
        assertTrue(m.bucle.orden("sí"))
        m.reloj.avanzar(RitmoAcciones.MINIMO_MS)
        assertEquals(listOf<Pair<AccionPantalla, Boolean>>(AccionPantalla.AbrirApp("Chase", true) to false,
            AccionPantalla.AbrirApp("Chase", true) to true), m.pantalla.acciones)

        val v = Montaje()
        v.bucle.empezar("abre Chase") // la voz de la persona
        v.reloj.avanzar(BucleGuia.DEMORA_ACCION_MS)
        assertEquals(AccionPantalla.AbrirApp("chase", porIA = false), v.pantalla.acciones.single().first)
    }

    @Test fun elSiDeUnMenuViejoNoVale() {
        val m = Montaje()
        m.bucle.empezar("manda el mensaje")
        m.nube.responder("""{"accion":"tocar","elemento":3,"dilo":"Toca Enviar."}""")
        val vieja = checkNotNull(m.bucle.preguntaActual)
        assertTrue(m.bucle.orden("no"))
        assertNull(m.bucle.preguntaActual)
        m.bucle.continuar()
        m.nube.responder("""{"accion":"tocar","elemento":3,"dilo":"Toca Enviar."}""")
        val nueva = checkNotNull(m.bucle.preguntaActual)
        assertTrue(nueva != vieja)
        assertFalse(m.bucle.confirmar(true, vieja))
        assertTrue(m.pantalla.acciones.isEmpty())
        assertTrue(m.bucle.confirmar(true, nueva))
        assertEquals(1, m.pantalla.acciones.size)
    }

    @Test fun unSiSueltoSinPreguntaNoEmpiezaOtraGuia() {
        val m = Montaje()
        m.bucle.empezar("adjunta una foto")
        assertTrue(m.bucle.orden("sí")) // se traga (no se escribe ni cambia la meta)
        assertEquals("adjunta una foto", m.bucle.meta)
        assertTrue(m.pantalla.acciones.isEmpty())
    }

    @Test fun laRespuestaTardiaConImpedimentoNoSeDice() {
        val m = Montaje()
        m.bucle.empezar("adjunta una foto")
        m.impedimento = Impedimento.LLAMADA
        m.nube.responder("""{"accion":"tocar","elemento":4,"dilo":"Toca Adjuntar."}""")
        assertEquals(FaseGuia.DETENIDA, m.bucle.fase)
        assertTrue(m.salida.dichos.isEmpty())
        assertTrue(m.pantalla.resaltados.isEmpty())
    }

    @Test fun elRitmoNoSeReiniciaConUnaGuiaNueva() {
        var ahora = 0L
        val r = RitmoAcciones { ahora }
        r.registrar()
        r.reiniciar()
        ahora = 400
        assertEquals(600, r.esperaMs())
        assertEquals(0, r.hechas)
    }

    // ---------------- Segunda llave (Revalidar) ----------------

    private val enLugar = Limites(0, 100, 200, 160)

    private fun revalidar(
        esperado: String = "Enviar", anterior: String? = "Enviar", fresco: Visible? = boton(3, "Enviar"),
        ahora: Limites? = enLugar, destino: String? = null, contrasena: Boolean = false,
        pantalla: List<Visible> = chat, contexto: ContextoPantalla = whatsapp, confirmado: Boolean = false,
    ) = Revalidar.tocar(esperado, anterior, fresco, enLugar, ahora, destino, contrasena, pantalla, contexto, confirmado)

    @Test fun revalidarExigeElMismoElementoEnElMismoLugar() {
        val e = ResultadoAccion.Estado.NO_SE_PUDO
        // «Lee mi pantalla» (u otra lectura) entre la pregunta y el «sí»: el índice ya señala otra cosa.
        assertEquals(e, revalidar(anterior = "Adjuntar", confirmado = true))
        assertEquals(e, revalidar(fresco = boton(3, "Eliminar"), confirmado = true))
        assertEquals(e, revalidar(fresco = null))
        assertEquals(e, revalidar(ahora = Limites(0, 400, 200, 460), confirmado = true)) // otra fila
        assertEquals(ResultadoAccion.Estado.HECHO, revalidar(ahora = Limites(0, 104, 200, 164), confirmado = true))
    }

    @Test fun revalidarMiraLaPoliticaConLaPantallaFresca() {
        assertEquals(ResultadoAccion.Estado.FALTA_SI, revalidar())
        assertEquals(ResultadoAccion.Estado.HECHO, revalidar(confirmado = true))
        assertEquals(ResultadoAccion.Estado.HECHO, revalidar(contexto = whatsappAbierto))
        assertEquals(ResultadoAccion.Estado.BLOQUEADA, revalidar(contrasena = true, confirmado = true))
        val conClave = chat + Visible(9, "[campo de contraseña]", true, true, sensible = true)
        assertEquals(ResultadoAccion.Estado.BLOQUEADA, revalidar(pantalla = conClave, confirmado = true))
        // El padre que recibe el clic dice «Pagar»: manda lo más grave.
        assertEquals(ResultadoAccion.Estado.BLOQUEADA, revalidar(
            esperado = "Adjuntar", anterior = "Adjuntar", fresco = boton(4, "Adjuntar"), destino = "Adjuntar Pagar $5", confirmado = true))
        assertEquals(ResultadoAccion.Estado.FALTA_SI, revalidar(
            esperado = "Adjuntar", anterior = "Adjuntar", fresco = boton(4, "Adjuntar"), destino = "Adjuntar y enviar"))
    }
}
