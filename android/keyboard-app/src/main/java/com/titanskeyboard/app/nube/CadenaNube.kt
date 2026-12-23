package com.titanskeyboard.app.nube

import com.titanskeyboard.keyboard.hablar.PromptHablar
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

/** Un proveedor que no sirvió y por qué. 1.5.0: y con cuál de sus claves. */
data class Fallo(val proveedor: ProveedorNube, val motivo: Motivo, val uso: UsoClave = UsoClave.TEXTO) {
    /** ¿Probar [config] sería repetir este mismo fallo? Con la otra clave del proveedor, solo si no era culpa de la clave. */
    fun seRepiteCon(config: ConfigProveedor): Boolean =
        proveedor == config.proveedor && (uso == config.uso || motivo !in Motivo.DE_LA_CLAVE)
}

sealed interface ResultadoCadena {
    data class Respondio(val proveedor: ProveedorNube, val texto: String) : ResultadoCadena {
        /** 1.5.0 · Los que fallaron antes de este (para avisar, p. ej., que se acabó el crédito de Claude). */
        var saltados: List<Fallo> = emptyList()
            internal set
        /** 1.5.0 · Con cuál de sus claves contestó. */
        var uso = UsoClave.TEXTO
            internal set
        /** 1.5.0 · Solo con [CadenaNube.buscar]: si buscó de verdad, y las páginas que citó. */
        var busco = false
            internal set
        var fuentes: List<com.titanskeyboard.keyboard.hablar.FuenteWeb> = emptyList()
            internal set
    }
    data class Fallaron(val fallos: List<Fallo>) : ResultadoCadena {
        val motivos: List<Pair<ProveedorNube, Motivo>> get() = fallos.map { it.proveedor to it.motivo }
    }
}

/**
 * v0.2.5 · Cadena con salto automático: prueba cada proveedor una sola vez, en el orden que eligió la
 * persona, y salta al siguiente ante falta de red, 401/403, 429, 5xx, 8 s sin respuesta o una respuesta
 * que no sirve. Nunca reintenta en bucle: como máximo un intento por proveedor y por toque (o uno con cada una de sus dos
 * claves, si la primera falló por la clave misma).
 */
