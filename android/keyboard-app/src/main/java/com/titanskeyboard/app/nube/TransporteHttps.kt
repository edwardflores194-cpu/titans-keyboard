package com.titanskeyboard.app.nube

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection

/**
 * v0.2.5 · El único lugar del teclado que abre una conexión. Solo HTTPS, sin seguir redirecciones,
 * sin caché y con un vigía que corta a los 8 s aunque el servidor vaya mandando datos poco a poco
 * (v0.2.6: la voz mejorada usa el mismo camino con su propio tope, ver [audio]).
 * No escribe nada en registros: ni la dirección, ni la clave, ni el texto, ni la respuesta.
 */
internal object TransporteHttps : Transporte {
    private const val MAXIMO_RESPUESTA = 256 * 1024
    private val vigia = Executors.newSingleThreadScheduledExecutor { tarea ->
        Thread(tarea, "titans-nube-vigia").apply { isDaemon = true }
    }

    override fun enviar(peticion: PeticionHttp, plazoMs: Int, corte: Corte): RespuestaHttp {
        val (codigo, _, cuerpo) = conectar(peticion, plazoMs, plazoMs, peticion.maximoRespuesta.takeIf { it > 0 } ?: MAXIMO_RESPUESTA, corte)
        return RespuestaHttp(codigo, cuerpo.toString(Charsets.UTF_8))
    }

    /**
     * v0.2.6 · La «Voz mejorada»: mismo camino (solo HTTPS, sin redirecciones, sin caché, sin registros),
     * con respuesta en bytes de hasta 8 MB. [plazoMs] es «sin respuesta» (conectar, esperar la respuesta y
     * entre trozo y trozo); el vigía corta a los [FormatoVoz.PLAZO_TOTAL_MS] aunque lleguen datos.
     */
    val audio = TransporteAudio { peticion, plazoMs, corte ->
        val (codigo, tipo, cuerpo) = conectar(peticion, plazoMs, FormatoVoz.PLAZO_TOTAL_MS, FormatoVoz.MAXIMO_AUDIO, corte)
        RespuestaAudio(codigo, tipo, cuerpo)
    }

    /**
     * v0.2.6 · Parte C: el plan de ChatGPT. Solo `auth.openai.com` y `api.openai.com` por HTTPS (puerto 443,
     * sin usuario en la dirección); cualquier otra dirección se rechaza antes de abrir nada. 8 s sin
     * respuesta (conectar, primera respuesta y entre trozo y trozo del stream), 45 s en total y 1 MB.
     */
    val plan = object : HttpPlan {
        override fun get(url: String, cabeceras: Map<String, String>, corte: Corte): RespuestaHttp =
            enviarPlan(PeticionHttp(url, cabeceras, "", "GET"), corte)

        override fun post(url: String, cabeceras: Map<String, String>, cuerpo: String, corte: Corte): RespuestaHttp =
            enviarPlan(PeticionHttp(url, cabeceras, cuerpo), corte)

        override fun postLargo(url: String, cabeceras: Map<String, String>, cuerpo: String, plazoMs: Int, corte: Corte): RespuestaHttp =
            enviarPlan(PeticionHttp(url, cabeceras, cuerpo), corte, plazoMs, plazoMs, MAXIMO_RESPUESTA_BUSQUEDA)
    }

    const val PLAZO_PLAN_TOTAL_MS = 45_000
    private const val MAXIMO_PLAN = 1024 * 1024

    private fun enviarPlan(
        peticion: PeticionHttp, corte: Corte, plazoMs: Int = FormatoChat.PLAZO_MS, totalMs: Int = PLAZO_PLAN_TOTAL_MS, maximo: Int = MAXIMO_PLAN,
    ): RespuestaHttp {
        if (!FlujoPlan.hostPermitido(peticion.url)) throw IOException("Dirección no permitida")
        val (codigo, _, cuerpo) = conectar(peticion, plazoMs, totalMs, maximo, corte)
        return RespuestaHttp(codigo, cuerpo.toString(Charsets.UTF_8))
    }

