package com.titanskeyboard.keyboard

import android.content.SharedPreferences
import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.Assert.*
import org.junit.Test

/** v0.2.7 · Constructor 1: emojis (recientes, búsqueda, tonos), estilo en un toque y frases rápidas. */
class EmojisEstiloFrasesTest {
    // --- Emojis ---

    @Test fun catalogoSinRepetidosYConPalabrasEnEspanol() {
        val todos = CatalogoEmojis.todos
        assertTrue(todos.size > 250)
        assertEquals(todos.size, todos.map { it.base }.distinct().size)
        assertTrue(todos.all { it.palabras.isNotEmpty() })
        CategoriaEmoji.entries.forEach { assertTrue(it.etiqueta, CatalogoEmojis.de(it).isNotEmpty()) }
    }

    @Test fun buscaPorPalabraSinAcentosYPorComienzo() {
        assertTrue(CatalogoEmojis.buscar("corazón").any { it.base == "❤️" })
        assertTrue(CatalogoEmojis.buscar("CORA").any { it.base == "💔" })
        assertTrue(CatalogoEmojis.buscar("gracias").any { it.base == "🙏" })
        assertTrue(CatalogoEmojis.buscar("risa").any { it.base == "😂" })
        assertEquals("🍕", CatalogoEmojis.buscar("pizza").first().base)
        // Varias palabras: todas deben coincidir.
        assertTrue(CatalogoEmojis.buscar("corazon roto").all { it.base == "💔" })
    }

    @Test fun busquedaCortaOVaciaNoDevuelveNadaYTieneTope() {
        assertTrue(CatalogoEmojis.buscar("").isEmpty())
        assertTrue(CatalogoEmojis.buscar("c").isEmpty())
        assertTrue(CatalogoEmojis.buscar("palabrasinsentido").isEmpty())
        assertTrue(CatalogoEmojis.buscar("co").size <= CatalogoEmojis.MAX_RESULTADOS)
    }

    @Test fun tonoDePielSoloDondeSeAdmite() {
        val pulgar = CatalogoEmojis.todos.first { it.base == "👍" }
        assertEquals("👍\uD83C\uDFFD", CatalogoEmojis.conTono(pulgar, TonoPiel.MEDIO))
        assertEquals("👍", CatalogoEmojis.conTono(pulgar, TonoPiel.NINGUNO))
        // Quita el selector de variación (U+FE0F) antes del tono: ✌️ → ✌🏿.
        val paz = CatalogoEmojis.todos.first { it.base == "✌️" }
        assertEquals("✌\uD83C\uDFFF", CatalogoEmojis.conTono(paz, TonoPiel.OSCURO))
        // Secuencias con unión: el tono va tras la primera persona.
        val programador = CatalogoEmojis.todos.first { it.base == "🧑‍💻" }
        assertEquals("🧑\uD83C\uDFFB‍💻", CatalogoEmojis.conTono(programador, TonoPiel.CLARO))
        val pizza = CatalogoEmojis.todos.first { it.base == "🍕" }
        assertEquals("🍕", CatalogoEmojis.conTono(pizza, TonoPiel.OSCURO))
        assertEquals(TonoPiel.NINGUNO, TonoPiel.OSCURO.siguiente())
        assertEquals(TonoPiel.NINGUNO, TonoPiel.de("cualquier cosa"))
    }

    @Test fun recientesSinRepetirConElNuevoPrimeroYConTope() {
        var lista = emptyList<String>()
        lista = EmojisRecientes.usar(lista, "😂")
        lista = EmojisRecientes.usar(lista, "❤️")
        lista = EmojisRecientes.usar(lista, "😂")
        assertEquals(listOf("😂", "❤️"), lista)
        CatalogoEmojis.todos.take(40).forEach { lista = EmojisRecientes.usar(lista, it.base) }
        assertEquals(EmojisRecientes.MAX, lista.size)
        assertEquals(CatalogoEmojis.todos[39].base, lista.first())
    }

