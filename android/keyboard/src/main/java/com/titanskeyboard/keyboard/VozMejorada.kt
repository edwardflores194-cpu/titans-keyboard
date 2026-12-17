package com.titanskeyboard.keyboard

/**
 * v0.2.6 · «Voz mejorada» para «Escuchar lo copiado» (opcional, apagada de fábrica).
 *
 * El teclado no sabe nada de la red (sigue sin permiso de Internet): solo pregunta a la app que lo
 * aloja (su Application) si tiene una [VozMejorada] lista. La app Titans Keyboard la implementa con
 * OpenRouter; cualquier otra no, y entonces se lee con la voz del teléfono como siempre.
 *
 * Lo único que se pasa es el texto de ESA lectura de lo copiado, en el momento en que la persona toca
 * «Escuchar» sin selección. Nunca lo seleccionado ni el panel de Revisión, nunca un clip marcado como
 * privado (eso lo decide antes [LecturaCopiada]), nunca nada de fondo.
 */
interface VozMejorada {
    /** Verdadero solo si «Usar Internet» y «Voz mejorada» están encendidos y hay clave de OpenRouter. */
    fun vozMejoradaLista(): Boolean

    /**
     * Pide el audio del [texto]. [alTerminar] se llama una sola vez en el hilo principal, con el audio o
     * con null si falló cualquier cosa (sin red, clave, límite, servidor, plazo, audio vacío o inválido).
     * Devuelve con qué cancelar (corta también la conexión en curso).
     */
    fun pedirVoz(texto: String, alTerminar: (AudioVoz?) -> Unit): CancelarNube
}

/**
 * Audio PCM de 16 bits little-endian, solo en memoria (nunca a archivo ni caché). [frecuencia] en Hz;
 * [canales] 1 o 2.
 */
class AudioVoz(val pcm: ByteArray, val frecuencia: Int, val canales: Int) {
    // Nunca muestra el audio (por si alguien imprime el objeto).
    override fun toString() = "AudioVoz(${pcm.size} bytes, $frecuencia Hz, $canales canal(es))"
}

/** Qué voz suena (o va a sonar) en la lectura de lo copiado; el texto grande lo dice. */
enum class VozLectura {
    /** Se está pidiendo la voz mejorada. */
    PREPARANDO,
    MEJORADA,
    TELEFONO,
    /** Voz del teléfono porque el texto pasa de [ReglasVozMejorada.MAXIMO] (no se envió nada). */
    TELEFONO_LARGO,
    /** Voz del teléfono porque la voz mejorada falló (sin red, error, plazo, audio malo). */
    TELEFONO_FALLO,
    /** v0.2.6: voz del teléfono porque lo copiado parece una clave o contraseña (no se envió nada). */
    TELEFONO_CLAVE,
}

/** Las reglas de cuándo sale lo copiado, en un solo lugar y comprobables sin teléfono. */
object ReglasVozMejorada {
    /** Hasta 1.500 caracteres; más largo se lee con la voz del teléfono sin enviar nada. */
    const val MAXIMO = 1_500

    enum class Ruta {
        /** No se lee nada (sin texto, clip privado o demasiado largo para leer). */
        NADA,
        TELEFONO,
        TELEFONO_LARGO,
        /** v0.2.6: parece una clave o contraseña: voz del teléfono, sin enviar nada. */
        TELEFONO_CLAVE,
        MEJORADA,
    }

    /** Prefijos conocidos de claves y fichas (OpenAI, Groq, Google, GitHub, Slack, AWS, Hugging Face, JWT…). */
    private val prefijoClave = Regex(
        """(?<![A-Za-z0-9])(sk-|sk_|rk_|pk_|gsk_|AIza|ghp_|gho_|ghu_|ghs_|github_pat_|xox[abposr]-|AKIA|ASIA|hf_|glpat-|eyJ[A-Za-z0-9_-]{8,}\.)[A-Za-z0-9_\-]{4,}""",
    )
    /** Un «código» largo sin espacios, con letras y cifras (32 o más caracteres de los que usan las claves). */
    private val codigoLargo = Regex("""[A-Za-z0-9_\-+/=.:]{32,}""")

    /**
     * v0.2.6: ¿lo copiado parece una clave, una ficha o una contraseña? Entonces no se envía a la voz de la
     * nube (se lee con la del teléfono). Prefiere equivocarse a favor de no enviar.
     */
    fun pareceClave(texto: String): Boolean {
        if (prefijoClave.containsMatchIn(texto)) return true
        return codigoLargo.findAll(texto).any { m ->
            val v = m.value
            !v.startsWith("http") && v.any { it.isDigit() } && v.any { it.isLetter() }
        }
    }

