package com.titanskeyboard.keyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.util.LruCache
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * v0.2.9 · Miniaturas quietas y livianas de «Mis GIFs»: el primer cuadro, decodificado en segundo plano y
 * ya reducido (nunca el GIF entero en memoria). Para los mp4 se usa MediaMetadataRetriever. Solo en memoria:
 * no se guarda ninguna miniatura en el disco.
 */
internal class MiniaturasGifs(private val contexto: Context) {
    private val trabajo: ExecutorService get() = TRABAJO
    private val memoria = object : LruCache<String, Bitmap>(6 * 1024 * 1024) {
        override fun sizeOf(clave: String, valor: Bitmap) = valor.allocationByteCount
    }
    @Volatile private var turno = 0L

    fun enMemoria(nombre: String): Bitmap? = memoria.get(nombre)

    /**
     * Pide la miniatura de [archivo] de lado máximo [lado] px; [listo] corre en el hilo principal. [vigente] se
     * consulta justo antes de decodificar: si la casilla ya muestra otro GIF (se deslizó) no se gasta trabajo.
     */
    fun pedir(nombre: String, archivo: File, tipo: TipoGif, lado: Int, vigente: () -> Boolean = { true },
              listo: (Bitmap?) -> Unit) {
        memoria.get(nombre)?.let { listo(it); return }
        val miTurno = turno
        trabajo.execute {
            if (miTurno != turno || !vigente()) return@execute // cancelación barata
            val imagen = try { decodificar(archivo, tipo, lado) } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
            contexto.mainExecutor.execute {
                if (miTurno != turno) return@execute // se olvidó todo mientras tanto (modo privado, campo sensible)
                if (imagen != null) memoria.put(nombre, imagen)
                listo(imagen)
            }
        }
    }

    /** Trabajo de disco corto (leer o quitar de la lista) fuera del hilo principal; [listo] vuelve al principal. */
    fun <T> enSegundoPlano(tarea: () -> T, listo: (T) -> Unit) {
        trabajo.execute {
            val resultado = try { tarea() } catch (_: Exception) { null }
            if (resultado != null) contexto.mainExecutor.execute { listo(resultado) }
        }
    }

    /** Olvida las miniaturas en memoria (y descarta las que estaban en camino). */
    fun olvidar() {
        turno++
        memoria.evictAll()
    }

    private fun decodificar(archivo: File, tipo: TipoGif, lado: Int): Bitmap? {
        if (tipo == TipoGif.MP4) {
            val lector = MediaMetadataRetriever()
            try {
                lector.setDataSource(archivo.absolutePath)
                val ancho = lector.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: lado
                val alto = lector.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: lado
                val (w, h) = ajustar(ancho, alto, lado)
                return lector.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, w, h)
            } finally {
                lector.release()
            }
        }
        val fuente = ImageDecoder.createSource(archivo)
        return ImageDecoder.decodeBitmap(fuente) { decodificador, info, _ ->
            val (w, h) = ajustar(info.size.width, info.size.height, lado)
            decodificador.setTargetSize(w, h)
            decodificador.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decodificador.memorySizePolicy = ImageDecoder.MEMORY_POLICY_LOW_RAM
        }
    }

    companion object {
        /** Un solo hilo para todo el proceso (la vista del teclado se rehace al girar o plegar). */
        private val TRABAJO: ExecutorService by lazy { Executors.newSingleThreadExecutor() }

        /** Tamaño reducido que conserva la proporción y cabe en un cuadro de [lado] px. */
        fun ajustar(ancho: Int, alto: Int, lado: Int): Pair<Int, Int> {
            val a = ancho.coerceAtLeast(1)
            val b = alto.coerceAtLeast(1)
            val escala = minOf(1f, lado.toFloat() / maxOf(a, b))
            return (a * escala).toInt().coerceAtLeast(1) to (b * escala).toInt().coerceAtLeast(1)
        }
    }
}
