package com.titanskeyboard.keyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** v0.2.7 · Constructor 2: el motor «mi manera de escribir» (lo que nunca se aprende, el umbral, topes y borrado). */
class ManeraDeEscribirTest {
    private val texto = InputType.TYPE_CLASS_TEXT
    private fun escribir(m: ManeraDeEscribir, palabra: String, veces: Int, anterior: String? = null, dia: Int = 100) =
        repeat(veces) { m.registrar(palabra, anterior, alInicio = false, dia = dia) }

    // ---------- Lo que nunca se aprende ----------

    @Test fun nuncaGuardaClavesCodigosNumerosCorreosNiEnlaces() {
        val malas = listOf(
            "abc123", "123456", "4111111111111111", "pepe@correo.com", "www.banco.com", "https://x.co", "sk-abc",
            "aZkQmP", "xkcdqzt", "bcdfg", "holaaa", "ABCDEFG", "a", "", "contraseña1", "pass_word", "año-2026",
            "aaaaaaaaaaaaaaaaaaaaaaaaaa", "Pa55word", "qwrtzp", "kdjfhgkd",
        )
        val m = ManeraDeEscribir()
        for (p in malas) {
            assertFalse("no debería aceptar «$p»", FiltroAprendizaje.palabraSegura(p))
            repeat(5) { assertFalse(m.registrar(p, null, false, 100)) }
        }
        assertEquals(0, m.cantidadPalabras)
        assertTrue(m.aTexto().lines().drop(1).all { it.isEmpty() })
    }

    @Test fun aceptaPalabrasNormalesNombresYSiglasCortas() {
        for (p in listOf("hola", "Kalindra", "mañana", "canción", "IRS", "CFPB", "instrucción", "okay", "Marisol")) {
            assertTrue("debería aceptar «$p»", FiltroAprendizaje.palabraSegura(p))
        }
    }

    @Test fun nuncaAprendeEnCamposPrivadosNiEnIncognito() {
        fun puede(tipo: Int, opciones: Int = 0, pistas: String = "", privado: Boolean = false, encendido: Boolean = true) =
            PoliticaAprendizaje.puede(tipo, opciones, pistas, privado, encendido)
        assertTrue(puede(texto))
        assertTrue(puede(texto or InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE))
        assertFalse(puede(texto or InputType.TYPE_TEXT_VARIATION_PASSWORD))
        assertFalse(puede(texto or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD))
        assertFalse(puede(texto or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD))
        assertFalse(puede(texto or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS))
        assertFalse(puede(texto or InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS))
        assertFalse(puede(texto or InputType.TYPE_TEXT_VARIATION_URI))
        assertFalse(puede(InputType.TYPE_CLASS_NUMBER))
        assertFalse(puede(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD))
        assertFalse(puede(InputType.TYPE_CLASS_PHONE))
        assertFalse(puede(texto or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS))
        // Pistas de PIN, tarjeta, código, cuenta o dato privado (la misma lista que bloquea las sugerencias).
        for (pista in listOf("PIN", "Card number", "Número de tarjeta", "Código de verificación", "CVV", "SSN", "Contraseña", "otp")) {
            assertFalse("pista «$pista»", puede(texto, pistas = pista))
        }
        // Modo incógnito del navegador o de la app, y el modo privado del teclado.
        assertFalse(puede(texto, opciones = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING))
        assertFalse(puede(texto, privado = true))
        // Aprendizaje apagado: nunca.
        assertFalse(puede(texto, encendido = false))
    }

    @Test fun extraeSoloPalabrasLimpias() {
        assertEquals(ExtraerPalabras.Escrita("cuenta", "mi", false), ExtraerPalabras.alSeparar("Revisa mi cuenta "))
        assertEquals("Hola", ExtraerPalabras.alSeparar("Hola,")?.palabra)
        assertTrue(ExtraerPalabras.alSeparar("Hola,")!!.alInicio)
        // Tras un punto, la palabra empieza oración y no hay anterior.
        val trasPunto = ExtraerPalabras.alSeparar("Listo. Gracias ")!!
        assertEquals("Gracias", trasPunto.palabra)
        assertNull(trasPunto.anterior)
        assertTrue(trasPunto.alInicio)
        // Correos, enlaces, números y mezclas: nada.
        for (malo in listOf("pepe@correo.com ", "www.banco.com ", "abc123 ", "4111 ", "clave_1 ", "sk-proj ")) {
            assertNull("«$malo»", ExtraerPalabras.alSeparar(malo))
        }
        // Un segundo espacio no cuenta dos veces.
        assertNull(ExtraerPalabras.alSeparar("hola  "))
        // La palabra que sigue: solo tras «palabra + un espacio».
        assertEquals("muchas", ExtraerPalabras.anteriorParaSiguiente("Hola, muchas "))
        assertNull(ExtraerPalabras.anteriorParaSiguiente("Hola. "))
        assertNull(ExtraerPalabras.anteriorParaSiguiente("abc123 "))
    }

