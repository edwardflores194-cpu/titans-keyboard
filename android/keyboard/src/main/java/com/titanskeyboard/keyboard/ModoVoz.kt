package com.titanskeyboard.keyboard

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * v0.2.3 · A: dictado sin teclas hasta Insertar.
 *
 * Desde que empieza el dictado hasta Insertar, Cancelar o Cerrar, las teclas quedan escondidas y su
 * espacio muestra el texto y la animación. El botón «Teclado» las devuelve sin perder el texto.
 */
internal object ModoVoz {
    /** La zona de voz (o la revisión ampliada) ocupa el lugar de las teclas. */
    fun activa(
        avanzado: Boolean, sinTeclas: Boolean, capturando: Boolean, finalizando: Boolean, enRevision: Boolean,
        leyendo: Boolean = false,
    ): Boolean = avanzado && (sinTeclas && (capturando || finalizando || enRevision) || leyendo)

    fun teclasVisibles(vozActiva: Boolean, enRevision: Boolean, ampliado: Boolean, leyendo: Boolean = false): Boolean =
        !vozActiva && !leyendo && !(enRevision && ampliado)

    /**
     * v0.2.8 (revisión): el botón «Teclado» de la Revisión sale siempre que la Revisión esconde las
     * teclas: por el dictado sin teclas o porque se amplió sola (Escuchar o Responder en pantalla baja).
     * Ya no existe el botón Ampliar/Compactar que antes las devolvía.
     */
    fun botonTecladoEnRevision(vozActiva: Boolean, enRevision: Boolean, ampliado: Boolean): Boolean =
        enRevision && (vozActiva || ampliado)

    /** El botón «Teclado» hace algo si hay dictado sin teclas o una Revisión ampliada. */
    fun puedeDevolverTeclas(sinTeclas: Boolean, enRevision: Boolean, ampliado: Boolean): Boolean =
        sinTeclas || enRevision && ampliado

    /** Sin dictado ni revisión no hay nada que esconder: las teclas nunca se quedan ocultas. */
    fun sigueSinTeclas(sinTeclas: Boolean, listo: Boolean, enRevision: Boolean): Boolean =
        sinTeclas && !(listo && !enRevision)

    /**
     * v0.2.4: la lectura de lo copiado solo sigue (y las teclas solo siguen escondidas) si está
     * permitida en este campo y hay texto en pantalla. Si falta algo, vuelven las teclas.
     */
    fun sigueLeyendo(leyendo: Boolean, permitida: Boolean, hayTexto: Boolean): Boolean =
        leyendo && permitida && hayTexto

    /**
     * Alto del área de texto de la revisión cuando ocupa el lugar de las teclas: lo que miden las
     * teclas menos el mensaje y la fila de botones, para que el teclado no cambie de alto.
     */
    fun altoRevision(alturaTeclas: Int, fijo: Int, minimo: Int): Int = maxOf(minimo, alturaTeclas - fijo)

    /** Alto estimado de las teclas antes de haberlas medido (5 filas con su separación). */
    fun alturaEstimada(medidas: ProporcionesTeclado): Int =
        medidas.alturaNumeros + 4 * medidas.altura + 5 * medidas.separacionVertical
}

/** v0.2.3 · B: estados de la animación de voz. */
internal enum class EstadoVoz { PREPARANDO, ESCUCHANDO, TRANSCRIBIENDO, LEYENDO }

/**
 * v0.2.4: cómo acabó la lectura de lo copiado, según el último mensaje de LectorLocal.
 * En todos los casos el texto se borra y vuelven las teclas; solo cambia el aviso.
 */
internal enum class FinLectura {
    /** Terminó de leer, o dejó de estar permitida (sin aviso). */
    TERMINADA,
    /** Otra app (una llamada, música) tomó el audio. */
    PAUSA,
    /** El audio estaba ocupado al empezar. */
    OCUPADO,
    /** No hay voz local, el lector de Android falló o no pudo leer. */
    FALLO;

    companion object {
        // Mismos textos que escribe LectorLocal (en español o, v0.2.10, en inglés).
        const val TERMINADA_ES = "Lectura terminada"
        const val TERMINADA_EN = "Reading finished"
        const val PAUSA_ES = "Pausa · Reanudar desde esta frase"
        const val PAUSA_EN = "Paused · Resume from this sentence"
        const val OCUPADO_ES = "Audio ocupado"
        const val OCUPADO_EN = "Audio busy"
        val terminada get() = Interfaz.t(TERMINADA_ES, TERMINADA_EN)
        val pausa get() = Interfaz.t(PAUSA_ES, PAUSA_EN)
        val ocupado get() = Interfaz.t(OCUPADO_ES, OCUPADO_EN)

        fun de(ultimo: String): FinLectura = when {
            ultimo.isEmpty() || ultimo == TERMINADA_ES || ultimo == TERMINADA_EN -> TERMINADA
            ultimo.startsWith("Pausa") || ultimo.startsWith("Paused") -> PAUSA
            ultimo == OCUPADO_ES || ultimo == OCUPADO_EN -> OCUPADO
            else -> FALLO
        }
    }
}

/** Cuenta pura de la animación: alto de cada barra entre 0 y 1, sin asignar memoria. */
internal object OndaVoz {
    const val BARRAS = 23
    private const val MINIMO = .08f

    /**
     * [nivel]: voz suavizada (0 a 1). [fase]: tiempo en segundos. [quieta]: el sistema pidió quitar
     * animaciones; entonces la figura no depende del tiempo ni de la voz.
     */
    fun altura(indice: Int, estado: EstadoVoz, nivel: Float, fase: Float, quieta: Boolean): Float {
        val centro = (BARRAS - 1) / 2f
        val distancia = abs(indice - centro) / centro // 0 en el centro, 1 en los bordes
        val forma = cos(distancia * PI.toFloat() / 2f).coerceAtLeast(0f) // campana suave
        if (quieta) return (MINIMO + .35f * forma).coerceIn(MINIMO, 1f)
        val valor = when (estado) {
            EstadoVoz.PREPARANDO -> MINIMO + .12f * forma * (.5f + .5f * sin(fase * 2.4f))
            EstadoVoz.ESCUCHANDO -> {
                val ola = .55f + .45f * sin(fase * 7f + indice * .62f)
                MINIMO + (.10f + .82f * nivel.coerceIn(0f, 1f)) * forma * ola
            }
            // v0.2.4: leyendo lo copiado; onda suave y lenta, sin micrófono.
            EstadoVoz.LEYENDO -> {
                val ola = .5f + .5f * sin(fase * 1.6f - indice * .35f)
                MINIMO + (.08f + .22f * ola) * forma
            }
            EstadoVoz.TRANSCRIBIENDO -> {
                // Un brillo recorre las barras: «estoy escribiendo lo que dijiste».
                val posicion = (fase * .9f) % 1f * (BARRAS + 6) - 3
                val cerca = (1f - abs(indice - posicion) / 3f).coerceAtLeast(0f)
                MINIMO + .10f * forma + .30f * cerca
            }
        }
        return valor.coerceIn(MINIMO, 1f)
    }

    /** Opacidad de cada barra: más brillante en el centro. */
    fun opacidad(indice: Int): Float {
        val centro = (BARRAS - 1) / 2f
        return 1f - .55f * abs(indice - centro) / centro
    }

    /** Suavizado del nivel de voz por cuadro, para que la figura no tiemble. */
    fun suavizar(anterior: Float, nuevo: Float): Float {
        val factor = if (nuevo > anterior) .35f else .12f
        return anterior + (nuevo.coerceIn(0f, 1f) - anterior) * factor
    }
}
