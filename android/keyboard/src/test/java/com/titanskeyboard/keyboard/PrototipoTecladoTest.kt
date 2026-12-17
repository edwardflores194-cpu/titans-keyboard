package com.titanskeyboard.keyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy

class PrototipoTecladoTest {
    @Test fun filaNumericaPermaneceEnLetrasMayusculasSimbolosEIdiomas() {
        val teclas = Teclas()
        val numeros = ('1'..'9').map(Char::toString) + "0"
        assertEquals(numeros, teclas.filasBase().first())
        assertEquals("q w e r t y u i o p".split(' '), teclas.filasBase()[1])
        assertEquals("ñ", teclas.filasBase()[2].last())
        teclas.cambiarMayusculas()
        assertEquals("Ñ", teclas.rotulo(teclas.filasBase()[2].last()))
        assertTrue(teclas.escribioLetra())
        assertEquals("ñ", teclas.filasBase()[2].last())
        teclas.cambiarIdioma()
        assertEquals(Idioma.EN, teclas.idioma)
        assertFalse("ñ" in teclas.filasBase()[2])
        assertEquals(listOf("ñ"), teclas.variantes("n"))
        assertEquals(numeros, teclas.filasBase().first())
        teclas.cambiarSimbolos()
        assertEquals(numeros, teclas.filasBase().first())
        assertTrue("?" in teclas.filasBase()[2])
    }

    @Test fun teclasYDictadoReemplazanSeleccionSinAccionDeEnvio() {
        val llamadas = mutableListOf<Pair<String, List<Any?>>>()
        val campo = conexion(llamadas)
        val editor = EditorActivo()
        editor.abrir(campo, 4, 8)
        val destino = editor.destino(campo)!!
        for (tecla in listOf("ñ", " ", "A", "7", ".")) assertTrue(editor.insertar(campo, tecla))
        editor.actualizaSeleccion(1, 4)
        editor.borrar(campo)
        editor.borrar(campo)
        val sesion = SesionDictado()
        val captura = sesion.iniciar(PoliticaEditor.de(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_SEND).permiteDictado)!!
        sesion.graba(captura, 0)
        sesion.finalizar()
        assertTrue(sesion.confirmar(captura, SegmentoDictado(0, "Texto ficticio")) { error("Es revisión") })
        assertEquals(SesionDictado.Fin.BORRADOR, sesion.terminado(captura, true))
        assertTrue(sesion.insertar(editor.destino(campo)))
        assertEquals(listOf("ñ", " ", "A", "7", ".", "", "Texto ficticio"),
            llamadas.filter { it.first == "commitText" }.map { it.second.first() })
        assertEquals(1, llamadas.count { it.first == "deleteSurroundingTextInCodePoints" })
        assertTrue(llamadas.none { it.first == "performEditorAction" || it.first == "sendKeyEvent" })
        assertFalse(sesion.insertar(destino))
    }

    @Test fun rafagasConLetrasRepetidasYSolapadasEntreganCadaCaracterUnaVez() {
        val llamadas = mutableListOf<Pair<String, List<Any?>>>()
        val campo = conexion(llamadas)
        val editor = EditorActivo()
        editor.abrir(campo, 0, 0)
        val teclaA = PulsacionesEscritura()
        val teclaN = PulsacionesEscritura()
        fun soltar(tecla: PulsacionesEscritura, dedo: Int, letra: String) {
            if (tecla.soltar(dedo, 8, dentro = true)) assertTrue(editor.insertar(campo, letra))
        }

        repeat(250) {
            teclaA.iniciar(0, 8)
            teclaN.iniciar(1, 8)
            soltar(teclaA, 0, "a")
            teclaN.iniciar(0, 8)
            soltar(teclaN, 1, "ñ")
            soltar(teclaN, 0, "ñ")
            soltar(teclaN, 0, "ñ")
            teclaA.iniciar(0, 8)
            soltar(teclaA, 0, "a")
            teclaA.iniciar(0, 8)
            soltar(teclaA, 0, "a")
        }
        assertEquals("aññaa".repeat(250), llamadas.joinToString("") { it.second.first().toString() })
        assertTrue(llamadas.all { it.first == "commitText" })
    }

