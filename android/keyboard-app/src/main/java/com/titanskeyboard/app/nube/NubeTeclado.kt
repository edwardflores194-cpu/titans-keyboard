package com.titanskeyboard.app.nube

import com.titanskeyboard.keyboard.AyudaNube
import com.titanskeyboard.keyboard.CancelarNube
import com.titanskeyboard.keyboard.PedidoNube
import com.titanskeyboard.keyboard.ReglasCorrectorIA
import com.titanskeyboard.keyboard.ReglasNube
import com.titanskeyboard.keyboard.RespuestaNube
import com.titanskeyboard.keyboard.guia.PromptGuia
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

/**
 * v0.2.5 · Lo que la app le presta al teclado para «IA» y «Traducir» por Internet.
 * Con «Usar Internet» apagado no sale nada: [encendida] es falso y [pedir] responde vacío sin tocar la
 * red. v0.2.6: viene encendido si nunca se tocó, pero sin ninguna clave pegada tampoco sale nada (no hay
 * proveedor listo: [encendida] es falso y la cadena no tiene a quién pedir). Nada de analítica ni telemetría; nada se escribe en registros.
 */
class NubeTeclado(
    private val ajustes: AjustesNube,
    private val claves: AlmacenClaves,
    private val cadena: CadenaNube,
    private val trabajo: Executor,
    private val principal: (Runnable) -> Unit,
    /** v0.2.6 · Parte C: ¿hay tokens de ChatGPT guardados? (sin tokens el proveedor se salta). */
    private val planConectado: () -> Boolean = { false },
) : AyudaNube {
    override fun encendida(): Boolean = ajustes.usarInternet && ajustes.hayListos(claves, planConectado())

    override fun pedir(pedido: PedidoNube, alTerminar: (RespuestaNube) -> Unit): CancelarNube {
        val cancelado = AtomicBoolean(false)
        val texto = pedido.texto
        // Segunda guarda (la primera está en el panel): apagado o fuera de tamaño, no sale nada.
        // v0.2.10: la corrección del dictado además necesita su interruptor encendido.
        if (!ajustes.usarInternet || texto.isBlank() || texto.length > (if (pedido.guiarPantalla) PromptGuia.MAXIMO_PEDIDO else ReglasNube.MAXIMO) ||
            pedido.corregirDictado && !ajustes.corregirDictado ||
            // v1.0.3: la ayuda al corrector necesita su interruptor y un pedido corto.
            pedido.corregirPalabra && (!ajustes.corregirPalabras || texto.length > ReglasCorrectorIA.MAXIMO_PEDIDO)
        ) {
            principal(Runnable { if (!cancelado.get()) alTerminar(RespuestaNube(null, null)) })
            return CancelarNube { cancelado.set(true) }
        }
        val mensajes = Instrucciones.de(pedido)
        // Cancelar marca el pedido y corta la conexión en curso (no espera los 8 s del proveedor).
        val corte = Corte()
        trabajo.execute {
            val resultado = if (cancelado.get() || !ajustes.usarInternet) {
                ResultadoCadena.Fallaron(emptyList())
            } else {
                cadena.pedir(ajustes.listos(claves, planConectado()), mensajes, corte, cancelado::get)
            }
            principal(Runnable {
                if (cancelado.get()) return@Runnable
                alTerminar(
                    when (resultado) {
                        is ResultadoCadena.Respondio -> RespuestaNube(resultado.texto, resultado.proveedor.visible)
                        is ResultadoCadena.Fallaron -> RespuestaNube(null, null)
                    },
                )
            })
        }
        return CancelarNube {
            cancelado.set(true)
            corte.cortar()
        }
    }

    /**
     * «Usar Internet» está encendido, pero ningún proveedor sirve porque Android perdió la llave y las
     * claves guardadas ya no se pueden leer (p. ej. tras restaurar el teléfono): hay que volver a pegarlas.
     */
    fun clavesIlegibles(): Boolean =
        ajustes.usarInternet && !ajustes.hayListos(claves, planConectado()) &&
            ajustes.orden.any { ajustes.activo(it) && claves.ilegible(it) }

    /** Botón «Probar» de Ajustes: un texto fijo, solo a ese proveedor. Devuelve null si respondió bien. */
    fun probar(proveedor: ProveedorNube, alTerminar: (Motivo?) -> Unit) {
        if (!ajustes.usarInternet) {
            principal(Runnable { alTerminar(Motivo.RED) })
            return
        }
        if (proveedor == ProveedorNube.CHATGPT) {
            trabajo.execute {
                val motivo = if (!planConectado()) Motivo.SIN_CONECTAR
                    else cadena.probar(ConfigProveedor(proveedor, "", ajustes.modelo(proveedor)), Instrucciones.PRUEBA)
                principal(Runnable { alTerminar(motivo) })
            }
            return
        }
        trabajo.execute {
            val clave = claves.leer(proveedor)
            val cuenta = if (proveedor == ProveedorNube.CLOUDFLARE) ajustes.cuentaCloudflare else null
            val motivo = when {
                clave == null && claves.ilegible(proveedor) -> Motivo.CLAVE_PERDIDA
                clave == null -> Motivo.SIN_CLAVE
                proveedor.direccion(cuenta) == null -> Motivo.SIN_CUENTA
                else -> cadena.probar(ConfigProveedor(proveedor, clave, ajustes.modelo(proveedor), cuenta), Instrucciones.PRUEBA)
            }
            principal(Runnable { alTerminar(motivo) })
        }
    }
}
