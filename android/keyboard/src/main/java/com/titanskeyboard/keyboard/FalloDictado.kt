package com.titanskeyboard.keyboard

/**
 * Motivo claro cuando un motor de dictado falla al cargar o al trabajar (v0.2.1, hallazgos M-3 y M-5).
 * Nunca guarda ni muestra el mensaje del error: solo su tipo, para no filtrar texto dictado.
 */
internal enum class FalloDictado {
    /** OutOfMemoryError: el motor no cupo en la memoria del teléfono. */
    MEMORIA,

    /** UnsatisfiedLinkError u otro LinkageError: la biblioteca nativa no carga en este teléfono. */
    MOTOR_NO_FUNCIONA,

    /** Lo mismo, con Vosk en un teléfono de páginas de 16 KiB: se dice el motivo y se sugiere Whisper. */
    VOSK_PAGINA_16K,

    /** El motor anterior todavía se está cerrando (MotorOcupadoException al reservarlo). */
    MOTOR_OCUPADO,

    /** 1.4.0 · El motor no terminó de cargar (o de ponerse al día) a tiempo. */
    MOTOR_TARDA,

    /** Cualquier otro error: se usa el aviso de dictado interrumpido de siempre. */
    OTRO;

    companion object {
        fun de(error: Throwable?, motor: MotorLocal, pagina: Long): FalloDictado? = when (error) {
            null -> null
            // Los motores por fragmentos trabajan en otro hilo: el error real viene envuelto.
            is java.util.concurrent.ExecutionException -> de(error.cause, motor, pagina) ?: OTRO
            is OutOfMemoryError -> MEMORIA
            is LinkageError -> if (motor == MotorLocal.VOSK && pagina > 4096L) VOSK_PAGINA_16K else MOTOR_NO_FUNCIONA
            is MotorOcupadoException -> MOTOR_OCUPADO
            is MotorTardaException -> MOTOR_TARDA
            else -> OTRO
        }
    }
}

/**
 * v0.2.10 (revisión): el aviso nombra el motor que de verdad falló. [motor] es el que se estaba usando (el
 * respaldo si se llegó a probar); [canaryYRespaldo] es verdadero si Canary no abrió y su respaldo tampoco.
 */
internal object AvisoMotor {
    fun de(causa: FalloDictado?, motor: MotorLocal, canaryYRespaldo: Boolean): Int? = when (causa) {
        FalloDictado.MEMORIA, FalloDictado.MOTOR_NO_FUNCIONA ->
            if (canaryYRespaldo) {
                if (motor == MotorLocal.VOSK) R.string.tk_fallo_canary_y_vosk else R.string.tk_fallo_canary_y_whisper
            } else if (causa == FalloDictado.MEMORIA) when (motor) {
                MotorLocal.VOSK -> R.string.tk_fallo_memoria_vosk
                MotorLocal.WHISPER -> R.string.tk_fallo_memoria_whisper
                MotorLocal.CANARY -> R.string.tk_fallo_memoria_canary
                MotorLocal.NEMOTRON -> R.string.tk_fallo_memoria_nemotron
                MotorLocal.PARAKEET -> R.string.tk_fallo_memoria_parakeet
            } else when (motor) {
                MotorLocal.VOSK -> R.string.tk_fallo_motor_vosk
                MotorLocal.WHISPER -> R.string.tk_fallo_motor_whisper
                MotorLocal.CANARY -> R.string.tk_fallo_motor_canary
                MotorLocal.NEMOTRON -> R.string.tk_fallo_motor_nemotron
                MotorLocal.PARAKEET -> R.string.tk_fallo_motor_parakeet
            }
        FalloDictado.VOSK_PAGINA_16K -> R.string.tk_fallo_vosk_pagina
        FalloDictado.MOTOR_OCUPADO -> R.string.tk_fallo_motor_ocupado
        FalloDictado.MOTOR_TARDA -> R.string.tk_fallo_motor_tarda
        FalloDictado.OTRO, null -> null
    }
}

/**
 * Lo que pasó al abrir el motor de un dictado (lo llena el hilo de captura).
 * 1.4.0: [base] es el motor de siempre (el que se usaría sin Parakeet); con [elegido] PARAKEET es su respaldo.
 */
internal class IntentoMotor(val elegido: MotorLocal, val base: MotorLocal = elegido) {
    @Volatile var probado: MotorLocal = elegido
    @Volatile var canaryFallo = false
    /** 1.4.0 · Parakeet no abrió y se siguió con [base] (null: no se intentó o sí abrió). */
    @Volatile var parakeetFallo: FalloParakeet? = null

    /** El motor que se nombra si algo falla. */
    val culpable: MotorLocal get() = probado
    val canaryYRespaldo: Boolean get() = canaryFallo && probado != MotorLocal.CANARY
}

/** 1.4.0 · Por qué Parakeet no abrió (el aviso es una línea corta; lo dictado no se pierde). */
internal enum class FalloParakeet {
    MEMORIA, MODELO;

    companion object {
        /** «Motor ocupado» no es un fallo de Parakeet (null: se avisa como siempre, sin cambiar de motor). */
        fun de(error: Throwable): FalloParakeet? = when (error) {
            is MotorOcupadoException -> null
            is ParakeetNoDisponibleException -> if (error.porMemoria) MEMORIA else MODELO
            is OutOfMemoryError -> MEMORIA
            else -> MODELO
        }

        /** La línea corta del aviso: dice qué motor se usó en su lugar. */
        fun aviso(fallo: FalloParakeet?, usado: MotorLocal): Int? = when (fallo) {
            null -> null
            MEMORIA -> if (usado == MotorLocal.CANARY) R.string.tk_parakeet_memoria_canary else R.string.tk_parakeet_memoria_otro
            MODELO -> if (usado == MotorLocal.CANARY) R.string.tk_parakeet_fallo_canary else R.string.tk_parakeet_fallo_otro
        }
    }
}

/** La app lanza esto cuando el motor anterior aún no termina de cerrarse. */
class MotorOcupadoException : IllegalStateException("Un motor local aún está cerrando")

/**
 * R-4: el aviso de fin de dictado nunca puede faltar. Si preparar el aviso completo falla (por ejemplo,
 * otra vez por falta de memoria), se manda solo la orden ya preparada que suelta el botón de dictar,
 * para que no se quede en «Liberando…». Nunca lanza errores.
 */
internal object FinCaptura {
    fun avisar(principal: (Runnable) -> Unit, liberar: Runnable, aviso: () -> Unit) {
        try {
            aviso()
            return
        } catch (_: Throwable) {
        }
        try { principal(liberar) } catch (_: Throwable) { }
    }
}
