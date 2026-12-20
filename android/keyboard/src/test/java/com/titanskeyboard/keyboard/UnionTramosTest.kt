package com.titanskeyboard.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

/** 1.3.0 · Habla rápida: al unir dos tramos con solape se quitan las palabras repetidas, sin comerse las dichas de verdad. */
class UnionTramosTest {
    private fun unir(a: String, b: String) = UnionTramos.quitarRepetido(a, b)

    @Test fun quitaLoQueSeRepitePorElSolape() {
        assertEquals("una casa en la playa.", unir("Quiero comprar", "comprar una casa en la playa."))
        assertEquals("con el charge-off de Experian.", unir("Necesito ayuda", "Ayuda con el charge-off de Experian."))
        assertEquals("mañana a las ocho.", unir("nos vemos el lunes", "el lunes mañana a las ocho."))
    }

    @Test fun repeticionLegitimaSobrevive() {
        // «es muy muy bueno»: el solape trae un «muy»; el segundo se dijo de verdad.
        assertEquals("muy bueno", unir("Eso es muy", "muy muy bueno"))
        // «te dije que no, no quiero»: se quita solo el «no» del solape.
        assertEquals("no quiero ir.", unir("Te dije que no,", "no, no quiero ir."))
        // Sin solape que coincida, no se quita nada.
        assertEquals("No, no, gracias.", unir("Hola", "No, no, gracias."))
    }

    @Test fun ignoraMayusculasTildesYSignos() {
        assertEquals("lo pago mañana.", unir("Sí, está", "esta, lo pago mañana."))
        assertEquals("dos tres", unir("uno.", "¿Uno? dos tres"))
    }

    @Test fun palabraPartidaEnElCorte() {
        assertEquals("y bonita.", unir("una casa grande", "ande y bonita."))
        // Una o dos letras sueltas no bastan para quitar nada.
        assertEquals("de la casa", unir("una casa grande", "de la casa"))
    }

    @Test fun palabraPartidaAlFinalDelTramoAnterior() {
        // «Mañana ten.» + «Mañana tengo que…»: se quita «Mañana» y queda «tengo» entera.
        assertEquals("tengo que levantarme.", unir("Las niñas duermen. Mañana ten.", "Mañana tengo que levantarme."))
        // Una sola palabra partida no quita nada (podría ser otra palabra).
        assertEquals("decir algo", unir("quiero de", "decir algo"))
    }

    @Test fun palabrasMalEntendidasEnElCorteSeSaltan() {
        assertEquals("ya está en cero.", unir("en el reporte, pero el balance es un.", "Pero el balance ya está en cero."))
        // Con una sola palabra coincidente no se salta nada (podría ser una repetición de verdad).
        assertEquals("No, gracias.", unir("dije que no y luego", "No, gracias."))
    }

    @Test fun hablaRapidaHastaSeisPalabras() {
        assertEquals("agendes tu orientación.", unir("Te dejo el enlace para que.", "Dejo el enlace para que agendes tu orientación."))
        // Nunca más de seis palabras.
        assertEquals("g h", unir("a b c d e f", "a b c d e f g h"))
        assertEquals("a b c d e f g h", UnionTramos.quitarRepetido("z", "a b c d e f g h"))
        assertEquals("h", unir("x b c d e f g", "b c d e f g h"))
    }

    @Test fun laMismaPalabraRepetidaSoloPierdeUna() {
        // «es cinco cinco cinco tres» cortado tras el segundo «cinco»: el solape trae «cinco».
        assertEquals("cinco tres", unir("es cinco cinco", "cinco cinco tres"))
        // «es muy muy» + «muy muy bueno»: se quita solo un «muy» (mejor una repetición de más que borrar una dicha).
        assertEquals("muy bueno", unir("es muy muy", "muy muy bueno"))
        // «no, no, no»
        assertEquals("no, quiero ir.", unir("Te dije que no, no,", "no, no, quiero ir."))
        // Palabras distintas sí se quitan todas.
        assertEquals("tres", unir("uno dos", "uno dos tres"))
    }

    @Test fun nuncaMasDeLoQueCabeEnElSolape() {
        // Ritmo de 2 palabras por segundo: en 0,75 s caben 2.
        val dos = UnionTramos.palabrasEnSolape(palabras = 10, segundos = 5.0, segundosSolape = 0.75)
        assertEquals(2, dos)
        assertEquals("Dejo el enlace para que agendes", UnionTramos.quitarRepetido("Te dejo el enlace para que.", "Dejo el enlace para que agendes", dos))
        assertEquals("agendes", UnionTramos.quitarRepetido("Te dejo el enlace para que.", "para que agendes", dos))
        // Habla muy rápida: más palabras, con tope de seis; sin ritmo conocido, el tope.
        assertEquals(6, UnionTramos.palabrasEnSolape(80, 8.0, 0.75))
        assertEquals(1, UnionTramos.palabrasEnSolape(1, 10.0, 0.75))
        assertEquals(UnionTramos.MAX_PALABRAS, UnionTramos.palabrasEnSolape(0, 0.0, 0.75))
        assertEquals(3, UnionTramos.contarPalabras("Hola, ¿cómo estás ?"))
    }

    @Test fun casosVacios() {
        assertEquals("hola", unir("", " hola "))
        assertEquals("", unir("hola", ""))
        assertEquals("", unir("hola mundo", "mundo"))
    }
}
