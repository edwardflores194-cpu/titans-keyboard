package com.titanskeyboard.keyboard

import android.content.SharedPreferences
import org.junit.Assert.*
import org.junit.Test

/** v0.2.2 · Puntos 1, 2 y 5: fila de iconos, mano y capturas. */
class DisposicionTecladoTest {
    @Test fun laFilaSigueLaPalabraNoLasCoincidencias() {
        // Sin palabra en curso: iconos (no hay franja ni fila escondida).
        assertFalse(BarraSugerencias.mostrar(permitidas = true, enPalabra = false))
        // Con palabra en curso: modo sugerencias aunque no haya coincidencias (I-3).
        assertTrue(BarraSugerencias.mostrar(permitidas = true, enPalabra = true))
        // Contraseña, privado o revisión: nunca sugerencias, los iconos siempre se ven.
        assertFalse(BarraSugerencias.mostrar(permitidas = false, enPalabra = true))
    }

    @Test fun soloEspacioSignoONumeroTerminanLaPalabra() {
        assertTrue(BarraSugerencias.sigueLaPalabra("a"))
        assertTrue(BarraSugerencias.sigueLaPalabra("ñ"))
        for (fin in listOf(" ", ",", ".", "\n", "1", "?", "")) assertFalse(fin, BarraSugerencias.sigueLaPalabra(fin))
    }

    @Test fun unCursorAjenoObligaAVolverAMirar() {
        // Tocar otra parte del texto con la fila en modo palabra: se vuelve a mirar (no se queda escondida).
        assertTrue(BarraSugerencias.revisarCursor(filaEnPalabra = true, movimientoPropio = false))
        // El cursor quedó donde el teclado lo dejó: nada cambia.
        assertFalse(BarraSugerencias.revisarCursor(filaEnPalabra = true, movimientoPropio = true))
        // Con iconos no hay nada que revisar (un campo donde no se escribe palabra sigue con iconos).
        assertFalse(BarraSugerencias.revisarCursor(filaEnPalabra = false, movimientoPropio = false))
    }

    @Test fun conSugerenciasQuedanAjustesEmojiYMicrofono() {
        // v0.2.8: Ajustes y Emoji se quedan junto a las sugerencias; IA, Traducir y Escuchar se apartan.
        val fijas = setOf(AccionTeclado.AJUSTES, AccionTeclado.EMOJI, AccionTeclado.DICTAR)
        for (accion in AccionTeclado.entries) {
            assertTrue(BarraSugerencias.herramientaVisible(accion, conSugerencias = false))
            assertEquals(accion in fijas, BarraSugerencias.herramientaVisible(accion, conSugerencias = true))
        }
    }

    @Test fun insertarVaDelLadoDeLaMano() {
        assertEquals(listOf("Cancelar", "Insertar"), ManoTeclado.DERECHA.ordenar("Cancelar", "Insertar"))
        assertEquals(listOf("Insertar", "Cancelar"), ManoTeclado.IZQUIERDA.ordenar("Cancelar", "Insertar"))
    }

    @Test fun laManoDeFabricaEsLaDerecha() {
        assertEquals(ManoTeclado.DERECHA, ManoTeclado.de(null))
        assertEquals(ManoTeclado.DERECHA, ManoTeclado.de("otra"))
        assertEquals(ManoTeclado.IZQUIERDA, ManoTeclado.de("IZQUIERDA"))
        val preferencias = PreferenciasDePrueba()
        assertEquals(ManoTeclado.DERECHA, ManoTeclado.leer(preferencias))
        ManoTeclado.IZQUIERDA.guardar(preferencias)
        assertEquals(ManoTeclado.IZQUIERDA, ManoTeclado.leer(preferencias))
        ManoTeclado.DERECHA.guardar(preferencias)
        assertEquals(ManoTeclado.DERECHA, ManoTeclado.leer(preferencias))
    }

    @Test fun lasCapturasVienenPermitidasDeFabrica() {
        val preferencias = PreferenciasDePrueba()
        assertTrue(CapturasPantalla.permitidas(preferencias))
        CapturasPantalla.guardar(preferencias, false)
        assertFalse(CapturasPantalla.permitidas(preferencias))
        CapturasPantalla.guardar(preferencias, true)
        assertTrue(CapturasPantalla.permitidas(preferencias))
    }

    @Test fun elTecladoSiempreProtegeContrasenasYModoPrivado() {
        for (permitidas in listOf(true, false)) for (revision in listOf(true, false)) for (dictando in listOf(true, false)) {
            assertTrue(CapturasPantalla.tecladoProtegido(true, permitidas, true, false, revision, dictando))
            assertTrue(CapturasPantalla.tecladoProtegido(true, permitidas, false, true, revision, dictando))
            assertFalse(CapturasPantalla.tecladoProtegido(false, permitidas, true, true, revision, dictando))
        }
    }

    @Test fun dictadoYRevisionSegunElAjuste() {
        // Permitidas: se pueden tomar capturas mientras dicta o revisa.
        assertFalse(CapturasPantalla.tecladoProtegido(true, true, false, false, enRevision = true, dictando = false))
        assertFalse(CapturasPantalla.tecladoProtegido(true, true, false, false, enRevision = false, dictando = true))
        // Desactivadas: vuelve a proteger como en la v0.2.1.
        assertTrue(CapturasPantalla.tecladoProtegido(true, false, false, false, enRevision = true, dictando = false))
        assertTrue(CapturasPantalla.tecladoProtegido(true, false, false, false, enRevision = false, dictando = true))
        // Escribir normal nunca se protegió.
        assertFalse(CapturasPantalla.tecladoProtegido(true, false, false, false, enRevision = false, dictando = false))
    }
}

/** SharedPreferences en memoria, sin Android. */
internal class PreferenciasDePrueba : SharedPreferences {
    private val datos = mutableMapOf<String, Any?>()
    override fun getAll(): MutableMap<String, *> = datos.toMutableMap()
    override fun getString(key: String, defValue: String?) = datos[key] as? String ?: defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, defValues: MutableSet<String>?) = datos[key] as? MutableSet<String> ?: defValues
    override fun getInt(key: String, defValue: Int) = datos[key] as? Int ?: defValue
    override fun getLong(key: String, defValue: Long) = datos[key] as? Long ?: defValue
    override fun getFloat(key: String, defValue: Float) = datos[key] as? Float ?: defValue
    override fun getBoolean(key: String, defValue: Boolean) = datos[key] as? Boolean ?: defValue
    override fun contains(key: String) = key in datos
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val cambios = mutableMapOf<String, Any?>()
        override fun putString(key: String, value: String?) = apply { cambios[key] = value }
        override fun putStringSet(key: String, values: MutableSet<String>?) = apply { cambios[key] = values }
        override fun putInt(key: String, value: Int) = apply { cambios[key] = value }
        override fun putLong(key: String, value: Long) = apply { cambios[key] = value }
        override fun putFloat(key: String, value: Float) = apply { cambios[key] = value }
        override fun putBoolean(key: String, value: Boolean) = apply { cambios[key] = value }
        override fun remove(key: String) = apply { cambios[key] = null }
        override fun clear() = apply { datos.clear() }
        override fun commit(): Boolean { apply(); return true }
        override fun apply() { datos.putAll(cambios) }
    }
}
