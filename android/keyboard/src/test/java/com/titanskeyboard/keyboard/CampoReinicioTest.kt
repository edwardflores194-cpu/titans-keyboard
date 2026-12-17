package com.titanskeyboard.keyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy

/** Pruebas de la v0.2.1 (auditoría del 16 de diciembre de 2026): I-1. */
class CampoReinicioTest {
    private val texto = InputType.TYPE_CLASS_TEXT

    private fun campo(
        paquete: String? = "com.ejemplo.chat", id: Int = 7, tipo: Int = texto, opciones: Int = 0,
        pistas: String = "Mensaje", sensible: Boolean = false,
    ) = CampoEditor(paquete, id, tipo, opciones, pistas, sensible)

    private fun conexion(llamadas: MutableList<Pair<String, List<Any?>>>, respuesta: Any? = true): InputConnection =
        Proxy.newProxyInstance(InputConnection::class.java.classLoader, arrayOf(InputConnection::class.java)) { _, metodo, args ->
            llamadas.add(metodo.name to args.orEmpty().toList())
            if (metodo.returnType == java.lang.Boolean.TYPE) respuesta else null
        } as InputConnection

    // ---------- I-1: reinicio del mismo campo ----------

    @Test fun reinicioDelMismoCampoConCursorEsperadoNoCierraNada() {
        assertEquals(TransicionCampo.REINICIO_MISMO, TransicionCampo.decidir(campo(), campo(), restarting = true, cursorContinuo = true, escrituraReciente = true))
    }

    @Test fun reinicioDelMismoCampoConCursorDistintoSueltaDictadoPeroNoEsNuevo() {
        assertEquals(TransicionCampo.REINICIO_DUDOSO, TransicionCampo.decidir(campo(), campo(), restarting = true, cursorContinuo = false, escrituraReciente = true))
    }

    @Test fun campoNuevoDeVerdadSiempreCierraTodo() {
        val antes = campo()
        // Android dice que no es reinicio.
        assertEquals(TransicionCampo.NUEVO, TransicionCampo.decidir(antes, campo(), restarting = false, cursorContinuo = true, escrituraReciente = true))
        // Otro paquete, otro id, otro tipo, otras opciones u otras pistas.
        for (otro in listOf(campo(paquete = "com.otra"), campo(id = 8), campo(tipo = texto or InputType.TYPE_TEXT_FLAG_MULTI_LINE),
            campo(opciones = EditorInfo.IME_ACTION_SEARCH), campo(pistas = "Buscar"))) {
            assertEquals(otro.toString(), TransicionCampo.NUEVO, TransicionCampo.decidir(antes, otro, true, true, true))
        }
        // Sin campo anterior, sin paquete o sin id.
        assertEquals(TransicionCampo.NUEVO, TransicionCampo.decidir(null, campo(), true, true, true))
        assertEquals(TransicionCampo.NUEVO, TransicionCampo.decidir(campo(paquete = null), campo(paquete = null), true, true, true))
        assertEquals(TransicionCampo.NUEVO, TransicionCampo.decidir(campo(id = -1), campo(id = -1), true, true, true))
        assertEquals(TransicionCampo.NUEVO, TransicionCampo.decidir(antes, null, true, true, true))
    }

    @Test fun campoQuePasaASerSensibleOContrasenaInvalidaDictadoYBorradores() {
        val normal = campo()
        val sensible = campo(sensible = true)
        val clave = campo(tipo = texto or InputType.TYPE_TEXT_VARIATION_PASSWORD, sensible = true)
        assertEquals(TransicionCampo.NUEVO, TransicionCampo.decidir(normal, sensible, true, true, true))
        assertEquals(TransicionCampo.NUEVO, TransicionCampo.decidir(normal, clave, true, true, true))
        // Un campo de contraseña que se reinicia igual no pierde la tecla (ahí nunca hay dictado).
        assertEquals(TransicionCampo.REINICIO_MISMO, TransicionCampo.decidir(clave, clave, true, true, true))
    }

