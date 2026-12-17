package com.titanskeyboard.keyboard

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.2.5: lo que puede salir a Internet desde el panel (IA y Traducir), sin teléfono ni red. */
class NubeTecladoTest {
    private class AyudaFalsa(var encendida: Boolean = true) : AyudaNube {
        val pedidos = mutableListOf<PedidoNube>()
        var pendiente: ((RespuestaNube) -> Unit)? = null
        var cancelados = 0
        override fun encendida() = encendida
        override fun pedir(pedido: PedidoNube, alTerminar: (RespuestaNube) -> Unit): CancelarNube {
            pedidos += pedido
            pendiente = alTerminar
            return CancelarNube { cancelados++ }
        }
    }

    private class LocalFalso : ProveedorTraduccion {
        val textos = mutableListOf<String>()
        override fun traducir(texto: String, origen: Idioma, permitirAndroid: Boolean, alTerminar: (ResultadoTraduccion) -> Unit) {
            textos += texto
            alTerminar(ResultadoTraduccion("local:$texto", "Diccionario local"))
        }
        override fun cancelar() = Unit
    }

    @Test fun lasReglasSoloDejanSalirLoPermitido() {
        val ayuda = AyudaFalsa()
        assertTrue(ReglasNube.puedeSalir("Hola", true, ayuda))
        // Campo de contraseña, modo privado, teléfono bloqueado o dictando: revisionPermitida() es falso.
        assertFalse(ReglasNube.puedeSalir("Hola", false, ayuda))
        // Sin la app que presta Internet (p. ej. otra APK que use el teclado).
        assertFalse(ReglasNube.puedeSalir("Hola", true, null))
        // Interruptor «Usar Internet» apagado (de fábrica).
        assertFalse(ReglasNube.puedeSalir("Hola", true, AyudaFalsa(encendida = false)))
        assertFalse(ReglasNube.puedeSalir("   ", true, ayuda))
        // Límite de 4.000 caracteres, igual que hoy.
        assertTrue(ReglasNube.puedeSalir("a".repeat(4_000), true, ayuda))
        assertFalse(ReglasNube.puedeSalir("a".repeat(4_001), true, ayuda))
        assertEquals(4_000, ReglasNube.MAXIMO)
    }

    @Test fun apagadoTraduceLocalYNoSaleNada() {
        val ayuda = AyudaFalsa(encendida = false)
        val local = LocalFalso()
        var resultado: ResultadoTraduccion? = null
        TraductorConNube(local, { ayuda }, { true }).traducir("Hola", Idioma.ES, false) { resultado = it }
        assertTrue(ayuda.pedidos.isEmpty())
        assertEquals("local:Hola", resultado?.texto)
    }

    @Test fun enCampoDeContrasenaOModoPrivadoNoSaleNada() {
        val ayuda = AyudaFalsa()
        val local = LocalFalso()
        TraductorConNube(local, { ayuda }, { false }).traducir("secreto123", Idioma.ES, false) { }
        assertTrue(ayuda.pedidos.isEmpty())
    }

    @Test fun androidLocalNuncaUsaInternet() {
        val ayuda = AyudaFalsa()
        TraductorConNube(LocalFalso(), { ayuda }, { true }).traducir("Hola", Idioma.ES, true) { }
        assertTrue(ayuda.pedidos.isEmpty())
    }

    @Test fun masDeCuatroMilNoSale() {
        val ayuda = AyudaFalsa()
        TraductorConNube(LocalFalso(), { ayuda }, { true }).traducir("a".repeat(4_001), Idioma.ES, false) { }
        assertTrue(ayuda.pedidos.isEmpty())
    }

    @Test fun encendidoEnviaSoloElTextoYDiceQuienRespondio() {
        val ayuda = AyudaFalsa()
        var resultado: ResultadoTraduccion? = null
        TraductorConNube(LocalFalso(), { ayuda }, { true }).traducir("Te llamo a las 3", Idioma.ES, false) { resultado = it }
        assertEquals(listOf(PedidoNube("Te llamo a las 3", Idioma.ES, traducir = true)), ayuda.pedidos)
        ayuda.pendiente!!(RespuestaNube("I'll call you at 3", "Groq"))
        assertEquals("I'll call you at 3", resultado?.texto)
        assertTrue(resultado!!.aviso.contains("Groq"))
        assertFalse(resultado!!.aviso.contains("Ojo"))
    }

