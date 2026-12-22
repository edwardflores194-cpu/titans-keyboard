package com.titanskeyboard.app.nube

import com.titanskeyboard.keyboard.AyudaNube
import com.titanskeyboard.keyboard.CancelarNube
import com.titanskeyboard.keyboard.CorreccionDictado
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
    /** 1.4.0 · La IA del teléfono (Gemini Nano por AICore). null: no hay (otra app o pruebas viejas). */
    private val telefono: IaTelefono? = null,
    /** 1.4.0 · El modelo propio del teléfono (MediaPipe + Qwen2.5). null: no hay. */
    private val modeloLocal: IaModeloLocal? = null,
) : AyudaNube {
    /**
     * 1.4.0: encendida si la IA del teléfono está lista (su interruptor, sin depender de «Usar Internet») o si
     * «Usar Internet» está encendido con algún proveedor listo.
     */
    override fun encendida(): Boolean = telefonoListo() || localListo() || internetListo()

    /**
     * 1.4.0: solo Internet («Usar Internet» y algún proveedor listo). El corrector de palabras y la guía siguen solo
     * por Internet. 1.4.0: la corrección del dictado también puede ir a la IA del teléfono (ver [pedir]).
     */
    override fun internetListo(): Boolean = ajustes.usarInternet && ajustes.hayListos(claves, planConectado())

    /** 1.4.0: el interruptor de la IA del teléfono encendido y AICore dice que el modelo está listo. */
    fun telefonoListo(): Boolean = telefono != null && ajustes.activo(ProveedorNube.TELEFONO) && telefono.disponible()

    /** 1.4.0: el interruptor del modelo propio encendido y el modelo descargado (y sin pausa por un fallo al abrir). */
    fun localListo(): Boolean = modeloLocal != null && ajustes.activo(ProveedorNube.MODELO_LOCAL) && modeloLocal.disponible()

    /**
     * 1.4.0 · Empezó un dictado: se abre el modelo propio en segundo plano para que esté listo al terminar de hablar.
     * Solo si de verdad le toca corregir: «Corregir el dictado con IA» encendido, su interruptor, descargado, sin pausa
     * y primero entre los que están listos (con Groq delante, por ejemplo, no se gastan ~2 GB por si acaso). La memoria
     * libre la mira [IaModeloLocal.precargar].
     */
    override fun prepararCorreccionDictado() {
        if (!ajustes.corregirDictado || !localListo()) return
        trabajo.execute {
            val listos = ajustes.listos(claves, planConectado(), telefono = telefonoListo(), local = true)
            val primero = listos.firstOrNull { ajustes.usarInternet || !it.proveedor.porInternet }
            if (primero?.proveedor == ProveedorNube.MODELO_LOCAL) modeloLocal?.precargar()
        }
    }

    override fun pedir(pedido: PedidoNube, alTerminar: (RespuestaNube) -> Unit): CancelarNube {
        val cancelado = AtomicBoolean(false)
        val texto = pedido.texto
        // Segunda guarda (la primera está en el panel): apagado o fuera de tamaño, no sale nada.
        // v0.2.10: la corrección del dictado además necesita su interruptor encendido.
        // 0.2.12 · Guía de pantalla: su pedido (meta + pasos + pantalla tapada) tiene su propio tope.
        val maximo = if (pedido.guiarPantalla) PromptGuia.MAXIMO_PEDIDO else ReglasNube.MAXIMO
        // 1.4.0: la IA del teléfono para IA y Traducir, con su propio interruptor; con «Usar Internet» apagado solo
        // ella puede responder. 1.4.0: también para la corrección del dictado (con su interruptor «Corregir el dictado
        // con IA»); el corrector de palabras y la guía siguen solo por Internet.
        val local = if (telefono != null && ajustes.activo(ProveedorNube.TELEFONO)) PromptTelefono.de(pedido) else null
        val especial = pedido.corregirPalabra || pedido.guiarPantalla
        // 1.4.0: segunda guarda del dictado (la primera es CorreccionDictado.decidir en la Revisión): nada que parezca
        // una clave o un dato privado sale, ni a Internet ni a la IA del teléfono.
        if (pedido.corregirDictado && CorreccionDictado.pareceDatoPrivado(texto)) {
            principal(Runnable { if (!cancelado.get()) alTerminar(RespuestaNube(null, null)) })
            return CancelarNube { cancelado.set(true) }
        }
        val internet = ajustes.usarInternet && texto.isNotBlank() && texto.length <= maximo &&
            !(pedido.corregirDictado && !ajustes.corregirDictado) &&
            // v1.0.3: la ayuda al corrector necesita su interruptor y un pedido corto.
            !(pedido.corregirPalabra && (!ajustes.corregirPalabras || texto.length > ReglasCorrectorIA.MAXIMO_PEDIDO))
        // El teléfono entra en la lista aunque el texto no le quepa (se anota «muy largo» y se salta al siguiente).
        val conTelefono = telefono != null && !especial && texto.isNotBlank() && texto.length <= ReglasNube.MAXIMO &&
            !(pedido.corregirDictado && !ajustes.corregirDictado) && ajustes.activo(ProveedorNube.TELEFONO)
        // 1.4.0: el modelo propio, con las mismas reglas que la IA del teléfono (su interruptor, descargado, nada de
        // corrector de palabras ni guía, y la corrección del dictado solo con su interruptor). Si el texto no le cabe,
        // se anota «muy largo» y se salta al siguiente.
        val propio = if (modeloLocal != null && ajustes.activo(ProveedorNube.MODELO_LOCAL)) PromptLocal.de(pedido) else null
        val conLocal = modeloLocal != null && !especial && texto.isNotBlank() && texto.length <= ReglasNube.MAXIMO &&
            !(pedido.corregirDictado && !ajustes.corregirDictado) && ajustes.activo(ProveedorNube.MODELO_LOCAL) &&
            modeloLocal.instalado()
        if (!internet && !conTelefono && !conLocal) {
            principal(Runnable { if (!cancelado.get()) alTerminar(RespuestaNube(null, null)) })
            return CancelarNube { cancelado.set(true) }
        }
        val mensajes = Instrucciones.de(pedido)
        // Cancelar marca el pedido y corta la conexión en curso (o el pedido a AICore).
        val corte = Corte()
        trabajo.execute {
            val resultado = if (cancelado.get()) {
                ResultadoCadena.Fallaron(emptyList())
            } else {
                // «Usar Internet» se vuelve a mirar aquí: si se apagó mientras tanto, solo queda el teléfono.
                val todos = ajustes.listos(claves, planConectado(), telefono = conTelefono, local = conLocal)
                val lista = if (internet && ajustes.usarInternet) todos else todos.filter { !it.proveedor.porInternet }
                cadena.pedir(lista, mensajes, corte, local, propio, cancelado::get)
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
        if (proveedor == ProveedorNube.MODELO_LOCAL) {
            // La prueba completa del modelo propio es [IaModeloLocal.probar] (tiene su propio informe).
            principal(Runnable { alTerminar(if (modeloLocal?.instalado() == true) null else Motivo.LOCAL_FALTA) })
            return
        }
        if (proveedor == ProveedorNube.TELEFONO) {
            // La prueba completa de la IA del teléfono es [IaTelefono.probar] (tiene su propio informe).
            principal(Runnable { alTerminar(if (telefono == null) Motivo.TELEFONO_NO_DISPONIBLE else null) })
            return
        }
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
