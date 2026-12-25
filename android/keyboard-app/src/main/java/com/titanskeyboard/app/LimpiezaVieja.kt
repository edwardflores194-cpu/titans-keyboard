package com.titanskeyboard.app

import android.content.Context
import com.titanskeyboard.keyboard.MotorLocal
import java.io.File

/**
 * 1.6.0 · Lo que dejaron en el teléfono las opciones que ya no existen: los modelos de Vosk y Nemotron (que nadie podría
 * borrar desde la app) y sus ajustes. Solo nombres fijos dentro de las carpetas privadas de esta app. Se puede repetir.
 */
internal object LimpiezaVieja {
    /** En `filesDir`: lo que Vosk copiaba de la APK. */
    val VOSK = listOf("vosk-es-small-0.42", "vosk-es-small-0.42-reparado")
    /** En `noBackupFilesDir`: el Nemotron importado desde el Laboratorio, entero o a medias. */
    val NEMOTRON = listOf("sherpa-onnx-nemotron-3.5-asr-streaming-0.6b-560ms-int8-2026-06-11", "nemotron-en-preparacion")
    /** En «titans_keyboard»: «Motor para español» y las voces del teléfono escogidas a mano. */
    val AJUSTES = listOf("motor_espanol", "voz_ES", "voz_EN")
    /** En «titans_nube»: la «Voz mejorada». */
    val NUBE = listOf("voz_mejorada", "voz_modelo", "voz_nombre")

    fun carpetas(files: File, sinRespaldo: File) {
        VOSK.forEach { File(files, it).deleteRecursively() }
        NEMOTRON.forEach { File(sinRespaldo, it).deleteRecursively() }
    }

    /** ¿Se olvida el motor guardado? Solo se conserva Canary: ver [MotorLocal]. */
    fun olvidaMotor(guardado: String?) = guardado != null && guardado != MotorLocal.CANARY.name

    fun hacer(contexto: Context) {
        val teclado = contexto.getSharedPreferences("titans_keyboard", Context.MODE_PRIVATE)
        teclado.edit().apply {
            AJUSTES.forEach(::remove)
            if (olvidaMotor(teclado.getString("motor_local", null))) remove("motor_local")
        }.apply()
        contexto.getSharedPreferences("titans_nube", Context.MODE_PRIVATE).edit().apply { NUBE.forEach(::remove) }.apply()
        carpetas(contexto.filesDir, contexto.noBackupFilesDir)
    }
}
