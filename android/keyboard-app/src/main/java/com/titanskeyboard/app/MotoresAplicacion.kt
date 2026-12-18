package com.titanskeyboard.app

import android.app.Application
import android.content.res.AssetManager
import com.titanskeyboard.keyboard.MotorLocal
import com.titanskeyboard.keyboard.MotoresLocales
import com.titanskeyboard.keyboard.MotorOcupadoException
import com.titanskeyboard.keyboard.ReconocedorPcm
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineCanaryModelConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import com.titanskeyboard.keyboard.AyudaNube
import com.titanskeyboard.keyboard.CancelarNube
import com.titanskeyboard.keyboard.PedidoNube
import com.titanskeyboard.keyboard.RespuestaNube
import com.titanskeyboard.keyboard.AudioVoz
import com.titanskeyboard.keyboard.VozMejorada
import com.titanskeyboard.app.nube.VozOpenRouter
import com.titanskeyboard.app.nube.AlmacenPlanCifrado
import com.titanskeyboard.app.nube.PlanChatGpt
import com.titanskeyboard.app.nube.PlanTeclado
import com.titanskeyboard.app.nube.AjustesNube
import com.titanskeyboard.app.nube.AlmacenClaves
import com.titanskeyboard.app.nube.CadenaNube
import com.titanskeyboard.app.nube.CajonPreferencias
import com.titanskeyboard.app.nube.CifradorKeystore
import com.titanskeyboard.app.nube.NubeTeclado
import com.titanskeyboard.app.nube.TransporteHttps
import java.util.concurrent.TimeUnit

class MotoresAplicacion : Application(), MotoresLocales, AyudaNube, VozMejorada {
    private val motorLibre = Semaphore(1)

    /** v0.2.10: los avisos hechos en código siguen el idioma del teléfono (español o inglés). */
    override fun onCreate() {
        super.onCreate()
        com.titanskeyboard.keyboard.Interfaz.actualizar(this)
    }

    override fun onConfigurationChanged(nueva: android.content.res.Configuration) {
        super.onConfigurationChanged(nueva)
        com.titanskeyboard.keyboard.Interfaz.actualizar(this)
    }

    /**
     * v0.2.5: IA y Traducir por Internet. v0.2.6: «Usar Internet» encendido si nunca se tocó (sin claves no
     * sale nada) y «Voz mejorada» apagada. Las claves van cifradas con Android Keystore.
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
            }
    }
    /**
     * v0.2.6 · Parte C: «ChatGPT (tu plan Plus o Pro)». Tokens propios del teclado, cifrados con Android
     * Keystore en un archivo privado aparte («titans_nube_plan»), excluido de copias como los demás.
     */
    internal val planChatGpt: PlanTeclado by lazy {
        PlanTeclado(this, ajustesNube, PlanChatGpt(TransporteHttps.plan, almacenPlan))
    }
    internal val nube: NubeTeclado by lazy {
        // Un hilo por pedido (se reciclan): un pedido nuevo no espera detrás de uno cancelado.
        NubeTeclado(
            ajustesNube, clavesNube, CadenaNube(TransporteHttps, planChatGpt), Executors.newCachedThreadPool(),
            { mainExecutor.execute(it) }, planChatGpt::conectado,
        )
    }

    /** v0.2.6: «Voz mejorada» para Escuchar lo copiado (apagada de fábrica; usa la clave de OpenRouter). */
    internal val vozNube: VozOpenRouter by lazy {
        VozOpenRouter(ajustesNube, clavesNube, TransporteHttps.audio, Executors.newCachedThreadPool()) { mainExecutor.execute(it) }
    }

    override fun vozMejoradaLista(): Boolean = vozNube.vozMejoradaLista()
    override fun pedirVoz(texto: String, alTerminar: (AudioVoz?) -> Unit): CancelarNube = vozNube.pedirVoz(texto, alTerminar)

    override fun encendida(): Boolean = nube.encendida()
    /** v0.2.10: «Corregir el dictado con IA» (encendido de fábrica; sin Internet ni claves no hace nada). */
    override fun corregirDictado(): Boolean = ajustesNube.corregirDictado
    /** v1.0.3: «Mejorar el corrector con IA» (encendido de fábrica; sin Internet ni claves no hace nada). */
    override fun corregirPalabras(): Boolean = ajustesNube.corregirPalabras
    override fun pedir(pedido: PedidoNube, alTerminar: (RespuestaNube) -> Unit): CancelarNube = nube.pedir(pedido, alTerminar)
    override fun avisoClaves(): String? = when {
        nube.clavesIlegibles() -> getString(R.string.tkn_claves_perdidas)
        // v0.2.6: ChatGPT pidió volver a conectar (sus tokens se borraron) y no hay otro proveedor listo.
        ajustesNube.usarInternet && ajustesNube.reconectarPlan && !nube.encendida() -> getString(R.string.tkn_chatgpt_reconectar_panel)
        else -> null
    }

    /** El cierre nativo puede quedar en cola al devolver el control al teclado. */
    internal fun esperarCierre() {
        check(motorLibre.tryAcquire(20, TimeUnit.SECONDS))
        motorLibre.release()
    }

    internal fun retirarNemotron() {
        check(motorLibre.tryAcquire())
        try { ModeloNemotron.eliminar(this) } finally { motorLibre.release() }
    }

    override fun abrir(motor: MotorLocal, idioma: String): ReconocedorPcm {
        if (!motorLibre.tryAcquire()) throw MotorOcupadoException()
        try {
            if (motor == MotorLocal.NEMOTRON) {
                return ModeloNemotron.abrir(this) { NemotronPcm(it, motorLibre::release) }
            }
            val detector = DetectorSilero(assets)
            try {
                val motorSegmentos = when (motor) {
                    MotorLocal.WHISPER -> WhisperSegmentos(assets, idioma)
                    MotorLocal.CANARY -> CanarySegmentos(assets, idioma)
                    MotorLocal.VOSK, MotorLocal.NEMOTRON -> error("Motor continuo")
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

internal interface MotorSegmentos : AutoCloseable {
    fun transcribir(muestras: FloatArray): String
    fun cancelar() {}
}

private class CanarySegmentos(assets: AssetManager, idioma: String) : MotorSegmentos {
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

    external fun abrir(assets: AssetManager): Long
    external fun transcribir(handle: Long, pcm: FloatArray, ingles: Boolean): ByteArray?
    external fun cancelar(handle: Long)
    external fun liberar(handle: Long)
}