    @Test fun recientesSoloGuardanEmojisDelCatalogoNuncaTexto() {
        assertEquals(emptyList<String>(), EmojisRecientes.usar(emptyList(), "mi clave 1234"))
        val conTono = "👍\uD83C\uDFFE"
        assertEquals(listOf(conTono), EmojisRecientes.usar(emptyList(), conTono))
        val guardado = EmojisRecientes.guardar(listOf("😀", "🍕"))
        assertEquals(listOf("😀", "🍕"), EmojisRecientes.leer(guardado))
        // Un valor alterado en disco: se descarta lo que no sea un emoji conocido.
        assertEquals(listOf("😀"), EmojisRecientes.leer("😀\u001Fpassword\u001F\u001F😀"))
        assertTrue(EmojisRecientes.leer(null).isEmpty())
    }

    // --- Estilo en un toque ---

    @Test fun estiloCambiaEnCicloYSeGuarda() {
        assertEquals(ModoEscritura.INTELIGENTE, EstiloRapido.siguiente(ModoEscritura.NATURAL))
        assertEquals(ModoEscritura.PROFESIONAL, EstiloRapido.siguiente(ModoEscritura.INTELIGENTE))
        assertEquals(ModoEscritura.NATURAL, EstiloRapido.siguiente(ModoEscritura.PROFESIONAL))
        val preferencias = PreferenciasEnMemoria()
        assertEquals(ModoEscritura.NATURAL, EstiloRapido.leer(preferencias))
        assertEquals(ModoEscritura.INTELIGENTE, EstiloRapido.avanzar(preferencias))
        // Mismo ajuste que Ajustes → Escritura (clave «redaccion»).
        assertEquals("INTELIGENTE", preferencias.getString("redaccion", null))
        assertEquals(ModoEscritura.PROFESIONAL, EstiloRapido.avanzar(preferencias))
        assertEquals(ModoEscritura.NATURAL, EstiloRapido.avanzar(preferencias))
        assertEquals(ModoEscritura.NATURAL, EstiloRapido.de("valor raro"))
    }

    @Test fun cadaEstiloTieneSuPalabra() {
        assertEquals(3, ModoEscritura.entries.map(EstiloRapido::etiqueta).distinct().size)
    }

    // --- Frases rápidas ---

    private fun hecho(cambio: ReglasFrases.Cambio): List<FraseRapida> =
        (cambio as ReglasFrases.Cambio.Hecho).lista

    @Test fun frasesSeAgreganEditanYBorran() {
        var lista = hecho(ReglasFrases.agregar(emptyList(), " Correo ", "ana@ejemplo.com"))
        lista = hecho(ReglasFrases.agregar(lista, "", "Gracias, te escribo en un rato."))
        assertEquals(2, lista.size)
        assertEquals("Correo", lista[0].titulo)
        assertEquals("Gracias, te escribo en un rato.", ReglasFrases.rotulo(lista[1]))
        assertNotEquals(lista[0].id, lista[1].id)
        lista = hecho(ReglasFrases.editar(lista, lista[0].id, "Mi correo", "otro@ejemplo.com"))
        assertEquals(FraseRapida(lista[0].id, "Mi correo", "otro@ejemplo.com"), lista[0])
        val borrada = lista[1].id
        lista = ReglasFrases.borrar(lista, borrada)
        assertEquals(1, lista.size)
        assertTrue(lista.none { it.id == borrada })
        assertEquals(ReglasFrases.Cambio.Rechazado(ReglasFrases.Problema.NO_EXISTE),
            ReglasFrases.editar(lista, 999, "x", "y"))
        // Un id nuevo nunca reutiliza el de una frase que sigue guardada.
        val nueva = hecho(ReglasFrases.agregar(lista, "", "Hola"))
        assertEquals(nueva.size, nueva.map { it.id }.distinct().size)
    }

