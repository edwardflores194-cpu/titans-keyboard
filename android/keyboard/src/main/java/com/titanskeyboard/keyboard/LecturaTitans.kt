package com.titanskeyboard.keyboard

/** Quien hace sonar un trozo ([AltavozTitans] en el teléfono). */
internal interface Altavoz {
    /** [alFin] llega después, en el hilo principal: verdadero si sonó entero. No llega si se para desde fuera. */
    fun tocar(audio: AudioVoz, velocidad: Float, alFin: (Boolean) -> Unit)
    fun parar()
    /** 1.6.0 · Pronto le toca a [audio]: se puede ir poniendo a esa velocidad. */
    fun preparar(audio: AudioVoz, velocidad: Float) = Unit
}

/**
 * 1.6.0 · Lee [partes] en orden con una voz Titans. Mientras suena una, pide las siguientes, para que no haya silencios.
 * Guarda el audio de las cercanas (solo en memoria): la pausa y la velocidad no obligan a crearlo otra vez.
 * Todo en el hilo principal.
 */
internal class LecturaTitans(
    private val partes: List<String>,
    private val pedir: (texto: String, numero: Int, alTerminar: (AudioVoz?) -> Unit) -> CancelarNube,
    private val altavoz: Altavoz,
    private val permitido: () -> Boolean,
    private val oyente: Oyente,
    /** 1.6.0 · Con reloj, el inicio se retiene lo justo para que no haya un corte después ([inicioSinCorte]). Sin él, nunca. */
    private val reloj: (() -> Long)? = null,
    /** Hace algo más tarde, en el hilo principal. */
    private val despues: (ms: Long, () -> Unit) -> Unit = { _, _ -> },
) {
    interface Oyente {
        fun suena(parte: Int)
        /** 1.6.0 · Sonó entera. */
        fun acabo(parte: Int) = Unit
        fun termino()
        /** No se pudo seguir desde [parte]: le toca a la voz del teléfono. */
        fun fallo(parte: Int)
        fun noPermitido()
    }

    private val audios = HashMap<Int, AudioVoz>()
    private val pendientes = HashMap<Int, CancelarNube>()
    private val fallidas = HashSet<Int>()
    private var actual = 0
    private var velocidad = 1f
    private var leyendo = false
    private var sonando = false
    private var turno = 0L
    /** 1.6.0 · Lo primero que va a sonar hubo que crearlo: todavía se puede retener. */
    private var arrancando = false
    /** Cuándo llegó el audio de lo primero que va a sonar, y cuándo llegó el último. */
    private var primeroEn = 0L
    private var ultimoEn = 0L

    /** ¿El audio de esa parte ya está creado? */
    fun lista(parte: Int) = parte in audios

    fun leer(desde: Int, velocidad: Float) {
        turno++
        altavoz.parar()
        val antes = actual
        actual = desde.coerceIn(0, partes.lastIndex)
        // Si el audio ya está (reanudar, repetir), suena al tocar. Cambiar la velocidad durante la espera solo la recalcula.
        arrancando = reloj != null && (!lista(actual) || (arrancando && antes == actual))
        this.velocidad = velocidad
        leyendo = true
        sonando = false
        fallidas.clear()
        encargar()
        seguir()
    }

    fun parar() {
        turno++
        leyendo = false
        sonando = false
        arrancando = false
        altavoz.parar()
        pendientes.values.forEach { it.cancelar() }
        pendientes.clear()
    }

    fun cerrar() {
        parar()
        audios.clear()
        fallidas.clear()
    }

    private fun encargar() {
        val ventana = actual..minOf(actual + ADELANTE, partes.lastIndex)
        pendientes.keys.filter { it !in ventana }.forEach { pendientes.remove(it)?.cancelar() }
        audios.keys.retainAll { it in actual - 1..ventana.last }
        for (i in ventana) {
            if (i in audios || i in pendientes || i in fallidas) continue
            pendientes[i] = pedir(partes[i], i) { audio ->
                pendientes.remove(i)
                if (audio == null) fallidas += i else {
                    audios[i] = audio
                    if (reloj != null) {
                        ultimoEn = reloj.invoke()
                        if (i == actual) primeroEn = ultimoEn
                    }
                    if (sonando || arrancando) altavoz.preparar(audio, velocidad)
                }
                seguir()
            }
        }
    }

    private fun seguir() {
        if (!leyendo || sonando) return
        if (!permitido()) {
            parar()
            return oyente.noPermitido()
        }
        val audio = audios[actual] ?: run {
            if (actual in fallidas) fallar()
            return
        }
        if (arrancando) {
            val falta = falta()
            if (falta > 0) {
                // Si antes llega otro trozo, se vuelve a calcular.
                val este = turno
                return despues(falta) { if (este == turno) seguir() }
            }
            arrancando = false
        }
        sonando = true
        val este = ++turno
        altavoz.tocar(audio, velocidad) { bien ->
            if (este != turno) return@tocar
            sonando = false
            if (bien) oyente.acabo(actual)
            when {
                !bien -> fallar()
                actual == partes.lastIndex -> {
                    leyendo = false
                    oyente.termino()
                }
                else -> {
                    actual++
                    encargar()
                    seguir()
                }
            }
        }
        audios[actual + 1]?.let { altavoz.preparar(it, velocidad) }
        oyente.suena(actual)
    }

    /** Milisegundos que conviene retener todavía el inicio. */
    private fun falta(): Long {
        val ahora = reloj?.invoke() ?: return 0
        // Tras un trozo que falló sigue la voz del teléfono: por ese no se espera.
        val cerca = (actual..minOf(actual + ADELANTE, partes.lastIndex)).takeWhile { it !in fallidas }
        val listos = cerca.takeWhile { it in audios }.map { i ->
            val a = audios.getValue(i)
            TrozoListo(partes[i].length, a.creadoMs, (a.pcm.size / 2 * 1000L / a.frecuencia / velocidad).toLong() + RESPIRO_MS)
        }
        return inicioSinCorte(primeroEn, ultimoEn, listos, cerca.drop(listos.size).map { partes[it].length }) - ahora
    }

    private fun fallar() {
        val parte = actual
        parar()
        oyente.fallo(parte)
    }

    private companion object {
        /** Partes que se crean por delante de la que suena. */
        const val ADELANTE = 2
    }
}

