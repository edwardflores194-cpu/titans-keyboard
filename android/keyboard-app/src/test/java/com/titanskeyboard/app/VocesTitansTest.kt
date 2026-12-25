package com.titanskeyboard.app

import com.titanskeyboard.app.voz.FalloVoz
import com.titanskeyboard.app.voz.PausaPorFallos
import com.titanskeyboard.app.voz.TramasVoz
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import titans.voz.acelerar
import titans.voz.admiteOtraToma
import titans.voz.quiebre
import titans.voz.repetir
import titans.voz.trozosParaLeer
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

/** 1.6.0 · El motor de las voces Titans, sin el modelo ni las voces: troceo, tubo, fallos y que nada privado quede en Git. */
class VocesTitansTest {
    private fun palabras(s: String) = Regex("""[\p{L}\d]+""").findAll(s).map { it.value }.toList()

    @Test fun elTroceoNoPierdeNiUnaPalabra() {
        val texto = "Hola. ¿Cómo estás? Te escribo por lo de mañana [nota: a las 3].\nSon 45 dólares, ¿de acuerdo?\n\n" +
            "Esta frase es muy larga, " + "y sigue con otra idea más, ".repeat(30) + "hasta que termina.\n🙂\nAdiós"
        val partes = trozosParaLeer(texto)
        assertEquals(palabras(texto), partes.flatMap(::palabras))
        assertTrue(partes.all { it.length <= 331 })
        // La primera es corta, para empezar a hablar pronto.
        assertTrue(partes.first().length <= 110)
        assertTrue(partes.none { '[' in it || ']' in it })
    }

    @Test fun sinLetrasNoHayNadaQueLeer() {
        assertTrue(trozosParaLeer("🙂 … !!!\n").isEmpty())
        assertEquals(listOf("Hola."), trozosParaLeer("Hola"))
    }

    @Test fun elPrimerTrozoEsCortoYCortaEnUnaPausa() {
        fun primero(t: String) = trozosParaLeer(t).first()
        // En la primera coma desde unas 25 letras, no en una palabra suelta.
        assertEquals("Hola, mira, te confirmo que mañana a las tres,",
            primero("Hola, mira, te confirmo que mañana a las tres, si no llueve, paso a dejarte las llaves del local."))
        // Frases muy cortas: se juntan hasta tener algo que decir.
        assertEquals("Hola. ¿Cómo estás? Te escribo por lo de mañana.", primero("Hola. ¿Cómo estás? Te escribo por lo de mañana. Llámame cuando puedas."))
        // Sin comas: antes de «que», «y», «porque»…, nunca detrás de «de» o «la».
        assertEquals("Ayer estuve revisando los papeles de la oficina,",
            primero("Ayer estuve revisando los papeles de la oficina y encontré una carta vieja del seguro que nadie había contestado todavía"))
        // Un saludo entero va solo antes que partir la frase que sigue.
        assertEquals("Hola, buenas tardes.", primero("Hola, buenas tardes. Quería saber si todavía tienen disponible la cita del jueves en la mañana"))
        // Las cifras y los teléfonos quedan enteros.
        assertTrue(trozosParaLeer("El total de la reparación es 1,500 dólares y mi número nuevo es 302 555 0123 para lo que haga falta").none { it.endsWith("1,") || it.endsWith("302,") })
        assertEquals("Tengo una cita mañana con el Sr. Pérez en la tarde.", primero("Tengo una cita mañana con el Sr. Pérez en la tarde. Luego te cuento."))
        // Un mensaje corto va entero: no se deja una palabra colgando.
        assertEquals(listOf("Nos vemos mañana en la oficina, Ana."), trozosParaLeer("Nos vemos mañana en la oficina, Ana."))
    }

    @Test fun unaAbreviaturaNoTerminaElTrozo() {
        assertTrue(trozosParaLeer("Nos vemos a las 8 a. m. en la Av. Roosevelt núm. 25, apto. 3. No faltes, por favor.").none { it.endsWith("apto.") || it.endsWith("núm,") })
        assertTrue(trozosParaLeer("Mañana temprano nos vemos frente a la casa del Sr. Pérez y de ahí salimos todos juntos para la oficina del seguro sin falta")
            .none { it.trimEnd(',').endsWith("Sr.") })
        assertTrue(trozosParaLeer("Que pases mañana a las 8 a. m. por el apartamento y le lleves los papeles que te pidió. Y pasado mañana a las 10 p. m. otra vez")
            .none { Regex("\\d,$").containsMatchIn(it) })
        // Revisión: «9 am», «50 %» y «$ 500» tampoco, en ningún punto del texto.
        for (n in 0..40) {
            val partes = trozosParaLeer("Vente " + "ya ".repeat(n) + "a las 9 am que debo $ 500 al 50 % y luego a las 10 pm hablamos otra vez del asunto con calma")
            assertTrue(partes.toString(), partes.none { Regex("(?:9|10|50|\\$),$").containsMatchIn(it) })
        }
        // Un renglón nuevo sí separa.
        assertEquals("Viven los dos en los EE. UU. Llámalos.", trozosParaLeer("Viven los dos en los EE. UU.\nLlámalos.").joinToString(" "))
    }

