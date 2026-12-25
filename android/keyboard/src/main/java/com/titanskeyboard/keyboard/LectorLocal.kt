package com.titanskeyboard.keyboard

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
    /** 1.6.0: qué pasa con la voz Titans (preparándose, sonando o si siguió la del teléfono). De fábrica nadie. */
    private val alVozTitans: (VozLectura) -> Unit = {},
    /** 1.6.0: con una voz Titans, retener un poco el inicio si se ve que habrá un corte después. El orbe y la guía, no. */
    private val evitarCorte: Boolean = false,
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
    private var texto = ""
    private var posicion = 0
    private var idioma = Idioma.ES
    private var leyendo = false
    private var preparado = false
    private var numero = 0
    /** v0.2.4: mientras se cierra desde fuera no se avisa a [alConcluir]. */
    private var cerrando = false
    /** 1.6.0: la lectura con una voz Titans; null si lee la del teléfono. */
    private var titans: LecturaTitans? = null
    /** 1.6.0: la voz Titans de esta lectura, o null si lee la del teléfono. */
    var vozTitans: VozTitans? = null
        private set
    /** 1.6.0 · Lo que tarda una lectura con una voz Titans: se guardan solo los números, para verlos en Ajustes. */
    private val tiempos = TiemposLectura(
        SystemClock::elapsedRealtime,
        alEmpezar = { ajustes.edit().putLong(VozTitans.CLAVE_TARDO, it).remove(VozTitans.CLAVE_PAUSA).apply() },
        alSeguir = { ajustes.edit().putLong(VozTitans.CLAVE_PAUSA, it).apply() },
    )
    val velocidades = listOf(.75f, 1f, 1.25f, 1.5f)
    val velocidad: Float get() = ajustes.getFloat("ritmo", 1f)

    fun abrir(texto: String, idioma: Idioma) {
        cerrar()
        this.texto = texto
        this.idioma = idioma
        if (abrirTitans(texto)) return
        partes = frasesLectura(texto)
        if (partes.isEmpty()) return alConcluir("")
        abrirTelefono()
    }

    /** 1.6.0: con una voz Titans escogida (y si puede con este texto), lee ella. Falso: le toca a la del teléfono. */
    private fun abrirTitans(texto: String): Boolean {
        val pedida = SystemClock.elapsedRealtime()
        val voces = ReglasVozTitans.de(contexto) ?: return false
        val voz = ReglasVozTitans.paraLeer(ReglasVozTitans.elegida(contexto), idioma, voces::puede) ?: return false
        val trozos = voces.partir(texto)
        if (trozos.isEmpty()) return false
        val sesion = generacion
        partes = trozos
        vozTitans = voz
        tiempos.pide(pedida)
        val principal = Handler(Looper.getMainLooper())
        titans = LecturaTitans(
            trozos, { parte, numero, alTerminar -> voces.pedir(voz, parte, numero, alTerminar) },
            AltavozTitans(voces::acelerar, sonido, tiempos::suena), permitido,
            object : LecturaTitans.Oyente {
                override fun suena(parte: Int) {
                    posicion = parte
                    alVozTitans(VozLectura.TITANS)
                    if (generacion == sesion && leyendo) estado(avance())
                }
                override fun acabo(parte: Int) = tiempos.acaba()
                override fun termino() {
                    posicion = 0
                    parar(FinLectura.terminada)
                }
                override fun fallo(parte: Int) = seguirConTelefono(parte)
                override fun noPermitido() {
                    cerrar()
                    alConcluir("")
                }
            },
            reloj = if (evitarCorte) SystemClock::elapsedRealtime else null,
            despues = { ms, hacer -> principal.postDelayed(hacer, ms) },
        )
        preparado = true
        estado(preparandoTitans())
        alVozTitans(VozLectura.TITANS_PREPARANDO)
        // Después de volver de [abrir], como la voz del teléfono.
        contexto.mainExecutor.execute {
            if (generacion != sesion || leyendo) return@execute
            if (permitido()) reproducir() else {
                cerrar()
                alConcluir("")
            }
        }
        return true
    }

    /** 1.6.0: la voz Titans no pudo con [parte]; la del teléfono sigue desde ahí y no se pierde la lectura. */
    private fun seguirConTelefono(parte: Int) {
        titans?.cerrar()
        titans = null
        vozTitans = null
        tiempos.olvida()
        numero++
        leyendo = false
        activos -= this
        preparado = false
        posicion = parte
        sonido?.calla()
        audio.abandonAudioFocusRequest(foco)
        alVozTitans(VozLectura.TITANS_FALLO)
        abrirTelefono()
    }

    private fun preparandoTitans() = Interfaz.t("Preparando la voz…", "Getting the voice ready…")

    private fun avance() =
        Interfaz.t("Lectura · ", "Reading · ") + (posicion + 1) + "/" + partes.size + " · " + velocidad + "×"

    private fun abrirTelefono() {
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

    /** Las del teléfono, solo como respaldo: no se escogen. */
    private fun voces(): List<Voice> {
        if (!preparado) return emptyList()
        val codigo = idioma.name.lowercase()
        return sintetizador?.voices.orEmpty().filter {
            it.locale.language == codigo && !it.isNetworkConnectionRequired &&
                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
        }.sortedBy { it.name }
    }

    /** 1.6.0 · Cambió la voz escogida: lo mismo desde el principio. */
    fun repetir() {
        if (texto.isNotEmpty()) abrir(texto, idioma)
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
        titans?.let { return reproducirTitans(it) }
        val motor = sintetizador ?: return
        val disponibles = voces()
        // La del sistema para ese idioma; si no sirve, la primera local.
        val voz = delSistema(motor, disponibles) ?: disponibles.firstOrNull()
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

    private fun reproducirTitans(lectura: LecturaTitans) {
        if (audio.mode != AudioManager.MODE_NORMAL || audio.requestAudioFocus(foco) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            parar(FinLectura.ocupado)
            return
        }
        leyendo = true
        activos += this
        if (!lectura.lista(posicion)) estado(preparandoTitans())
        tiempos.corta()
        val rapido = ajustes.getBoolean(VozTitans.CLAVE_RAPIDO, false)
        lectura.leer(posicion, vozTitans?.let { ReglasVozTitans.ritmo(it, velocidad, rapido) } ?: velocidad)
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
        estado(avance())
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
        tiempos.olvida() // si se paró antes de sonar, ese tiempo no dice nada
        leyendo = false
        activos -= this
        titans?.parar()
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
            if (sintetizador != null || titans != null) parar("")
        } finally {
            cerrando = false
        }
        titans?.cerrar()
        titans = null
        vozTitans = null
        sintetizador?.shutdown()
        sintetizador = null
        preparado = false
        posicion = 0
        partes = emptyList()
        texto = ""
    }

    companion object {
        /** 1.6.0: ¿ese último mensaje dice que terminó bien? */
        fun termino(ultimo: String) = FinLectura.de(ultimo) == FinLectura.TERMINADA

        /** 1.6.0: los que están leyendo con una voz Titans. Solo en el hilo principal. */
        private val activos = LinkedHashSet<LectorLocal>()

        /** 1.6.0: se va a abrir el micrófono: las voces Titans hacen pausa. */
        internal fun callarTitans() = activos.toList().forEach { it.pausar() }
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
