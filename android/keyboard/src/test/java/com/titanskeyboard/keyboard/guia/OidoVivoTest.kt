package com.titanskeyboard.keyboard.guia

import com.titanskeyboard.keyboard.Interfaz
import com.titanskeyboard.keyboard.PreferenciasDePrueba
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** 1.3.0 · Modo live de la guía: quién escucha, el oído vivo, el eco, los cierres y los ajustes. */
class OidoVivoTest {
    @Before fun espanol() { Interfaz.ingles = false }

    private var ahora = 0L
    private var silencioS = 30
    private fun sesion(minutos: Int = 10) = SesionGuia({ ahora }, { minutos * 60_000L }, { silencioS * 1_000L })

    // ---------------- Quién escucha ----------------

    @Test fun quienEscucha() {
        assertEquals(QuienEscucha.Oido.VIVO, QuienEscucha.de(vivoEncendido = true))
        assertEquals(QuienEscucha.Oido.VENTANITA, QuienEscucha.de(vivoEncendido = false))
    }

    @Test fun elAtajoConElOidoVivo() {
        // Con el interruptor: la sesión viva, sin menú.
        assertEquals(ReglasAtajo.Camino.SESION_VIVA, ReglasAtajo.de(guiaEncendida = true, bloqueado = false, vivo = true))
        // Bloqueado o guía apagada: igual que antes.
        assertEquals(ReglasAtajo.Camino.NADA, ReglasAtajo.de(guiaEncendida = true, bloqueado = true, vivo = true))
        assertEquals(ReglasAtajo.Camino.AVISO_GUIA_APAGADA, ReglasAtajo.de(guiaEncendida = false, bloqueado = false, vivo = true))
    }

    @Test fun sinElInterruptorTodoQuedaComoAntes() {
        assertEquals(ReglasAtajo.Camino.MENU_DORADO, ReglasAtajo.de(guiaEncendida = true, bloqueado = false))
        assertEquals(ReglasAtajo.Camino.MENU_DORADO, ReglasAtajo.de(guiaEncendida = true, bloqueado = false, vivo = false))
        // Sesión sin oído vivo (ventanita): entre tareas el atajo sigue siendo para hablar.
        assertEquals(AtajoEnSesion.Que.HABLAR, AtajoEnSesion.de(true, false, false, FaseConversacion.ESPERANDO_ORDEN))
        val s = sesion()
        s.orden(conversacion = true)
        assertFalse(s.viva)
        assertTrue(SesionGuia.queSigo(viva = false).contains("Toca el atajo"))
        // La ventanita sigue con su silencio de 25 s escuchando y 60 s esperando.
        s.escuchar()
        ahora += SesionGuia.ESCUCHA_MAX_MS
        assertEquals(CierreSesion.SILENCIO, s.tic())
        val p = PreferenciasDePrueba()
        assertFalse("de fábrica APAGADO", AjustesGuia(p).escuchaViva)
    }

    // ---------------- La sesión con el oído vivo ----------------

    @Test fun unToqueAbreLaSesionVivaYSigueTareaTrasTarea() {
        val s = sesion()
        assertTrue(s.empezarViva())
        assertTrue(s.activa && s.viva && s.conversacion)
        assertEquals(FaseConversacion.ESPERANDO_ORDEN, s.fase)
        assertFalse("no se abren dos sesiones", s.empezarViva())
        s.oidoVivoAbierto(guiaEsperaPersona = false)
        assertEquals(FaseConversacion.ESCUCHANDO, s.fase)
        s.orden(conversacion = true)
        assertEquals(FaseConversacion.PENSANDO, s.fase)
        assertNull(s.alBucle(FaseGuia.ACTUANDO, null))
        assertNull(s.alBucle(FaseGuia.LISTA, FinGuia.HECHO))
        assertEquals(FaseConversacion.ESPERANDO_ORDEN, s.fase)
        assertTrue(s.sigueEscuchando)
        assertEquals("¿Qué sigo?", SesionGuia.queSigo(viva = s.viva))
        s.oidoVivoAbierto(guiaEsperaPersona = false)
        assertEquals(FaseConversacion.ESCUCHANDO, s.fase)
        assertEquals(1, s.tareas)
    }

