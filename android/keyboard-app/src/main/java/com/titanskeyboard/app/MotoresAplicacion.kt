package com.titanskeyboard.app

import android.app.Application
import android.content.res.AssetManager
import com.titanskeyboard.keyboard.DeteccionIdiomaVoz
import com.titanskeyboard.keyboard.MotorLocal
import com.titanskeyboard.keyboard.MotoresLocales
import com.titanskeyboard.keyboard.MotorOcupadoException
import com.titanskeyboard.keyboard.ParakeetNoDisponibleException
import com.titanskeyboard.keyboard.ReconocedorPcm
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineCanaryModelConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import com.titanskeyboard.keyboard.AyudaNube
import com.titanskeyboard.keyboard.CancelarNube
import com.titanskeyboard.keyboard.PedidoNube
import com.titanskeyboard.keyboard.RespuestaNube
import com.titanskeyboard.keyboard.ConVocesTitans
import com.titanskeyboard.keyboard.VocesTitans
import com.titanskeyboard.app.voz.ClienteVozTitans
import com.titanskeyboard.app.nube.AlmacenPlanCifrado
import com.titanskeyboard.app.nube.PlanChatGpt
import com.titanskeyboard.app.nube.PlanTeclado
import com.titanskeyboard.app.nube.AjustesNube
import com.titanskeyboard.app.nube.AlmacenClaves
import com.titanskeyboard.app.nube.CadenaNube
import com.titanskeyboard.app.nube.CajonPreferencias
import com.titanskeyboard.app.nube.CifradorKeystore
import com.titanskeyboard.app.nube.NubeTeclado
import com.titanskeyboard.app.nube.IaTelefono
import com.titanskeyboard.app.nube.MotorGeminiNano
import com.titanskeyboard.app.nube.CargadorMediaPipe
import com.titanskeyboard.app.nube.IaModeloLocal
import com.titanskeyboard.app.nube.TransporteHttps
import java.util.concurrent.TimeUnit

/** 1.4.0 · Memoria total mínima para el modelo propio (un teléfono de 8 GB reporta ~7,3 GB). */
private const val MEMORIA_TOTAL_PROPIO = 7L * 1024 * 1024 * 1024
/** 1.4.0 · Memoria libre mínima justo antes de abrirlo (~1,6 GB del modelo más su caché). */
private const val MEMORIA_LIBRE_PROPIO = 2L * 1024 * 1024 * 1024

class MotoresAplicacion : Application(), MotoresLocales, AyudaNube, ConVocesTitans {
    private val motorLibre = Semaphore(1)

    /** 1.6.0: el proceso «:voz» también crea esta clase, pero ahí solo vive el motor de voz: nada más se prepara. */
    private val soloVoz by lazy { getProcessName().endsWith(":voz") }

    /** 1.6.0 · Voces Titans sin Internet (Atlas, Prometeo, Aria y Destinny). */
    internal val clienteVoz: ClienteVozTitans? by lazy { if (soloVoz) null else ClienteVozTitans(this) }
    override val vocesTitans: VocesTitans? get() = clienteVoz

    /** v0.2.10: los avisos hechos en código siguen el idioma del teléfono (español o inglés). */
    override fun onCreate() {
        super.onCreate()
        if (soloVoz) return
        com.titanskeyboard.keyboard.Interfaz.actualizar(this)
        // 1.6.0: aparte, porque borrar los modelos viejos toca el disco. Si algo falla, se repite al volver a arrancar.
        Thread({ try { LimpiezaVieja.hacer(this) } catch (_: RuntimeException) { } }, "titans-limpieza").apply { isDaemon = true }.start()
    }

    override fun onConfigurationChanged(nueva: android.content.res.Configuration) {
        super.onConfigurationChanged(nueva)
        com.titanskeyboard.keyboard.Interfaz.actualizar(this)
    }

