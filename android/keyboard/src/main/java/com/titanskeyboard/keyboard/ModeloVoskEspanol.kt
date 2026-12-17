package com.titanskeyboard.keyboard

import android.content.Context
import java.io.File
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model

/** Un host que integre el teclado puede compartir estos archivos; cada uno administra su objeto nativo Model. */
object ModeloVoskEspanol {
    @Synchronized
    fun abrir(context: Context): Model {
        LibVosk.setLogLevel(LogLevel.WARNINGS)
        val original = File(context.filesDir, "vosk-es-small-0.42")
        val reparado = File(context.filesDir, "vosk-es-small-0.42-reparado")
        val destino = if (File(reparado, ".listo").isFile) reparado else original
        try {
            preparar(context, destino, forzar = false)
            return Model(destino.absolutePath)
        } catch (_: java.io.IOException) {
            // Reponer desde los recursos empaquetados sin borrar el directorio que podría usar otro host.
            preparar(context, reparado, forzar = true)
            return Model(reparado.absolutePath)
        }
    }

    private fun preparar(context: Context, destino: File, forzar: Boolean) {
        val listo = File(destino, ".listo")
        if (!forzar && listo.isFile && listOf("am/final.mdl", "graph/Gr.fst", "graph/HCLr.fst").all {
            val archivo = File(destino, it)
            archivo.isFile && context.assets.open("vosk-es/$it").use { origen -> archivo.length() == origen.available().toLong() }
        }) return
        copiar(context, "vosk-es", destino)
        listo.writeText("ok")
    }

    private fun copiar(context: Context, ruta: String, destino: File) {
        val hijos = context.assets.list(ruta).orEmpty()
        if (hijos.isEmpty()) {
            destino.parentFile?.mkdirs()
            context.assets.open(ruta).use { input ->
                destino.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
            }
        } else {
            hijos.forEach { hijo -> copiar(context, "$ruta/$hijo", File(destino, hijo)) }
        }
    }
}