    private fun conectar(
        peticion: PeticionHttp,
        plazoMs: Int,
        plazoTotalMs: Int,
        maximo: Int,
        corte: Corte,
    ): Triple<Int, String?, ByteArray> {
        val url = URL(peticion.url)
        if (url.protocol != "https") throw IOException("Solo HTTPS")
        if (corte.activo) throw InterruptedIOException("Cancelado")
        val conexion = url.openConnection() as? HttpsURLConnection ?: throw IOException("Solo HTTPS")
        val vencido = AtomicBoolean(false)
        val plazo = vigia.schedule({ vencido.set(true); conexion.disconnect() }, plazoTotalMs.toLong(), TimeUnit.MILLISECONDS)
        // «Cancelar» cierra esta conexión enseguida (desde otro hilo), sin esperar los plazos.
        corte.alCortar { conexion.disconnect() }
        try {
            conexion.instanceFollowRedirects = false
            conexion.useCaches = false
            conexion.connectTimeout = plazoMs
            conexion.readTimeout = plazoMs
            val esGet = peticion.metodo == "GET"
            conexion.requestMethod = if (esGet) "GET" else "POST"
            peticion.cabeceras.forEach { (nombre, valor) -> conexion.setRequestProperty(nombre, valor) }
            if (!esGet) {
                conexion.doOutput = true
                val datos = peticion.cuerpo.toByteArray(Charsets.UTF_8)
                conexion.setFixedLengthStreamingMode(datos.size)
                conexion.outputStream.use { it.write(datos) }
            }
            val codigo = conexion.responseCode
            // Si falló, el cuerpo del error no se lee: no hace falta y podría repetir el texto enviado.
            // v0.2.6: excepción, el 429 y el 400 del plan de ChatGPT, que solo así dicen si es el límite del plan
            // o un «invalid_grant» (se lee hasta 16 KB y nunca se muestra ni se guarda).
            val cuerpo = when {
                codigo in 200..299 -> leer(conexion, maximo)
                (codigo == 429 || codigo == 400) && FlujoPlan.hostPermitido(peticion.url) -> leerError(conexion)
                // 1.5.0: lo mismo con Claude: solo el cuerpo dice si se acabó el crédito o llegó al tope de gasto.
                (codigo == 429 || codigo == 400 || codigo == 402) && peticion.url.startsWith(FormatoClaude.HOST) -> leerError(conexion)
                else -> ByteArray(0)
            }
            return Triple(codigo, conexion.contentType, cuerpo)
        } catch (error: IOException) {
            if (corte.activo) throw InterruptedIOException("Cancelado")
            if (vencido.get()) throw InterruptedIOException("Plazo vencido")
            throw error
        } catch (error: SecurityException) {
            // 1.5.0: hay sistemas (GrapheneOS, algunos perfiles de trabajo) donde se le puede quitar la red a la app. Cuenta como «sin red».
            throw IOException("Sin permiso de red", error)
        } finally {
            corte.alCortar(null)
            plazo.cancel(false)
            conexion.disconnect()
        }
    }

    private fun leerError(conexion: HttpsURLConnection): ByteArray = try {
        val salida = ByteArrayOutputStream()
        conexion.errorStream?.use { entrada ->
            val buffer = ByteArray(4 * 1024)
            while (salida.size() < 16 * 1024) {
                val n = entrada.read(buffer)
                if (n < 0) break
                salida.write(buffer, 0, n)
            }
        }
        salida.toByteArray()
    } catch (_: IOException) {
        ByteArray(0)
    }

    private fun leer(conexion: HttpsURLConnection, maximo: Int): ByteArray {
        val salida = ByteArrayOutputStream()
        conexion.inputStream.use { entrada ->
            val buffer = ByteArray(8 * 1024)
            while (true) {
                val n = entrada.read(buffer)
                if (n < 0) break
                salida.write(buffer, 0, n)
                if (salida.size() > maximo) throw IOException("Respuesta demasiado grande")
            }
        }
        return salida.toByteArray()
    }
}