    @Test fun losTrozosCrecenDeAPocoYNoSePierdeNada() {
        val azar = java.util.Random(7)
        val sueltas = listOf("casa", "el", "de", "que", "mañana", "y", "reparación", "302", "555", "1,500", "Sr.", "(nota", "aparte)", "—", "🙂", "a", "https://ejemplo.test/uno-dos")
        val finales = listOf(" ", " ", " ", " ", " ", ", ", "; ", ". ", "? ", "\n")
        repeat(400) { vuelta ->
            val texto = buildString { repeat(1 + azar.nextInt(120)) { append(sueltas[azar.nextInt(sueltas.size)]).append(if (vuelta % 5 == 0) " " else finales[azar.nextInt(finales.size)]) } }
            val partes = trozosParaLeer(texto)
            assertEquals(texto, palabras(texto), partes.flatMap(::palabras))
            // El primero no pasa de 80 letras, salvo una frase que no se puede cortar antes sin dejar casi nada detrás.
            if (partes.isNotEmpty()) assertTrue(partes.first(), partes.first().length <= 110)
            var dicho = 0
            partes.forEach { p ->
                // 1.6.0 · Como mucho el primero más 0,4 de todo lo de antes (y la coma del corte y lo que no valía la pena dejar suelto).
                if (dicho > 0) assertTrue("$dicho: $p", p.length <= maxOf(45, (partes[0].length + .4 * dicho).toInt()) + 13)
                assertTrue(p.length <= 331)
                dicho += p.length
            }
        }
        val enlace = "https://ejemplo.test/" + "x".repeat(700)
        assertEquals(enlace, trozosParaLeer(enlace).joinToString("").trimEnd('.', ',').replace(",", ""))
    }

    @Test fun elSegundoTrozoEsCortoYCortaDondeSePuede() {
        val partes = trozosParaLeer("Hola, buenas tardes. Quería saber si todavía tienen disponible la cita del jueves en la mañana, porque el " +
            "miércoles me cambiaron el turno en el trabajo y no voy a poder llegar a tiempo. Si no se puede, me sirve el viernes después de las " +
            "cuatro o el lunes temprano. También necesito saber cuánto cuesta la revisión completa y si tengo que llevar algún documento.")
        assertEquals("Hola, buenas tardes.", partes[0])
        // Antes el segundo llegaba a 70 letras o más: tardaba en crearse más de lo que dura el saludo.
        assertTrue(partes[1], partes[1].length in 20..52)
        // Los que siguen crecen: no se queda leyendo a pedacitos.
        assertTrue(partes.toString(), partes.size <= 8 && partes.drop(3).maxOf { it.length } > 60)
    }

    @Test fun conUnTelefonoQueCreaEnSieteDecimosNoQuedanSilencios() {
        val frase = "Mañana paso temprano por la oficina, dejo los papeles firmados y luego te llamo para contarte cómo quedó todo. "
        for (inicio in listOf("", "Hola, buenas tardes. ", "Mira, ya hablé con el Sr. Pérez. Dice que sí. ")) {
            val largos = trozosParaLeer(inicio + frase.repeat(8)).map { it.length }
            var creado = 0.0
            var suena = largos[0].toDouble()
            // Desde el tercero: del segundo, que tiene un mínimo de letras, se encarga la espera del inicio.
            val espera = maxOf(0.0, .7 * largos[1] - suena)
            for (n in largos.drop(1)) {
                creado += .7 * n
                assertTrue("$largos", creado <= suena + espera + 9) // 9 letras: medio segundo
                suena += n
            }
        }
    }