    /**
     * v0.2.5: IA y Traducir por Internet. v0.2.6: «Usar Internet» encendido si nunca se tocó (sin claves no
     * sale nada). Las claves van cifradas con Android Keystore.
     */
    internal val clavesNube by lazy {
        AlmacenClaves(CifradorKeystore(), CajonPreferencias(getSharedPreferences("titans_nube_claves", MODE_PRIVATE)))
    }
    /** El almacén cifrado de los tokens de ChatGPT (v0.2.6). */
    private val almacenPlan by lazy {
        AlmacenPlanCifrado(CifradorKeystore("titans_teclado_plan"), CajonPreferencias(getSharedPreferences("titans_nube_plan", MODE_PRIVATE)))
    }

    /** v0.2.6: con claves o tokens de antes y sin «Usar Internet» guardado, queda apagado (migración de una vez). */
    internal val ajustesNube by lazy {
        AjustesNube(CajonPreferencias(getSharedPreferences("titans_nube", MODE_PRIVATE)))
            .also {
                val hay = clavesNube.hayAlguna() || almacenPlan.hayGuardado()
                it.migrar(hay)
                it.migrar0210(hay) // v0.2.10: la corrección del dictado no empieza sola para quien ya usaba Internet
                it.migrarPalabras(hay) // v1.0.3: la ayuda al corrector tampoco
                it.migrarTelefono(hay) // 1.4.0: con claves de antes, la IA del teléfono va al final
            }
    }
    /**
     * v0.2.6 · Parte C: «ChatGPT (tu plan Plus o Pro)». Tokens propios del teclado, cifrados con Android
     * Keystore en un archivo privado aparte («titans_nube_plan»), excluido de copias como los demás.
     */
    internal val planChatGpt: PlanTeclado by lazy {
        PlanTeclado(this, ajustesNube, PlanChatGpt(TransporteHttps.plan, almacenPlan))
    }
    /**
     * 1.4.0 · «IA del teléfono» (Gemini Nano por ML Kit GenAI / AICore): sin red ni claves. Apagada
     * de fábrica: solo si la persona la encendió se pregunta su estado al crearla (en otro hilo), para que el teclado
     * sepa enseguida si está lista.
     */
    internal val iaTelefono: IaTelefono by lazy {
        IaTelefono(MotorGeminiNano(), Executors.newCachedThreadPool(), { mainExecutor.execute(it) }).also {
            if (ajustesNube.activo(com.titanskeyboard.app.nube.ProveedorNube.TELEFONO)) it.refrescar()
        }
    }
    internal val nube: NubeTeclado by lazy {
        // Un hilo por pedido (se reciclan): un pedido nuevo no espera detrás de uno cancelado.
        NubeTeclado(
            ajustesNube, clavesNube, CadenaNube(TransporteHttps, planChatGpt, iaTelefono, iaModeloLocal), Executors.newCachedThreadPool(),
            { mainExecutor.execute(it) }, planChatGpt::conectado, iaTelefono, iaModeloLocal,
        )
    }

    /**
     * 1.4.0 · «Modelo propio del teléfono» (Qwen2.5-1.5B-Instruct con MediaPipe): un solo hilo para abrir, generar y
     * soltar el modelo; se abre al empezar un dictado que va a corregir o al primer pedido, y se
     * suelta tras 10 minutos sin uso o si falta memoria.
     */
    private val temporizadorLocal by lazy {
        Executors.newSingleThreadScheduledExecutor { tarea -> Thread(tarea, "titans-modelo-propio-reloj").apply { isDaemon = true } }
    }
    internal val iaModeloLocal: IaModeloLocal by lazy {
        IaModeloLocal(
            { ModeloPropio.archivo(noBackupFilesDir) },
            CargadorMediaPipe(this),
            Executors.newSingleThreadExecutor { tarea -> Thread(tarea, "titans-modelo-propio").apply { isDaemon = true } },
            ::memoriaModeloPropio,
            { mainExecutor.execute(it) },
            programar = { ms, tarea -> temporizadorLocal.schedule(tarea, ms, TimeUnit.MILLISECONDS) },
            // 1.4.0: si el motor tumba el teclado al abrir, al volver a arrancar se pausa con aviso.
            marca = com.titanskeyboard.app.nube.MarcaEnArchivo(ModeloPropio.marcaAbriendo(noBackupFilesDir)),
            // 1.4.0: un reloj que no cambia al ajustar la hora y que sí cuenta el tiempo dormido.
            ahora = android.os.SystemClock::elapsedRealtime,
            memoriaCritica = ::faltaMemoria,
            vigilar = { ms, tarea -> temporizadorLocal.schedule(tarea, ms, TimeUnit.MILLISECONDS) },
        )
    }