    @Test fun siCambiaUnaCifraLoAvisa() {
        val ayuda = AyudaFalsa()
        var resultado: ResultadoTraduccion? = null
        TraductorConNube(LocalFalso(), { ayuda }, { true }).traducir("Son 25 dólares", Idioma.ES, false) { resultado = it }
        ayuda.pendiente!!(RespuestaNube("It's 52 dollars", "Gemini"))
        assertTrue(resultado!!.aviso.contains("Ojo"))
    }

    @Test fun siFallanTodosUsaLoLocalYLoDice() {
        val ayuda = AyudaFalsa()
        val local = LocalFalso()
        var resultado: ResultadoTraduccion? = null
        TraductorConNube(local, { ayuda }, { true }).traducir("Hola", Idioma.ES, false) { resultado = it }
        ayuda.pendiente!!(RespuestaNube(null, null))
        assertEquals("local:Hola", resultado?.texto)
        assertTrue(resultado!!.aviso.startsWith(TraductorConNube.SIN_RESPUESTA))
    }

    @Test fun siYaNoSePermiteAlLlegarSeDescarta() {
        val ayuda = AyudaFalsa()
        var permitida = true
        var llamadas = 0
        TraductorConNube(LocalFalso(), { ayuda }, { permitida }).traducir("Hola", Idioma.ES, false) { llamadas++ }
        permitida = false // p. ej. pasó a un campo de contraseña o encendió el modo privado
        ayuda.pendiente!!(RespuestaNube("Hello", "Groq"))
        assertEquals(0, llamadas)
    }

    @Test fun cancelarDescartaLaRespuesta() {
        val ayuda = AyudaFalsa()
        var llamadas = 0
        val traductor = TraductorConNube(LocalFalso(), { ayuda }, { true })
        traductor.traducir("Hola", Idioma.ES, false) { llamadas++ }
        traductor.cancelar()
        ayuda.pendiente!!(RespuestaNube("Hello", "Groq"))
        assertEquals(0, llamadas)
        assertEquals(1, ayuda.cancelados)
    }

    @Test fun elPanelNoLeeElPortapapelesNiRegistraNada() {
        val panel = File("src/main/java/com/titanskeyboard/keyboard/PanelRevision.kt").readText()
        assertFalse("primaryClip" in panel || "ClipboardManager" in panel)
        for (nombre in listOf("PanelRevision.kt", "AyudaNube.kt", "TraductorConNube.kt")) {
            val codigo = File("src/main/java/com/titanskeyboard/keyboard/$nombre").readText()
            assertFalse(nombre, "Log." in codigo || "println" in codigo || "printStackTrace" in codigo)
        }
        // El teclado (biblioteca) sigue sin pedir Internet: el permiso solo está en la app.
        assertFalse("INTERNET" in File("src/main/AndroidManifest.xml").readText())
        // El panel pasa por las reglas antes de pedir y comprueba el permiso al llegar la respuesta.
        assertTrue(Regex("""ReglasNube\.puedeSalir\(texto, activo && ime\.revisionPermitida\(\)""").containsMatchIn(panel))
        assertTrue(panel.contains("if (turno != generacion || !activo || !ime.revisionPermitida() || documento.texto != texto) return@pedir"))
    }

    @Test fun masDeCuatroMilConInternetSeDiceEnElPanel() {
        val ayuda = AyudaFalsa()
        val largo = "a".repeat(4_001)
        assertTrue(ReglasNube.demasiadoLargo(largo, true, ayuda))
        assertFalse(ReglasNube.puedeSalir(largo, true, ayuda)) // no sale nada
        assertFalse(ReglasNube.demasiadoLargo("a".repeat(4_000), true, ayuda))
        // Sin Internet, en contraseña o modo privado no hay nada que avisar (todo es local de siempre).
        assertFalse(ReglasNube.demasiadoLargo(largo, true, AyudaFalsa(encendida = false)))
        assertFalse(ReglasNube.demasiadoLargo(largo, false, ayuda))
        assertFalse(ReglasNube.demasiadoLargo(largo, true, null))
        assertTrue(ReglasNube.AVISO_LARGO.startsWith("Texto muy largo para Internet"))
        // El panel usa el aviso cuando IA cae a las reglas locales por el largo.
        val panel = File("src/main/java/com/titanskeyboard/keyboard/PanelRevision.kt").readText()
        assertTrue("ReglasNube.demasiadoLargo(texto" in panel && "ReglasNube.AVISO_LARGO" in panel)
        // Una ayuda que no sabe de claves no avisa nada (otras apps que usen el teclado).
        assertEquals(null, ayuda.avisoClaves())
    }
}
