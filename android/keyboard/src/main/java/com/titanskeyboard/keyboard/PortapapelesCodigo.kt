package com.titanskeyboard.keyboard

import android.content.ClipDescription
import android.content.ClipboardManager

/**
 * 1.2.0 · Única lectura del portapapeles para el chip «Pegar código». La llama el servicio solo con el teclado
 * visible en un campo permitido (ver [ReglasAutollenado.chipCodigo]). Primero mira solo la descripción (hora y
 * marca de privado); el texto se lee únicamente si pasa eso. No guarda nada, no escribe registros y no pasa por
 * IA, memoria de escritura, corrector ni historial: devuelve el código y cuánto le queda, o null.
 */
internal object PortapapelesCodigo {
    fun leer(gestor: ClipboardManager, ahoraPared: Long, ahoraArranque: Long): Pair<String, Long>? {
        val descripcion = try { gestor.primaryClipDescription } catch (_: RuntimeException) { null } ?: return null
        if (sensible(descripcion) || !CodigoCopiado.vigente(descripcion.timestamp, ahoraPared, ahoraArranque)) return null
        val clip = try { gestor.primaryClip } catch (_: RuntimeException) { null } ?: return null
        val datos = clip.description ?: return null
        val texto = if (clip.itemCount == 1) clip.getItemAt(0)?.text else null
        val codigo = CodigoCopiado.extraer(texto, sensible(datos), datos.timestamp, ahoraPared, ahoraArranque) ?: return null
        val restante = CodigoCopiado.restante(datos.timestamp, ahoraPared, ahoraArranque) ?: return null
        return codigo to restante
    }

    /** Valor de ClipDescription.EXTRA_IS_SENSITIVE (Android 13); los gestores y muchas apps lo ponen en claves. */
    private fun sensible(descripcion: ClipDescription): Boolean =
        descripcion.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true
}
