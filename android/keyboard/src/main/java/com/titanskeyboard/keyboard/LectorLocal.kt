package com.titanskeyboard.keyboard

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice

/**
 * Solo admite voces instaladas sin requisito de red. El texto dura lo que dura el panel.
 * Público desde la v0.2.3 para «Escuchar con Titans» (EscucharActivity, en la app del teclado).
 */
class LectorLocal(
    private val contexto: Context,
    private val permitido: () -> Boolean,
    /**
     * v0.2.4: avisa cuando la lectura acaba sola (terminó, falló, se pausó por el audio o dejó de estar
     * permitida), con el último mensaje. No se llama al cerrar desde fuera. De fábrica no hace nada, así
     * que el panel de revisión y «Escuchar con Titans» siguen igual.
     */
    private val alConcluir: (String) -> Unit = {},
    /**
     * v0.2.4: si es verdadero, un aviso corto de otra app (que solo pide bajar el volumen, p. ej. una
     * notificación) no corta la lectura. Una llamada, la música u otra voz sí la detienen. De fábrica
     * es falso: el panel de revisión y «Escuchar con Titans» siguen igual.
     */
    private val seguirConAvisoCorto: Boolean = false,
    /** 1.5.0: quien quiera saber cómo suena la voz (el orbe). De fábrica nadie. */
    private val sonido: OyenteSonido? = null,
    private val estado: (String) -> Unit,
) {
    private val ajustes = contexto.getSharedPreferences("titans_keyboard", Context.MODE_PRIVATE)
    private val audio = contexto.getSystemService(AudioManager::class.java)
    private val atributos = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val foco = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(atributos)
        .setOnAudioFocusChangeListener { cambio ->
            if (seguirConAvisoCorto && cambio == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) return@setOnAudioFocusChangeListener
            if (cambio < 0) contexto.mainExecutor.execute { if (leyendo) pausar() }
        }.build()
    private var sintetizador: TextToSpeech? = null
    private var generacion = 0L
    private var partes = emptyList<String>()
    private var posicion = 0
    private var idioma = Idioma.ES
    private var leyendo = false
    private var preparado = false
    private var numero = 0
    /** v0.2.4: mientras se cierra desde fuera no se avisa a [alConcluir]. */
    private var cerrando = false
    val velocidades = listOf(.75f, 1f, 1.25f, 1.5f)
    val velocidad: Float get() = ajustes.getFloat("ritmo", 1f)

    fun abrir(texto: String, idioma: Idioma) {
        cerrar()
        this.idioma = idioma
        partes = frasesLectura(texto)
        if (partes.isEmpty()) return
        val sesion = generacion
        estado(Interfaz.t("Buscando voz local…", "Looking for an on-device voice…"))
        sintetizador = TextToSpeech(contexto.applicationContext) { codigo ->
            contexto.mainExecutor.execute {
                if (generacion != sesion) return@execute
                if (!permitido()) {
                    alConcluir("")
                    return@execute
                }
                val motor = sintetizador ?: return@execute
                if (codigo != TextToSpeech.SUCCESS) {
                    val aviso = Interfaz.t("El lector de Android no está disponible", "Android’s text-to-speech isn’t available")
                    estado(aviso)
                    alConcluir(aviso)
                    return@execute
                }
                preparado = true
                motor.setAudioAttributes(atributos)
                motor.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) { sonido?.suena() }
                    override fun onBeginSynthesis(id: String?, frecuencia: Int, codificacion: Int, canales: Int) {
                        sonido?.empieza(frecuencia, codificacion, canales)
                    }
                    override fun onAudioAvailable(id: String?, audio: ByteArray?) {
                        if (audio != null) sonido?.audio(audio)
                    }
                    override fun onDone(id: String?) = concluir(id, false)
                    @Deprecated("Compatibilidad con motores antiguos")
                    override fun onError(id: String?) = concluir(id, true)
                    override fun onError(id: String?, errorCode: Int) = concluir(id, true)
                })
                reproducir()
            }
        }
    }

    fun voces(): List<Voice> {
        if (!preparado) return emptyList()
        val codigo = idioma.name.lowercase()
        return sintetizador?.voices.orEmpty().filter {
            it.locale.language == codigo && !it.isNetworkConnectionRequired &&
                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
        }.sortedBy { it.name }
    }

    fun elegir(voz: Voice) {
        ajustes.edit().putString("voz_" + idioma.name, voz.name).apply()
        reproducir()
    }

    fun cambiarRitmo() {
        val valor = velocidades[(velocidades.indexOf(velocidad) + 1) % velocidades.size]
        ajustes.edit().putFloat("ritmo", valor).apply()
        if (leyendo) reproducir() else estado(Interfaz.t("Velocidad · ", "Speed · ") + valor + "×")
    }

    fun alternar() = if (leyendo) pausar() else reproducir()

    fun saltar(paso: Int) {
        if (partes.isEmpty()) return
        posicion = (posicion + paso).coerceIn(0, partes.lastIndex)
        reproducir()
    }

    private fun reproducir() {
        if (!preparado || !permitido() || partes.isEmpty()) return
        val motor = sintetizador ?: return
        val disponibles = voces()
        val guardada = ajustes.getString(VozInstalada.clave(idioma), null)
        // 1.4.0: sin voz elegida (o si ya no está), la del sistema para ese idioma; si no sirve, la primera local.
        val voz = disponibles.find { it.name == guardada } ?: delSistema(motor, disponibles) ?: disponibles.firstOrNull()
        if (voz == null || motor.setVoice(voz) != TextToSpeech.SUCCESS || motor.voice?.name != voz.name) {
            // 1.4.0: dicho claro y en el idioma del teléfono; el teclado ofrece «Instalar voz».
            parar(VozInstalada.sinVoz(idioma))
            return
        }
        if (audio.mode != AudioManager.MODE_NORMAL || audio.requestAudioFocus(foco) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            parar(FinLectura.ocupado)
            return
        }
        motor.setSpeechRate(velocidad)
        leyendo = true
        leerFrase()
    }

    /** 1.4.0 · La voz que Android usa de fábrica para el idioma, si es una de las locales instaladas. */
    private fun delSistema(motor: TextToSpeech, disponibles: List<Voice>): Voice? = try {
        val locale = java.util.Locale(idioma.name.lowercase())
        if (motor.setLanguage(locale) >= TextToSpeech.LANG_AVAILABLE) {
            val nombre = motor.voice?.name
            disponibles.find { it.name == nombre }
        } else null
    } catch (_: RuntimeException) {
        null
    }

    private fun leerFrase() {
        if (!permitido()) {
            cerrar()
            alConcluir("")
            return
        }
        val id = (++numero).toString()
        estado(Interfaz.t("Lectura · ", "Reading · ") + (posicion + 1) + "/" + partes.size + " · " + velocidad + "×")
        if (sintetizador?.speak(partes[posicion], TextToSpeech.QUEUE_FLUSH, null, id) != TextToSpeech.SUCCESS) {
            parar(Interfaz.t("La voz local no pudo leer esta frase", "The on-device voice couldn’t read this sentence"))
        }
    }

    private fun concluir(id: String?, fallo: Boolean) {
        contexto.mainExecutor.execute {
            if (!leyendo || id != numero.toString()) return@execute
            if (fallo) parar(Interfaz.t("Lectura interrumpida", "Reading interrupted"))
            else if (posicion == partes.lastIndex) {
                posicion = 0
                parar(FinLectura.terminada)
            } else {
                posicion++
                leerFrase()
            }
        }
    }

    private fun parar(aviso: String) {
        numero++
        leyendo = false
        sintetizador?.stop()
        sonido?.calla()
        audio.abandonAudioFocusRequest(foco)
        estado(aviso)
        if (!cerrando) alConcluir(aviso)
    }

    private fun pausar() = parar(FinLectura.pausa)

    fun cerrar() {
        generacion++
        cerrando = true
        try {
            if (sintetizador != null) parar("")
        } finally {
            cerrando = false
        }
        sintetizador?.shutdown()
        sintetizador = null
        preparado = false
        posicion = 0
        partes = emptyList()
    }
}

/** 1.5.0 · El audio de la voz mientras se prepara y cuándo empieza a sonar. Se llama desde hilos del lector; no se guarda. */
interface OyenteSonido {
    fun empieza(frecuencia: Int, codificacion: Int, canales: Int)
    fun audio(datos: ByteArray)
    fun suena()
    fun calla()
}

internal fun frasesLectura(texto: String): List<String> =
    texto.split(Regex("""(?<=[.!?])\s+|\n+""")).flatMap { frase ->
        buildList {
            var resto = frase.trim()
            while (resto.isNotEmpty()) {
                var corte = minOf(800, resto.length)
                if (corte < resto.length) {
                    val espacio = resto.lastIndexOf(' ', corte)
                    if (espacio > 0) corte = espacio
                    else if (resto[corte].isLowSurrogate()) corte--
                }
                add(resto.substring(0, corte))
                resto = resto.substring(corte).trimStart()
            }
        }
    }