    /** 1.4.0 · Descarga del modelo propio (como Parakeet: vive en la app, la pantalla la arranca y la pausa). */
    internal val modeloPropio: GestorModeloPropio by lazy {
        GestorModeloPropio(
            noBackupFilesDir, ConectorHttps { ModeloPropio.direccionPermitida(it) },
            Executors.newSingleThreadExecutor { tarea -> Thread(tarea, "titans-modelo-propio-descarga").apply { isDaemon = true } },
            { mainExecutor.execute(it) }, { noBackupFilesDir.usableSpace },
            // 1.4.0: al instalarse o borrarse, se olvida la pausa por un fallo viejo al abrir.
            alCambiarModelo = { iaModeloLocal.olvidarFallo() },
        )
    }

    /** 1.4.0 · ¿El teléfono tiene memoria total suficiente para el modelo propio? (8 GB o más, y no de «poca memoria»). */
    internal fun modeloPropioCabe(): Boolean = try {
        val gestor = getSystemService(android.app.ActivityManager::class.java)
        val info = android.app.ActivityManager.MemoryInfo()
        gestor.getMemoryInfo(info)
        !gestor.isLowRamDevice && info.totalMem >= MEMORIA_TOTAL_PROPIO
    } catch (_: Throwable) {
        false
    }

    /** 1.4.0 · Memoria libre justo ahora, antes de abrir ~1,6 GB. */
    private fun memoriaModeloPropio(): Boolean = try {
        val gestor = getSystemService(android.app.ActivityManager::class.java)
        val info = android.app.ActivityManager.MemoryInfo()
        gestor.getMemoryInfo(info)
        modeloPropioCabe() && !info.lowMemory && info.availMem >= MEMORIA_LIBRE_PROPIO
    } catch (_: Throwable) {
        false
    }

    /** 1.4.0 · Android dice que anda justo de memoria (empieza a cerrar apps). Si no se puede saber, no. */
    private fun faltaMemoria(): Boolean = try {
        val info = android.app.ActivityManager.MemoryInfo()
        getSystemService(android.app.ActivityManager::class.java).getMemoryInfo(info)
        info.lowMemory
    } catch (_: Throwable) {
        false
    }

