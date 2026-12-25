package com.titanskeyboard.app.voz

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

/** 1.6.0 · Por qué no salió el audio. Los números viajan por el tubo. */
enum class FalloVoz(val codigo: Int) {
    /** El motor falló, se cerró o dejó de contestar. */
    MOTOR(-2),
    ESPACIO(-3),
    MEMORIA(-4);

    companion object { fun de(codigo: Int) = entries.find { it.codigo == codigo } ?: MOTOR }
}

/**
 * 1.6.0 · Lo que pasa por el tubo entre el proceso «:voz» y el teclado. Un tubo por trozo de texto:
 * primero el número de proceso y después tramas: n > 0, n bytes de audio (PCM de 16 bits); 0, «sigo trabajando»;
 * [CREADO] y un número, los milisegundos que costó crearlo (1.6.0); [FIN], completo; otro negativo, [FalloVoz]. Si el tubo se acaba sin cierre, el proceso murió. Nunca toca el disco.
 */
internal object TramasVoz {
    const val FIN = -1
    private const val CREADO = -10
    /** Dos minutos de voz a 24 kHz; un trozo son 30 s como mucho. */
    private const val MAXIMO = 24_000 * 2 * 120

    sealed interface Resultado {
        class Audio(val pcm: ByteArray, val creadoMs: Long = 0) : Resultado
        class Fallo(val motivo: FalloVoz) : Resultado
    }

    fun audio(sale: DataOutputStream, x: FloatArray) {
        val bloque = ByteArray(32 * 1024)
        var i = 0
        while (i < x.size) {
            val n = minOf(bloque.size / 2, x.size - i)
            for (k in 0 until n) {
                val v = (x[i + k].coerceIn(-1f, 1f) * 32767).toInt()
                bloque[2 * k] = v.toByte()
                bloque[2 * k + 1] = (v shr 8).toByte()
            }
            sale.writeInt(n * 2)
            sale.write(bloque, 0, n * 2)
            i += n
        }
    }

    fun fin(sale: DataOutputStream, creadoMs: Long) {
        sale.writeInt(CREADO)
        sale.writeInt(creadoMs.coerceIn(0, Int.MAX_VALUE.toLong()).toInt())
        sale.writeInt(FIN)
    }

    fun leer(entra: DataInputStream, alProceso: (Int) -> Unit, alAvanzar: () -> Unit): Resultado = try {
        alProceso(entra.readInt())
        alAvanzar()
        val junto = ByteArrayOutputStream()
        var bloque = ByteArray(0)
        var creadoMs = 0L
        var salida: Resultado? = null
        while (salida == null) {
            val n = entra.readInt()
            alAvanzar()
            when {
                n == FIN -> salida = if (junto.size() > 0) Resultado.Audio(junto.toByteArray(), creadoMs) else Resultado.Fallo(FalloVoz.MOTOR)
                n == CREADO -> creadoMs = entra.readInt().toLong()
                n < 0 -> salida = Resultado.Fallo(FalloVoz.de(n))
                n > MAXIMO - junto.size() -> salida = Resultado.Fallo(FalloVoz.MOTOR)
                n > 0 -> {
                    if (bloque.size < n) bloque = ByteArray(n)
                    entra.readFully(bloque, 0, n)
                    junto.write(bloque, 0, n)
                }
            }
        }
        salida
    } catch (_: IOException) {
        Resultado.Fallo(FalloVoz.MOTOR) // incluye el final antes de tiempo: el proceso se cerró
    }

    fun muestras(pcm: ByteArray) = FloatArray(pcm.size / 2) {
        ((pcm[2 * it].toInt() and 0xFF) or (pcm[2 * it + 1].toInt() shl 8)) / 32767f
    }

    fun bytes(x: FloatArray): ByteArray {
        val r = ByteArray(x.size * 2)
        for (i in x.indices) {
            val v = (x[i].coerceIn(-1f, 1f) * 32767).toInt()
            r[2 * i] = v.toByte()
            r[2 * i + 1] = (v shr 8).toByte()
        }
        return r
    }
}

/**
 * 1.6.0 · Tras dos fallos seguidos, un rato con la voz del teléfono: que cada lectura no espere para nada. Los que llegan casi
 * juntos cuentan como uno: si el proceso se cierra una vez, fallan a la vez todos los trozos pedidos.
 */
internal class PausaPorFallos(private val reloj: () -> Long) {
    private var seguidos = 0
    private var hasta = Long.MIN_VALUE
    private var antes: Long? = null
    var ultimo: FalloVoz? = null
        private set

    fun bien() {
        seguidos = 0
        antes = null
        ultimo = null
    }

    fun fallo(motivo: FalloVoz) {
        ultimo = motivo
        val ahora = reloj()
        val juntos = antes?.let { ahora - it < JUNTOS_MS } == true
        antes = ahora
        if (juntos) return
        if (++seguidos < SEGUIDOS) return
        seguidos = 0
        hasta = ahora + PAUSA_MS
    }

    val enPausa get() = reloj() < hasta

    /** La persona la escogió o pidió la muestra otra vez: se intenta ya. */
    fun olvidar() {
        seguidos = 0
        hasta = Long.MIN_VALUE
        antes = null
        ultimo = null
    }

    companion object {
        const val SEGUIDOS = 2
        const val JUNTOS_MS = 1_000L
        const val PAUSA_MS = 10 * 60_000L
    }
}