    @Test fun passwordNumericoYPrivacidadDeshabilitanDictadoYEnterRespectaTipo() {
        val sensible = listOf(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD,
            InputType.TYPE_CLASS_PHONE,
            InputType.TYPE_NULL,
        )
        sensible.forEach { assertNull(SesionDictado().iniciar(PoliticaEditor.de(it, 0).permiteDictado)) }
        assertFalse(PoliticaEditor.de(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING).permiteDictado)
        assertFalse(PoliticaEditor.de(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_SEND).multilínea)
        assertTrue(PoliticaEditor.de(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE, 0).multilínea)
    }

    @Test fun iniciarPausarFinalizarYSepararParciales() {
        val sesion = SesionDictado()
        val captura = sesion.iniciar(true)!!
        assertEquals(SesionDictado.Estado.PREPARANDO, sesion.estado)
        assertNull(sesion.iniciar(true))
        sesion.graba(captura, 1_000)
        assertTrue(sesion.confirmar(captura, SegmentoDictado(0, "primera frase")) { error("Es revisión") })
        repeat(200) { sesion.parcial(captura, "") }
        assertEquals(SesionDictado.Estado.GRABANDO, sesion.estado)
        assertEquals(OrdenDictado.CAPTURAR, captura.control.actual)
        assertEquals("primera frase", sesion.texto)
        sesion.parcial(captura, "segunda")
        assertEquals("primera frase segunda", sesion.texto)
        sesion.finalizar()
        assertEquals(OrdenDictado.FINALIZAR, captura.control.actual)
        assertTrue(sesion.confirmar(captura, SegmentoDictado(1, "segunda frase")) { error("Es revisión") })
        assertEquals(SesionDictado.Fin.BORRADOR, sesion.terminado(captura, true))
        assertEquals(SesionDictado.Estado.BORRADOR, sesion.estado)
        assertEquals("primera frase segunda frase", sesion.texto)
    }

    @Test fun cierreYCambioDeEditorDescartanResultadosAunqueElEditorSeReutilice() {
        val llamadas = mutableListOf<Pair<String, List<Any?>>>()
        val campo = conexion(llamadas)
        val editor = EditorActivo()
        editor.abrir(campo, 0, 0)
        val anterior = editor.destino(campo)!!
        val sesion = SesionDictado()
        val inactivo = sesion.iniciar(true)!!
        sesion.graba(inactivo, 0)
        sesion.parcial(inactivo, "Parcial ficticio")
        sesion.invalidar()
        editor.abrir(null, -1, -1)
        editor.abrir(campo, 0, 0)
        val nuevo = sesion.iniciar(true)!!
        sesion.graba(inactivo, 1)
        sesion.parcial(inactivo, "Resultado tardío")
        assertNull(sesion.terminado(inactivo, true))
        assertEquals(OrdenDictado.CANCELAR, inactivo.control.actual)
        assertEquals(SesionDictado.Estado.PREPARANDO, sesion.estado)
        assertEquals("", sesion.texto)
        assertFalse(anterior.insertar("No insertar"))
        assertTrue(llamadas.isEmpty())
        sesion.finalizar()
        sesion.invalidar()
        assertNull(sesion.terminado(nuevo, true))
    }

    @Test fun perderDestinoConBorradorNoLoInserta() {
        val sesion = SesionDictado()
        val captura = sesion.iniciar(true)!!
        sesion.graba(captura, 0)
        sesion.finalizar()
        sesion.confirmar(captura, SegmentoDictado(0, "Solo borrador")) { error("Es revisión") }
        sesion.terminado(captura, true)
        assertFalse(sesion.insertar(null))
        sesion.invalidar()
        assertFalse(sesion.insertar { true })
        assertEquals("", sesion.texto)
    }

    private fun conexion(llamadas: MutableList<Pair<String, List<Any?>>>): InputConnection =
        Proxy.newProxyInstance(InputConnection::class.java.classLoader, arrayOf(InputConnection::class.java)) { _, metodo, args ->
            llamadas.add(metodo.name to args.orEmpty().toList())
            true
        } as InputConnection
}