class CadenaNube(
    private val transporte: Transporte,
    /** v0.2.6 · Parte C: el plan de ChatGPT (null: no se usa nunca). */
    private val plan: PlanParaCadena? = null,
    /** 1.4.0 · La IA del teléfono (null: no se usa nunca). */
    private val telefono: IaTelefono? = null,
    /** 1.4.0 · El modelo propio del teléfono (null: no se usa nunca). */
    private val modeloLocal: IaModeloLocal? = null,
    private val ahora: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    /** [local]: el pedido ya armado para la IA del teléfono (null: no le toca; si está en la lista, se salta). */
    fun pedir(
        proveedores: List<ConfigProveedor>,
        mensajes: Mensajes,
        corte: Corte = Corte(),
        local: PedidoTelefono? = null,
        /** 1.4.0: el pedido ya armado para el modelo propio (null: no le toca; si está en la lista, se salta). */
        propio: PedidoTelefono? = null,
        cancelado: () -> Boolean = { corte.activo },
    ): ResultadoCadena {
        val fallos = ArrayList<Fallo>()
        val inicio = ahora()
        for (config in proveedores) {
            if (cancelado() || corte.activo) {
                fallos += Fallo(config.proveedor, Motivo.CANCELADO, config.uso)
                break
            }
            if (fallos.any { it.seRepiteCon(config) }) continue // 1.5.0: el mismo proveedor con su otra clave
            val intento = when (config.proveedor) {
                ProveedorNube.TELEFONO -> intentarTelefono(local, corte)
                ProveedorNube.MODELO_LOCAL -> intentarPropio(propio?.let { PromptLocal.ajustarPlazo(it, ahora() - inicio) }, corte)
                else -> intentar(config, mensajes, corte)
            }
            when (val revisado = sinLetrasRotas(config.proveedor, intento, mensajes, local, propio)) {
                is Intento.Bien -> return ResultadoCadena.Respondio(config.proveedor, revisado.texto).also {
                    it.saltados = fallos
                    it.uso = config.uso
                }
                is Intento.Mal -> fallos += Fallo(config.proveedor, revisado.motivo, config.uso)
            }
        }
        return ResultadoCadena.Fallaron(fallos)
    }

    /**
     * 1.4.0 · Defensa para todos los proveedores: repara letras rotas («usÃ³» → «usó») y, si algo sigue roto, ese
     * proveedor cuenta como fallido y se pasa al siguiente (nunca se inserta texto roto). El modelo propio ya lo hace por
     * dentro ([IaModeloLocal]); aquí es una segunda vuelta que no cambia un texto bueno. La referencia es el texto de la
     * persona: si ella misma pegó letras rotas, no se cuenta contra la IA.
     */
    private fun sinLetrasRotas(
        proveedor: ProveedorNube,
        intento: Intento,
        mensajes: Mensajes,
        local: PedidoTelefono?,
        propio: PedidoTelefono?,
    ): Intento {
        if (intento !is Intento.Bien) return intento
        val referencia = when (proveedor) {
            ProveedorNube.TELEFONO -> local?.original
            ProveedorNube.MODELO_LOCAL -> propio?.original
            else -> null
        } ?: mensajes.usuario
        val reparado = TextoRoto.revisar(intento.texto, referencia)
            ?: return Intento.Mal(if (proveedor == ProveedorNube.MODELO_LOCAL) Motivo.LOCAL_TEXTO_ROTO else Motivo.TEXTO_ROTO)
        return if (reparado == intento.texto) intento else Intento.Bien(reparado)
    }

    /**
     * 1.5.0 · La charla con búsqueda en Internet, probando [lista] en su orden (una vez cada uno). Si uno contesta sin haber
     * buscado se guarda y se sigue; solo si ninguno busca se devuelve esa respuesta ([ResultadoCadena.Respondio.busco] falso y
     * quien llama lo dice). Cada uno tiene su plazo y hay otro para todos juntos. En `saltados`, por qué no buscó cada uno.
     */
    internal fun buscar(lista: List<ConfigProveedor>, pedido: PedidoBusqueda, corte: Corte): ResultadoCadena {
        val fallos = ArrayList<Fallo>()
        val fin = ahora() + PLAZO_BUSQUEDAS_MS
        var respaldo: ResultadoCadena.Respondio? = null
        for (config in lista) {
            if (corte.activo) {
                fallos += Fallo(config.proveedor, Motivo.CANCELADO, config.uso)
                break
            }
            if (fin - ahora() < MINIMO_BUSQUEDA_MS) {
                fallos += Fallo(config.proveedor, Motivo.TIEMPO, config.uso)
                break
            }
            val limite = minOf(fin, ahora() + pedido.mensajes.plazoMs)
            val hallado = try {
                val h = buscarCon(config, pedido, limite, corte)
                when (val r = sinLetrasRotas(config.proveedor, Intento.Bien(h.texto), pedido.mensajes, null, null)) {
                    is Intento.Mal -> throw NoPudo(r.motivo)
                    is Intento.Bien -> Hallado(r.texto, h.busco, h.fallo, h.fuentes)
                }
            } catch (no: NoPudo) {
                fallos += Fallo(config.proveedor, no.motivo, config.uso)
                continue
            }
            val respondio = ResultadoCadena.Respondio(config.proveedor, hallado.texto).also { it.uso = config.uso }
            if (hallado.busco) return respondio.also {
                it.busco = true
                it.fuentes = hallado.fuentes
                it.saltados = fallos
            }
            fallos += Fallo(config.proveedor, if (hallado.fallo) Motivo.BUSQUEDA_FALLO else Motivo.SIN_BUSCAR, config.uso)
            if (respaldo == null) respaldo = respondio
        }
        if (corte.activo) return ResultadoCadena.Fallaron(fallos)
        return respaldo?.also { it.saltados = fallos } ?: ResultadoCadena.Fallaron(fallos)
    }

    private class NoPudo(val motivo: Motivo) : Exception(motivo.name)

    /** Una búsqueda con un proveedor. Lanza [NoPudo] si falla. [limite]: la hora (de [ahora]) en que se acaba. */
    private fun buscarCon(config: ConfigProveedor, pedido: PedidoBusqueda, limite: Long, corte: Corte): Hallado = when (config.proveedor) {
        ProveedorNube.CLAUDE -> buscarClaude(config, pedido.mensajes, limite, corte)
        ProveedorNube.CHATGPT -> buscarPlan(config, pedido.mensajes, limite, corte)
        ProveedorNube.OPENAI -> {
            val r = traer(FormatoOpenAi.peticion(config, pedido.mensajes, buscar = true), limite, corte)
            if (r.codigo !in 200..299) throw NoPudo(FormatoOpenAi.motivo(r.codigo, r.cuerpo))
            FormatoOpenAi.hallado(r.cuerpo) ?: throw NoPudo(Motivo.VACIA)
        }
        ProveedorNube.OPENROUTER -> {
            val r = traer(checkNotNull(BusquedaOpenRouter.peticion(config, pedido.mensajes)), limite, corte)
            if (r.codigo !in 200..299) throw NoPudo(Motivo.de(config.proveedor, r))
            BusquedaOpenRouter.hallado(r.cuerpo) ?: throw NoPudo(Motivo.VACIA)
        }
        ProveedorNube.OLLAMA -> buscarOllama(config, pedido, limite, corte)
        else -> throw NoPudo(Motivo.SIN_BUSCAR)
    }

    private fun traer(peticion: PeticionHttp, limite: Long, corte: Corte): RespuestaHttp =
        conRed(limite, corte) { queda -> transporte.enviar(peticion, queda, corte) }

    private fun conRed(limite: Long, corte: Corte, pedir: (Int) -> RespuestaHttp): RespuestaHttp {
        if (corte.activo) throw NoPudo(Motivo.CANCELADO)
        val queda = (limite - ahora()).toInt()
        if (queda < 1_000) throw NoPudo(Motivo.TIEMPO)
        return try {
            pedir(queda)
        } catch (_: InterruptedIOException) { // también SocketTimeoutException
            throw NoPudo(if (corte.activo) Motivo.CANCELADO else Motivo.TIEMPO)
        } catch (_: IOException) {
            throw NoPudo(Motivo.RED)
        } catch (_: RuntimeException) {
            throw NoPudo(Motivo.RED)
        }
    }

    /** 1.5.0 · Claude: si la API pausa el turno se continúa, como mucho [PAUSAS] veces y siempre dentro del mismo plazo. */
    private fun buscarClaude(config: ConfigProveedor, mensajes: Mensajes, limite: Long, corte: Corte): Hallado {
        val partes = ArrayList<FormatoClaude.Parte>()
        while (partes.size <= PAUSAS) {
            val r = traer(FormatoClaude.peticionBusqueda(config, mensajes, partes.map { it.crudo }), limite, corte)
            if (r.codigo !in 200..299) throw NoPudo(FormatoClaude.motivo(r.codigo, r.cuerpo))
            val parte = FormatoClaude.leerParte(r.cuerpo) ?: throw NoPudo(Motivo.VACIA)
            partes += parte
            if (!parte.enPausa) return FormatoClaude.hallado(partes) ?: throw NoPudo(Motivo.VACIA)
        }
        throw NoPudo(Motivo.TIEMPO)
    }

    /**
     * El plan de ChatGPT. Un 400 o un 403 aquí es la política de la cuenta o del modelo, no la conexión: se pasa al siguiente
     * sin pedir que vuelva a conectar (solo el 401 lo pide).
     */
    private fun buscarPlan(config: ConfigProveedor, mensajes: Mensajes, limite: Long, corte: Corte): Hallado {
        val plan = plan?.takeIf { it.conectado() } ?: throw NoPudo(Motivo.SIN_CONECTAR)
        val r = conRed(limite, corte) { queda ->
            try { plan.buscar(config.modelo, mensajes, queda, corte) } catch (e: PlanError) { throw NoPudo(motivoPlan(e, plan)) }
        }
        when {
            r.codigo in 200..299 -> Unit
            FlujoPlan.esLimite(r.codigo, r.cuerpo) -> throw NoPudo(Motivo.LIMITE.also { plan.alLimite() })
            r.codigo == 401 -> throw NoPudo(Motivo.RECONECTAR.also { plan.pideReconectar() })
            r.codigo in 400..499 && r.codigo != 429 -> throw NoPudo(Motivo.BUSQUEDA_PLAN)
            else -> throw NoPudo(Motivo.deCodigo(r.codigo))
        }
        return FormatoOpenAi.halladoEnStream(r.cuerpo)?.also { plan.contesto() } ?: throw NoPudo(Motivo.VACIA)
    }

    /**
     * Ollama Cloud busca pero no contesta: (1) si la pregunta sola no basta, su modelo escribe qué buscar; (2) se busca;
     * (3) su modelo contesta con las páginas delante, marcadas como datos.
     */
    private fun buscarOllama(config: ConfigProveedor, pedido: PedidoBusqueda, limite: Long, corte: Corte): Hallado {
        fun chat(mensajes: Mensajes): String {
            val r = traer(checkNotNull(FormatoChat.peticion(config, mensajes, tope = TOPE_OLLAMA)), limite, corte)
            if (r.codigo !in 200..299) throw NoPudo(Motivo.de(config.proveedor, r))
            return FormatoChat.leer(r.cuerpo) ?: throw NoPudo(Motivo.VACIA)
        }
        val consulta = pedido.consulta ?: PromptHablar.leerConsulta(chat(pedido.paraConsulta)) ?: throw NoPudo(Motivo.BUSQUEDA_FALLO)
        val r = traer(BusquedaOllama.peticion(config.clave, consulta), limite, corte)
        // El modelo puede seguir sirviendo aunque la búsqueda esté en su límite: solo una clave mala lo descarta.
        if (r.codigo !in 200..299) throw NoPudo(
            when {
                r.codigo == 401 -> Motivo.CLAVE
                r.codigo == 402 && config.uso == UsoClave.BUSCAR -> Motivo.SIN_CREDITO // 1.5.0: para que su fila lo diga
                else -> Motivo.BUSQUEDA_FALLO
            },
        )
        val paginas = BusquedaOllama.paginas(r.cuerpo) ?: throw NoPudo(Motivo.BUSQUEDA_FALLO)
        return BusquedaOllama.hallado(chat(pedido.conPaginas(paginas)), paginas) ?: throw NoPudo(Motivo.VACIA)
    }

    private fun motivoPlan(error: PlanError, plan: PlanParaCadena): Motivo = when (error.tipo) {
        PlanError.Tipo.RECONECTAR, PlanError.Tipo.NO_VERIFICADO -> Motivo.RECONECTAR.also { plan.pideReconectar() }
        PlanError.Tipo.LIMITE -> Motivo.LIMITE
        PlanError.Tipo.OCUPADO -> Motivo.SERVIDOR
        PlanError.Tipo.RED -> Motivo.RED
        PlanError.Tipo.CANCELADO -> Motivo.CANCELADO
    }

    private companion object {
        const val PAUSAS = 2
        /** También cuenta lo que piensa el modelo. */
        const val TOPE_OLLAMA = 4_096
        /** Para todos los que se prueben juntos: nadie espera más que esto por una búsqueda. */
        const val PLAZO_BUSQUEDAS_MS = 75_000L
        /** Con menos que esto no vale la pena empezar otra (y se cobraría igual). */
        const val MINIMO_BUSQUEDA_MS = 10_000L
    }

    /** Un solo proveedor (botón «Probar»). */
    fun probar(config: ConfigProveedor, mensajes: Mensajes): Motivo? =
        // 1.4.0: «Probar» revisa las letras rotas igual que el teclado.
        when (val intento = sinLetrasRotas(config.proveedor, intentar(config, mensajes, Corte()), mensajes, null, null)) {
            is Intento.Bien -> null
            is Intento.Mal -> intento.motivo
        }

    private sealed interface Intento {
        data class Bien(val texto: String) : Intento
        data class Mal(val motivo: Motivo) : Intento
    }

    /** 1.4.0 · La IA del teléfono: nunca toca la red. Cualquier fallo o respuesta vacía → el siguiente. */
    private fun intentarTelefono(local: PedidoTelefono?, corte: Corte): Intento {
        val ia = telefono ?: return Intento.Mal(Motivo.TELEFONO_NO_DISPONIBLE)
        val pedido = local ?: return Intento.Mal(Motivo.TELEFONO_LARGO)
        return when (val r = ia.responder(pedido, corte)) {
            is ResultadoTelefono.Bien -> Intento.Bien(r.texto)
            is ResultadoTelefono.Mal -> Intento.Mal(r.motivo)
        }
    }

    /** 1.4.0 · El modelo propio: nunca toca la red. Cualquier fallo, plazo vencido o respuesta rara → el siguiente. */
    private fun intentarPropio(pedido: PedidoTelefono?, corte: Corte): Intento {
        val ia = modeloLocal ?: return Intento.Mal(Motivo.LOCAL_FALTA)
        val armado = pedido ?: return Intento.Mal(Motivo.LOCAL_LARGO)
        return when (val r = ia.responder(armado, corte)) {
            is ResultadoTelefono.Bien -> Intento.Bien(r.texto)
            is ResultadoTelefono.Mal -> Intento.Mal(r.motivo)
        }
    }

    private fun intentar(config: ConfigProveedor, mensajes: Mensajes, corte: Corte): Intento {
        if (config.proveedor == ProveedorNube.TELEFONO) return Intento.Mal(Motivo.TELEFONO_FALLO)
        if (config.proveedor == ProveedorNube.MODELO_LOCAL) return Intento.Mal(Motivo.LOCAL_FALLO)
        if (config.proveedor == ProveedorNube.CHATGPT) return intentarPlan(config, mensajes, corte)
        if (config.clave.isBlank()) return Intento.Mal(Motivo.SIN_CLAVE)
        val peticion = FormatoChat.peticion(config, mensajes) ?: return Intento.Mal(Motivo.SIN_CUENTA)
        val respuesta = try {
            transporte.enviar(peticion, if (config.proveedor == ProveedorNube.CLAUDE || config.proveedor == ProveedorNube.OPENAI) mensajes.plazoClaudeMs else mensajes.plazoMs, corte)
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
        if (config.proveedor == ProveedorNube.CLAUDE) {
            if (respuesta.codigo !in 200..299) return Intento.Mal(FormatoClaude.motivo(respuesta.codigo, respuesta.cuerpo))
            return FormatoClaude.leer(respuesta.cuerpo)?.let { Intento.Bien(it) } ?: Intento.Mal(Motivo.VACIA)
        }
        if (config.proveedor == ProveedorNube.OPENAI) {
            if (respuesta.codigo !in 200..299) return Intento.Mal(FormatoOpenAi.motivo(respuesta.codigo, respuesta.cuerpo))
            return FormatoOpenAi.leer(respuesta.cuerpo)?.let { Intento.Bien(it) } ?: Intento.Mal(Motivo.VACIA)
        }
        if (respuesta.codigo !in 200..299) return Intento.Mal(Motivo.de(config.proveedor, respuesta))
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
            return Intento.Mal(motivoPlan(error, plan))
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
    /** 1.5.0 · Lo mismo con la búsqueda web. [plazoMs] es para todo. */
    fun buscar(modelo: String, mensajes: Mensajes, plazoMs: Int, corte: Corte): RespuestaHttp = throw IOException("Sin búsqueda")
    /** Cuenta una respuesta (ventana de 5 h). */
    fun contesto() {}
    /** Llegó al límite del plan. */
    fun alLimite() {}
    /** ChatGPT pidió volver a conectar. */
    fun pideReconectar() {}
}
