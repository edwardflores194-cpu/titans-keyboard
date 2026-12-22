package com.titanskeyboard.keyboard

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

/**
 * 1.4.0 · El micrófono ya abierto, grabando y con su ruta comprobada. En la app lo hace [CapturaDictado] con
 * AudioRecord; en las pruebas, uno falso.
 */
internal interface MicrofonoPcm : AutoCloseable {
    /** Cuándo empezó a grabar (el reloj que se muestra al dictar). */
    val inicio: Long
    val bluetooth: Boolean
    val sesionAudio: Int
    /** Lo más que puede quedar guardado en el grabador al detener, en muestras. */
    val capacidad: Int
    /** Falso si se perdió la ruta, Android lo silenció, dejó de grabar o ya no hay permiso. */
    fun vigente(): Boolean
    /** Lee sin esperar: 0 = nada nuevo, negativo = error. */
    fun leer(destino: ShortArray, desde: Int, maximo: Int): Int
}

/** 1.4.0 · El motor no alcanzó a cargar o a ponerse al día antes de llenar la cola de audio (o pasó el plazo). */
internal class MotorTardaException : IllegalStateException("El motor local tardó demasiado")

/**
 * 1.4.0 · Audio en espera mientras carga el motor. Solo en memoria, con tope, en orden; cada bloque se borra con ceros
 * al usarlo o al cerrar. La usa un solo hilo (el de captura).
 */
internal class ColaAudio(private val maximo: Int) {
    private val bloques = ArrayDeque<ShortArray>()
    var muestras = 0
        private set
    val vacia: Boolean get() = bloques.isEmpty()

    /** Guarda una copia. Si no cabe, [MotorTardaException] (no guarda nada). */
    fun agregar(pcm: ShortArray, cantidad: Int) {
        if (muestras + cantidad > maximo) throw MotorTardaException()
        agregarFinal(pcm, 0, cantidad)
    }

    /** Lo último que quedó en el grabador al detener: está acotado por él, así que entra aunque la cola esté al tope. */
    fun agregarFinal(pcm: ShortArray, desde: Int, cantidad: Int) {
        if (cantidad <= 0) return
        bloques.addLast(pcm.copyOfRange(desde, desde + cantidad))
        muestras += cantidad
    }

    fun sacar(): ShortArray = bloques.removeFirst().also { muestras -= it.size }

    fun borrar() {
        bloques.forEach { it.fill(0) }
        bloques.clear()
        muestras = 0
    }
}

/**
 * 1.4.0 · Abre el motor en otro hilo. El motor siempre tiene un dueño: quien captura, o este cargador si ya nadie lo
 * espera (entonces lo cierra en cuanto termina de cargar, y así se suelta también la reserva de los motores).
 *
 * Si el motor del dictado anterior aún se está cerrando (MotorOcupadoException), se reintenta hasta [reintentoMs]: ya se
 * está grabando y lo dicho espera en la cola. Se deja de intentar en cuanto nadie lo espera.
 */