    // ---------- Umbral de 3 veces ----------

    @Test fun seAprendeALaTerceraVez() {
        val m = ManeraDeEscribir()
        assertEquals(3, ManeraDeEscribir.UMBRAL_FABRICA)
        escribir(m, "Kalindra", 2)
        assertTrue(m.completar("Kal").isEmpty())
        assertTrue(m.aprendidas().isEmpty())
        assertEquals(1, m.enObservacion())
        escribir(m, "Kalindra", 1)
        assertEquals(listOf("Kalindra"), m.completar("Kal"))
        assertEquals(1, m.aprendidas().size)
        // El umbral se puede cambiar.
        val uno = ManeraDeEscribir(umbral = 1)
        escribir(uno, "Valeria", 1)
        assertEquals(listOf("Valeria"), uno.completar("val"))
    }

    @Test fun laMayusculaDelComienzoNoConvierteEnNombre() {
        val m = ManeraDeEscribir()
        repeat(3) { m.registrar("Revisamos", null, alInicio = true, dia = 1) }
        assertEquals("revisamos", m.aprendidas().single().forma)
        repeat(3) { m.registrar("Marisol", "con", alInicio = false, dia = 1) }
        assertTrue(m.aprendidas().any { it.forma == "Marisol" })
    }

    @Test fun losParesSugierenLaSiguiente() {
        val m = ManeraDeEscribir()
        escribir(m, "luego", 1, anterior = "hablamos")
        assertTrue(m.siguientes("hablamos").isEmpty())
        escribir(m, "luego", 1, anterior = "hablamos")
        assertEquals(listOf("luego"), m.siguientes("Hablamos"))
        escribir(m, "mañana", 3, anterior = "hablamos")
        assertEquals(listOf("mañana", "luego"), m.siguientes("hablamos"))
    }

    // ---------- Orden de las sugerencias ----------

    @Test fun loMasEscritoPesaMasYNuncaPasaDeTres() {
        val m = ManeraDeEscribir()
        escribir(m, "cuenta", 3)
        escribir(m, "cuando", 7)
        escribir(m, "cuadro", 5)
        escribir(m, "cuarto", 4)
        assertEquals(listOf("cuando", "cuadro", "cuarto"), m.completar("cu"))
        val juntas = Prediccion.completar(
            "cu", correccion = null, aprendidas = m.completar("cu"), personales = listOf("Cuautitlán"),
            diccionario = listOf("cual", "cuando", "cuenta"),
        )
        assertEquals(listOf("cuando", "cuadro", "cuarto"), juntas)
        // Corrección guardada primero; después lo aprendido; luego lo personal; al final el diccionario.
        assertEquals(
            listOf("Claude", "cuenta", "Cuautitlán"),
            Prediccion.completar("cu", "Claude", listOf("cuenta"), listOf("Cuautitlán"), listOf("cual")),
        )
        assertEquals(listOf("que", "qué", "quien"), Prediccion.completar("qu", null, emptyList(), emptyList(), listOf("que", "qué", "quien", "quiero")))
        // Sin repetir sin importar mayúsculas, y la mayúscula de lo escrito se respeta.
        assertEquals(listOf("Cuando", "Cual"), Prediccion.completar("Cu", null, listOf("cuando"), emptyList(), listOf("cuando", "cual")))
        for (n in 0..6) {
            val lista = Prediccion.completar("a", null, List(n) { "a$it" }, List(n) { "b$it" }, List(n) { "c$it" })
            assertTrue(lista.size <= Prediccion.MAXIMO)
        }
    }

    @Test fun laSiguientePonePrimeroLoDelUsuario() {
        assertEquals(listOf("mañana", "días", "tardes"), Prediccion.siguientes(listOf("mañana"), SiguientesBase.para("buenos", Idioma.ES)))
        assertEquals(listOf("you"), Prediccion.siguientes(emptyList(), SiguientesBase.para("Thank", Idioma.EN)))
        assertTrue(Prediccion.siguientes(emptyList(), SiguientesBase.para("zzz", Idioma.ES)).isEmpty())
    }

    // ---------- Tope y olvido ----------

    @Test fun tieneTopeYSeVaPrimeroLoQueNoLlegoAlUmbral() {
        val m = ManeraDeEscribir(maxPalabras = 50, maxPares = 40)
        escribir(m, "favorita", 3, dia = 10)
        val letras = "bcdfgjlmnprstv"
        var n = 0
        for (a in letras) for (b in letras) {
            if (n++ > 120) break
            m.registrar("pa${a}o${b}e", "la", false, 20)
        }
        assertTrue(m.cantidadPalabras <= 50)
        assertTrue(m.cantidadPares <= 40)
        assertTrue("lo aprendido se queda", m.completar("fav").contains("favorita"))
    }

