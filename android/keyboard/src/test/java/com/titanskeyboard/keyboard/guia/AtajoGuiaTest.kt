package com.titanskeyboard.keyboard.guia

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 1.2.0 · Atajo de Accesibilidad, burbuja de la guía, menú dorado y escucha de la meta. */
class AtajoGuiaTest {
    // ---------------- Atajo ----------------

    @Test fun elAtajoAbreElMenuSoloConLaGuiaEncendidaYElTelefonoDesbloqueado() {
        assertEquals(ReglasAtajo.Camino.MENU_DORADO, ReglasAtajo.de(guiaEncendida = true, bloqueado = false))
        assertEquals(ReglasAtajo.Camino.AVISO_GUIA_APAGADA, ReglasAtajo.de(guiaEncendida = false, bloqueado = false))
        assertEquals(ReglasAtajo.Camino.NADA, ReglasAtajo.de(guiaEncendida = true, bloqueado = true))
        assertEquals(ReglasAtajo.Camino.NADA, ReglasAtajo.de(guiaEncendida = false, bloqueado = true))
    }

    @Test fun menuDoradoEnModoPrivado() {
        assertFalse(ReglasAtajo.menuPermitido(MenuDorado.Opcion.GUIAME, true))
        assertFalse(ReglasAtajo.menuPermitido(MenuDorado.Opcion.TRADUCIR, true))
        assertFalse(ReglasAtajo.menuPermitido(MenuDorado.Opcion.SI, true))
        assertTrue(ReglasAtajo.menuPermitido(MenuDorado.Opcion.LEER, true))
        assertTrue(ReglasAtajo.menuPermitido(MenuDorado.Opcion.PARAR, true))
        assertTrue(MenuDorado.Opcion.entries.all { ReglasAtajo.menuPermitido(it, false) })
    }

    // ---------------- Burbuja ----------------

    @Test fun cuandoSeVeLaBurbuja() {
        fun ver(guia: Boolean = true, servicio: Boolean = true, burbuja: Boolean = true, teclado: Boolean = false,
                bloqueado: Boolean = false) = ReglasBurbuja.visible(guia, servicio, burbuja, teclado, bloqueado)
        assertTrue(ver())
        assertFalse(ver(guia = false))
        assertFalse(ver(servicio = false))
        assertFalse(ver(burbuja = false))
        assertFalse(ver(teclado = true)) // nunca tapa el teclado
        assertFalse(ver(bloqueado = true))
    }

    @Test fun laPosicionNoSeSaleDeLaPantalla() {
        assertEquals(840 to 0, ReglasBurbuja.posicion(1f, 0f, 1000, 2000, 160))
        assertEquals(0 to 1840, ReglasBurbuja.posicion(-3f, 9f, 1000, 2000, 160))
        val (fx, fy) = ReglasBurbuja.fraccion(420, 920, 1000, 2000, 160)
        assertEquals(0.5f, fx, 0.001f)
        assertEquals(0.5f, fy, 0.001f)
        assertEquals(420 to 920, ReglasBurbuja.posicion(fx, fy, 1000, 2000, 160))
    }

    @Test fun laBurbujaNoUsaImagenes() {
        val codigo = File("src/main/java/com/titanskeyboard/keyboard/guia/BurbujaGuia.kt").readText()
        assertFalse("R.drawable" in codigo)
        assertFalse("BitmapFactory" in codigo)
        assertTrue("0xFF14110D" in codigo)
        assertTrue("0xFFD9B65E" in codigo)
    }

    // ---------------- Escucha de la meta ----------------

    @Test fun silencioDeDoceSegundosCancela() {
        val e = EscuchaMeta(0)
        assertEquals(EscuchaMeta.Accion.SEGUIR, e.revisar(11_999))
        assertEquals(EscuchaMeta.Accion.CANCELAR, e.revisar(12_000))
    }

    @Test fun unaPausaTrasHablarTermina() {
        val e = EscuchaMeta(0)
        e.parcial("abrir", 2_000)
        assertEquals(EscuchaMeta.Accion.SEGUIR, e.revisar(3_000))
        e.confirmado("abrir mi correo", 3_500)
        assertEquals("abrir mi correo", e.texto)
        assertEquals(EscuchaMeta.Accion.SEGUIR, e.revisar(5_000))
        assertEquals(EscuchaMeta.Accion.TERMINAR, e.revisar(3_500 + EscuchaMeta.PAUSA_FIN_MS))
        // Hablar despacio no corta a los 12 s: hay texto.
        assertEquals(EscuchaMeta.Accion.TERMINAR, e.revisar(13_000))
    }

    @Test fun nuncaMasDeTreintaSegundos() {
        val e = EscuchaMeta(0)
        var t = 0L
        while (t < 29_000) { t += 1_000; e.parcial("palabra $t", t) }
        assertEquals(EscuchaMeta.Accion.SEGUIR, e.revisar(29_500))
        assertEquals(EscuchaMeta.Accion.TERMINAR, e.revisar(30_000))
        assertEquals(EscuchaMeta.Accion.CANCELAR, EscuchaMeta(0).revisar(30_000))
    }

    // ---------------- Manifest ----------------

    @Test fun elManifestNoTraeReceptoresExportadosNiPermisosDeMas() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertFalse("<receiver" in manifest)
        // 1.3.0: los tres de «Escuchar entre tareas» (servicio en primer plano de micrófono y su notificación), nada más.
        assertEquals(listOf("android.permission.VIBRATE", "android.permission.FOREGROUND_SERVICE",
            "android.permission.FOREGROUND_SERVICE_MICROPHONE", "android.permission.POST_NOTIFICATIONS"),
            Regex("""uses-permission android:name="([^"]+)"""").findAll(manifest).map { it.groupValues[1] }.toList())
        val accesibilidad = File("src/main/res/xml/guia_accesibilidad.xml").readText()
        assertTrue("""android:canPerformGestures="false"""" in accesibilidad)
        assertTrue("""android:canTakeScreenshot="false"""" in accesibilidad)
    }

    /**
     * 1.3.0: la guía no depende de ninguna otra app: el código no se enlaza, no manda difusiones ni consulta
     * proveedores de otra app, y no nombra paquetes ajenos para abrir componentes.
     */
    @Test fun laGuiaNoDependeDeOtraApp() {
        val puentes = Regex("""bindService\(|sendBroadcast\(|sendOrderedBroadcast\(|"content://|setPackage\("[^"]+"\)|setClassName\("""")
        val hallados = File("src/main/java").walkTopDown().filter { it.isFile && it.extension == "kt" }
            .filter { puentes.containsMatchIn(it.readText()) }.map { it.path }.toList()
        assertEquals(emptyList<String>(), hallados)
    }
}