    @Test fun esperandoUnSiElLetreroNoDiceEscuchando() {
        val s = sesion()
        s.empezarViva()
        s.orden(conversacion = true)
        s.alBucle(FaseGuia.ESPERA_SI, null)
        s.oidoVivoAbierto(guiaEsperaPersona = true)
        assertEquals(FaseConversacion.ESPERANDO_ORDEN, s.fase)
    }

    @Test fun elSilencioConMicrofonoAbiertoEsElQueSeEscoge() {
        val s = sesion()
        s.empezarViva()
        s.oidoVivoAbierto(false)
        ahora += SesionGuia.ESCUCHA_MAX_MS // 25 s: con el oído vivo todavía no (30 s de fábrica)
        assertNull(s.tic())
        ahora += 5_000
        assertEquals(CierreSesion.SILENCIO, s.tic())
        assertEquals("Me desconecto.", SesionGuia.mensaje(CierreSesion.SILENCIO, 10))
        silencioS = 15
        val corta = sesion()
        corta.empezarViva()
        corta.oidoVivoAbierto(false)
        ahora += 14_999
        assertNull(corta.tic())
        ahora += 1
        assertEquals(CierreSesion.SILENCIO, corta.tic())
        // Un valor raro se limita a 15–60 s.
        silencioS = 600
        val larga = sesion()
        larga.empezarViva()
        larga.oidoVivoAbierto(false)
        ahora += 60_000
        assertEquals(CierreSesion.SILENCIO, larga.tic())
    }

    @Test fun elTopeDeTiempoYDeTareasTambienCierranLaViva() {
        val s = sesion(minutos = 5)
        s.empezarViva()
        repeat(4) {
            s.oidoVivoAbierto(false)
            ahora += 20_000
            s.orden(conversacion = true)
            s.alBucle(FaseGuia.LISTA, FinGuia.HECHO)
            ahora += 10_000
            assertNull(s.tic())
        }
        ahora += 5 * 60_000L
        assertEquals(CierreSesion.TIEMPO, s.tic())
        val t = sesion(minutos = 20)
        t.empezarViva()
        var cierre: CierreSesion? = null
        repeat(SesionGuia.MAXIMO_TAREAS) {
            t.orden(conversacion = true)
            cierre = t.alBucle(FaseGuia.LISTA, FinGuia.HECHO)
        }
        assertEquals(CierreSesion.TAREAS, cierre)
    }

    @Test fun cadaCierreApagaYDiceLoSuyo() {
        for (cierre in listOf(CierreSesion.OTRO_MICROFONO, CierreSesion.SIN_MICROFONO, CierreSesion.NO_ARRANCO,
            CierreSesion.VOZ, CierreSesion.ATAJO, CierreSesion.BLOQUEO, CierreSesion.LLAMADA, CierreSesion.PRIVADO)) {
            val s = sesion()
            s.empezarViva()
            assertTrue(cierre.name, s.cerrar(cierre))
            assertFalse(s.activa)
            assertEquals(cierre, s.ultimoCierre)
            assertTrue("quien cierra sabe que era viva", s.viva)
            assertFalse("dos veces no", s.cerrar(cierre))
        }
        assertEquals("Otra app empezó a usar el micrófono. Me desconecto.", SesionGuia.mensaje(CierreSesion.OTRO_MICROFONO, 10))
        assertEquals("Se cerró el micrófono de la guía. Me desconecto.", SesionGuia.mensaje(CierreSesion.SIN_MICROFONO, 10))
        assertNull("«para» y el atajo callan", SesionGuia.mensaje(CierreSesion.VOZ, 10))
        assertNull(SesionGuia.mensaje(CierreSesion.ATAJO, 10))
        assertNull(SesionGuia.mensaje(CierreSesion.BLOQUEO, 10))
    }

