package com.titanskeyboard.app.nube

import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Envía un pedido HTTPS. Lanza IOException si no hay red, pasa el plazo o se cortó con [corte].
 * El transporte registra en [corte] cómo cerrar su conexión, para que «Cancelar» la corte enseguida.
 */
fun interface Transporte {
    fun enviar(peticion: PeticionHttp, plazoMs: Int, corte: Corte): RespuestaHttp
}

/**
 * v0.2.5 · Corta la conexión en curso desde otro hilo (al cancelar). Seguro entre hilos: si se corta
 * antes de que el transporte registre su conexión, se corta en cuanto la registra.
 */
class Corte {
    private val cortado = AtomicBoolean(false)
    private val accion = AtomicReference<(() -> Unit)?>(null)

    val activo: Boolean get() = cortado.get()

    /** El transporte dice cómo cerrar su conexión (null al terminar). */
    fun alCortar(cerrar: (() -> Unit)?) {
        accion.set(cerrar)
        if (cerrar != null && cortado.get()) cerrar()
    }

    fun cortar() {
        if (cortado.compareAndSet(false, true)) accion.get()?.invoke()
    }
}

sealed interface ResultadoCadena {
    data class Respondio(val proveedor: ProveedorNube, val texto: String) : ResultadoCadena
    data class Fallaron(val motivos: List<Pair<ProveedorNube, Motivo>>) : ResultadoCadena
}

/**
 * v0.2.5 · Cadena con salto automático: prueba cada proveedor una sola vez, en el orden que eligió la
 * persona, y salta al siguiente ante falta de red, 401/403, 429, 5xx, 8 s sin respuesta o una respuesta
 * que no sirve. Nunca reintenta en bucle: como máximo un intento por proveedor y por toque.
 */
class CadenaNube(
    private val transporte: Transporte,
    /** v0.2.6 · Parte C: el plan de ChatGPT (null: no se usa nunca). */
    private val plan: PlanParaCadena? = null,
) {
    fun pedir(
        proveedores: List<ConfigProveedor>,
        mensajes: Mensajes,
        corte: Corte = Corte(),
        cancelado: () -> Boolean = { corte.activo },
    ): ResultadoCadena {
        val motivos = ArrayList<Pair<ProveedorNube, Motivo>>()
        for (config in proveedores) {
            if (cancelado() || corte.activo) {
                motivos += config.proveedor to Motivo.CANCELADO
                break
            }
            when (val intento = intentar(config, mensajes, corte)) {
                is Intento.Bien -> return ResultadoCadena.Respondio(config.proveedor, intento.texto)
                is Intento.Mal -> motivos += config.proveedor to intento.motivo
            }
        }
        return ResultadoCadena.Fallaron(motivos)
    }

    /** Un solo proveedor (botón «Probar»). */
    fun probar(config: ConfigProveedor, mensajes: Mensajes): Motivo? =
        when (val intento = intentar(config, mensajes, Corte())) {
            is Intento.Bien -> null
            is Intento.Mal -> intento.motivo
        }

    private sealed interface Intento {
        data class Bien(val texto: String) : Intento
        data class Mal(val motivo: Motivo) : Intento
    }

    private fun intentar(config: ConfigProveedor, mensajes: Mensajes, corte: Corte): Intento {
        if (config.proveedor == ProveedorNube.CHATGPT) return intentarPlan(config, mensajes, corte)
        if (config.clave.isBlank()) return Intento.Mal(Motivo.SIN_CLAVE)
        val peticion = FormatoChat.peticion(config, mensajes) ?: return Intento.Mal(Motivo.SIN_CUENTA)
        val respuesta = try {
            transporte.enviar(peticion, FormatoChat.PLAZO_MS, corte)
        } catch (_: SocketTimeoutException) {
            return Intento.Mal(Motivo.TIEMPO)
        } catch (_: InterruptedIOException) {
            return Intento.Mal(Motivo.TIEMPO)
        } catch (_: IOException) {
            return Intento.Mal(Motivo.RED)
        } catch (_: RuntimeException) {
            // p. ej. SecurityException si falta el permiso, o una dirección mal formada.
            return Intento.Mal(Motivo.RED)
        }
        if (respuesta.codigo !in 200..299) return Intento.Mal(Motivo.deCodigo(respuesta.codigo))
        val texto = FormatoChat.leer(respuesta.cuerpo) ?: return Intento.Mal(Motivo.VACIA)
        return Intento.Bien(texto)
    }

    /**
     * v0.2.6 · ChatGPT: sin tokens no se conecta (se salta sin gastar turno). 401/403 → reconectar;
     * límite del plan (429 `usage_limit_exceeded`) → [Motivo.LIMITE]; 5xx, red y plazo como los demás.
     */
    private fun intentarPlan(config: ConfigProveedor, mensajes: Mensajes, corte: Corte): Intento {
        val plan = plan ?: return Intento.Mal(Motivo.SIN_CONECTAR)
        if (!plan.conectado()) return Intento.Mal(Motivo.SIN_CONECTAR)
        val respuesta = try {
            plan.responder(config.modelo, mensajes, corte)
        } catch (error: PlanError) {
            return Intento.Mal(
                when (error.tipo) {
                    PlanError.Tipo.RECONECTAR, PlanError.Tipo.NO_VERIFICADO -> Motivo.RECONECTAR.also { plan.pideReconectar() }
                    PlanError.Tipo.LIMITE -> Motivo.LIMITE
                    PlanError.Tipo.OCUPADO -> Motivo.SERVIDOR
                    PlanError.Tipo.RED -> Motivo.RED
                    PlanError.Tipo.CANCELADO -> Motivo.CANCELADO
                },
            )
        } catch (_: SocketTimeoutException) {
            return Intento.Mal(Motivo.TIEMPO)
        } catch (_: InterruptedIOException) {
            return Intento.Mal(Motivo.TIEMPO)
        } catch (_: IOException) {
            return Intento.Mal(Motivo.RED)
        } catch (_: RuntimeException) {
            return Intento.Mal(Motivo.RED)
        }
        if (respuesta.codigo !in 200..299) {
            return Intento.Mal(
                when {
                    FlujoPlan.esLimite(respuesta.codigo, respuesta.cuerpo) -> Motivo.LIMITE.also { plan.alLimite() }
                    respuesta.codigo == 401 || respuesta.codigo == 403 -> Motivo.RECONECTAR.also { plan.pideReconectar() }
                    else -> Motivo.deCodigo(respuesta.codigo)
                },
            )
        }
        val texto = try { FlujoPlan.leerStream(respuesta.cuerpo) } catch (_: PlanError) { return Intento.Mal(Motivo.VACIA) }
        val limpio = FormatoChat.sinPensamiento(texto).ifEmpty { return Intento.Mal(Motivo.VACIA) }
        plan.contesto()
        return Intento.Bien(limpio)
    }
}

/** v0.2.6 · Lo que la cadena necesita del plan de ChatGPT (en la app: [PlanTeclado]; en pruebas, uno falso). */
interface PlanParaCadena {
    fun conectado(): Boolean
    fun responder(modelo: String, mensajes: Mensajes, corte: Corte): RespuestaHttp
    /** Cuenta una respuesta (ventana de 5 h). */
    fun contesto() {}
    /** Llegó al límite del plan. */
    fun alLimite() {}
    /** ChatGPT pidió volver a conectar. */
    fun pideReconectar() {}
}
