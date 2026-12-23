package com.titanskeyboard.app

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.2.0 · Ajustes plegados: estado de plegado, interruptores con «¿Seguro?» y textos en los tres idiomas. */
class PlegadoTest {
    private val carpetas = listOf("values", "values-es", "values-en")

    private fun nombre(id: Int): String =
        R.string::class.java.fields.first { it.getInt(null) == id }.name

    private fun textos(carpeta: String): String =
        File("src/main/res/$carpeta").listFiles { f -> f.extension == "xml" }!!.joinToString("\n") { it.readText() }

    private fun texto(carpeta: String, nombre: String): String? =
        Regex("""<string name="$nombre"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).find(textos(carpeta))?.groupValues?.get(1)

    @Test fun todoEmpiezaCerrado() {
        val estado = EstadoPlegado()
        assertFalse(estado.abierta("r:tka_privacidad"))
        assertTrue(estado.guardar().isEmpty())
    }

    @Test fun alternarAbreYCierra() {
        val estado = EstadoPlegado()
        assertTrue(estado.alternar("a"))
        assertTrue(estado.abierta("a"))
        assertFalse(estado.alternar("a"))
        assertFalse(estado.abierta("a"))
    }

    @Test fun alPlegarElTelefonoSeRecuerdaLoAbierto() {
        val antes = EstadoPlegado()
        antes.alternar("r:tkv_seccion")
        antes.alternar("prov:GROQ")
        antes.alternar("r:tka_teclado_seccion?")
        // Lo que pasa al plegar o girar el Fold: se guarda en el Bundle y la pantalla nueva lo restaura.
        val guardado = antes.guardar()
        val despues = EstadoPlegado()
        despues.restaurar(guardado)
        assertTrue(despues.abierta("r:tkv_seccion"))
        assertTrue(despues.abierta("prov:GROQ"))
        assertTrue(despues.abierta("r:tka_teclado_seccion?"))
        assertFalse(despues.abierta("r:tka_privacidad"))
    }

    @Test fun sinEstadoGuardadoTodoCerrado() {
        val estado = EstadoPlegado()
        estado.alternar("x")
        estado.restaurar(null)
        assertFalse(estado.abierta("x"))
        estado.restaurar(listOf("", " ", "y"))
        assertEquals(listOf("y"), estado.guardar())
    }

    @Test fun clavesUnicasYEstables() {
        val primera = ClavesPlegado()
        val segunda = ClavesPlegado()
        val a = listOf("r:tkn_seccion", "r:tkn_seccion", "voz", "r:tkn_seccion").map(primera::unica)
        val b = listOf("r:tkn_seccion", "r:tkn_seccion", "voz", "r:tkn_seccion").map(segunda::unica)
        assertEquals(listOf("r:tkn_seccion", "r:tkn_seccion#2", "voz", "r:tkn_seccion#3"), a)
        assertEquals("la misma pantalla rehecha da las mismas claves", a, b)
    }

    @Test fun elQueDelTituloYElDeLaPrimeraOpcionNuncaCompartenClave() {
        // Revisión 1.2.0: antes el «?» del título y el de la primera opción daban «r:x?» los dos.
        for (orden in listOf(listOf("titulo", "opcion", "opcion"), listOf("opcion", "titulo", "opcion"))) {
            val claves = ClavesPlegado()
            val dadas = orden.map { if (it == "titulo") claves.ayudaTitulo("r:tka_privacidad") else claves.ayudaOpcion("r:tka_privacidad") }
            assertEquals("$orden", dadas.size, dadas.toSet().size)
        }
        val claves = ClavesPlegado()
        val seccion = claves.unica("r:tka_privacidad")
        val todas = listOf(seccion, claves.ayudaTitulo(seccion), claves.ayudaOpcion(seccion), claves.ayudaOpcion(seccion))
        assertEquals(todas.size, todas.toSet().size)
        // Y lo mismo en la pantalla rehecha (al plegar el Fold): mismas claves en el mismo orden.
        val otra = ClavesPlegado()
        val s2 = otra.unica("r:tka_privacidad")
        assertEquals(todas, listOf(s2, otra.ayudaTitulo(s2), otra.ayudaOpcion(s2), otra.ayudaOpcion(s2)))
    }

    @Test fun conectarChatGptYGuardarClaveDeGeminiPreguntanAntes() {
        val internet = File("src/main/java/com/titanskeyboard/app/InternetActivity.kt").readText()
        val conectar = internet.substringAfter("grupo.accion(R.string.tkn_chatgpt_conectar").substringBefore("grupo.accion(R.string.tkn_chatgpt_cancelar")
        assertTrue("la ventana va antes de conectar", conectar.indexOf("confirmarActivacion(") in 0 until conectar.indexOf("plan.conectar("))
        assertTrue("tkn_chatgpt_info" in conectar)
        val guardar = internet.substringAfter("grupo.accion(R.string.tkn_guardar, principal = true)").substringBefore("grupo.accion(R.string.tkn_borrar_clave")
        assertTrue(guardar.indexOf("confirmarActivacion(") in 0 until guardar.lastIndexOf("guardarTodo(nueva)"))
        assertTrue("tkn_gemini_aviso" in guardar)
        val base = File("src/main/java/com/titanskeyboard/app/PantallaTeclado.kt").readText()
        assertTrue("filterTouchesWhenObscured = true" in base)
        assertTrue("if (dialogoAbierto === este) dialogoAbierto = null" in base)
    }

    @Test fun soloEncenderPideConfirmacion() {
        assertTrue(InterruptorDelicado.pideConfirmacion(encender = true))
        assertFalse(InterruptorDelicado.pideConfirmacion(encender = false))
    }

    @Test fun cancelarDejaElInterruptorComoEstaba() {
        assertFalse("cancelar al encender: sigue apagado", InterruptorDelicado.valorFinal(anterior = false, pedido = true, aceptado = false))
        assertTrue("aceptar: queda encendido", InterruptorDelicado.valorFinal(anterior = false, pedido = true, aceptado = true))
        assertFalse("apagar no pregunta", InterruptorDelicado.valorFinal(anterior = true, pedido = false, aceptado = false))
    }

    @Test fun laTablaDeInterruptoresDelicados() {
        val esperados = setOf(
            "GUIA", "MODO_ABIERTO", "BURBUJA", "AUTOLLENADO", "CAPTURAS",
            "USAR_INTERNET", "CORREGIR_DICTADO", "CORREGIR_PALABRAS", "PROVEEDOR", "VOZ_MEJORADA",
            "ESCUCHA_VIVA", // 1.3.0
            "MICROFONO_ABIERTO", // 1.5.0
            "BUSCAR_INTERNET", // 1.5.0
        )
        assertEquals(esperados, InterruptorDelicado.entries.map { it.name }.toSet())
        // Solo el Modo abierto conserva su pantalla completa de aviso.
        assertEquals(listOf(InterruptorDelicado.MODO_ABIERTO), InterruptorDelicado.entries.filter { it.pantallaPropia })
        InterruptorDelicado.entries.forEach { assertTrue(it.name, it.riesgos.isNotEmpty()) }
    }

    @Test fun losRiesgosSonLosTextosQueYaExistian() {
        val riesgos = InterruptorDelicado.entries.associate { it.name to it.riesgos.map(::nombre) }
        assertEquals(listOf("tkv_aviso"), riesgos["GUIA"])
        assertEquals(listOf("tka_capturas_info"), riesgos["CAPTURAS"])
        assertEquals(listOf("tkn_voz_aviso"), riesgos["VOZ_MEJORADA"])
        assertEquals(listOf("tkn_aviso", "tkn_gratis_aviso", "tkn_gasto_aviso"), riesgos["USAR_INTERNET"])
        assertEquals(listOf("tka_autollenado_info", "tka_autollenado_portapapeles"), riesgos["AUTOLLENADO"])
        assertEquals(listOf("tkv_burbuja_info"), riesgos["BURBUJA"])
        assertEquals(listOf("tkn_corregir_dictado_info"), riesgos["CORREGIR_DICTADO"])
        assertEquals(listOf("tkn_corregir_palabras_info"), riesgos["CORREGIR_PALABRAS"])
        assertEquals(listOf("tkv_vivo_riesgo"), riesgos["ESCUCHA_VIVA"])
        assertEquals(listOf("tkh_abierto_riesgo"), riesgos["MICROFONO_ABIERTO"])
        assertEquals(listOf("tkn_buscar_riesgo"), riesgos["BUSCAR_INTERNET"])
    }

    @Test fun losTextosCopiadosDicenLoMismoQuePrivacidad() {
        // El texto nuevo es una frase sacada tal cual de tka_privacidad_info (no se inventan garantías).
        for (carpeta in carpetas) {
            val privacidad = texto(carpeta, "tka_privacidad_info")!!
            for (copiado in listOf("tka_autollenado_portapapeles")) {
                val frase = texto(carpeta, copiado)!!
                assertTrue("$carpeta/$copiado", frase in privacidad)
            }
        }
    }

    @Test fun cadaTextoNuevoEstaEnLosTresIdiomas() {
        val nuevos = Regex("""<string name="([a-z_]+)"""").findAll(File("src/main/res/values/plegado.xml").readText())
            .map { it.groupValues[1] }.toList()
        assertTrue(nuevos.size >= 10)
        for (carpeta in carpetas) for (n in nuevos) assertTrue("$carpeta/$n", texto(carpeta, n)?.isNotBlank() == true)
        // Los riesgos de cada interruptor existen en los tres idiomas.
        for (carpeta in carpetas) for (t in InterruptorDelicado.entries) for (r in t.riesgos + t.etiqueta) {
            assertTrue("$carpeta/${nombre(r)}", texto(carpeta, nombre(r))?.isNotBlank() == true)
        }
        assertEquals("¿Seguro?", texto("values", "tka_seguro_titulo"))
        assertEquals("Activar", texto("values-es", "tka_seguro_activar_boton"))
        assertEquals("More information", texto("values-en", "tka_mas_informacion"))
    }

    @Test fun elModoAbiertoSigueConSuAvisoVisibleYLasPantallasUsanElPlegado() {
        val base = "src/main/java/com/titanskeyboard/app/"
        val abierto = File(base + "ModoAbiertoActivity.kt").readText()
        assertFalse("el aviso del Modo abierto no va detrás de un «?»", "descripcion(" in abierto)
        assertEquals(5, Regex("""textoFijo\(R\.string\.tkv_riesgo_""").findAll(abierto).count())
        val preferencias = File(base + "PreferenciasActivity.kt").readText()
        for (t in listOf("CAPTURAS", "AUTOLLENADO", "BURBUJA")) {
            assertTrue(t, "interruptorDelicado(InterruptorDelicado.$t" in preferencias)
        }
        assertTrue("la guía pregunta cada vez", "InterruptorDelicado.GUIA" in preferencias)
        assertFalse("ya no se salta el aviso de la guía", "if (ajustesGuia.avisoGuiaVisto) return" in preferencias)
        val internet = File(base + "InternetActivity.kt").readText()
        for (t in listOf("USAR_INTERNET", "CORREGIR_DICTADO", "CORREGIR_PALABRAS", "VOZ_MEJORADA", "BUSCAR_INTERNET")) {
            assertTrue(t, "interruptorDelicado(InterruptorDelicado.$t" in internet)
        }
        assertTrue("InterruptorDelicado.PROVEEDOR" in internet)
        // Ningún interruptor que envía datos se cambia en código sin pasar por la ventana (salvo tras otro aviso aceptado).
        assertFalse(Regex("""(usar|corregir|palabras|vozInterruptor)\?\.isChecked = true""").containsMatchIn(internet))
    }
}
