package com.titanskeyboard.keyboard.guia

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.2.12 · Guía de pantalla: del árbol de nodos a la lista numerada que ve la IA (sin teléfono). */
class LectorPantallaTest {
    private class Falso(
        override val texto: String? = null,
        override val descripcion: String? = null,
        override val pista: String? = null,
        override val tocable: Boolean = false,
        override val editable: Boolean = false,
        override val contrasena: Boolean = false,
        override val visible: Boolean = true,
        override val limites: Limites = Limites(0, 0, 100, 50),
        private val hijos: List<LectorPantalla.Nodo> = emptyList(),
    ) : LectorPantalla.Nodo {
        override val clase: String? = null
        override fun hijos() = hijos
    }

    private fun raiz(vararg hijos: LectorPantalla.Nodo) = Falso(limites = Limites(0, 0, 1080, 2400), hijos = hijos.toList())

    @Test fun botonJuntaElTextoDeSusHijosYLosIndicesSonEstables() {
        val pantalla = raiz(
            Falso(texto = "Reporte de crédito"),
            Falso(tocable = true, limites = Limites(10, 200, 500, 300), hijos = listOf(Falso(texto = "Ver"), Falso(texto = "reporte"))),
            Falso(texto = "Ayuda", tocable = true, limites = Limites(10, 400, 200, 450)),
        )
        val l = LectorPantalla.extraer(pantalla, modoAbierto = false)
        assertEquals(listOf("Reporte de crédito", "Ver reporte", "Ayuda"), l.elementos.map { it.texto })
        assertEquals(listOf(0, 1, 2), l.elementos.map { it.indice })
        assertEquals(listOf(false, true, true), l.elementos.map { it.tocable })
        assertEquals(Limites(10, 200, 500, 300), l.elementos[1].limites)
        assertEquals(3, l.nodos.size)
        assertFalse(l.recortado)
    }

    @Test fun tocableDentroDeTocableEsAparte() {
        val tarjeta = Falso(tocable = true, hijos = listOf(Falso(texto = "Equifax"), Falso(texto = "Abrir", tocable = true)))
        val l = LectorPantalla.extraer(raiz(tarjeta), false)
        assertEquals(listOf("Equifax", "Abrir"), l.elementos.map { it.texto })
    }

    @Test fun invisiblesYSinTamanoNoSalen() {
        val l = LectorPantalla.extraer(raiz(
            Falso(texto = "Oculto", visible = false),
            Falso(texto = "Cero", limites = Limites(5, 5, 5, 5)),
            Falso(texto = "Visible"),
        ), false)
        assertEquals(listOf("Visible"), l.elementos.map { it.texto })
    }

    @Test fun contrasenaNuncaSeLeeEnNingunModo() {
        for (abierto in listOf(false, true)) {
            val l = LectorPantalla.extraer(raiz(Falso(texto = "MiClaveSecreta!", pista = "Password", editable = true, contrasena = true)), abierto)
            val t = l.elementos.single()
            assertTrue(t.esCampo)
            assertFalse(t.texto, t.texto.contains("MiClaveSecreta"))
            assertTrue(t.texto.startsWith("[campo de contraseña]"))
        }
    }

    @Test fun campoPrivadoEnModoSeguroYNormalEnModoAbierto() {
        val ssn = Falso(texto = "Rosales", pista = "Mother's maiden name", editable = true)
        val seguro = LectorPantalla.extraer(raiz(ssn), false).elementos.single().texto
        assertTrue(seguro, seguro.startsWith("[campo privado]"))
        assertFalse(seguro, seguro.contains("Rosales"))
        val abierto = LectorPantalla.extraer(raiz(ssn), true).elementos.single().texto
        assertTrue(abierto, abierto.contains("Rosales"))
    }

    @Test fun campoNormalMuestraPistaYContenidoLimpio() {
        val url = Falso(texto = "annualcreditreport.com", pista = "Search or type web address", editable = true)
        val t = LectorPantalla.extraer(raiz(url), false).elementos.single()
        assertEquals("[campo] Search or type web address = annualcreditreport.com", t.texto)
        assertTrue(t.esCampo && t.tocable)
        // El contenido de un campo no se vuelve a leer como texto suelto.
        val conHijo = Falso(texto = "hola", editable = true, hijos = listOf(Falso(texto = "hola")))
        assertEquals(1, LectorPantalla.extraer(raiz(conHijo), false).elementos.size)
    }

    @Test fun botonSinTextoSeNombra() {
        val l = LectorPantalla.extraer(raiz(Falso(tocable = true)), false)
        assertEquals("[botón sin texto]", l.elementos.single().texto)
    }

    @Test fun usaLaDescripcionSiNoHayTexto() {
        val l = LectorPantalla.extraer(raiz(Falso(descripcion = "Atrás", tocable = true)), false)
        assertEquals("Atrás", l.elementos.single().texto)
    }

    @Test fun limpiaClavesYDatosDelTexto() {
        val clave = "gsk_" + "Ab1".repeat(12)
        val l = LectorPantalla.extraer(raiz(Falso(texto = "Tu clave $clave"), Falso(texto = "SSN 123-45-6789")), false)
        assertFalse(l.elementos[0].texto.contains("Ab1Ab1"))
        assertFalse(l.elementos[1].texto.contains("6789"))
        val abierto = LectorPantalla.extraer(raiz(Falso(texto = "Tu clave $clave")), true)
        assertFalse(abierto.elementos[0].texto.contains("Ab1Ab1"))
    }

    @Test fun recortaASeisMilCaracteres() {
        val muchos = (1..40).map { Falso(texto = "Mensaje $it " + "palabra ".repeat(40)) }
        val l = LectorPantalla.extraer(raiz(*muchos.toTypedArray()), false)
        assertTrue(l.recortado)
        assertTrue(l.elementos.sumOf { it.texto.length } <= LectorPantalla.MAXIMO)
        assertTrue(l.elementos.all { it.texto.length <= 400 })
        assertEquals(l.elementos.size, l.nodos.size)
    }

    @Test fun profundidadExageradaNoRevienta() {
        var nodo: LectorPantalla.Nodo = Falso(texto = "fondo")
        repeat(200) { nodo = Falso(hijos = listOf(nodo)) }
        val l = LectorPantalla.extraer(nodo, false)
        assertTrue(l.recortado)
    }
}
