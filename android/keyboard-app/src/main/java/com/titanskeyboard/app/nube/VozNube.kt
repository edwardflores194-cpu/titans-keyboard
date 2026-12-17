package com.titanskeyboard.app.nube

import com.titanskeyboard.keyboard.AudioVoz
import com.titanskeyboard.keyboard.CancelarNube
import com.titanskeyboard.keyboard.ReglasVozMejorada
import com.titanskeyboard.keyboard.VozMejorada
import java.io.IOException
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

/** La respuesta de audio: código, tipo (Content-Type) y bytes. El cuerpo de un error no se lee. */
class RespuestaAudio(val codigo: Int, val tipo: String?, val cuerpo: ByteArray) {
    override fun toString() = "RespuestaAudio($codigo, $tipo, ${cuerpo.size} bytes)"
}

/**
 * Envía un pedido HTTPS y devuelve bytes. Lanza IOException si no hay red, pasa el plazo, la respuesta
 * es demasiado grande o se cortó con [corte].
 */
fun interface TransporteAudio {
    fun enviar(peticion: PeticionHttp, plazoMs: Int, corte: Corte): RespuestaAudio
}

/**
 * v0.2.6 · Pedido y lectura del audio de la «Voz mejorada» (OpenRouter, voz de Gemini). Sin red: se
 * puede probar sin teléfono.
 *
 * Comprobado en la documentación oficial de OpenRouter el 16 dic. 2026 (openrouter.ai/docs/api/api-reference/
 * tts/create-speech y openrouter.ai/docs/guides/overview/multimodal/tts):
 * - `POST https://openrouter.ai/api/v1/audio/speech` con `Authorization: Bearer <clave>` y cuerpo JSON
 *   `model` (obligatorio), `input` (texto), `voice` y `response_format` (`mp3` o `pcm`, de fábrica `pcm`).
 * - Éxito: 200 con el audio en bruto (no JSON); `audio/pcm` es PCM de 16 bits little-endian.
 * - Errores: 400, 401, 402, 403, 404, 413, 429, 500, 502, 503, 524, 529.
 * - Modelos de Gemini: `google/gemini-3.8-flash-tts` (de fábrica aquí), `google/gemini-3.8-flash-lite-tts`,
 *   `google/gemini-2.5-flash-tts`, …
 * NO confirmado en la documentación (por eso es configurable o se lee de la respuesta):
 * - La frecuencia del PCM: la página no la dice. Gemini da 24 kHz mono (su WAV en la misma guía es
 *   «24 kHz mono»), así que se usa 24.000 salvo que el Content-Type traiga `rate=`/`channels=`.
 *   Si llega un WAV (empieza con «RIFF»), se leen su frecuencia y canales de la cabecera.
 * - La lista de voces: la guía remite a las 30 voces de Google y solo nombra «Kore» y «Puck». De fábrica
 *   «Leda»; se puede cambiar en la pantalla.
 * - No hay un campo de tope de largo: el tope es el del texto (1.500 caracteres) y el de la respuesta (8 MB).
 * - Cuánto tarda: no está documentado.
 */
object FormatoVoz {
    const val URL = "https://openrouter.ai/api/v1/audio/speech"
    const val MODELO_FABRICA = "google/gemini-3.8-flash-tts"
    const val VOZ_FABRICA = "Leda"
    val NOMBRE_VOZ = Regex("^[A-Za-z0-9_-]{1,40}$")

    /** 8 s sin respuesta (para conectar, para que llegue la respuesta y entre trozo y trozo). */
    const val PLAZO_MS = 8_000

    /** Tope total de la descarga, aunque vayan llegando datos poco a poco. */
    const val PLAZO_TOTAL_MS = 30_000

    /** Tope de la respuesta: 8 MB (1.500 caracteres son unos 2 minutos: ~5,8 MB a 24 kHz mono). */
    const val MAXIMO_AUDIO = 8 * 1024 * 1024

    const val FRECUENCIA_FABRICA = 24_000

    /** Menos de 0,1 s de audio no es una lectura: cuenta como vacío. */
    private const val MINIMO_SEGUNDOS = 0.1