    @Test fun continuidadReconoceElCursorTrasEscribirAunqueAndroidNoHayaAvisado() {
        val cursor = ContinuidadCursor()
        cursor.abrir(5, 5)
        assertTrue(cursor.continua(5, 5))
        cursor.escribio(1)
        cursor.escribio(1)
        // La app reinicia antes de avisar la selección: el cursor está en 7.
        assertTrue(cursor.continua(7, 7))
        assertTrue(cursor.continua(6, 6))
        assertFalse(cursor.continua(0, 0))
        // Android confirma el 6 y luego el 7.
        cursor.seleccion(6, 6)
        assertTrue(cursor.continua(7, 7))
        cursor.seleccion(7, 7)
        assertTrue(cursor.continua(7, 7))
        // La persona toca otro lugar: lo pendiente se olvida.
        cursor.seleccion(2, 2)
        assertFalse(cursor.continua(7, 7))
        cursor.borroUno()
        assertTrue(cursor.continua(1, 1))
        // Cursor desconocido nunca es continuo.
        assertFalse(cursor.continua(-1, -1))
    }

    @Test fun reconectarCambiaLaConexionYDestinosViejosNoEscribenEnLaNueva() {
        val llamadasA = mutableListOf<Pair<String, List<Any?>>>()
        val llamadasB = mutableListOf<Pair<String, List<Any?>>>()
        val a = conexion(llamadasA)
        val b = conexion(llamadasB)
        val editor = EditorActivo()
        editor.abrir(a, 0, 0)
        val destinoViejo = editor.destino(a)!!
        assertTrue(editor.insertar(a, "h"))
        assertTrue(editor.cursorContinuo(1, 1))
        editor.reconectar(b, 1, 1)
        assertFalse(editor.coincide(a))
        assertTrue(editor.insertar(b, "o"))
        assertFalse(destinoViejo.insertar("texto viejo"))
        assertEquals(listOf("h"), llamadasA.filter { it.first == "commitText" }.map { it.second.first() })
        assertEquals(listOf("o"), llamadasB.filter { it.first == "commitText" }.map { it.second.first() })
    }

    // ---------- R-1: dos campos vacíos e iguales en una página web ----------

    @Test fun dosCamposVaciosIgualesSinEscrituraRecienteSonReinicioDudoso() {
        // Chrome: misma app, mismo fieldId (la vista del navegador), mismas pistas, cursor 0 en los dos.
        val primero = campo(paquete = "com.android.chrome", id = 42, pistas = "")
        val segundo = campo(paquete = "com.android.chrome", id = 42, pistas = "")
        var ahora = 10_000L
        val cursor = ContinuidadCursor { ahora }
        cursor.abrir(0, 0)
        // Se dicta en el primero (con revisión, nada escrito todavía) y se toca el segundo.
        ahora += 3_000
        assertTrue(cursor.continua(0, 0))
        assertFalse(cursor.escrituraReciente())
        assertEquals(TransicionCampo.REINICIO_DUDOSO,
            TransicionCampo.decidir(primero, segundo, true, cursor.continua(0, 0), cursor.escrituraReciente()))
    }

    @Test fun reinicioTrasUnaLetraRecienEscritaSigueSiendoElMismoCampo() {
        var ahora = 10_000L
        val cursor = ContinuidadCursor { ahora }
        cursor.abrir(0, 0)
        cursor.escribio(1)
        ahora += 30
        assertTrue(cursor.escrituraReciente())
        assertEquals(TransicionCampo.REINICIO_MISMO,
            TransicionCampo.decidir(campo(), campo(), true, cursor.continua(1, 1), cursor.escrituraReciente()))
        // Pasado más de un segundo sin escribir, ya no se confía.
        ahora += ContinuidadCursor.VENTANA_MS + 1
        assertFalse(cursor.escrituraReciente())
        assertEquals(TransicionCampo.REINICIO_DUDOSO,
            TransicionCampo.decidir(campo(), campo(), true, cursor.continua(1, 1), cursor.escrituraReciente()))
        // Abrir un campo borra la marca de escritura.
        cursor.escribio(1)
        cursor.abrir(0, 0)
        assertFalse(cursor.escrituraReciente())
    }

    @Test fun dictadoDirectoQueEscribioHacePocoSobreviveAlReinicio() {
        var ahora = 0L
        val llamadas = mutableListOf<Pair<String, List<Any?>>>()
        val editor = EditorActivo(ContinuidadCursor { ahora })
        val a = conexion(llamadas)
        editor.abrir(a, 0, 0)
        assertFalse(editor.escrituraReciente())
        // El dictado directo escribe por un destino; eso cuenta como escritura reciente.
        assertTrue(editor.destino(a)!!.insertar("Hola"))
        ahora += 50
        assertTrue(editor.escrituraReciente())
        assertTrue(editor.cursorContinuo(4, 4))
        ahora += 2_000
        assertFalse(editor.escrituraReciente())
    }
}