    @Test fun laSiguienteSesionConLaVentanitaNoHeredaElOidoVivo() {
        val s = sesion()
        s.empezarViva()
        s.cerrar(CierreSesion.ATAJO)
        s.escuchar()
        assertFalse(s.viva)
        s.oidoVivoAbierto(false) // sin oído vivo no cambia nada
        assertEquals(FaseConversacion.ESCUCHANDO, s.fase)
        ahora += SesionGuia.ESCUCHA_MAX_MS
        assertEquals(CierreSesion.SILENCIO, s.tic())
    }

    @Test fun elAtajoConLaVivaSiempreCorta() {
        for (fase in FaseConversacion.entries.filter { it != FaseConversacion.APAGADA }) {
            assertEquals(fase.name, AtajoEnSesion.Que.CORTAR, AtajoEnSesion.de(true, false, false, fase, viva = true))
            assertEquals(fase.name, AtajoEnSesion.Que.CORTAR, AtajoEnSesion.de(true, true, true, fase, viva = true))
        }
        assertEquals(AtajoEnSesion.Que.NADA, AtajoEnSesion.de(false, false, false, FaseConversacion.APAGADA, viva = true))
    }

    @Test fun siElSistemaMataElServicioLaSesionSeApaga() {
        assertEquals(CierreSesion.SIN_MICROFONO, OidoVivo.alDestruirServicio(sesionActiva = true, viva = true, pedido = false))
        assertNull("lo pidió la sesión o «Parar»", OidoVivo.alDestruirServicio(true, true, pedido = true))
        assertNull("ya estaba cerrada", OidoVivo.alDestruirServicio(false, true, pedido = false))
        assertNull("era de la ventanita", OidoVivo.alDestruirServicio(true, false, pedido = false))
        val s = sesion()
        s.empezarViva()
        OidoVivo.alDestruirServicio(s.activa, s.viva, false)?.let { s.cerrar(it) }
        assertFalse(s.activa)
        assertEquals(CierreSesion.SIN_MICROFONO, s.ultimoCierre)
    }

    // ---------------- El oído vivo: cuándo se abre el micrófono ----------------

    private fun paso(
        fase: FaseConversacion = FaseConversacion.ESCUCHANDO, bucle: Boolean = false, persona: Boolean = false,
        libre: Boolean = true, impedimento: Boolean = false, abierto: Boolean = false,
        activa: Boolean = true, viva: Boolean = true,
    ) = OidoVivo.paso(activa, viva, fase, bucle, persona, libre, impedimento, abierto)

    @Test fun elMicrofonoSoloSeAbreCuandoTocaHablar() {
        assertEquals(OidoVivo.Paso.ABRIR, paso())
        assertEquals(OidoVivo.Paso.MANTENER, paso(abierto = true))
        assertEquals(OidoVivo.Paso.ABRIR, paso(fase = FaseConversacion.ESPERANDO_ORDEN))
        // La guía espera un «sí», que toques o que escribas: se oye.
        assertEquals(OidoVivo.Paso.ABRIR, paso(fase = FaseConversacion.ESPERANDO_ORDEN, bucle = true, persona = true))
        // Pensando o actuando: cerrado (y si estaba abierto, se cierra ya).
        assertEquals(OidoVivo.Paso.ESPERAR, paso(fase = FaseConversacion.PENSANDO))
        assertEquals(OidoVivo.Paso.CERRAR_TURNO, paso(fase = FaseConversacion.ACTUANDO, abierto = true))
        assertEquals(OidoVivo.Paso.ESPERAR, paso(fase = FaseConversacion.ESPERANDO_ORDEN, bucle = true, persona = false))
    }