    @Test fun losTrozosCortosTampocoCortanEnAbreviaturasNiTelefonos() {
        val azar = java.util.Random(11)
        val sueltas = listOf("casa", "el", "de la", "que", "mañana", "y", "oficina", "Sr. Pérez", "la Av. Roosevelt", "apto. 3", "302 555 0123", "dólares", "Dra. Ruiz", "con", "temprano,")
        repeat(3000) {
            val texto = List(12 + azar.nextInt(60)) { sueltas[azar.nextInt(sueltas.size)] }.joinToString(" ")
            val partes = trozosParaLeer(texto)
            assertEquals(texto, palabras(texto), partes.flatMap(::palabras))
            partes.dropLast(1).forEach { p ->
                val fin = p.trimEnd(',')
                assertFalse("$texto\n$p", Regex("(Sr|Dra|Av|apto)\\.$").containsMatchIn(fin))
                assertFalse("$texto\n$p", Regex("(^| )(302|302 555)$").containsMatchIn(fin))
            }
        }
    }

    @Test fun losDosPrimerosTrozosNoRepitenToma() {
        assertEquals(listOf(false, false, true, true), (0..3).map(::admiteOtraToma))
        val codigo = File("src/main/java/titans/voz/Neutts.kt").readText()
        assertTrue(codigo.indexOf("if (!admiteOtraToma(numero)) return x") in 1 until codigo.indexOf("val q = quiebre(x)"))
        assertTrue("OCIO_MS = 10 * 60_000L" in File("src/main/java/com/titanskeyboard/app/voz/ClienteVozTitans.kt").readText())
        // Mientras espera, se mira si falta memoria: Android 14 o más nuevo casi no avisa.
        assertTrue("ReglasVozTitans.faltaMemoria(app)" in File("src/main/java/com/titanskeyboard/app/voz/ClienteVozTitans.kt").readText())
    }

    private fun tono(segundos: Double) = FloatArray((24_000 * segundos).toInt()) { (.4 * sin(2 * PI * 160 * it / 24_000)).toFloat() }

    @Test fun laVelocidadCambiaElLargo() {
        val x = tono(2.0)
        assertTrue(acelerar(x, 1f) === x)
        for (v in listOf(.75f, .84f, 1.1f, 1.12f, 1.25f, 1.5f, 1.68f)) assertEquals(x.size / v, acelerar(x, v).size.toFloat(), 1_500f)
    }

    @Test fun soloRepiteSiSalioQuebradaYElTelefonoVaSobrado() {
        assertTrue(repetir(30.0, 8.0, segundosDeVoz = 8.0, segundosDeCrear = 1.0))
        assertFalse(repetir(5.0, 8.0, segundosDeVoz = 8.0, segundosDeCrear = 1.0))
        assertFalse(repetir(30.0, 8.0, segundosDeVoz = 8.0, segundosDeCrear = 4.0))
        assertEquals(0.0, quiebre(FloatArray(100)), 0.0)
        assertTrue(quiebre(tono(1.5)) < 8.0)
    }

    private fun leer(escribe: DataOutputStream.() -> Unit): Pair<TramasVoz.Resultado, Int> {
        val sale = ByteArrayOutputStream()
        DataOutputStream(sale).escribe()
        var proceso = 0
        return TramasVoz.leer(DataInputStream(ByteArrayInputStream(sale.toByteArray())), { proceso = it }, {}) to proceso
    }

    @Test fun elAudioCruzaElTuboIgual() {
        val x = tono(3.0)
        val (r, proceso) = leer { writeInt(77); writeInt(0); TramasVoz.audio(this, x); writeInt(0); writeInt(TramasVoz.FIN) }
        assertEquals(77, proceso)
        assertArrayEquals(TramasVoz.bytes(x), (r as TramasVoz.Resultado.Audio).pcm)
        assertArrayEquals(x, TramasVoz.muestras(r.pcm), .0001f)
    }

    @Test fun elTuboDiceCuantoCostoCrearlo() {
        val x = tono(.5)
        val (r, _) = leer { writeInt(77); TramasVoz.audio(this, x); TramasVoz.fin(this, 1_234) }
        assertEquals(1_234L, (r as TramasVoz.Resultado.Audio).creadoMs)
        assertArrayEquals(TramasVoz.bytes(x), r.pcm)
        // Sin audio sigue siendo un fallo, y cortado a la mitad del número también.
        assertTrue(leer { writeInt(1); TramasVoz.fin(this, 5) }.first is TramasVoz.Resultado.Fallo)
        assertTrue(leer { writeInt(1); TramasVoz.audio(this, x); writeInt(-10) }.first is TramasVoz.Resultado.Fallo)
    }

