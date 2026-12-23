package com.titanskeyboard.app.nube

import com.titanskeyboard.keyboard.AccionTexto
import com.titanskeyboard.keyboard.Idioma
import com.titanskeyboard.keyboard.PedidoNube
import java.io.File
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 1.4.0 · «Modelo propio del teléfono»: un modelo que baja el propio teclado (Qwen2.5-1.5B-Instruct, ver
 * ModeloPropio.kt) y que corre MediaPipe dentro del teléfono. No depende de Google AICore, no usa Internet ni claves.
 *
 * Aquí va toda la lógica sin MediaPipe, para probarla sin teléfono: MediaPipe queda detrás de [CargadorModeloLocal]
 * (en la app, [CargadorMediaPipe]; en las pruebas, uno falso). Nada de lo que escribe la persona se guarda ni va a
 * registros: solo se anota el último motivo de fallo.
 */
interface SesionModeloLocal : AutoCloseable {
    /** Genera la respuesta (bloquea). [corte] debe detener la generación si se activa. Lanza si falla. */
    fun generar(prompt: String, corte: Corte): String
    override fun close()
}

/** Abre el modelo desde el archivo (bloquea varios segundos; puede lanzar, incluso OutOfMemoryError). */
fun interface CargadorModeloLocal {
    fun cargar(archivo: File): SesionModeloLocal
}

/**
 * 1.4.0 · Una marca en disco mientras el motor abre el modelo. Si el motor nativo tumba el proceso al
 * abrir (memoria, archivo raro), la marca sobrevive y, al volver a arrancar, el modelo queda en pausa con un aviso en
 * vez de volver a tumbar el teclado en el siguiente dictado.
 */
interface MarcaApertura {
    fun poner()
    fun quitar()
    fun existe(): Boolean
}

/** Una marca en memoria (pruebas y la app sin disco). */
class MarcaEnMemoria(@Volatile var puesta: Boolean = false) : MarcaApertura {
    override fun poner() { puesta = true }
    override fun quitar() { puesta = false }
    override fun existe() = puesta
}

/** La marca como archivo vacío (en la app, junto al modelo). Cualquier fallo de disco se ignora. */
class MarcaEnArchivo(private val archivo: File) : MarcaApertura {
    override fun poner() { try { archivo.parentFile?.mkdirs(); archivo.writeText("1") } catch (_: Exception) {} }
    override fun quitar() { try { archivo.delete() } catch (_: Exception) {} }
    override fun existe() = try { archivo.isFile } catch (_: Exception) { false }
}

/** Prompt y límites del modelo propio: los mismos de la IA del teléfono, con tope y plazos suyos. */
object PromptLocal {
    /** El modelo tiene 1.280 tokens entre entrada y salida: el texto no puede pasar de ~1.000 caracteres. */
    const val MAXIMO = 1_000
    /**
     * Corrección del dictado con el modelo ya abierto: 10 s, y luego el siguiente de la lista. Si
     * el modelo no está abierto, ese pedido no lo espera (lo atiende el siguiente) y el modelo se abre aparte.
     */
    const val PLAZO_DICTADO_MS = 10_000L
    /**
     * 1.4.0 · La Revisión espera 18 s en total. Entre los proveedores anteriores y el modelo propio no se gastan más
     * de 13 s: si la IA del teléfono agotó sus 6 s, al modelo propio le quedan 7, y a Internet 5. Subirlo le quitaría a
     * Internet justo el tiempo que se le dio al pasar de 15 a 18 s en la 1.4.0.
     */
    const val PRESUPUESTO_DICTADO_MS = 13_000L

    /** El pedido del dictado con el tiempo que le queda tras [gastadoMs]; IA y Traducir no cambian. */
    fun ajustarPlazo(pedido: PedidoTelefono, gastadoMs: Long): PedidoTelefono {
        val queda = (PRESUPUESTO_DICTADO_MS - gastadoMs).coerceAtLeast(1_000L)
        if (pedido.plazoMs != PLAZO_DICTADO_MS || queda >= pedido.plazoMs) return pedido
        return PedidoTelefono(pedido.prompt, pedido.original, pedido.tipo, pedido.maxTokens, queda)
    }
    /** IA y Traducir: hasta 25 s, como la IA del teléfono. */
    const val PLAZO_MS = 25_000L