    @Test fun frasesTienenTopeDeCantidadYDeTamano() {
        var lista = emptyList<FraseRapida>()
        repeat(ReglasFrases.MAX_FRASES) { lista = hecho(ReglasFrases.agregar(lista, "", "Frase $it")) }
        assertEquals(ReglasFrases.Cambio.Rechazado(ReglasFrases.Problema.TOPE), ReglasFrases.agregar(lista, "", "Una más"))
        assertEquals(ReglasFrases.Cambio.Rechazado(ReglasFrases.Problema.TEXTO_LARGO),
            ReglasFrases.agregar(emptyList(), "", "a".repeat(ReglasFrases.MAX_TEXTO + 1)))
        assertTrue(ReglasFrases.agregar(emptyList(), "", "a".repeat(ReglasFrases.MAX_TEXTO)) is ReglasFrases.Cambio.Hecho)
        assertEquals(ReglasFrases.Cambio.Rechazado(ReglasFrases.Problema.TITULO_LARGO),
            ReglasFrases.agregar(emptyList(), "t".repeat(ReglasFrases.MAX_TITULO + 1), "texto"))
        assertEquals(ReglasFrases.Cambio.Rechazado(ReglasFrases.Problema.VACIA), ReglasFrases.agregar(emptyList(), "Firma", "   "))
    }

    @Test fun frasesNoGuardanNumerosDeTarjetaCuentaNiSeguroSocial() {
        for (texto in listOf("4111 1111 1111 1111", "Mi cuenta 1234567890123", "SSN 123-45-6789", "4111-1111-1111-1111")) {
            assertEquals(texto, ReglasFrases.Cambio.Rechazado(ReglasFrases.Problema.PARECE_SECRETO),
                ReglasFrases.agregar(emptyList(), "", texto))
        }
        // Un teléfono o una dirección sí se pueden guardar.
        assertTrue(ReglasFrases.agregar(emptyList(), "Teléfono", "(302) 555-0123") is ReglasFrases.Cambio.Hecho)
        assertTrue(ReglasFrases.agregar(emptyList(), "Dirección", "123 Main St, Springfield, IL 62701") is ReglasFrases.Cambio.Hecho)
    }

    @Test fun frasesNoSeOfrecenEnCamposSensiblesNiEnPrivado() {
        fun campo(tipo: Int, opciones: Int = 0, pista: String = "") = PoliticaEditor.de(tipo, opciones, pista).permiteDictado
        val texto = InputType.TYPE_CLASS_TEXT
        val sensibles = listOf(
            campo(texto or InputType.TYPE_TEXT_VARIATION_PASSWORD),
            campo(texto or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD),
            campo(texto or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD),
            campo(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD), // PIN
            campo(InputType.TYPE_CLASS_NUMBER), // tarjeta, código
            campo(texto, pista = "Card number"),
            campo(texto, pista = "Código de verificación"),
            campo(texto, pista = "PIN"),
            campo(texto, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING), // incógnito
        )
        sensibles.forEachIndexed { indice, permite ->
            assertFalse("campo $indice", ReglasFrases.ofrecer(permite, privado = false, bloqueado = false))
        }
        val mensaje = campo(texto or InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE, pista = "Escribir mensaje")
        assertTrue(ReglasFrases.ofrecer(mensaje, privado = false, bloqueado = false))
        // El correo sí: es justo donde sirve la frase con tu correo.
        assertTrue(ReglasFrases.ofrecer(campo(texto or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS), false, false))
        assertFalse(ReglasFrases.ofrecer(mensaje, privado = true, bloqueado = false))
        assertFalse(ReglasFrases.ofrecer(mensaje, privado = false, bloqueado = true))
    }
}

/** SharedPreferences mínimo en memoria para las pruebas (sin Android). */
private class PreferenciasEnMemoria : SharedPreferences {
    private val datos = mutableMapOf<String, Any?>()
    override fun getAll(): MutableMap<String, *> = datos
    override fun getString(key: String, defValue: String?) = datos[key] as? String ?: defValue
    override fun getStringSet(key: String, defValues: MutableSet<String>?) = defValues
    override fun getInt(key: String, defValue: Int) = datos[key] as? Int ?: defValue
    override fun getLong(key: String, defValue: Long) = datos[key] as? Long ?: defValue
    override fun getFloat(key: String, defValue: Float) = datos[key] as? Float ?: defValue
    override fun getBoolean(key: String, defValue: Boolean) = datos[key] as? Boolean ?: defValue
    override fun contains(key: String) = key in datos
    override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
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
        override fun apply() { cambios.forEach { (k, v) -> if (v == null) datos.remove(k) else datos[k] = v } }
    }
}