    /**
     * [resultado] es lo que decidió [LecturaCopiada] con lo copiado. [lista]: la app dice que la voz
     * mejorada está encendida y con clave. Un clip privado nunca llega a [Ruta.MEJORADA].
     */
    internal fun ruta(resultado: LecturaCopiada.Resultado, lista: Boolean): Ruta = when (resultado) {
        is LecturaCopiada.Resultado.Leer -> ruta(resultado.texto, lista)
        LecturaCopiada.Resultado.Sensible, LecturaCopiada.Resultado.SinTexto, LecturaCopiada.Resultado.Largo -> Ruta.NADA
    }

    fun ruta(texto: String, lista: Boolean): Ruta = when {
        texto.isBlank() -> Ruta.NADA
        !lista -> Ruta.TELEFONO
        texto.length > MAXIMO -> Ruta.TELEFONO_LARGO
        pareceClave(texto) -> Ruta.TELEFONO_CLAVE
        else -> Ruta.MEJORADA
    }

    /** La voz mejorada de la app que aloja el teclado, si la hay. */
    fun de(contexto: android.content.Context): VozMejorada? = contexto.applicationContext as? VozMejorada
}

/** Lo mínimo de una voz que lee texto (la del teléfono: [LectorLocal]). */
internal interface LectorDeTexto {
    fun abrir(texto: String, idioma: Idioma)
    fun cerrar()
}

/** Lo mínimo de quien reproduce el audio de la voz mejorada (en el teléfono: [ReproductorPcm]). */
internal interface ReproductorAudio {
    enum class Inicio { SUENA, OCUPADO, NO_SOPORTADO }

    /** Empieza a sonar. [alFin] se llama una vez si acaba solo (no al [parar] desde fuera). */
    fun reproducir(audio: AudioVoz, alFin: (String) -> Unit): Inicio
    fun parar()
}

/**
 * v0.2.6 · Lee lo copiado con la voz mejorada si se puede y, si no, con la del teléfono, sin que la
 * persona pierda la lectura. [alConcluir] recibe los mismos textos que [LectorLocal] («Lectura
 * terminada», «Pausa…», «Audio ocupado», …). [alVoz] dice qué voz suena. [cerrar] corta la conexión en
 * curso y el audio, y suelta el texto.
 */
internal class LectorCopiado(
    private val voz: () -> VozMejorada?,
    private val telefono: LectorDeTexto,
    private val reproductor: ReproductorAudio,
    private val permitido: () -> Boolean,
    private val alConcluir: (String) -> Unit,
    private val alVoz: (VozLectura) -> Unit,
) {
    private var generacion = 0L
    private var pedido: CancelarNube? = null

    fun abrir(texto: String, idioma: Idioma) {
        cerrar()
        val sesion = generacion
        val ayuda = voz()
        when (ReglasVozMejorada.ruta(texto, ayuda?.vozMejoradaLista() == true)) {
            ReglasVozMejorada.Ruta.NADA -> alConcluir("")
            ReglasVozMejorada.Ruta.TELEFONO -> conTelefono(texto, idioma, VozLectura.TELEFONO)
            ReglasVozMejorada.Ruta.TELEFONO_LARGO -> conTelefono(texto, idioma, VozLectura.TELEFONO_LARGO)
            ReglasVozMejorada.Ruta.TELEFONO_CLAVE -> conTelefono(texto, idioma, VozLectura.TELEFONO_CLAVE)
            ReglasVozMejorada.Ruta.MEJORADA -> {
                if (ayuda == null || !permitido()) {
                    alConcluir("")
                    return
                }
                alVoz(VozLectura.PREPARANDO)
                pedido = ayuda.pedirVoz(texto) { audio -> llego(sesion, texto, idioma, audio) }
            }
        }
    }

    private fun llego(sesion: Long, texto: String, idioma: Idioma, audio: AudioVoz?) {
        if (sesion != generacion) return
        pedido = null
        if (!permitido()) {
            alConcluir("")
            return
        }
        if (audio == null) {
            conTelefono(texto, idioma, VozLectura.TELEFONO_FALLO)
            return
        }
        val inicio = reproductor.reproducir(audio) { ultimo -> if (sesion == generacion) alConcluir(ultimo) }
        when (inicio) {
            ReproductorAudio.Inicio.SUENA -> alVoz(VozLectura.MEJORADA)
            ReproductorAudio.Inicio.OCUPADO -> alConcluir(FinLectura.ocupado)
            ReproductorAudio.Inicio.NO_SOPORTADO -> conTelefono(texto, idioma, VozLectura.TELEFONO_FALLO)
        }
    }

    private fun conTelefono(texto: String, idioma: Idioma, cual: VozLectura) {
        alVoz(cual)
        telefono.abrir(texto, idioma)
    }

    fun cerrar() {
        generacion++
        pedido?.cancelar()
        pedido = null
        reproductor.parar()
        telefono.cerrar()
    }
}