/** 1.6.0 · Un trozo ya creado: sus letras, lo que costó crearlo y lo que va a durar sonando (con la velocidad y el respiro). */
internal class TrozoListo(val letras: Int, val creadoMs: Long, val duraMs: Long)

/** Lo más que se retiene el inicio. */
internal const val ESPERA_MAXIMA_MS = 2_000L
/** Un silencio así de corto entre dos trozos no molesta: no se espera por él. */
internal const val CORTE_TOLERADO_MS = 250L
/**
 * Un trozo corto dura más por letra que uno largo (arranque y final): medido con el modelo real, como si trajera unas 10 letras
 * más. Sin esto, tras «Hola, buenas tardes.» se esperaba hasta 2 s sin hacer falta.
 */
private const val LETRAS_DE_MAS = 10

/**
 * 1.6.0 · Cuándo empezar para que cada trozo que falta esté listo antes de que se acabe lo anterior. Lo que cuesta crear uno y
 * lo que dura se calculan por sus letras, según los que ya llegaron ([listos], en orden desde el que va a sonar). Se crean de
 * uno en uno, desde [ultimoEn]. Nunca pasa de [ESPERA_MAXIMA_MS] después de [primeroEn]. Si el teléfono crea más rápido de lo
 * que habla, no falta ninguno o no se sabe lo que costó, contesta [primeroEn]: sin espera.
 */
internal fun inicioSinCorte(primeroEn: Long, ultimoEn: Long, listos: List<TrozoListo>, letrasQueFaltan: List<Int>): Long {
    if (listos.isEmpty() || listos.any { it.creadoMs <= 0 || it.letras <= 0 }) return primeroEn
    val letras = listos.sumOf { it.letras + LETRAS_DE_MAS }.toDouble()
    val crear = listos.sumOf { it.creadoMs } / letras
    val durar = listos.sumOf { it.duraMs } / letras
    var listoEn = ultimoEn.toDouble()
    var suena = listos.sumOf { it.duraMs }.toDouble()
    var inicio = primeroEn.toDouble()
    for (cuantas in letrasQueFaltan) {
        val n = cuantas + LETRAS_DE_MAS
        listoEn += crear * n
        inicio = maxOf(inicio, listoEn - suena - CORTE_TOLERADO_MS)
        suena += durar * n
    }
    return inicio.toLong().coerceAtMost(primeroEn + ESPERA_MAXIMA_MS)
}

/**
 * 1.6.0 · Los dos números de una lectura que se ven en Ajustes: cuánto tardó en empezar y cuánto silencio hubo entre el primer
 * trozo y el segundo. Si se paró, se saltó o cambió la velocidad en medio, la pausa no se mide.
 */
internal class TiemposLectura(
    private val reloj: () -> Long,
    private val alEmpezar: (Long) -> Unit,
    private val alSeguir: (Long) -> Unit,
) {
    private var pedidaEn: Long? = null
    private var primera = false
    private var acaboEn: Long? = null

    fun pide(cuando: Long) {
        corta()
        pedidaEn = cuando
    }

    fun suena() {
        pedidaEn?.let {
            pedidaEn = null
            primera = true
            return alEmpezar(reloj() - it)
        }
        acaboEn?.let { alSeguir(reloj() - it + RESPIRO_MS) }
        acaboEn = null
    }

    fun acaba() {
        acaboEn = if (primera) reloj() else null
        primera = false
    }

    /** Lo que sigue ya no va pegado a lo anterior. */
    fun corta() {
        primera = false
        acaboEn = null
    }

    fun olvida() {
        corta()
        pedidaEn = null
    }
}