    /** 1.4.0 · Borra el modelo propio si no está generando (lo suelta de la memoria antes). */
    internal fun retirarModeloPropio(): Boolean =
        iaModeloLocal.retirar() && ModeloPropio.borrarTodo(noBackupFilesDir)

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (soloVoz) return // 1.6.0: ahí responde ServicioVozTitans
        // 1.4.0: si Android pide memoria (la app pasa al fondo o el sistema anda justo), se suelta el modelo propio.
        // No con TRIM_MEMORY_UI_HIDDEN: se dispara al esconder el teclado y obligaría a abrir el modelo cada vez.
        val falta = level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_MODERATE
        if (falta) iaModeloLocal.liberar()
        if (falta) clienteVoz?.soltarSiLibre() // 1.6.0
    }

    override fun encendida(): Boolean = nube.encendida()
    /** 1.5.0: «Hablar con la IA» también con solo una «Clave solo para buscar». */
    override fun charlaLista(): Boolean = nube.charlaLista()
    override fun avisoCharla(): String? = nube.avisoCharla()
    /** 1.5.0: el modelo propio se va abriendo al empezar a hablar, si es el primero listo. */
    override fun prepararCharla() = nube.prepararCharla()
    /** 1.4.0: solo los proveedores de Internet, con «Usar Internet» encendido. */
    override fun internetListo(): Boolean = nube.internetListo()
    /** v0.2.10: «Corregir el dictado con IA» (encendido de fábrica; sin Internet ni claves no hace nada). */
    // 1.4.0: con Internet listo o con la IA del teléfono lista (aunque «Usar Internet» esté apagado). El corrector de
    // palabras sigue solo por Internet.
    override fun corregirDictado(): Boolean =
        ajustesNube.corregirDictado && (nube.internetListo() || nube.telefonoListo() || nube.localListo()) // 1.4.0: o el modelo propio
    override fun prepararCorreccionDictado() = nube.prepararCorreccionDictado()
    /** v1.0.3: «Mejorar el corrector con IA» (encendido de fábrica; sin Internet ni claves no hace nada). */
    override fun corregirPalabras(): Boolean = ajustesNube.corregirPalabras && nube.internetListo()
    override fun pedir(pedido: PedidoNube, alTerminar: (RespuestaNube) -> Unit): CancelarNube = nube.pedir(pedido, alTerminar)
    override fun busqueda(): com.titanskeyboard.keyboard.hablar.EstadoBusqueda = nube.busqueda()
    override fun avisoClaves(): String? = when {
        nube.clavesIlegibles() -> getString(R.string.tkn_claves_perdidas)
        // v0.2.6: ChatGPT pidió volver a conectar (sus tokens se borraron) y no hay otro proveedor listo.
        ajustesNube.usarInternet && ajustesNube.reconectarPlan && !nube.internetListo() -> getString(R.string.tkn_chatgpt_reconectar_panel)
        else -> null
    }

    /**
     * 1.4.0 · Parakeet (descarga opcional). La descarga y el borrado viven aquí (no en la pantalla) para que girar o
     * plegar no corte nada. Al instalarse o borrarse cambia [MotorLocal.CLAVE_PARAKEET_MODELO] (el teclado lo vuelve
     * a intentar). Recién instalado se enciende «Usar Parakeet al dictar»; borrado se apaga (vuelve Canary).
     */
    internal val parakeet: GestorParakeet by lazy {
        GestorParakeet(
            noBackupFilesDir, ConectorHttps(), Executors.newSingleThreadExecutor { tarea ->
                Thread(tarea, "titans-parakeet").apply { isDaemon = true }
            },
            { mainExecutor.execute(it) }, { noBackupFilesDir.usableSpace },
            alCambiarModelo = { instalado ->
                getSharedPreferences("titans_keyboard", MODE_PRIVATE).edit()
                    .putBoolean(MotorLocal.CLAVE_PARAKEET, instalado)
                    .putLong(MotorLocal.CLAVE_PARAKEET_MODELO, System.currentTimeMillis())
                    .apply()
            },
        )
    }

    /** 1.4.0 · ¿El teléfono tiene memoria total para Parakeet? (nunca en un teléfono de «poca memoria»). */
    internal fun parakeetCabe(): Boolean = MotorLocal.memoria(this).let { MotorLocal.parakeetCabe(it.first, it.second) }

    override fun parakeetActivo(): Boolean =
        getSharedPreferences("titans_keyboard", MODE_PRIVATE).getBoolean(MotorLocal.CLAVE_PARAKEET, false) &&
            parakeetCabe() && ModeloParakeet.instalado(this)

    /** 1.4.0 · Memoria libre justo ahora (antes de cargar ~900 MB). */
    private fun memoriaParakeetAhora(): Boolean = try {
        val gestor = getSystemService(android.app.ActivityManager::class.java)
        val info = android.app.ActivityManager.MemoryInfo()
        gestor.getMemoryInfo(info)
        MotorLocal.parakeetCargaAhora(info.totalMem, gestor.isLowRamDevice, info.availMem, info.lowMemory)
    } catch (_: Throwable) {
        false
    }

    /** 1.4.0 · Borra Parakeet si ningún dictado lo está usando (si uno lo usa, false y no se borra nada). */
    internal fun retirarParakeet(): Boolean {
        if (!motorLibre.tryAcquire()) return false
        try { return ModeloParakeet.borrarTodo(noBackupFilesDir) } finally { motorLibre.release() }
    }

    override fun abrir(motor: MotorLocal, idioma: String): ReconocedorPcm = abrirCon(motor, idioma, null)

    /** 1.4.0: el detector de idioma por voz necesita la biblioteca de Whisper nueva (con `idioma`). */
    override fun detectaIdioma(): Boolean = try { WhisperNativo.tieneIdioma } catch (_: Throwable) { false }

    /**
     * 1.4.0 · Canary con «Detectar idioma al dictar». Whisper (el que ya viene en la APK) empieza a cargarse aparte
     * en cuanto se abre; con el primer tramo de voz dice si es español o inglés, se libera y Canary sigue con esa
     * pista. Si algo falla o duda, se queda el idioma del teclado ([respaldo]).
     */
    override fun abrirDetectando(
        motor: MotorLocal, respaldo: String, alDecidir: (com.titanskeyboard.keyboard.Idioma) -> Unit,
    ): ReconocedorPcm {
        if (motor != MotorLocal.CANARY || !detectaIdioma()) return abrir(motor, respaldo)
        return abrirCon(motor, respaldo) { canary ->
            CanaryDetectando(canary, canary::fijarIdioma, { DetectorWhisper(assets) }, DeteccionIdiomaVoz.deCodigo(respaldo), alDecidir)
        }
    }

    /** 1.6.0 (revisión): existe solo mientras Canary se está cargando; ver [abrirMarcado]. */
    private val marcaCanary by lazy { com.titanskeyboard.app.nube.MarcaEnArchivo(java.io.File(noBackupFilesDir, "canary-abriendo")) }

    private fun abrirCon(
        motor: MotorLocal, idioma: String, envolver: ((CanarySegmentos) -> MotorSegmentos)?,
    ): ReconocedorPcm {
        if (!motorLibre.tryAcquire()) throw MotorOcupadoException()
        try {
            if (motor == MotorLocal.PARAKEET) {
                // 1.4.0: se comprueba antes de cargar; si no, el teclado sigue con el motor de siempre.
                if (!memoriaParakeetAhora()) throw ParakeetNoDisponibleException(porMemoria = true)
                val carpeta = ModeloParakeet.lista(this) ?: throw ParakeetNoDisponibleException(porMemoria = false)
                val detector = DetectorSilero(assets)
                try {
                    return ReconocedorSegmentado(detector, ParakeetSegmentos(carpeta), motorLibre::release)
                } catch (error: Throwable) {
                    detector.close()
                    throw error
                }
            }
            val detector = DetectorSilero(assets)
            try {
                val motorSegmentos = when (motor) {
                    MotorLocal.WHISPER -> WhisperSegmentos(assets, idioma)
                    MotorLocal.CANARY -> abrirMarcado(marcaCanary) { CanarySegmentos(assets, idioma) }.let { canary ->
                        if (envolver == null) canary else try { envolver(canary) } catch (error: Throwable) {
                            canary.close()
                            throw error
                        }
                    }
                    MotorLocal.PARAKEET -> error("Parakeet se abre arriba")
                }
                return ReconocedorSegmentado(detector, motorSegmentos, motorLibre::release)
            } catch (error: Throwable) {
                detector.close()
                throw error
            }
        } catch (error: Throwable) {
            motorLibre.release()
            throw error
        }
    }
}

