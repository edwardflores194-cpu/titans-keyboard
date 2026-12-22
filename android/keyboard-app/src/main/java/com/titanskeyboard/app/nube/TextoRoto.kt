package com.titanskeyboard.app.nube

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/**
 * 1.4.0 · Letras rotas («mojibake»): «usó» que sale «usÃ³», «esté» que sale «estÃ©», «¿» que sale «Â¿», «’» que sale «â€™».
 * Pasa cuando los bytes UTF-8 de una letra se leen como Latin-1 o Windows-1252. Se vio con el modelo
 * propio (Qwen + MediaPipe); la causa exacta no está confirmada, así que esto no depende de ella.
 *
 * Cómo repara, sin tocar lo que ya está bien:
 * - Recorre el texto letra por letra. Solo mira un tramo cuando empieza con una letra que, pasada a su byte de Latin-1 o
 *   Windows-1252, es el inicio de una letra UTF-8 de varios bytes (Â, Ã, â, ð…) y la siguen exactamente los bytes de
 *   continuación que pide (0x80–0xBF).
 * - Ese tramo se pasa a bytes y se lee como UTF-8 estricto. Solo se cambia si sale UTF-8 válido (sin formas largas ni
 *   sustitutos) y lo que sale cae en letras y signos reales ([enRango]). Si no, se deja igual.
 * - Así, «mañana» ya correcto, «São», un «Ã» suelto en un nombre, comillas curvas y emojis no se tocan: no forman un
 *   tramo válido (después de la «ñ» viene una «a», que no es byte de continuación).
 *
 * Funciones puras: sin Android, se prueban sin teléfono.
 */
object TextoRoto {
    /** Windows-1252 de 0x80 a 0x9F (las que no existen quedan como el control U+0080–U+009F, como hace Latin-1). */
    private val CP1252_ALTOS = charArrayOf(
        '\u20AC', '\u0081', '\u201A', '\u0192', '\u201E', '\u2026', '\u2020', '\u2021',
        '\u02C6', '\u2030', '\u0160', '\u2039', '\u0152', '\u008D', '\u017D', '\u008F',
        '\u0090', '\u2018', '\u2019', '\u201C', '\u201D', '\u2022', '\u2013', '\u2014',
        '\u02DC', '\u2122', '\u0161', '\u203A', '\u0153', '\u009D', '\u017E', '\u0178',
    )

    private val DE_CP1252: Map<Char, Int> = CP1252_ALTOS.withIndex().associate { (i, c) -> c to (0x80 + i) }

    /**
     * 1.4.0 · Tokenizador byte-level estilo GPT-2 (el de Qwen): `bytes_to_unicode` deja los bytes
     * imprimibles (33–126, 161–172, 174–255) como están y escribe los 68 no imprimibles (0–32, 127–160, 173), en orden,
     * como U+0100, U+0101… hasta U+0143. Aquí solo interesan los que pueden ser continuación UTF-8: 0x80–0xA0 y 0xAD,
     * que quedan en U+0122–U+0143 (p. ej. «í» = C3 AD sale «ÃŃ»). Se calcula igual que GPT-2 para no equivocarse.
     */
    private val DE_GPT2: Map<Char, Int> = run {
        val imprimibles = (33..126) + (161..172) + (174..255)
        val mapa = HashMap<Char, Int>()
        var siguiente = 0x100
        for (b in 0..255) {
            if (b in imprimibles) continue
            val c = siguiente.toChar()
            siguiente++
            if (b in 0x80..0xA0 || b == 0xAD) mapa[c] = b
        }
        mapa
    }

    /** Solo para pruebas: cómo escribe GPT-2 un byte (null si es imprimible o no es de los que se usan aquí). */
    internal fun gpt2De(byte: Int): Char? = DE_GPT2.entries.firstOrNull { it.value == byte }?.key

    /**
     * El byte que daría esta letra en Latin-1, Windows-1252 o el tokenizador GPT-2, o -1 si no tiene. Las tablas no
     * chocan: Latin-1 es < U+0100, GPT-2 usa U+0122–U+0143 y los altos de Windows-1252 están fuera de ese rango.
     */
    private fun byteDe(c: Char): Int = when {
        c.code < 0x100 -> c.code
        else -> DE_CP1252[c] ?: DE_GPT2[c] ?: -1
    }