    /** El pedido para el modelo propio, o null si no le toca (corrector, guía) o el texto no cabe. */
    fun de(pedido: PedidoNube): PedidoTelefono? {
        pedido.charla?.let { return PromptTelefono.charla(it, MAXIMO) }
        val base = PromptTelefono.de(pedido) ?: return null
        if (base.original.length > MAXIMO) return null
        return PedidoTelefono(
            base.prompt, base.original, base.tipo, base.maxTokens,
            if (pedido.corregirDictado) PLAZO_DICTADO_MS else PLAZO_MS,
        )
    }

    private val especiales = Regex("""<\|(im_start|im_end|endoftext)\|>""")

    /** Qwen2.5 no «piensa», pero por si acaso: fuera <think>, marcas de turno y lo que venga tras un fin de turno. */
    fun limpiar(respuesta: String?, original: String): String? {
        var texto = respuesta ?: return null
        val fin = Regex("""<\|(im_end|endoftext)\|>""").find(texto)
        if (fin != null) texto = texto.substring(0, fin.range.first)
        texto = texto.replace(especiales, "").replace(Regex("""^\s*assistant\s*\n"""), "")
        return PromptTelefono.limpiar(texto, original)
    }
}

class IaModeloLocal(
    /** El archivo del modelo si está descargado y comprobado; null si no. */
    private val archivo: () -> File?,
    private val cargador: CargadorModeloLocal,
    /** UN solo hilo para abrir, generar y soltar el modelo (nunca el del teclado ni el de la cadena). */
    private val hilo: ExecutorService,
    /** ¿Hay memoria libre para abrir el modelo ahora? (solo se mira antes de abrirlo). */
    private val memoriaLibre: () -> Boolean,
    private val principal: (Runnable) -> Unit,
    private val ahora: () -> Long = System::currentTimeMillis,
    /** Programa la revisión de inactividad (en la app, un temporizador; en las pruebas, se guarda y se llama a mano). */
    private val programar: (Long, Runnable) -> Unit = { _, _ -> },
    /** 1.4.0: la marca «abriendo» (en la app, un archivo junto al modelo). */
    private val marca: MarcaApertura = MarcaEnMemoria(),
    /** 1.4.0 · ¿Android anda justo de memoria ahora mismo? Se mira cada [VIGILAR_MS] mientras el modelo esté abierto. */
    private val memoriaCritica: () -> Boolean = { false },
    /** 1.4.0 · Programa esa revisión (en la app, el mismo temporizador). */
    private val vigilar: (Long, Runnable) -> Unit = { _, _ -> },
) {
    @Volatile private var sesion: SesionModeloLocal? = null
    private val ocupado = AtomicBoolean(false)
    private val abriendo = AtomicBoolean(false)
    private val vigilando = AtomicBoolean(false)
    @Volatile private var ultimoUso = 0L
    @Volatile private var bloqueoHasta = 0L

    /** Último motivo de fallo de un pedido real desde el teclado (null: el último salió bien o no hubo). */
    @Volatile var ultimoMotivoTeclado: Motivo? = null
        private set
    @Volatile var huboPedidoTeclado: Boolean = false
        private set

    /** Último fallo al abrir el modelo (memoria, archivo dañado…), para la tarjeta. */
    @Volatile var ultimoFalloCarga: Motivo? = null
        private set

    /** Cuánto tardó la última vez en abrir el modelo (ms), o null. */
    @Volatile var ultimaCargaMs: Long? = null
        private set

    init {
        // 1.4.0: la marca sigue puesta desde el arranque anterior → el motor tumbó el teclado al abrir.
        if (marca.existe()) {
            marca.quitar()
            ultimoFalloCarga = Motivo.LOCAL_CERRO
            bloqueoHasta = ahora() + PAUSA_FALLO_MS
        }
    }

    /** 1.4.0: al terminar una descarga o un borrado se olvida la pausa por un fallo viejo. */
    fun olvidarFallo() {
        bloqueoHasta = 0L
        ultimoFalloCarga = null
    }

    /**
     * 1.4.0: abre el modelo en segundo plano (una sola vez a la vez), sin que nadie espere. Si falta
     * memoria, no está descargado o está en pausa, no hace nada.
     */
    fun precargar() {
        val ruta = archivo() ?: return
        if (sesion != null) {
            // 1.4.0: ya está abierto; cuenta como uso, para que no se suelte en medio de este dictado.
            ultimoUso = ahora()
            programarLiberar()
            return
        }
        if (ahora() < bloqueoHasta || !memoriaLibre()) return
        if (!abriendo.compareAndSet(false, true)) return
        try {
            hilo.execute {
                try {
                    if (sesion == null) abrir(ruta)
                    ultimoUso = ahora()
                    programarLiberar()
                } catch (_: Throwable) {
                    // El motivo ya quedó en [ultimoFalloCarga] y la pausa puesta.
                } finally {
                    abriendo.set(false)
                }
            }
        } catch (_: RuntimeException) {
            abriendo.set(false)
        }
    }

    fun instalado(): Boolean = archivo() != null

    /** ¿Abierto en memoria ahora mismo? */
    fun cargado(): Boolean = sesion != null

    /** Listo para pedirle: descargado y sin una pausa por un fallo al abrir. */
    fun disponible(): Boolean = instalado() && ahora() >= bloqueoHasta

    /**
     * Un pedido (bloquea; se llama en el hilo de la cadena). Cualquier fallo, plazo vencido, respuesta vacía o de largo
     * absurdo devuelve [ResultadoTelefono.Mal] para que la cadena salte al siguiente proveedor.
     */
    fun responder(pedido: PedidoTelefono, corte: Corte, desdeTeclado: Boolean = true): ResultadoTelefono {
        // 1.4.0: desde el teclado, si el modelo no está abierto no se espera a abrirlo (eso se come el
        // tiempo de Internet): se abre aparte y este pedido lo atiende el siguiente de la lista. «Probar» sí espera.
        val resultado = intentar(pedido, corte, esperarApertura = !desdeTeclado)
        if (desdeTeclado) {
            huboPedidoTeclado = true
            ultimoMotivoTeclado = (resultado as? ResultadoTelefono.Mal)?.motivo?.takeIf { it != Motivo.CANCELADO }
        }
        return resultado
    }

    private fun intentar(pedido: PedidoTelefono, corte: Corte, esperarApertura: Boolean): ResultadoTelefono {
        if (corte.activo) return ResultadoTelefono.Mal(Motivo.CANCELADO)
        val ruta = archivo() ?: return ResultadoTelefono.Mal(Motivo.LOCAL_FALTA)
        if (ahora() < bloqueoHasta) return ResultadoTelefono.Mal(ultimoFalloCarga ?: Motivo.LOCAL_ABRIR)
        if (sesion == null && !memoriaLibre()) return ResultadoTelefono.Mal(Motivo.LOCAL_MEMORIA)
        if (sesion == null && !esperarApertura) {
            precargar()
            return ResultadoTelefono.Mal(Motivo.LOCAL_OCUPADO)
        }
        // Uno a la vez: si sigue ocupado (p. ej. una generación que pasó su plazo y aún se está deteniendo), no se espera.
        if (!ocupado.compareAndSet(false, true)) return ResultadoTelefono.Mal(Motivo.LOCAL_OCUPADO)
        val interno = Corte()
        val futuro: Future<String> = try {
            hilo.submit<String> {
                try {
                    val abierta = sesion ?: abrir(ruta)
                    if (interno.activo) throw FalloTelefono(Motivo.CANCELADO)
                    abierta.generar(pedido.prompt, interno)
                } finally {
                    ultimoUso = ahora()
                    ocupado.set(false)
                    programarLiberar()
                }
            }
        } catch (_: RuntimeException) {
            ocupado.set(false)
            return ResultadoTelefono.Mal(Motivo.LOCAL_FALLO)
        }
        corte.alCortar { interno.cortar() }
        val crudo = try {
            futuro.get(pedido.plazoMs, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            interno.cortar() // detiene la generación; el modelo sigue abierto para la próxima vez
            return ResultadoTelefono.Mal(if (corte.activo) Motivo.CANCELADO else Motivo.LOCAL_TIEMPO)
        } catch (e: ExecutionException) {
            val motivo = (e.cause as? FalloTelefono)?.motivo ?: Motivo.LOCAL_FALLO
            return ResultadoTelefono.Mal(if (corte.activo) Motivo.CANCELADO else motivo)
        } catch (_: InterruptedException) {
            interno.cortar()
            Thread.currentThread().interrupt()
            return ResultadoTelefono.Mal(Motivo.CANCELADO)
        } catch (_: Exception) {
            return ResultadoTelefono.Mal(if (corte.activo) Motivo.CANCELADO else Motivo.LOCAL_FALLO)
        } finally {
            corte.alCortar(null)
        }
        if (corte.activo) return ResultadoTelefono.Mal(Motivo.CANCELADO)
        // 1.4.0: primero se reparan las letras rotas («usÃ³» → «usó»); si queda algo roto, no se inserta: el siguiente.
        val reparado = TextoRoto.revisar(crudo, pedido.original) ?: return ResultadoTelefono.Mal(Motivo.LOCAL_TEXTO_ROTO)
        val limpio = PromptLocal.limpiar(reparado, pedido.original) ?: return ResultadoTelefono.Mal(Motivo.VACIA)
        if (!PromptTelefono.largoRazonable(limpio, pedido.original, pedido.tipo)) return ResultadoTelefono.Mal(Motivo.TELEFONO_RARA)
        return ResultadoTelefono.Bien(limpio)
    }

    /** Se llama solo en [hilo]. Si no abre (memoria, archivo dañado), se pausa un rato y la cadena sigue con el siguiente. */
    private fun abrir(ruta: File): SesionModeloLocal {
        val inicio = ahora()
        marca.poner() // si el proceso muere aquí, al volver a arrancar se ve y se pausa
        val abierta = try {
            cargador.cargar(ruta)
        } catch (_: OutOfMemoryError) {
            marca.quitar()
            fallaAlAbrir(Motivo.LOCAL_MEMORIA)
        } catch (_: Throwable) {
            marca.quitar()
            fallaAlAbrir(Motivo.LOCAL_ABRIR)
        }
        marca.quitar()
        sesion = abierta
        ultimaCargaMs = ahora() - inicio
        ultimoFalloCarga = null
        empezarVigilancia()
        return abierta
    }

    private fun fallaAlAbrir(motivo: Motivo): Nothing {
        ultimoFalloCarga = motivo
        bloqueoHasta = ahora() + PAUSA_FALLO_MS
        throw FalloTelefono(motivo)
    }

    private fun programarLiberar() = programar(LIBERAR_MS, Runnable { liberarSiInactivo() })

    /** Suelta el modelo de la memoria si nadie lo usó en [LIBERAR_MS]. */
    fun liberarSiInactivo() {
        if (sesion == null || ocupado.get() || ahora() - ultimoUso < LIBERAR_MS) return
        hilo.execute {
            if (!ocupado.get() && ahora() - ultimoUso >= LIBERAR_MS) cerrar()
        }
    }

    /**
     * 1.4.0 · Desde Android 14 el sistema casi no avisa (onTrimMemory) a una app en uso; con el modelo abierto hasta 10
     * minutos se pregunta de vez en cuando si falta memoria y, si falta, se suelta. Una sola cadena de revisiones.
     */
    private fun empezarVigilancia() {
        if (vigilando.compareAndSet(false, true)) vigilar(VIGILAR_MS, Runnable { revisarMemoria() })
    }

    private fun revisarMemoria() {
        if (sesion == null) {
            vigilando.set(false)
            if (sesion != null) empezarVigilancia() // se volvió a abrir justo ahora
            return
        }
        // Si está generando no se suelta: se mira otra vez en la próxima vuelta. Lo segundo es por si el
        // aviso de los 10 minutos se perdió o se atrasó con el teléfono dormido.
        if (memoriaCritica()) liberar() else liberarSiInactivo()
        vigilar(VIGILAR_MS, Runnable { revisarMemoria() })
    }

    /** Suelta el modelo ya (Android pide memoria). Lo hace en [hilo], detrás de lo que esté generando. */
    fun liberar() {
        try { hilo.execute { if (!ocupado.get()) cerrar() } } catch (_: RuntimeException) {}
    }

    /**
     * Antes de borrar el archivo: suelta el modelo y espera. false si está generando (no se borra nada).
     * Bloquea: se llama fuera del hilo principal.
     */
    fun retirar(): Boolean {
        if (ocupado.get()) return false
        return try {
            hilo.submit<Boolean> { if (ocupado.get()) false else { cerrar(); true } }.get(20, TimeUnit.SECONDS)
        } catch (_: Exception) {
            false
        }
    }

    private fun cerrar() {
        val vieja = sesion ?: return
        sesion = null
        try { vieja.close() } catch (_: Throwable) {}
    }

    /** Lo que muestra «Probar». Nunca lleva texto de la persona: solo las frases fijas de prueba. */
    data class Informe(
        val instalado: Boolean,
        val corrigioEspanol: Boolean?,
        val corrigioIngles: Boolean?,
        val tradujo: Boolean?,
        val milisegundos: Long,
        /** Cuánto tardó en abrir el modelo en esta prueba (null si ya estaba abierto). */
        val cargaMs: Long?,
        val motivo: Motivo?,
        val motivoTeclado: Motivo?,
        val huboPedidoTeclado: Boolean,
    )

    /** «Probar»: corregir en español y en inglés, y traducir, por el mismo camino. Quita la pausa por un fallo viejo. */
    fun probar(alTerminar: (Informe) -> Unit): () -> Unit {
        val corte = Corte()
        Thread({
            val inicio = ahora()
            bloqueoHasta = 0L
            val estabaCargado = sesion != null
            val cargaAntes = ultimaCargaMs
            var motivo: Motivo? = null
            fun una(pedido: PedidoNube, bien: (String) -> Boolean): Boolean? {
                if (motivo != null || corte.activo) return null
                val armado = PromptLocal.de(pedido) ?: return null
                // En la prueba se le da el plazo largo también a la primera (abrir el modelo puede tardar).
                val largo = PedidoTelefono(armado.prompt, armado.original, armado.tipo, armado.maxTokens, PromptLocal.PLAZO_MS)
                return when (val r = responder(largo, corte, desdeTeclado = false)) {
                    is ResultadoTelefono.Bien -> bien(r.texto)
                    is ResultadoTelefono.Mal -> { motivo = r.motivo; null }
                }
            }
            val informe = if (!instalado()) {
                Informe(false, null, null, null, ahora() - inicio, null, Motivo.LOCAL_FALTA, ultimoMotivoTeclado, huboPedidoTeclado)
            } else {
                val es = una(PedidoNube(IaTelefono.PRUEBA_ES, Idioma.ES, traducir = false, accion = AccionTexto.CORREGIR)) {
                    val t = it.lowercase()
                    "vemos" in t && "cómo" in t
                }
                val en = una(PedidoNube(IaTelefono.PRUEBA_EN, Idioma.EN, traducir = false, accion = AccionTexto.CORREGIR)) {
                    val t = it.lowercase()
                    "know" in t && ("don't" in t || "don’t" in t || "do not" in t)
                }
                val tr = una(PedidoNube(IaTelefono.PRUEBA_TRADUCIR, Idioma.ES, traducir = true)) {
                    val t = it.lowercase()
                    "tomorrow" in t && "bank" in t
                }
                val carga = if (!estabaCargado && ultimaCargaMs != cargaAntes) ultimaCargaMs else null
                Informe(true, es, en, tr, ahora() - inicio, carga, motivo, ultimoMotivoTeclado, huboPedidoTeclado)
            }
            if (!corte.activo) principal(Runnable { if (!corte.activo) alTerminar(informe) })
        }, "titans-modelo-propio-prueba").apply { isDaemon = true }.start()
        return { corte.cortar() }
    }

    companion object {
        /** Se suelta de la memoria tras 10 minutos sin uso. */
        const val LIBERAR_MS = 10 * 60 * 1000L
        /** 1.4.0 · Cada cuánto se mira si falta memoria, solo con el modelo abierto. */
        const val VIGILAR_MS = 20_000L
        /** Si no abrió (memoria, archivo dañado), no se vuelve a intentar en 10 minutos (salvo con «Probar»). */
        const val PAUSA_FALLO_MS = 10 * 60 * 1000L
    }
}