    fun peticion(clave: String, modelo: String, voz: String, texto: String): PeticionHttp? {
        if (clave.isBlank() || texto.isBlank() || texto.length > ReglasVozMejorada.MAXIMO || ReglasVozMejorada.pareceClave(texto)) return null
        if (!ProveedorNube.MODELO.matches(modelo) || !NOMBRE_VOZ.matches(voz)) return null
        check(URL.startsWith("https://")) { "Solo HTTPS" }
        val cabeceras = linkedMapOf(
            "Authorization" to "Bearer $clave",
            "Content-Type" to "application/json",
            "X-OpenRouter-Title" to "Titans Keyboard",
        )
        val cuerpo = buildString {
            append("{\"model\":").append(Json.texto(modelo))
            append(",\"input\":").append(Json.texto(texto))
            append(",\"voice\":").append(Json.texto(voz))
            append(",\"response_format\":\"pcm\"}")
        }
        return PeticionHttp(URL, cabeceras, cuerpo)
    }

    /** El audio listo para sonar, o null si no sirve (vacío, en silencio, formato que no se sabe tocar). */
    fun leerAudio(cuerpo: ByteArray, tipo: String?): AudioVoz? {
        if (cuerpo.size > MAXIMO_AUDIO) return null
        val audio = if (esWav(cuerpo)) leerWav(cuerpo) else leerPcm(cuerpo, tipo)
        return audio?.takeIf(::sirve)
    }

    private fun esWav(b: ByteArray) = b.size >= 12 &&
        String(b, 0, 4, Charsets.US_ASCII) == "RIFF" && String(b, 8, 4, Charsets.US_ASCII) == "WAVE"

    private fun leerPcm(cuerpo: ByteArray, tipo: String?): AudioVoz? {
        val partes = tipo?.lowercase()?.split(';')?.map { it.trim() }.orEmpty()
        val base = partes.firstOrNull().orEmpty()
        // Solo PCM en bruto (o sin tipo). MP3, JSON, texto u otro: no se sabe tocar aquí.
        if (base.isNotEmpty() && base !in setOf("audio/pcm", "audio/l16", "application/octet-stream")) return null
        fun valor(nombre: String) = partes.firstNotNullOfOrNull { p ->
            p.takeIf { it.startsWith("$nombre=") }?.substringAfter('=')?.trim('"')?.toIntOrNull()
        }
        val frecuencia = valor("rate") ?: FRECUENCIA_FABRICA
        val canales = valor("channels") ?: 1
        return armar(cuerpo, 0, cuerpo.size, frecuencia, canales)
    }

    private fun leerWav(b: ByteArray): AudioVoz? {
        var i = 12
        var frecuencia = 0
        var canales = 0
        var bits = 0
        var formato = 0
        while (i + 8 <= b.size) {
            val nombre = String(b, i, 4, Charsets.US_ASCII)
            val largo = entero(b, i + 4)
            val inicio = i + 8
            if (largo < 0 && !(nombre == "data" && largo == -1)) return null
            when (nombre) {
                "fmt " -> {
                    if (largo < 16 || inicio + 16 > b.size) return null
                    formato = corto(b, inicio)
                    canales = corto(b, inicio + 2)
                    frecuencia = entero(b, inicio + 4)
                    bits = corto(b, inicio + 14)
                }
                "data" -> {
                    if (formato != 1 || bits != 16) return null
                    // v0.2.6: un WAV en streaming trae el tamaño 0 o 0xFFFFFFFF: se lee hasta el final.
                    val fin = if (largo == 0 || largo == -1) b.size else minOf(b.size.toLong(), inicio.toLong() + (largo.toLong() and 0xFFFFFFFFL)).toInt()
                    return armar(b, inicio, fin, frecuencia, canales)
                }
            }
            val siguiente = inicio.toLong() + largo.toLong() + (largo and 1)
            if (siguiente > b.size) return null
            i = siguiente.toInt()
        }
        return null
    }