/**
 * 1.6.0 (revisión) · Si a la biblioteca nativa le falta memoria, puede cerrar el teclado entero en vez de avisar con un error.
 * Ya no hay otro motor que escoger, así que sin esto pasaría en cada dictado. La marca queda en el disco: la próxima vez
 * cuenta como «Canary no abrió» (entra Whisper) y se borra, para volver a probar después del descanso de siempre.
 */
internal fun <T> abrirMarcado(marca: com.titanskeyboard.app.nube.MarcaApertura, abrir: () -> T): T {
    if (marca.existe()) {
        marca.quitar()
        throw IllegalStateException("Canary cerró la app al cargar")
    }
    marca.poner()
    return try { abrir() } finally { marca.quitar() }
}

internal interface MotorSegmentos : AutoCloseable {
    fun transcribir(muestras: FloatArray): String
    fun cancelar() {}
}

internal class CanarySegmentos(assets: AssetManager, idioma: String) : MotorSegmentos {
    private var idiomaActual = idioma
    private val reconocedor = OfflineRecognizer(
        assetManager = assets,
        config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = 16000, featureDim = 80, dither = 0f),
            modelConfig = OfflineModelConfig(
                canary = OfflineCanaryModelConfig(
                    encoder = "asr/canary/encoder.int8.onnx",
                    decoder = "asr/canary/decoder.int8.onnx",
                    srcLang = idioma,
                    tgtLang = idioma,
                    usePnc = true,
                ),
                tokens = "asr/canary/tokens.txt",
                numThreads = 4,
                provider = "cpu",
                debug = false,
            ),
        ),
    )

    override fun transcribir(muestras: FloatArray): String {
        val stream = reconocedor.createStream()
        try {
            stream.acceptWaveform(muestras, 16000)
            reconocedor.decode(stream)
            return reconocedor.getResult(stream).text
        } finally {
            stream.release()
        }
    }

    /** 1.4.0: cambia la pista de idioma (es o en) sin volver a cargar el modelo. Solo en el hilo del motor. */
    fun fijarIdioma(idioma: String) {
        if (idioma == idiomaActual || idioma !in setOf("es", "en")) return
        val config = reconocedor.config
        val canary = config.modelConfig.canary.copy(srcLang = idioma, tgtLang = idioma)
        reconocedor.setConfig(config.copy(modelConfig = config.modelConfig.copy(canary = canary)))
        idiomaActual = idioma
    }

    override fun close() = reconocedor.release()
}