    @Test fun ecoMientrasHablaElTelefonoNoSeOye() {
        assertEquals(OidoVivo.Paso.ESPERAR, paso(libre = false))
        assertEquals(OidoVivo.Paso.CERRAR_TURNO, paso(libre = false, abierto = true))
        val eco = PausaEco({ ahora })
        assertFalse(eco.libre(hablando = true))
        ahora += 5_000
        assertFalse(eco.libre(hablando = true))
        assertFalse("acaba de callarse: falta la cola", eco.libre(hablando = false))
        ahora += PausaEco.COLA_MS - 1
        assertFalse(eco.libre(hablando = false))
        ahora += 1
        assertTrue("ya se puede oír", eco.libre(hablando = false))
        assertFalse("vuelve a hablar", eco.libre(hablando = true))
        ahora += PausaEco.COLA_MS
        assertTrue(eco.libre(hablando = false))
        assertTrue("al empezar sin voz, libre", PausaEco({ 0L }).libre(false))
    }

    @Test fun siempreSeTermina() {
        assertEquals(OidoVivo.Paso.TERMINAR, paso(activa = false))
        assertEquals(OidoVivo.Paso.TERMINAR, paso(viva = false))
        assertEquals(OidoVivo.Paso.TERMINAR, paso(impedimento = true, abierto = true))
        // APAGADA con sesión «activa» no existe; igual no abre:
        assertEquals(OidoVivo.Paso.ESPERAR, OidoVivo.paso(true, true, FaseConversacion.APAGADA, false, false, true, false, false))
    }

    @Test fun otroMicrofonoYFallos() {
        // Revisión: una grabación ajena que no nos afecta (sistema, un asistente de voz) no cierra la sesión.
        assertFalse(OtroMicrofono.de(ajenas = 1, silenciada = false))
        assertFalse(OtroMicrofono.de(ajenas = 3, silenciada = false))
        assertTrue("Android silenció NUESTRA grabación", OtroMicrofono.de(ajenas = 0, silenciada = true))
        assertFalse(OtroMicrofono.de(ajenas = 0, silenciada = false))
        val fallos = FallosMicrofono()
        assertFalse("uno suelto puede pasar", fallos.fallo())
        fallos.bien()
        assertFalse(fallos.fallo())
        assertTrue("dos seguidos: se apaga", fallos.fallo())
    }

    @Test fun unTurnoSinVozDuraMasQueElSilencioDeLaSesion() {
        assertTrue(OidoVivo.TURNO_SIN_VOZ_MS > SesionGuia.SILENCIOS_VIVO_S.last() * 1_000L)
        val e = EscuchaMeta(0, sinVozMs = OidoVivo.TURNO_SIN_VOZ_MS, maximoDesdeVoz = true)
        assertEquals(EscuchaMeta.Accion.SEGUIR, e.revisar(31_000))
        e.parcial("abre what", 40_000)
        for (t in 41_000L..69_000L step 1_000L) {
            e.parcial("abre whatsapp $t", t) // habla sin pausa
            assertEquals(EscuchaMeta.Accion.SEGUIR, e.revisar(t))
        }
        assertEquals("tope de 30 s desde la primera palabra", EscuchaMeta.Accion.TERMINAR, e.revisar(70_000))
        val vacia = EscuchaMeta(0, sinVozMs = OidoVivo.TURNO_SIN_VOZ_MS, maximoDesdeVoz = true)
        assertEquals(EscuchaMeta.Accion.CANCELAR, vacia.revisar(OidoVivo.TURNO_SIN_VOZ_MS))
        // La ventanita no cambia: 12 s sin voz.
        assertEquals(EscuchaMeta.Accion.CANCELAR, EscuchaMeta(0).revisar(EscuchaMeta.SILENCIO_MS))
    }

    // ---------------- Órdenes por voz y ajustes ----------------

    @Test fun leerYTraducirPorVoz() {
        assertEquals(OrdenesVivas.Orden.LEER, OrdenesVivas.de("Lee mi pantalla"))
        assertEquals(OrdenesVivas.Orden.LEER, OrdenesVivas.de("Oye, léeme la pantalla, por favor"))
        assertEquals(OrdenesVivas.Orden.TRADUCIR, OrdenesVivas.de("Tradúcelo."))
        assertEquals(OrdenesVivas.Orden.TRADUCIR, OrdenesVivas.de("translate it"))
        assertNull(OrdenesVivas.de("lee mi correo y contesta a Ana"))
        assertNull(OrdenesVivas.de("abre WhatsApp"))
        assertNull(OrdenesVivas.de(""))
    }