    /**
     * 1.4.0 · Lo reparado solo se acepta si cae en letras y signos reales del español, el inglés y otros idiomas latinos (o es un
     * emoji). Así «NO SÉ», «PERÚ», «Sí…» o «CAFÉ™», que también forman UTF-8 válido por casualidad, no se convierten en
     * letras de otros alfabetos (ɻ, ڻ, 텻…).
     */
    private fun enRango(cp: Int): Boolean =
        cp in 0x00A0..0x017F || cp == 0x0192 || cp == 0x02C6 || cp == 0x02DC ||
            cp in 0x2010..0x205E || cp in 0x20A0..0x20CF || cp in 0x2100..0x214F || cp in 0x200B..0x200D ||
            cp in 0xFE00..0xFE0F || cp in 0x2600..0x27BF || cp >= 0x10000

    private fun todoEnRango(texto: String): Boolean {
        var i = 0
        while (i < texto.length) {
            val cp = texto.codePointAt(i)
            if (!enRango(cp)) return false
            i += Character.charCount(cp)
        }
        return true
    }

    private fun esContinuacion(b: Int) = b in 0x80..0xBF

    /** Cuántos bytes de continuación pide un byte de inicio UTF-8 (0 si no es inicio de varios bytes). */
    private fun continuaciones(b: Int): Int = when (b) {
        in 0xC2..0xDF -> 1
        in 0xE0..0xEF -> 2
        in 0xF0..0xF4 -> 3
        else -> 0
    }

    /** Lee bytes como UTF-8 estricto; null si no son válidos. */
    private fun utf8Estricto(bytes: ByteArray): String? = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (_: CharacterCodingException) {
        null
    }

    /**
     * Repara los tramos rotos que se puedan reparar con seguridad; lo demás queda igual. Hasta 3 vueltas, por si el texto
     * se rompió dos veces («ÃƒÂ©» → «Ã©» → «é»); para en cuanto una vuelta no cambia nada.
     */
    fun reparar(texto: String): String {
        var actual = texto
        repeat(3) {
            val siguiente = unaVuelta(actual)
            if (siguiente == actual) return actual
            actual = siguiente
        }
        return actual
    }

    private fun unaVuelta(texto: String): String {
        if (texto.isEmpty()) return texto
        val salida = StringBuilder(texto.length)
        var i = 0
        while (i < texto.length) {
            val tramo = tramoEn(texto, i)
            if (tramo != null) {
                salida.append(tramo.first)
                i += tramo.second
            } else {
                salida.append(texto[i])
                i++
            }
        }
        return salida.toString()
    }

    /** Si en [inicio] hay un tramo roto reparable: (lo reparado, cuántas letras ocupa). */
    private fun tramoEn(texto: String, inicio: Int): Pair<String, Int>? {
        val primero = byteDe(texto[inicio])
        val faltan = continuaciones(primero)
        if (faltan == 0 || inicio + faltan >= texto.length) return null
        val bytes = ByteArray(faltan + 1)
        bytes[0] = primero.toByte()
        for (k in 1..faltan) {
            val b = byteDe(texto[inicio + k])
            if (!esContinuacion(b)) return null
            bytes[k] = b.toByte()
        }
        val leido = utf8Estricto(bytes) ?: return null
        // Solo letras y signos reales: fuera de rango (o un control U+0080–U+009F) no se toca.
        if (!todoEnRango(leido)) return null
        return leido to (faltan + 1)
    }

    /** Huellas que delatan letras rotas: «Ã»/«Â» seguida de un byte de continuación, «â€» y el carácter de reemplazo. */
    private val MARCA = Regex("[\u00C2\u00C3][\u0080-\u00BF" + String(CP1252_ALTOS) + "]|\u00E2\u20AC|\uFFFD")

    /** Cuántas huellas de letras rotas tiene el texto. */
    fun marcas(texto: String): Int = MARCA.findAll(texto).count()

    /** Resultado de [revisar]: el texto ya reparado, o null si sigue roto (no se debe insertar). */
    fun revisar(respuesta: String, original: String): String? {
        val reparado = reparar(respuesta)
        // Si el texto de la persona ya traía esas huellas (p. ej. pegó un texto roto), no se cuenta contra la IA.
        if (marcas(reparado) > marcas(original)) return null
        // 1.4.0: una «Ã» o «Â» que se coló sin su signo («Ãnimo») también delata letras rotas, salvo que
        // la persona ya las haya escrito (p. ej. «SÃO PAULO»).
        if (sueltas(reparado) > sueltas(original)) return null
        return reparado
    }

    private fun sueltas(texto: String): Int = texto.count { it == '\u00C3' || it == '\u00C2' }
}
