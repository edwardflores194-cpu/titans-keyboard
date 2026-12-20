package com.titanskeyboard.keyboard

import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** v0.2.4: Escuchar lo copiado sin teclas, con el texto grande y «Parar». */
class LecturaSinTeclasTest {
    @Test fun leerLoCopiadoEscondeLasTeclas() {
        // Leyendo: la zona de voz ocupa el lugar de las teclas aunque no haya dictado.
        val activa = ModoVoz.activa(true, false, capturando = false, finalizando = false, enRevision = false, leyendo = true)
        assertTrue(activa)
        assertFalse(ModoVoz.teclasVisibles(activa, enRevision = false, ampliado = false, leyendo = true))
        // Aunque algo dijera que la voz no está activa, leyendo no se ven las teclas.
        assertFalse(ModoVoz.teclasVisibles(vozActiva = false, enRevision = false, ampliado = false, leyendo = true))
        // El teclado integrado sin dictado avanzado no cambia.
        assertFalse(ModoVoz.activa(false, false, capturando = false, finalizando = false, enRevision = false, leyendo = true))
    }

    @Test fun alTerminarOPararVuelvenLasTeclas() {
        // Sin lectura (terminó, Parar, error): teclas visibles.
        val activa = ModoVoz.activa(true, false, capturando = false, finalizando = false, enRevision = false, leyendo = false)
        assertFalse(activa)
        assertTrue(ModoVoz.teclasVisibles(activa, enRevision = false, ampliado = false, leyendo = false))
    }

    @Test fun lasTeclasNuncaSeQuedanEscondidasSinLectura() {
        assertTrue(ModoVoz.sigueLeyendo(leyendo = true, permitida = true, hayTexto = true))
        // Campo de contraseña, modo privado, teléfono bloqueado o cambio de campo: no permitida.
        assertFalse(ModoVoz.sigueLeyendo(leyendo = true, permitida = false, hayTexto = true))
        // Sin texto en pantalla no puede seguir sonando la voz.
        assertFalse(ModoVoz.sigueLeyendo(leyendo = true, permitida = true, hayTexto = false))
        assertFalse(ModoVoz.sigueLeyendo(leyendo = false, permitida = true, hayTexto = true))
        // Todas las combinaciones: si la lectura no sigue, ni la voz ni la zona esconden las teclas.
        for (leyendo in listOf(true, false)) for (permitida in listOf(true, false)) for (hayTexto in listOf(true, false)) {
            val sigue = ModoVoz.sigueLeyendo(leyendo, permitida, hayTexto)
            val activa = ModoVoz.activa(true, false, capturando = false, finalizando = false, enRevision = false, leyendo = sigue)
            assertEquals(!sigue, ModoVoz.teclasVisibles(activa, enRevision = false, ampliado = false, leyendo = sigue))
        }
    }

    @Test fun elDictadoSigueIgualSinLectura() {
        // Los valores de siempre (sin el parámetro nuevo) no cambian.
        assertTrue(ModoVoz.activa(true, true, capturando = true, finalizando = false, enRevision = false))
        assertFalse(ModoVoz.activa(true, true, capturando = false, finalizando = false, enRevision = false))
        assertFalse(ModoVoz.teclasVisibles(vozActiva = false, enRevision = true, ampliado = true))
        assertTrue(ModoVoz.teclasVisibles(vozActiva = false, enRevision = false, ampliado = false))
    }

    @Test fun cadaFinDeLecturaTieneSuAviso() {
        assertEquals(FinLectura.TERMINADA, FinLectura.de("Lectura terminada"))
        assertEquals(FinLectura.TERMINADA, FinLectura.de(""))
        assertEquals(FinLectura.PAUSA, FinLectura.de("Pausa · Reanudar desde esta frase"))
        assertEquals(FinLectura.OCUPADO, FinLectura.de("Audio ocupado"))
        assertEquals(FinLectura.FALLO, FinLectura.de("Lectura interrumpida"))
        assertEquals(FinLectura.FALLO, FinLectura.de("Instala una voz local de español en Android"))
        assertEquals(FinLectura.FALLO, FinLectura.de("El lector de Android no está disponible"))
        assertEquals(FinLectura.FALLO, FinLectura.de("La voz local no pudo leer esta frase"))
    }

    @Test fun losMensajesDelLectorSonLosQueSeReconocen() {
        // Si alguien cambia estos textos en LectorLocal, esta prueba avisa (FinLectura depende de ellos).
        // v0.2.10: LectorLocal usa los textos de FinLectura (en español o en inglés, según el teléfono).
        val lector = File("src/main/java/com/titanskeyboard/keyboard/LectorLocal.kt").readText()
        for (texto in listOf("FinLectura.terminada", "FinLectura.pausa", "FinLectura.ocupado")) {
            assertTrue(texto, texto in lector)
        }
        for (ingles in listOf(false, true)) {
            Interfaz.ingles = ingles
            try {
                assertEquals(FinLectura.TERMINADA, FinLectura.de(FinLectura.terminada))
                assertEquals(FinLectura.PAUSA, FinLectura.de(FinLectura.pausa))
                assertEquals(FinLectura.OCUPADO, FinLectura.de(FinLectura.ocupado))
            } finally {
                Interfaz.ingles = false
            }
        }
    }