internal class CargaMotor(
    private val abrir: () -> ReconocedorPcm,
    private val reintentoMs: Long = REINTENTO_MS,
    lanzar: (Runnable) -> Unit = { Thread(it, "titans-carga-motor").apply { isDaemon = true }.start() },
) {
    private val candado = Any()
    private val terminado = CountDownLatch(1)
    private var motor: ReconocedorPcm? = null
    private var error: Throwable? = null
    private var abandonado = false

    init { lanzar(Runnable(::cargar)) }

    private fun cargar() {
        try {
            // También OutOfMemoryError y LinkageError: un error sin atrapar en este hilo cerraría el teclado.
            val abierto = abrirConReintento()
            val sobra = synchronized(candado) {
                if (!abandonado) motor = abierto
                abandonado
            }
            if (sobra) abierto.close()
        } catch (fallo: Throwable) {
            synchronized(candado) { error = fallo }
        } finally {
            terminado.countDown()
        }
    }

    private fun abrirConReintento(): ReconocedorPcm {
        val limite = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(reintentoMs)
        while (true) {
            try {
                return abrir()
            } catch (ocupado: MotorOcupadoException) {
                if (synchronized(candado) { abandonado } || System.nanoTime() - limite >= 0) throw ocupado
                Thread.sleep(PAUSA_REINTENTO_MS)
            }
        }
    }

    /** El motor si ya abrió, null si sigue cargando. Si falló al abrir, lanza ese mismo error (sin envolver). */
    fun siListo(): ReconocedorPcm? = synchronized(candado) {
        error?.let { throw it }
        motor
    }

    /** Suelta el motor (lo cierra ahora, o al terminar de cargar) y espera como mucho [esperaMs] a que cargue. */
    fun soltar(esperaMs: Long) {
        val abierto = synchronized(candado) {
            abandonado = true
            motor.also { motor = null }
        }
        if (abierto != null) {
            abierto.close()
        } else if (esperaMs > 0) {
            try {
                terminado.await(esperaMs, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    companion object {
        const val REINTENTO_MS = 3_000L
        private const val PAUSA_REINTENTO_MS = 50L
    }
}

/**
 * 1.4.0 · El hilo de un dictado: abre el micrófono primero y carga el motor en paralelo, para no perder las primeras
 * palabras. Lo que se dice mientras carga espera en [ColaAudio]; al abrir el motor se le entrega todo en orden y a su
 * ritmo ([ReconocedorPcm.listoParaMas]), y después sigue en vivo. Sin clases de Android, para poder probarlo.
 */
internal class CapturaEnParalelo(
    private val ahora: () -> Long,
    private val dormir: (Long) -> Unit = Thread::sleep,
    private val maximoCola: Int = MAXIMO_COLA,
    private val plazoMs: Long = PLAZO_MS,
    private val cargar: (() -> ReconocedorPcm) -> CargaMotor = { CargaMotor(it) },
) {
    fun capturar(
        control: ControlDictado,
        permitido: () -> Boolean,
        eventos: EventosDictado,
        abrirMicrofono: () -> MicrofonoPcm?,
        abrirMotor: () -> ReconocedorPcm,
    ): Boolean {
        if (!permitido() || control.actual != OrdenDictado.CAPTURAR) return false
        val cola = ColaAudio(maximoCola)
        val entrega = Entrega(control, permitido, eventos)
        var carga: CargaMotor? = null
        try {
            val grabado = (abrirMicrofono() ?: return false).use { microfono ->
                if (!microfono.vigente() || control.actual != OrdenDictado.CAPTURAR) return false
                eventos.inicio(microfono.inicio)
                eventos.ruta(microfono.bluetooth)
                eventos.sesionAudio(microfono.sesionAudio)
                // El motor empieza a cargar cuando el micrófono ya graba: así nada compite con abrirlo.
                val enCurso = cargar(abrirMotor)
                carga = enCurso
                grabar(control, eventos, microfono, enCurso, cola, entrega::emitir)
            }
            // Desde aquí el micrófono está cerrado: solo queda procesar lo guardado.
            val enCurso = carga
            if (!grabado || enCurso == null) return false
            fun sigue() = permitido() && control.actual == OrdenDictado.FINALIZAR
            val motor = esperarMotor(enCurso, ::sigue) ?: return false
            if (!vaciar(motor, cola, ::sigue, entrega::emitir)) return false
            motor.finalizar(::sigue, entrega::emitir)
            return sigue()
        } finally {
            cola.borrar()
            // Al cancelar se espera a que termine de cargar, como siempre: el próximo dictado no lo encuentra ocupado.
            // En los demás casos el aviso sale enseguida y el cargador cierra el motor por su cuenta.
            carga?.soltar(if (control.actual == OrdenDictado.CANCELAR) plazoMs else 0L)
        }
    }

    private class Entrega(
        private val control: ControlDictado, private val permitido: () -> Boolean, private val eventos: EventosDictado,
    ) {
        private var siguiente = 0
        private var ultimoParcial = ""

        fun emitir(resultado: ResultadoPcm) {
            if (!permitido()) return
            val texto = resultado.texto.trim()
            if (resultado.confirmado && texto.isNotEmpty()) {
                eventos.confirmar(SegmentoDictado(siguiente++, texto))
                ultimoParcial = ""
            } else {
                val parcial = if (resultado.confirmado) "" else texto
                if (control.actual == OrdenDictado.CAPTURAR && parcial != ultimoParcial) {
                    ultimoParcial = parcial
                    eventos.parcial(parcial)
                }
            }
        }
    }

    /** Graba hasta que se termina o se corta. Todo el audio pasa por [cola], así nunca se salta ni se repite nada. */
    private fun grabar(
        control: ControlDictado, eventos: EventosDictado, microfono: MicrofonoPcm, carga: CargaMotor,
        cola: ColaAudio, emitir: (ResultadoPcm) -> Unit,
    ): Boolean {
        val buffer = ShortArray(BLOQUE)
        val resto = ShortArray(microfono.capacidad)
        try {
            var ultimoNivel = microfono.inicio
            // Falso hasta que el motor alcanza al micrófono; después cada bloque va directo, como siempre.
            var alDia = false
            var avisado = false
            while (control.actual == OrdenDictado.CAPTURAR) {
                if (!microfono.vigente()) return false
                val instante = ahora()
                val cantidad = microfono.leer(buffer, 0, buffer.size)
                if (cantidad < 0) return false
                if (cantidad > 0) {
                    if (!microfono.vigente()) return false
                    if (instante - ultimoNivel >= 90) {
                        ultimoNivel = instante
                        eventos.nivel(nivelPcm(buffer, cantidad))
                    }
                    cola.agregar(buffer, cantidad)
                }
                val motor = carga.siListo()
                if (motor == null && !avisado && instante - microfono.inicio >= AVISO_CARGA_MS) {
                    avisado = true
                    eventos.motorCargando(true)
                } else if (motor != null && avisado) {
                    avisado = false
                    eventos.motorCargando(false)
                }
                var entregado = false
                if (motor != null && !cola.vacia && (alDia || motor.listoParaMas())) {
                    val resultados = entregar(motor, cola)
                    if (!microfono.vigente()) return false
                    resultados.forEach(emitir)
                    entregado = true
                }
                if (motor != null && cola.vacia) alDia = true
                if (cantidad == 0 && !entregado && control.actual == OrdenDictado.CAPTURAR) dormir(ESPERA_MS)
            }
            if (!microfono.vigente() || control.actual != OrdenDictado.FINALIZAR) return false
            // Se copia de golpe lo que había en el grabador al tocar «Detener» (sin transcribir en medio),
            // así no entra audio dicho después. Se transcribe con el micrófono ya cerrado.
            val leidas = DrenadoAudio.recoger(microfono.capacidad) { desde, maximo ->
                if (!microfono.vigente() || control.actual != OrdenDictado.FINALIZAR) -1
                else microfono.leer(resto, desde, minOf(maximo, BLOQUE))
            }
            if (leidas < 0) return false
            var posicion = 0
            while (posicion < leidas) {
                val cantidad = minOf(BLOQUE, leidas - posicion)
                cola.agregarFinal(resto, posicion, cantidad)
                posicion += cantidad
            }
            return true
        } finally {
            buffer.fill(0)
            resto.fill(0)
        }
    }

    /** «Terminar» antes de que cargue el motor: lo espera (con plazo). null si se canceló o ya no se permite. */
    private fun esperarMotor(carga: CargaMotor, sigue: () -> Boolean): ReconocedorPcm? {
        val desde = ahora()
        while (sigue()) {
            carga.siListo()?.let { return it }
            if (ahora() - desde > plazoMs) throw MotorTardaException()
            dormir(ESPERA_MS)
        }
        return null
    }

    /** Entrega lo que quedó en la cola. El plazo cuenta desde el último avance, no desde el principio. */
    private fun vaciar(
        motor: ReconocedorPcm, cola: ColaAudio, sigue: () -> Boolean, emitir: (ResultadoPcm) -> Unit,
    ): Boolean {
        var avance = ahora()
        while (!cola.vacia) {
            if (!sigue()) return false
            if (!motor.listoParaMas()) {
                if (ahora() - avance > plazoMs) throw MotorTardaException()
                dormir(ESPERA_MS)
                continue
            }
            entregar(motor, cola).forEach(emitir)
            avance = ahora()
        }
        return sigue()
    }

    private fun entregar(motor: ReconocedorPcm, cola: ColaAudio): List<ResultadoPcm> {
        val bloque = cola.sacar()
        return try { motor.aceptar(bloque, bloque.size) } finally { bloque.fill(0) }
    }

    private fun nivelPcm(buffer: ShortArray, muestras: Int): Float {
        var energia = 0.0
        var cantidad = 0
        for (i in 0 until muestras step 4) {
            val muestra = buffer[i] / 32768.0
            energia += muestra * muestra
            cantidad++
        }
        return (sqrt(energia / cantidad) * 7).toFloat().coerceIn(0f, 1f)
    }

    companion object {
        /** 100 ms a 16 kHz. */
        const val BLOQUE = 1_600
        /** 30 s de audio en espera como máximo (~1 MB). */
        const val MAXIMO_COLA = 30 * 16_000
        /** Lo mismo que esperan los motores al terminar un dictado (ReconocedorSegmentado.PLAZO_FINAL_S). */
        const val PLAZO_MS = 30_000L
        /** Con el motor aún cargando tras este tiempo, se dice que sí se está escuchando. */
        const val AVISO_CARGA_MS = 5_000L
        private const val ESPERA_MS = 20L
    }
}
