package com.titanskeyboard.app

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.2.3 · C2: «Escuchar con Titans» y el manifiesto sin permisos nuevos. */
class EscucharTitansTest {
    @Test fun leeSoloTextoValidoYConElMicrofonoLibre() {
        assertEquals(EscuchaExterna.Decision.Leer("Hola, ¿cómo estás?"), EscuchaExterna.decidir("  Hola, ¿cómo estás? ", false))
        assertEquals(EscuchaExterna.Decision.Vacio, EscuchaExterna.decidir(null, false))
        assertEquals(EscuchaExterna.Decision.Vacio, EscuchaExterna.decidir("   ", false))
        assertEquals(EscuchaExterna.Decision.Largo, EscuchaExterna.decidir("a".repeat(12_001), false))
        assertEquals(EscuchaExterna.Decision.Ocupado, EscuchaExterna.decidir("Hola", true))
    }

    @Test fun unIntentDanadoNoTumbaElProceso() {
        assertEquals(null, EscuchaExterna.leerSeguro { throw IllegalStateException("Bundle dañado") })
        assertEquals(null, EscuchaExterna.leerSeguro { throw RuntimeException("BadParcelableException") })
        assertEquals(null, EscuchaExterna.leerSeguro { throw OutOfMemoryError() })
        assertEquals(null, EscuchaExterna.leerSeguro { null })
        val gigante = EscuchaExterna.leerSeguro { "a".repeat(5_000_000) }
        assertEquals(EscuchaExterna.MAXIMO + 1, gigante?.length)
        assertEquals(EscuchaExterna.Decision.Largo, EscuchaExterna.decidir(gigante, false))
        assertEquals(EscuchaExterna.Decision.Vacio, EscuchaExterna.decidir(EscuchaExterna.leerSeguro { error("x") }, false))
    }

    @Test fun elManifiestoSoloAgregaElFiltroDeTextoSinPermisos() {
        val app = File("src/main/AndroidManifest.xml").readText()
        val teclado = File("../keyboard/src/main/AndroidManifest.xml").readText()
        val permisos = Regex("""uses-permission[^>]*android:name="([^"]+)"""").findAll(app + teclado)
            .map { it.groupValues[1] }.toSortedSet()
        // v0.2.5: el único permiso nuevo es INTERNET, solo en la app (IA y Traducir) y solo HTTPS. v0.2.6: ninguno nuevo.
        assertEquals(
            // 1.3.0: más los tres del oído vivo de la guía (servicio en primer plano de micrófono y su notificación).
            sortedSetOf("android.permission.INTERNET", "android.permission.RECORD_AUDIO", "android.permission.VIBRATE",
                "android.permission.FOREGROUND_SERVICE", "android.permission.FOREGROUND_SERVICE_MICROPHONE", "android.permission.POST_NOTIFICATIONS",
                // 1.4.0: ya lo traía ML Kit; ahora también lo usa la app (red de uso medido) y se declara a la vista.
                "android.permission.ACCESS_NETWORK_STATE"), permisos,
        )
        assertFalse(teclado.contains("INTERNET"))
        assertTrue(app.contains("""android:usesCleartextTraffic="false""""))
        val actividad = Regex("""<activity\s+android:name="\.EscucharActivity"[\s\S]*?</activity>""").find(app)?.value.orEmpty()
        assertTrue(actividad.contains("android.intent.action.PROCESS_TEXT"))
        assertTrue(actividad.contains("""android:mimeType="text/plain""""))
        assertTrue(actividad.contains("""android:excludeFromRecents="true""""))
    }
}
