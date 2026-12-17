package com.titanskeyboard.keyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy

/** Pruebas de la v0.2.1 (auditoría del 16 de diciembre de 2026): M-4. */
class TeclaIntroTest {
    private val texto = InputType.TYPE_CLASS_TEXT

    private fun conexion(llamadas: MutableList<Pair<String, List<Any?>>>, respuesta: Any? = true): InputConnection =
        Proxy.newProxyInstance(InputConnection::class.java.classLoader, arrayOf(InputConnection::class.java)) { _, metodo, args ->
            llamadas.add(metodo.name to args.orEmpty().toList())
            if (metodo.returnType == java.lang.Boolean.TYPE) respuesta else null
        } as InputConnection

    // ---------- M-4: tecla ↵ ----------

    @Test fun introEjecutaSoloBuscarIrYSiguiente() {
        val esperado = mapOf(
            EditorInfo.IME_ACTION_SEARCH to DecisionIntro.AccionDelCampo(EditorInfo.IME_ACTION_SEARCH),
            EditorInfo.IME_ACTION_GO to DecisionIntro.AccionDelCampo(EditorInfo.IME_ACTION_GO),
            EditorInfo.IME_ACTION_NEXT to DecisionIntro.AccionDelCampo(EditorInfo.IME_ACTION_NEXT),
            EditorInfo.IME_ACTION_DONE to DecisionIntro.Ocultar,
            EditorInfo.IME_ACTION_SEND to DecisionIntro.Ocultar,
            EditorInfo.IME_ACTION_NONE to DecisionIntro.Ocultar,
            EditorInfo.IME_ACTION_UNSPECIFIED to DecisionIntro.Ocultar,
            EditorInfo.IME_ACTION_PREVIOUS to DecisionIntro.Ocultar,
        )
        esperado.forEach { (accion, decision) -> assertEquals("acción $accion", decision, DecisionIntro.de(texto, accion, false)) }
    }

    @Test fun introEnVariasLineasSinAccionORevisionEscribeSaltoDeLinea() {
        val varias = texto or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        for (accion in listOf(EditorInfo.IME_ACTION_SEND, EditorInfo.IME_ACTION_SEARCH, EditorInfo.IME_ACTION_GO,
            EditorInfo.IME_ACTION_NEXT, EditorInfo.IME_ACTION_NONE, EditorInfo.IME_ACTION_DONE)) {
            assertEquals(DecisionIntro.SaltoDeLinea, DecisionIntro.de(varias, accion, false))
            assertEquals(DecisionIntro.SaltoDeLinea, DecisionIntro.de(texto, accion, true))
        }
        val sinAccion = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_ENTER_ACTION
        assertEquals(DecisionIntro.Ocultar, DecisionIntro.de(texto, sinAccion, false))
        assertEquals(DecisionIntro.SaltoDeLinea, DecisionIntro.de(varias, sinAccion, false))
        // Un campo numérico con Siguiente pasa al siguiente campo.
        assertEquals(DecisionIntro.AccionDelCampo(EditorInfo.IME_ACTION_NEXT),
            DecisionIntro.de(InputType.TYPE_CLASS_NUMBER, EditorInfo.IME_ACTION_NEXT, false))
    }

    @Test fun enviarJamasLlamaAPerformEditorAction() {
        val todas = listOf(EditorInfo.IME_ACTION_SEND, EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_ENTER_ACTION,
            EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_EXTRACT_UI)
        for (tipo in listOf(texto, texto or InputType.TYPE_TEXT_FLAG_MULTI_LINE,
            texto or InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE, InputType.TYPE_CLASS_NUMBER)) {
            for (opciones in todas) for (revision in listOf(false, true)) {
                val llamadas = mutableListOf<Pair<String, List<Any?>>>()
                val decision = DecisionIntro.de(tipo, opciones, revision)
                assertFalse(decision is DecisionIntro.AccionDelCampo)
                DecisionIntro.aplicar(decision, conexion(llamadas), {}, {})
                assertTrue(llamadas.none { it.first == "performEditorAction" || it.first == "sendKeyEvent" })
            }
        }
        // Aunque alguien armara a mano una decisión con Enviar, aplicar se niega.
        val llamadas = mutableListOf<Pair<String, List<Any?>>>()
        assertFalse(DecisionIntro.aplicar(DecisionIntro.AccionDelCampo(EditorInfo.IME_ACTION_SEND), conexion(llamadas), {}, {}))
        assertTrue(llamadas.isEmpty())
        assertFalse(EditorInfo.IME_ACTION_SEND in DecisionIntro.permitidas)
    }

    @Test fun aplicarIntroHaceLoQueDiceLaDecision() {
        val llamadas = mutableListOf<Pair<String, List<Any?>>>()
        val escrito = mutableListOf<String>()
        var oculto = 0
        assertTrue(DecisionIntro.aplicar(DecisionIntro.AccionDelCampo(EditorInfo.IME_ACTION_SEARCH), conexion(llamadas), { escrito += it }) { oculto++ })
        assertEquals(listOf("performEditorAction" to listOf<Any?>(EditorInfo.IME_ACTION_SEARCH)), llamadas)
        assertTrue(DecisionIntro.aplicar(DecisionIntro.SaltoDeLinea, conexion(llamadas), { escrito += it }) { oculto++ })
        assertTrue(DecisionIntro.aplicar(DecisionIntro.Ocultar, conexion(llamadas), { escrito += it }) { oculto++ })
        assertEquals(listOf("\n"), escrito)
        assertEquals(1, oculto)
        assertEquals(1, llamadas.size)
        // Si la app rechaza la acción, se avisa (devuelve falso).
        assertFalse(DecisionIntro.aplicar(DecisionIntro.AccionDelCampo(EditorInfo.IME_ACTION_GO), conexion(mutableListOf(), false), {}, {}))
        assertFalse(DecisionIntro.aplicar(DecisionIntro.AccionDelCampo(EditorInfo.IME_ACTION_GO), null, {}, {}))
    }
}
