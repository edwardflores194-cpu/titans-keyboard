package com.titanskeyboard.keyboard

import java.io.IOException
import java.io.InputStream

/**
 * v0.2.9 (revisión) · Una importación a «Mis GIFs» (Compartir o «Agregar GIF»), separada de la pantalla:
 * corre en su propio hilo y no depende de la actividad que la empezó (si Android la rehace o la cierra, la
 * copia no queda colgada de una instancia muerta). Se puede detener desde otro hilo: por «Atrás»/«Cancelar»
 * o porque se acabó el tiempo; se cierra el archivo que se está leyendo para soltar una lectura trabada.
 * Lógica pura (sin Android) para poder probarla.
 */
class ImportacionGifs(private val almacen: AlmacenGifs, private val fuentes: List<() -> InputStream?>) {
    enum class Fin { NORMAL, CANCELADA, AGOTADA }

    @Volatile var fin: Fin = Fin.NORMAL
        private set
    private val candado = Any()
    private var actual: InputStream? = null

    /** Detiene la importación (la primera razón gana) y cierra el archivo en curso. */
    fun detener(motivo: Fin) {
        require(motivo != Fin.NORMAL)
        val abierto = synchronized(candado) {
            if (fin == Fin.NORMAL) fin = motivo
            actual
        }
        try { abierto?.close() } catch (_: IOException) { } catch (_: RuntimeException) { }
    }

    /** Copia una por una. Lo que no alcanzó por la parada queda como CANCELADO. */
    fun ejecutar(): ResumenGifs {
        val resultados = ArrayList<ResultadoGif>(fuentes.size)
        for (abrir in fuentes) {
            if (fin != Fin.NORMAL) {
                resultados += ResultadoGif.CANCELADO
                continue
            }
            val entrada = try { abrir() } catch (_: Exception) { null }
            if (entrada == null) {
                resultados += ResultadoGif.ERROR
                continue
            }
            val seguir = synchronized(candado) {
                if (fin == Fin.NORMAL) actual = entrada
                fin == Fin.NORMAL
            }
            val resultado = if (!seguir) ResultadoGif.CANCELADO else try {
                almacen.guardar(entrada) { fin == Fin.NORMAL }
            } catch (_: Exception) {
                ResultadoGif.ERROR
            }
            synchronized(candado) { actual = null }
            try { entrada.close() } catch (_: IOException) { } catch (_: RuntimeException) { }
            resultados += if (fin != Fin.NORMAL && resultado == ResultadoGif.ERROR) ResultadoGif.CANCELADO else resultado
        }
        return ResumenGifs(resultados)
    }
}

/** El aviso corto que ve el usuario al terminar (la app pone las palabras). */
enum class AvisoGifs { GUARDADO_UNO, GUARDADOS, YA_ESTABA, NO_GUARDADO, MIXTO, CANCELADO, AGOTADO, NADA }

object AvisosGifs {
    fun de(resumen: ResumenGifs, fin: ImportacionGifs.Fin): AvisoGifs = when {
        fin == ImportacionGifs.Fin.AGOTADA -> AvisoGifs.AGOTADO
        fin == ImportacionGifs.Fin.CANCELADA -> AvisoGifs.CANCELADO
        resumen.resultados.isEmpty() -> AvisoGifs.NADA
        resumen.fallidos == 0 && resumen.guardados == 1 -> AvisoGifs.GUARDADO_UNO
        resumen.fallidos == 0 && resumen.guardados > 1 -> AvisoGifs.GUARDADOS
        resumen.fallidos == 0 -> AvisoGifs.YA_ESTABA
        resumen.guardados == 0 -> AvisoGifs.NO_GUARDADO
        else -> AvisoGifs.MIXTO
    }
}
