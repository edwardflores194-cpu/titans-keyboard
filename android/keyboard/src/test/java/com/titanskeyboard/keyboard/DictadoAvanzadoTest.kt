package com.titanskeyboard.keyboard

import android.view.inputmethod.InputConnection
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy

class DictadoAvanzadoTest {
    @Test fun insertaSoloSegmentosEstablesYConservaRepeticionesReales() {
        val buffer = StringBuilder()
        val llamadas = mutableListOf<String>()
        val conexion = Proxy.newProxyInstance(InputConnection::class.java.classLoader, arrayOf(InputConnection::class.java)) { _, metodo, args ->
            llamadas.add(metodo.name)
            assertEquals("commitText", metodo.name)
            assertEquals(1, args!![1])
            buffer.append(args[0] as String)
            true
        } as InputConnection
        val editor = EditorActivo().also { it.abrir(conexion, 0, 0) }
        val ancla = AnclaDictado(0)
        val sesion = SesionDictado()
        val captura = sesion.iniciar(true, ModoDictado.DIRECTO, ancla)!!
        sesion.graba(captura, 100)
        fun confirmar(n: Int, texto: String) = sesion.confirmar(captura, SegmentoDictado(n, texto)) {
            ancla.insertar(CursorDictado(buffer.length, buffer.lastOrNull()), it, editor.destino(conexion)!!)
        }
        sesion.parcial(captura, "hola algo")
        assertEquals("", buffer.toString())
        assertTrue(confirmar(0, "hola"))
        assertTrue(confirmar(0, "hola"))
        repeat(300) { sesion.parcial(captura, "") }
        assertEquals(OrdenDictado.CAPTURAR, captura.control.actual)
        assertEquals(100L, sesion.inicioGrabacion)
        assertTrue(confirmar(1, "hola"))
        sesion.finalizar()
        assertTrue(confirmar(2, "fin"))
        assertEquals(SesionDictado.Fin.INSERTADO, sesion.terminado(captura, true))
        assertEquals("hola hola fin", buffer.toString())
        assertEquals(List(3) { "commitText" }, llamadas)
        assertFalse(sesion.insertar { error("Directo no entrega un borrador") })
    }

    @Test fun cancelacionConservaLoInsertadoYDescartaFinOCapturaAnterior() {
        val sesion = SesionDictado()
        val insertado = mutableListOf<String>()
        val captura = sesion.iniciar(true, ModoDictado.DIRECTO, AnclaDictado(0))!!
        sesion.graba(captura, 120)
        assertTrue(sesion.confirmar(captura, SegmentoDictado(0, "primero"), insertado::add))
        sesion.finalizar()
        sesion.invalidar()
        val otra = sesion.iniciar(true, ModoDictado.DIRECTO, AnclaDictado(4))!!
        sesion.graba(otra, 200)
        assertTrue(sesion.confirmar(captura, SegmentoDictado(1, "tardío"), insertado::add))
        assertNull(sesion.terminado(captura, true))
        assertEquals(listOf("primero"), insertado)
        assertEquals(OrdenDictado.CANCELAR, captura.control.actual)
        assertEquals(SesionDictado.Estado.GRABANDO, sesion.estado)
    }

    @Test fun unaSecuenciaConHuecoODestinoRechazadoNuncaAvanza() {
        val sesion = SesionDictado()
        assertNull(sesion.iniciar(true, ModoDictado.DIRECTO))
        val captura = sesion.iniciar(true, ModoDictado.DIRECTO, AnclaDictado(0))!!
        sesion.graba(captura, 100)
        assertFalse(sesion.confirmar(captura, SegmentoDictado(1, "fuera de orden")) { error("No se puede insertar") })
        assertFalse(sesion.confirmar(captura, SegmentoDictado(0, "rechazado")) { false })
        sesion.invalidar()
        assertTrue(sesion.confirmar(captura, SegmentoDictado(0, "sin reintento")) { error("No se puede insertar") })
    }

    @Test fun anclaNoEscribeSiElCursorCambioOYaNoSePuedeVerificar() {
        val ancla = AnclaDictado(3)
        assertFalse(ancla.insertar(null, "hola") { error("No se puede insertar") })
        assertFalse(ancla.insertar(CursorDictado(5, ' '), "hola") { error("No se puede insertar") })
        assertTrue(ancla.insertar(CursorDictado(3, 'x'), "hola") { it == " hola" })
        assertTrue(ancla.aceptarSeleccion(3, 3, 8, 8))
        assertFalse(ancla.aceptarSeleccion(8, 8, 9, 12))
        assertFalse(ancla.aceptarSeleccion(8, 8, 1, 1))
    }

    @Test fun anclaAdmiteConfirmacionesAgrupadasYRespetaEspacios() {
        val ancla = AnclaDictado(1)
        assertTrue(ancla.insertar(CursorDictado(1, ' '), "hola") { it == "hola" })
        assertTrue(ancla.insertar(CursorDictado(5, 'a'), "mundo") { it == " mundo" })
        assertTrue(ancla.aceptarSeleccion(1, 1, 11, 11))
        assertFalse(ancla.aceptarSeleccion(11, 11, 5, 5))
    }

    @Test fun revisionSoloEscribeAlElegirInsertar() {
        val sesion = SesionDictado()
        val captura = sesion.iniciar(true, ModoDictado.REVISION)!!
        sesion.graba(captura, 0)
        assertTrue(sesion.confirmar(captura, SegmentoDictado(0, "fragmento")) { error("No se puede insertar") })
        sesion.finalizar()
        assertEquals(SesionDictado.Fin.BORRADOR, sesion.terminado(captura, true))
        assertTrue(sesion.insertar { it == "fragmento" })
        assertFalse(sesion.insertar { error("No se puede insertar de nuevo") })
    }
}