/**
 * 1.4.0 · Parakeet TDT 0.6B v3 INT8 desde los archivos descargados (no desde la APK). Detecta solo el idioma
 * (español, inglés y otros 23 europeos): no recibe pista de idioma. Mismo flujo que Canary: un texto por tramo de
 * voz. Se libera al cerrar el dictado ([close]), como Canary, para no dejar ~900 MB ocupados.
 */
internal class ParakeetSegmentos(carpeta: java.io.File) : MotorSegmentos {
    private val reconocedor = OfflineRecognizer(
        assetManager = null,
        config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = 16000, featureDim = 80, dither = 0f),
            modelConfig = OfflineModelConfig(
                transducer = OfflineTransducerModelConfig(
                    encoder = java.io.File(carpeta, "encoder.int8.onnx").absolutePath,
                    decoder = java.io.File(carpeta, "decoder.int8.onnx").absolutePath,
                    joiner = java.io.File(carpeta, "joiner.int8.onnx").absolutePath,
                ),
                tokens = java.io.File(carpeta, "tokens.txt").absolutePath,
                modelType = "nemo_transducer",
                numThreads = 4,
                provider = "cpu",
                debug = false,
            ),
        ),
    )

    override fun transcribir(muestras: FloatArray): String {
        val stream = reconocedor.createStream()
        try {
            stream.acceptWaveform(muestras, 16000)
            reconocedor.decode(stream)
            return reconocedor.getResult(stream).text
        } finally {
            stream.release()
        }
    }

    override fun close() = reconocedor.release()
}

private class WhisperSegmentos(assets: AssetManager, idioma: String) : MotorSegmentos {
    private val ingles = idioma == "en"
    private val handle = WhisperNativo.abrir(assets).also { check(it != 0L) }

    override fun transcribir(muestras: FloatArray): String {
        val utf8 = checkNotNull(WhisperNativo.transcribir(handle, muestras, ingles))
        return try { utf8.decodeToString() } finally { utf8.fill(0) }
    }

    override fun cancelar() = WhisperNativo.cancelar(handle)
    override fun close() = WhisperNativo.liberar(handle)
}

internal object WhisperNativo {
    init { System.loadLibrary("titans_whisper") }

    /**
     * 1.4.0: la biblioteca nueva trae `idioma`; la de antes no (llamarla daría UnsatisfiedLinkError). Se pregunta
     * una sola vez y sin cargar el modelo.
     */
    val tieneIdioma: Boolean by lazy { try { versionIdioma() >= 1 } catch (_: Throwable) { false } }

    external fun versionIdioma(): Int

    /** `[español, inglés]` según Whisper (entre todos sus idiomas), o null si no pudo. */
    external fun idioma(handle: Long, pcm: FloatArray): FloatArray?

    external fun abrir(assets: AssetManager): Long
    external fun transcribir(handle: Long, pcm: FloatArray, ingles: Boolean): ByteArray?
    external fun cancelar(handle: Long)
    external fun liberar(handle: Long)
}