    @Test fun loViejoSinUsoSeOlvida() {
        val m = ManeraDeEscribir()
        escribir(m, "probando", 2, dia = 0)
        escribir(m, "aprendida", 3, dia = 0)
        escribir(m, "luego", 2, anterior = "hablamos", dia = 0)
        m.barrer(ManeraDeEscribir.OLVIDO_CANDIDATA_DIAS + 1)
        assertEquals(0, m.enObservacion())
        assertEquals(listOf("aprendida"), m.completar("apre"))
        m.barrer(ManeraDeEscribir.OLVIDO_APRENDIDA_DIAS + 1)
        assertTrue(m.completar("apre").isEmpty())
        assertTrue(m.siguientes("hablamos").isEmpty())
    }

    // ---------- Borrado y guardado ----------

    @Test fun borrarUnaPalabraQuitaSusPares() {
        val m = ManeraDeEscribir()
        escribir(m, "luego", 3, anterior = "hablamos")
        escribir(m, "hablamos", 3, anterior = "nos")
        assertTrue(m.olvidar("Luego"))
        assertTrue(m.completar("lue").isEmpty())
        assertTrue(m.siguientes("hablamos").isEmpty())
        assertEquals(listOf("hablamos"), m.siguientes("nos"))
        assertTrue(m.olvidar("hablamos"))
        assertEquals(0, m.cantidadPares)
        assertFalse(m.olvidar("nada"))
    }

    @Test fun borrarTodoNoDejaNada() {
        val m = ManeraDeEscribir()
        escribir(m, "cliente", 4, anterior = "nuevo")
        m.borrarTodo()
        assertEquals(0, m.cantidadPalabras)
        assertEquals(0, m.cantidadPares)
        assertTrue(m.completar("cli").isEmpty())
        val leida = ManeraDeEscribir.desdeTexto(m.aTexto())
        assertEquals(0, leida.cantidadPalabras)
    }

    @Test fun loGuardadoSeLeeIgualYLoMaloSeDescarta() {
        val m = ManeraDeEscribir()
        escribir(m, "disputa", 3, anterior = "la")
        escribir(m, "Equifax", 4, anterior = "a")
        val leida = ManeraDeEscribir.desdeTexto(m.aTexto())
        assertEquals(m.completar("dis"), leida.completar("dis"))
        assertEquals(m.siguientes("la"), leida.siguientes("la"))
        val sucio = "manera v1\nP\tabc123\t9\t1\nP\tpepe@x.com\t9\t1\nP\thola\t5\t1\nD\thola\tclave_1\t9\t1\nbasura\n"
        val limpia = ManeraDeEscribir.desdeTexto(sucio)
        assertEquals(1, limpia.cantidadPalabras)
        assertEquals(0, limpia.cantidadPares)
        assertThrows(IllegalArgumentException::class.java) { ManeraDeEscribir.desdeTexto("otro formato") }
    }

    // ---------- Apagado ----------

    @Test fun apagadoNoSeUsaNiSeGuarda() {
        // El almacén revisa el interruptor antes de aprender y antes de sugerir.
        val codigo = File("src/main/java/com/titanskeyboard/keyboard/MotorPrediccion.kt").readText()
        val registrar = codigo.substringAfter("internal fun registrar(").substringBefore("internal fun completar(")
        assertTrue(registrar.contains("if (!encendido) return"))
        assertTrue(registrar.contains("if (!encendido) return@execute"))
        val completar = codigo.substringAfter("internal fun completar(").substringBefore("internal fun siguientes(")
        assertTrue(completar.contains("if (!encendido) return emptyList()"))
        val siguientes = codigo.substringAfter("internal fun siguientes(").substringBefore("internal class Vista")
        assertTrue(siguientes.contains("if (!encendido) return emptyList()"))
        // Fuera de la copia de seguridad, cifrado con Keystore y sin registros ni red.
        assertTrue(codigo.contains("noBackupFilesDir"))
        assertTrue(codigo.contains("AndroidKeyStore"))
        assertFalse(codigo.contains("Log."))
        assertFalse(codigo.contains("java.net"))
        // El teclado solo aprende si el interruptor y el campo lo permiten.
        val servicio = File("src/main/java/com/titanskeyboard/keyboard/TitansInputMethodService.kt").readText()
        val puede = servicio.substringAfter("private fun puedeAprender()").substringBefore("private fun aprenderAlSeparar")
        assertTrue(puede.contains("dictadoPermitido()"))
        assertTrue(puede.contains("PoliticaAprendizaje.puede("))
        assertTrue(puede.contains("prediccion.manera.encendido"))
        assertTrue(servicio.substringAfter("private fun aprenderAlSeparar()").substringBefore("internal val respuesta").contains("if (!puedeAprender()"))
    }
}