    @Test fun laOndaDeLecturaEsSuaveYQuietaSinAnimaciones() {
        for (i in 0 until OndaVoz.BARRAS) for (fase in listOf(0f, .5f, 3.3f, 40f)) {
            val valor = OndaVoz.altura(i, EstadoVoz.LEYENDO, 0f, fase, quieta = false)
            assertTrue(valor in .08f..1f)
            // Suave: nunca tan alta como la voz fuerte al dictar.
            assertTrue(valor <= .4f)
            // No depende de la voz (no hay micrófono).
            assertEquals(valor, OndaVoz.altura(i, EstadoVoz.LEYENDO, 1f, fase, quieta = false), 0f)
            assertEquals(OndaVoz.altura(i, EstadoVoz.LEYENDO, 0f, 0f, true), OndaVoz.altura(i, EstadoVoz.LEYENDO, 0f, fase, true), 0f)
        }
        // Lenta: en un cuadro (33 ms) cada barra casi no cambia.
        val centro = OndaVoz.BARRAS / 2
        val antes = OndaVoz.altura(centro, EstadoVoz.LEYENDO, 0f, 1f, false)
        val despues = OndaVoz.altura(centro, EstadoVoz.LEYENDO, 0f, 1.033f, false)
        assertTrue(kotlin.math.abs(despues - antes) < .02f)
    }

    @Test fun laLecturaSeProtegeDeCapturasComoLaRevision() {
        // El servicio pasa la lectura como enRevision: sin capturas permitidas, la ventana se protege.
        assertTrue(CapturasPantalla.tecladoProtegido(true, false, false, false, enRevision = true, dictando = false))
        assertFalse(CapturasPantalla.tecladoProtegido(true, true, false, false, enRevision = true, dictando = false))
    }

    @Test fun loCopiadoSigueConSusAvisos() {
        assertEquals(LecturaCopiada.Resultado.Leer("Te llamo luego"), LecturaCopiada.decidir("Te llamo luego\n", false))
        assertEquals(LecturaCopiada.Resultado.Sensible, LecturaCopiada.decidir("1234", true))
        assertEquals(LecturaCopiada.Resultado.SinTexto, LecturaCopiada.decidir("", false))
        assertEquals(LecturaCopiada.Resultado.Largo, LecturaCopiada.decidir("a".repeat(LecturaCopiada.MAXIMO + 1), false))
        assertTrue(LecturaCopiada.decidir("a".repeat(LecturaCopiada.MAXIMO), false) is LecturaCopiada.Resultado.Leer)
    }

    @Test fun elTecladoNoPideAccesoNuevo() {
        // Solo vibración en el manifiesto del teclado: nada de Internet ni permisos nuevos.
        val manifiesto = File("src/main/AndroidManifest.xml").readText()
        val permisos = Regex("""uses-permission\s+android:name="([^"]+)"""").findAll(manifiesto).map { it.groupValues[1] }.toList()
        // 1.3.0: el oído vivo de la guía suma su servicio en primer plano de micrófono y su notificación (nada de Internet).
        assertEquals(listOf("android.permission.VIBRATE", "android.permission.FOREGROUND_SERVICE", "android.permission.FOREGROUND_SERVICE_MICROPHONE", "android.permission.POST_NOTIFICATIONS"), permisos)
        assertFalse("INTERNET" in manifiesto)
    }

    @Test fun elServicioNoGuardaNiRegistraLoCopiado() {
        // El texto leído no va a registros ni a preferencias desde el servicio.
        val servicio = File("src/main/java/com/titanskeyboard/keyboard/TitansInputMethodService.kt").readText()
        assertFalse("Log." in servicio)
        assertFalse(Regex("""putString\([^)]*textoEnLectura""").containsMatchIn(servicio))
        // Se lee el portapapeles en un solo lugar (al tocar Escuchar).
        assertEquals(1, Regex("""primaryClip""").findAll(servicio).count())
        // 1.2.0: el chip «Pegar código» lee en su propio archivo, también sin registros ni preferencias.
        val codigo = File("src/main/java/com/titanskeyboard/keyboard/PortapapelesCodigo.kt").readText()
        assertFalse("Log." in codigo)
        assertFalse("SharedPreferences" in codigo || "putString" in codigo || "edit()" in codigo)
        assertEquals(1, Regex("""\.primaryClip\b""").findAll(codigo).count())
        assertTrue(codigo.indexOf("primaryClipDescription") < codigo.indexOf(".primaryClip "))
    }
}