    @Test fun cualquierFinalRaroEsUnFallo() {
        fun motivo(escribe: DataOutputStream.() -> Unit) = (leer(escribe).first as TramasVoz.Resultado.Fallo).motivo
        assertEquals(FalloVoz.MOTOR, motivo { }) // murió antes de empezar
        assertEquals(FalloVoz.MOTOR, motivo { writeInt(1); TramasVoz.audio(this, tono(.1)) }) // murió a la mitad
        assertEquals(FalloVoz.MOTOR, motivo { writeInt(1); writeInt(500); write(ByteArray(20)) })
        assertEquals(FalloVoz.MOTOR, motivo { writeInt(1); writeInt(TramasVoz.FIN) }) // sin audio
        assertEquals(FalloVoz.MOTOR, motivo { writeInt(1); writeInt(Int.MAX_VALUE) })
        assertEquals(FalloVoz.ESPACIO, motivo { writeInt(1); writeInt(-3) })
        assertEquals(FalloVoz.MEMORIA, motivo { writeInt(1); writeInt(-4) })
        assertEquals(FalloVoz.MOTOR, motivo { writeInt(1); writeInt(-99) })
    }

    @Test fun dosFallosSeguidosDescansanDiezMinutos() {
        var ahora = 0L
        val p = PausaPorFallos { ahora }
        p.fallo(FalloVoz.MOTOR)
        assertFalse(p.enPausa)
        p.bien()
        assertNull(p.ultimo)
        p.fallo(FalloVoz.MOTOR); ahora += PausaPorFallos.JUNTOS_MS; p.fallo(FalloVoz.ESPACIO)
        assertTrue(p.enPausa)
        assertEquals(FalloVoz.ESPACIO, p.ultimo)
        ahora += PausaPorFallos.PAUSA_MS
        assertFalse(p.enPausa)
        p.fallo(FalloVoz.MOTOR); ahora += PausaPorFallos.JUNTOS_MS; p.fallo(FalloVoz.MOTOR)
        assertTrue(p.enPausa)
        p.olvidar() // la persona tocó la muestra
        assertFalse(p.enPausa)
    }

    @Test fun unaSolaCaidaConVariosTrozosPedidosCuentaUnaVez() {
        var ahora = 5_000L
        val p = PausaPorFallos { ahora }
        repeat(3) { p.fallo(FalloVoz.MOTOR); ahora += 2 }
        assertFalse(p.enPausa)
        ahora += 4_000
        repeat(3) { p.fallo(FalloVoz.MOTOR) }
        assertTrue(p.enPausa)
    }

    @Test fun elServicioEsPrivadoYVaAparte() {
        val manifiesto = File("src/main/AndroidManifest.xml").readText()
        val servicio = Regex("""<service android:name="\.voz\.ServicioVozTitans"[^>]*>""").find(manifiesto)!!.value
        assertTrue("android:exported=\"false\"" in servicio && "android:process=\":voz\"" in servicio)
        val app = File("src/main/java/com/titanskeyboard/app/MotoresAplicacion.kt").readText()
        // En ese proceso la Application no prepara nada más.
        assertTrue("super.onCreate()\n        if (soloVoz) return" in app)
    }

    @Test fun nadaDeLoQueLeeQuedaEscritoNiSale() {
        for (ruta in listOf("titans/voz/Neutts.kt", "com/titanskeyboard/app/voz/ServicioVozTitans.kt",
            "com/titanskeyboard/app/voz/ClienteVozTitans.kt", "com/titanskeyboard/app/voz/TramasVoz.kt")) {
            val codigo = File("src/main/java/$ruta").readText()
            assertFalse(ruta, Regex("""\bLog\.|println|printStackTrace|java\.net|https?://""").containsMatchIn(codigo))
        }
    }

    @Test fun lasVocesPrivadasNoEstanEnElProyecto() {
        val privados = File("..").walkTopDown()
            .onEnter { it.name !in setOf("build", ".gradle", ".cxx", "node_modules") }
            .filter { it.isFile && (it.extension in setOf("mtv", "gguf") || it.name == "voces.json" || it.name.startsWith("libneutts") || it.name == "libtitansneutts.so") }
            .toList()
        assertEquals(emptyList<File>(), privados)
    }

    /** 1.6.0 (revisión): los modelos de NeuTTS llevan partes de Qwen3-TTS (Apache 2.0) y AVISOS.md no lo dice. */
    @Test fun vaLaAtribucionDeQwen3Tts() {
        val aviso = File("licencias-neutts/qwen3-tts.txt").readText()
        assertTrue("Copyright 2026 Alibaba Cloud" in aviso && "Apache License" in aviso && "END OF TERMS AND CONDITIONS" in aviso)
    }
}