    @Test fun losAjustesDelOidoVivo() {
        val a = AjustesGuia(PreferenciasDePrueba())
        assertFalse(a.escuchaViva)
        assertEquals(30, a.silencioVivoSeg)
        a.escuchaViva = true
        a.silencioVivoSeg = 15
        assertTrue(a.escuchaViva)
        assertEquals(15, a.silencioVivoSeg)
        a.silencioVivoSeg = 45
        assertEquals("solo 15, 30 o 60", 30, a.silencioVivoSeg)
    }

    /**
     * Revisión: se mira el manifiesto COMPILADO (el que fusiona Gradle) si existe; si la tarea aún no lo generó, el del
     * módulo. Ya no se lee código fuente: la conducta del servicio se prueba con la lógica pura de arriba.
     */
    @Test fun elServicioYSuArranqueNoSeExportan() {
        val compilado = File("build/intermediates/merged_manifest/debug/processDebugManifest/AndroidManifest.xml")
        val manifiesto = (if (compilado.exists()) compilado else File("src/main/AndroidManifest.xml")).readText()
        val servicio = Regex("""<service[^>]*ServicioOidoVivo"[^>]*/>""").find(manifiesto)?.value.orEmpty()
        assertTrue(servicio, servicio.contains("""android:exported="false""""))
        assertTrue(servicio.contains("""android:foregroundServiceType="microphone""""))
        val arranque = Regex("""<activity[^>]*ArranqueOidoVivoActivity"[^>]*/>""").find(manifiesto)?.value.orEmpty()
        assertTrue(arranque, arranque.contains("""android:exported="false""""))
        assertFalse("sin Internet en el teclado", manifiesto.contains("android.permission.INTERNET"))
    }

    // ---------------- Revisión ----------------

    @Test fun enLaVivaLoDelicadoSiemprePideSi() {
        val enviar = Visible(1, "Enviar", tocable = true, esCampo = false)
        val pantalla = listOf(Visible(0, "Hola", false, false), enviar)
        val abierto = ContextoPantalla("com.whatsapp", modoAbierto = true)
        assertEquals("Modo abierto fuera del oído vivo: lo hace", PoliticaAcciones.Permiso.LIBRE,
            PoliticaAcciones.tocar(enviar, pantalla, abierto).permiso)
        val vivo = abierto.copy(delicadoPregunta = true)
        assertFalse(vivo.delicadoLibre)
        assertEquals(PoliticaAcciones.Permiso.PREGUNTAR, PoliticaAcciones.tocar(enviar, pantalla, vivo).permiso)
        for (r in listOf("Eliminar", "Llamar", "Publicar", "Confirmar", "Permitir")) {
            assertEquals(r, PoliticaAcciones.Permiso.PREGUNTAR,
                PoliticaAcciones.porRotulo(r, false, modoAbierto = true, delicadoLibre = false).permiso)
        }
        // Lo que no es delicado sigue libre, y lo prohibido sigue prohibido.
        assertEquals(PoliticaAcciones.Permiso.LIBRE, PoliticaAcciones.porRotulo("Chats", false, true, false).permiso)
        assertEquals(PoliticaAcciones.Permiso.BLOQUEADO, PoliticaAcciones.porRotulo("Pagar", false, true, false).permiso)
    }

    @Test fun elSiSoloValeJustoDespuesDeLaPregunta() {
        val v = VentanaSi()
        v.mirar(preguntaActual = 7, numeroSesion = 1, vozLibre = false, ahora = 1_000) // la pregunta todavía suena
        assertFalse(v.vale(7, 1, empezoAHablar = 1_500))
        v.mirar(7, 1, vozLibre = true, ahora = 4_000) // terminó de preguntar
        assertTrue(v.vale(7, 1, empezoAHablar = 5_000))
        assertTrue(v.vale(7, 1, empezoAHablar = 4_000 + VentanaSi.MS))
        assertFalse("tarde", v.vale(7, 1, empezoAHablar = 4_001 + VentanaSi.MS))
        assertFalse("otra pregunta", v.vale(8, 1, empezoAHablar = 5_000))
        assertFalse("otra sesión", v.vale(7, 2, empezoAHablar = 5_000))
        v.mirar(null, 1, true, 6_000)
        assertFalse("ya no hay pregunta", v.vale(7, 1, 6_000))
        v.mirar(7, 2, vozLibre = true, ahora = 9_000) // misma pregunta, sesión nueva: empieza de cero
        assertFalse(v.vale(7, 2, empezoAHablar = 5_000))
        assertTrue(v.vale(7, 2, empezoAHablar = 9_500))
    }

    @Test fun conElDictadoDelTecladoElOidoVivoSePausaYLuegoSigue() {
        // «Escribe y di continúa»: no se abre el oído vivo.
        assertEquals(OidoVivo.Paso.ESPERAR, OidoVivo.paso(true, true, FaseConversacion.ESPERANDO_ORDEN, true, true, true,
            false, false, esperaEscritura = true))
        // El teclado pide el micrófono: el turno abierto se cierra y no se reabre mientras dicta.
        assertEquals(OidoVivo.Paso.CERRAR_TURNO, OidoVivo.paso(true, true, FaseConversacion.ESCUCHANDO, false, false, true,
            false, turnoAbierto = true, microfonoDelTeclado = true))
        assertEquals(OidoVivo.Paso.ESPERAR, OidoVivo.paso(true, true, FaseConversacion.ESCUCHANDO, false, false, true,
            false, false, microfonoDelTeclado = true))
        // Terminó el dictado: vuelve a escuchar.
        assertEquals(OidoVivo.Paso.ABRIR, OidoVivo.paso(true, true, FaseConversacion.ESCUCHANDO, false, false, true,
            false, false, microfonoDelTeclado = false))
    }

    @Test fun cadaSesionTieneSuNumeroYUnServicioAtrasadoNoCierraLaNueva() {
        val s = sesion()
        s.empezarViva()
        val primera = s.numero
        s.cerrar(CierreSesion.ATAJO)
        s.empezarViva()
        assertEquals(primera + 1, s.numero)
        assertNull(OidoVivo.alDestruirServicio(s.activa, s.viva, pedido = false, mismaSesion = false))
        assertEquals(CierreSesion.SIN_MICROFONO, OidoVivo.alDestruirServicio(s.activa, s.viva, pedido = false, mismaSesion = true))
    }

    @Test fun vigilanteDeArranque() {
        assertEquals(CierreSesion.NO_ARRANCO, OidoVivo.arranqueVencido(3, true, true, numeroSesion = 3, arrancado = null))
        assertEquals(CierreSesion.NO_ARRANCO, OidoVivo.arranqueVencido(3, true, true, 3, arrancado = 2))
        assertNull("arrancó", OidoVivo.arranqueVencido(3, true, true, 3, arrancado = 3))
        assertNull("ya es otra sesión", OidoVivo.arranqueVencido(3, true, true, 4, null))
        assertNull("ya se cerró", OidoVivo.arranqueVencido(3, false, true, 3, null))
        assertEquals("No pude abrir el micrófono de la guía. Me desconecto.", SesionGuia.mensaje(CierreSesion.NO_ARRANCO, 10))
    }

    @Test fun soloCerosAlEmpezarEsFaltaDeMicrofonoDeFondo() {
        val d = SilencioDigital()
        assertFalse(d.nivel(0f, 0))
        assertFalse(d.nivel(0f, SilencioDigital.MS - 1))
        assertTrue(d.nivel(0f, SilencioDigital.MS))
        val real = SilencioDigital()
        assertFalse(real.nivel(0f, 0))
        assertFalse(real.nivel(0.002f, 100)) // ruido real de la habitación
        assertFalse("un micrófono real nunca es silencio digital", real.nivel(0f, 10_000))
        assertTrue(SesionGuia.mensaje(CierreSesion.MICROFONO_DE_FONDO, 10)!!.contains("con la app de fondo"))
    }
}
