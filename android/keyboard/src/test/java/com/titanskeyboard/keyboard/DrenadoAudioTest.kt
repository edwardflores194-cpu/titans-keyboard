package com.titanskeyboard.keyboard

import org.junit.Assert.*
import org.junit.Test

/** Pruebas de la v0.2.1 (auditoría del 16 de diciembre de 2026): M-2. */
class DrenadoAudioTest {
    // ---------- M-2: drenar el grabador al detener ----------

    @Test fun recogeLoQueQuedabaHastaQueElGrabadorNoTieneMas() {
        val bloques = ArrayDeque(listOf(1600, 1600, 800, 0, 1600))
        val pedidos = mutableListOf<Pair<Int, Int>>()
        assertEquals(4000, DrenadoAudio.recoger(8000) { desde, maximo -> pedidos += desde to maximo; bloques.removeFirst() })
        assertEquals(listOf(0 to 8000, 1600 to 6400, 3200 to 4800, 4000 to 4000), pedidos)
    }

    @Test fun nuncaRecogeMasQueLoQueCabeEnElBuferDelGrabador() {
        // R-3: aunque siga entrando audio (dicho después de «Detener»), el tope es lo que cabe en el búfer.
        var lecturas = 0
        assertEquals(4000, DrenadoAudio.recoger(4000) { _, maximo -> lecturas++; minOf(1600, maximo) })
        assertEquals(3, lecturas)
        // Una lectura que devuelve de más no pasa el tope.
        assertEquals(4000, DrenadoAudio.recoger(4000) { _, _ -> 9999 })
    }

    @Test fun recogerSeCortaSiLaSesionDejaDeSerValida() {
        assertEquals(-1, DrenadoAudio.recoger(4000) { _, _ -> -1 })
        val bloques = ArrayDeque(listOf(1600, -1))
        assertEquals(-1, DrenadoAudio.recoger(4000) { _, _ -> bloques.removeFirst() })
    }
}
