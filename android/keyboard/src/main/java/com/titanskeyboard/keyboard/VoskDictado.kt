package com.titanskeyboard.keyboard

import android.content.Context
import org.json.JSONObject
import org.vosk.Recognizer

object VoskDictado {
    fun abrir(contexto: Context): ReconocedorPcm {
        val modelo = ModeloVoskEspanol.abrir(contexto)
        val reconocedor = try {
            Recognizer(modelo, 16000f)
        } catch (error: Throwable) {
            modelo.close()
            throw error
        }
        return object : ReconocedorPcm {
            override fun aceptar(pcm: ShortArray, cantidad: Int): List<ResultadoPcm> =
                if (reconocedor.acceptWaveForm(pcm, cantidad)) {
                    listOf(ResultadoPcm(JSONObject(reconocedor.result).optString("text"), true))
                } else {
                    listOf(ResultadoPcm(JSONObject(reconocedor.partialResult).optString("partial"), false))
                }

            override fun finalizar(vigente: () -> Boolean, entregar: (ResultadoPcm) -> Unit) {
                if (vigente()) entregar(ResultadoPcm(JSONObject(reconocedor.finalResult).optString("text"), true))
            }

            override fun close() {
                try { reconocedor.close() } finally { modelo.close() }
            }
        }
    }
}