    private fun armar(b: ByteArray, desde: Int, hasta: Int, frecuencia: Int, canales: Int): AudioVoz? {
        if (frecuencia !in 8_000..48_000 || canales !in 1..2) return null
        val cuadro = 2 * canales
        val util = ((hasta - desde) / cuadro) * cuadro
        if (util <= 0) return null
        return AudioVoz(b.copyOfRange(desde, desde + util), frecuencia, canales)
    }

    /** Suficiente audio y no todo silencio. */
    private fun sirve(a: AudioVoz): Boolean {
        val muestras = a.pcm.size / 2
        if (muestras < a.frecuencia * a.canales * MINIMO_SEGUNDOS) return false
        var j = 0
        while (j + 1 < a.pcm.size) {
            val m = (a.pcm[j].toInt() and 0xff) or (a.pcm[j + 1].toInt() shl 8)
            if (m > 4 || m < -4) return true
            j += 2
        }
        return false
    }

    private fun corto(b: ByteArray, i: Int) = (b[i].toInt() and 0xff) or ((b[i + 1].toInt() and 0xff) shl 8)
    private fun entero(b: ByteArray, i: Int) = corto(b, i) or (corto(b, i + 2) shl 16)
}

/**
 * v0.2.6 · «Voz mejorada» de la app: manda a OpenRouter SOLO el texto de la lectura de lo copiado que la
 * persona pidió al tocar «Escuchar», y solo si «Usar Internet» y «Voz mejorada» están encendidos y hay
 * clave de OpenRouter (la misma de IA, cifrada en [AlmacenClaves]). Cualquier fallo devuelve null y el
 * teclado lee con la voz del teléfono. Nada se escribe en registros; el audio queda solo en memoria.
 */
class VozOpenRouter(
    private val ajustes: AjustesNube,
    private val claves: AlmacenClaves,
    private val transporte: TransporteAudio,
    private val trabajo: Executor,
    private val principal: (Runnable) -> Unit,
) : VozMejorada {
    /** v0.2.6: respeta también «Usar OpenRouter» (apagado, se usa la voz del teléfono). */
    override fun vozMejoradaLista(): Boolean =
        ajustes.usarInternet && ajustes.vozMejorada && ajustes.activo(ProveedorNube.OPENROUTER) && claves.hay(ProveedorNube.OPENROUTER)

    override fun pedirVoz(texto: String, alTerminar: (AudioVoz?) -> Unit): CancelarNube {
        val cancelado = AtomicBoolean(false)
        fun responder(audio: AudioVoz?) = principal(Runnable { if (!cancelado.get()) alTerminar(audio) })
        // Segunda guarda (la primera está en el teclado): apagada, sin clave o fuera de tamaño, no sale nada.
        // Lo que parece una clave o contraseña tampoco sale (la misma regla del teclado, por si acaso).
        if (!vozMejoradaLista() || texto.isBlank() || texto.length > ReglasVozMejorada.MAXIMO || ReglasVozMejorada.pareceClave(texto)) {
            responder(null)
            return CancelarNube { cancelado.set(true) }
        }
        val corte = Corte()
        trabajo.execute {
            val audio = if (cancelado.get() || !vozMejoradaLista()) null else pedir(texto, corte)
            responder(audio)
        }
        return CancelarNube {
            cancelado.set(true)
            corte.cortar()
        }
    }

    private fun pedir(texto: String, corte: Corte): AudioVoz? {
        val clave = claves.leer(ProveedorNube.OPENROUTER) ?: return null
        val peticion = FormatoVoz.peticion(clave, ajustes.modeloVoz, ajustes.nombreVoz, texto) ?: return null
        val respuesta = try {
            transporte.enviar(peticion, FormatoVoz.PLAZO_MS, corte)
        } catch (_: IOException) {
            return null
        } catch (_: RuntimeException) {
            // p. ej. SecurityException si falta el permiso, o una dirección mal formada.
            return null
        }
        if (corte.activo || respuesta.codigo !in 200..299) return null
        return FormatoVoz.leerAudio(respuesta.cuerpo, respuesta.tipo)
    }
}
