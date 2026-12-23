package com.titanskeyboard.app.nube

import com.titanskeyboard.keyboard.Interfaz

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/**
 * v0.2.6 · Parte C: «ChatGPT (tu plan Plus o Pro)» en el teclado.
 *
 * El inicio de sesión se abre SOLO desde la pantalla de Internet ([conectar], con la actividad), nunca desde
 * el teclado: abre el navegador del sistema (Intent ACTION_VIEW) y espera el regreso en un servidor de un
 * solo uso en 127.0.0.1 (puerto al azar, ruta [PlanOpenAi.CALLBACK_PATH], máximo 5 minutos; ignora con 404
 * los regresos que no traen el state de este inicio y se cierra al terminar o al cancelar). Un
 * ServerSocket local no necesita permisos nuevos (INTERNET ya está).
 * Los tokens van cifrados con Android Keystore ([AlmacenPlanCifrado]); nada va a registros.
 */
class PlanTeclado(
    private val app: Context,
    private val ajustes: AjustesNube,
    val plan: PlanChatGpt,
) : PlanParaCadena {
    private val conectando = AtomicBoolean(false)
    /** v0.2.6: «Cancelar» marcado; se revisa antes de abrir el navegador y antes de guardar tokens. */
    private val cancelado = AtomicBoolean(false)
    private val servidor = AtomicReference<ServerSocket?>(null)
    private val pantalla = Handler(Looper.getMainLooper())

    override fun conectado(): Boolean = plan.conectado()
    fun correo(): String? = plan.correo()

    override fun responder(modelo: String, mensajes: Mensajes, corte: Corte): RespuestaHttp = plan.responder(modelo, mensajes, corte)
    override fun buscar(modelo: String, mensajes: Mensajes, plazoMs: Int, corte: Corte): RespuestaHttp = plan.buscar(modelo, mensajes, plazoMs, corte)

    override fun contesto() {
        ajustes.usosPlan = Ventana5h.agregar(ajustes.usosPlan, System.currentTimeMillis())
        ajustes.limitePlan = 0
        ajustes.reconectarPlan = false
    }

    override fun alLimite() {
        ajustes.limitePlan = System.currentTimeMillis()
    }

    override fun pideReconectar() {
        ajustes.reconectarPlan = true
    }

    fun respuestas5h(): Int = Ventana5h.contar(ajustes.usosPlan, System.currentTimeMillis())

    fun enLimite(): Boolean = ajustes.limitePlan.let { it > 0 && System.currentTimeMillis() - it < Ventana5h.MS }

    fun esperando(): Boolean = conectando.get()

    /**
     * Abre el inicio de sesión y espera el regreso (máximo 5 minutos). [listo] recibe el correo o un
     * mensaje de error fijo (sin tokens ni direcciones), en el hilo principal.
     */
    fun conectar(actividad: Context, listo: (Result<String?>) -> Unit) {
        if (!conectando.compareAndSet(false, true)) {
            listo(Result.failure(IOException(Interfaz.t("Ya estoy esperando a ChatGPT en el navegador.", "Already waiting for ChatGPT in the browser."))))
            return
        }
        cancelado.set(false)
        thread(name = "titans-plan-chatgpt", isDaemon = true) {
            val resultado = try {
                Result.success(esperarInicio(actividad))
            } catch (e: PlanError) {
                Result.failure(IOException(e.message))
            } catch (e: IOException) {
                Result.failure(IOException(e.message ?: Interfaz.t("No se pudo conectar con ChatGPT.", "Couldn’t connect to ChatGPT.")))
            } catch (_: Exception) {
                Result.failure(IOException(Interfaz.t("No se pudo conectar con ChatGPT. Revisa la señal e intenta otra vez.", "Couldn’t connect to ChatGPT. Check your signal and try again.")))
            } finally {
                servidor.getAndSet(null)?.let { runCatching { it.close() } }
                conectando.set(false)
            }
            if (resultado.isSuccess) alConectar()
            pantalla.post { listo(resultado) }
        }
    }

    /** «Cancelar»: cierra el servidor de un solo uso. */
    fun cancelar() {
        // Primero la marca y después el cierre: si el servidor aún se está registrando, el hilo ve la marca
        // al registrarlo y lo cierra él mismo.
        cancelado.set(true)
        servidor.getAndSet(null)?.let { runCatching { it.close() } }
    }

    private fun revisarCancelado() {
        if (cancelado.get()) throw IOException(Interfaz.t("Cancelaste la conexión con ChatGPT.", "You canceled the ChatGPT connection."))
    }

    /** «Desconectar»: borra tokens, correo, registro y el contador. */
    fun desconectar() {
        cancelar()
        plan.desconectar()
        ajustes.usosPlan = emptyList()
        ajustes.limitePlan = 0
        ajustes.reconectarPlan = false
    }

    private fun esperarInicio(actividad: Context): String? {
        val socket = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        servidor.set(socket)
        if (cancelado.get()) {
            servidor.set(null)
            runCatching { socket.close() }
            revisarCancelado()
        }
        // La dirección de regreso es local (127.0.0.1): la abre el navegador, no la app.
        val regreso = "http://127.0.0.1:${socket.localPort}${PlanOpenAi.CALLBACK_PATH}"
        val inicio = plan.empezar(regreso)
        revisarCancelado()
        abrirNavegador(actividad, inicio.url)
        val limite = System.currentTimeMillis() + PlanOpenAi.ESPERA_MS
        while (true) {
            val queda = limite - System.currentTimeMillis()
            if (queda <= 0) throw IOException(Interfaz.t("Se acabó el tiempo para conectar ChatGPT. Intenta otra vez.", "Time ran out to connect ChatGPT. Try again."))
            socket.soTimeout = queda.toInt().coerceAtLeast(1)
            val cliente = try {
                socket.accept()
            } catch (_: SocketTimeoutException) {
                throw IOException(Interfaz.t("Se acabó el tiempo para conectar ChatGPT. Intenta otra vez.", "Time ran out to connect ChatGPT. Try again."))
            } catch (_: IOException) {
                throw IOException(Interfaz.t("Cancelaste la conexión con ChatGPT.", "You canceled the ChatGPT connection."))
            }
            cliente.use { c ->
                c.soTimeout = 2_000
                val linea = try { primeraLinea(c.getInputStream()) } catch (_: IOException) { null }
                val partes = linea?.split(' ').orEmpty()
                val destino = partes.getOrNull(1).orEmpty()
                if (partes.firstOrNull() != "GET" || destino.substringBefore('?') != PlanOpenAi.CALLBACK_PATH) {
                    responder(c, 404, "")
                    return@use
                }
                val query = if ('?' in destino) destino.substringAfter('?') else null
                // Un regreso que no es de este inicio (otra app tocando el puerto): 404 y se sigue esperando.
                if (!plan.esDeEsteInicio(inicio, query)) {
                    responder(c, 404, "")
                    return@use
                }
                try {
                    revisarCancelado()
                    val email = plan.terminar(inicio, query, seguir = { !cancelado.get() })
                    responder(c, 200, pagina(Interfaz.t("Listo. Ya puedes cerrar esta ventana y volver a Titans Keyboard.", "Done. You can close this window and go back to Titans Keyboard.")))
                    volverALaApp()
                    return email
                } catch (e: Exception) {
                    responder(c, 200, pagina(Interfaz.t("No se completó la conexión. Vuelve a Titans Keyboard e inténtalo otra vez.", "The connection wasn’t completed. Go back to Titans Keyboard and try again.")))
                    volverALaApp()
                    throw e
                }
            }
        }
    }

    /** Al conectar: el modelo rápido de la lista del plan, si no escogiste otro. Sin red no pasa nada. */
    private fun alConectar() {
        ajustes.limitePlan = 0
        ajustes.reconectarPlan = false
        if (ajustes.modelo(ProveedorNube.CHATGPT) != ProveedorNube.CHATGPT.modeloFabrica) return
        val rapido = try { FlujoPlan.modeloRapido(plan.modelos()) } catch (_: Exception) { null } ?: return
        ajustes.fijarModelo(ProveedorNube.CHATGPT, rapido)
    }

    private fun primeraLinea(i: InputStream): String {
        val sb = StringBuilder()
        while (sb.length < 8192) {
            val b = i.read()
            if (b < 0 || b == '\n'.code) break
            if (b != '\r'.code) sb.append(b.toChar())
        }
        return sb.toString()
    }

    private fun responder(c: Socket, code: Int, html: String) {
        val cuerpo = html.toByteArray(Charsets.UTF_8)
        val estado = if (code == 200) "200 OK" else "404 Not Found"
        val cab = "HTTP/1.1 $estado\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${cuerpo.size}\r\n" +
            "Cache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n"
        runCatching {
            c.getOutputStream().apply {
                write(cab.toByteArray(Charsets.US_ASCII))
                write(cuerpo)
                flush()
            }
        }
    }

    private fun pagina(msg: String) =
        "<!doctype html><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width\">" +
            "<body style=\"font-family:sans-serif;background:#14110D;color:#F3EDE2;padding:40px\"><p>$msg</p>"

    /** El navegador del sistema (nunca un WebView propio). */
    private fun abrirNavegador(actividad: Context, url: String) {
        if (!FlujoPlan.mismoOrigen(url)) throw IOException("Dirección de inicio no permitida")
        val uri = Uri.parse(url)
        pantalla.post {
            if (cancelado.get()) return@post
            try {
                val intento = Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)
                if (actividad !is android.app.Activity) intento.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                actividad.startActivity(intento)
            } catch (_: ActivityNotFoundException) {
                cancelar()
            }
        }
    }

    /** Vuelve a la pantalla de Internet (si Android lo deja). */
    private fun volverALaApp() {
        val i = Intent(app, com.titanskeyboard.app.InternetActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        runCatching { app.startActivity(i) }
    }

    override fun toString() = "PlanTeclado"
}
