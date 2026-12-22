package com.titanskeyboard.keyboard

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.speech.tts.TextToSpeech
import android.widget.TextView

/**
 * 1.4.0 · Cuando «Escuchar» no encuentra voz: decirlo claro en el idioma del teléfono («No hay voz en español
 * instalada») y ofrecer «Instalar voz», que abre la pantalla de Android para bajar los datos de voz.
 * Sin permisos nuevos: solo abre pantallas del sistema. No se escribe nada en registros.
 */
object VozInstalada {
    // Los textos que escribe LectorLocal (en español o en inglés, según el teléfono); por ellos se sabe el motivo.
    const val SIN_ES_ES = "No hay voz en español instalada"
    const val SIN_ES_EN = "No Spanish voice is installed"
    const val SIN_EN_ES = "No hay voz en inglés instalada"
    const val SIN_EN_EN = "No English voice is installed"

    /** El aviso para [idioma] en el idioma de las pantallas. */
    fun sinVoz(idioma: Idioma): String =
        if (idioma == Idioma.ES) Interfaz.t(SIN_ES_ES, SIN_ES_EN) else Interfaz.t(SIN_EN_ES, SIN_EN_EN)

    /** ¿El mensaje dice que falta la voz? Devuelve de qué idioma (null: es otro mensaje). */
    fun idiomaSinVoz(texto: CharSequence?): Idioma? {
        val t = texto?.toString() ?: return null
        return when {
            t.startsWith(SIN_ES_ES) || t.startsWith(SIN_ES_EN) -> Idioma.ES
            t.startsWith(SIN_EN_ES) || t.startsWith(SIN_EN_EN) -> Idioma.EN
            else -> null
        }
    }

    /** El aviso del teclado (recurso) para un fallo de lectura con su último mensaje. */
    fun aviso(ultimo: String): Int = when (idiomaSinVoz(ultimo)) {
        Idioma.ES -> R.string.tk_voz_falta_es
        Idioma.EN -> R.string.tk_voz_falta_en
        null -> R.string.tk_lectura_fallo
    }

    /** Los avisos del teclado junto a los que sale el botón «Instalar voz». */
    val AVISOS: Set<Int> get() = setOf(R.string.tk_voz_falta_es, R.string.tk_voz_falta_en, R.string.tk_lectura_fallo)

    /** Las pantallas que se prueban, en orden: instalar datos de voz, ajustes de texto a voz, Ajustes de Android. */
    val DESTINOS = listOf(
        TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA,
        "com.android.settings.TTS_SETTINGS",
        android.provider.Settings.ACTION_SETTINGS,
    )

    /**
     * Abre la primera pantalla que Android sepa atender. Nunca se cae: si ninguna responde, devuelve falso.
     * [abrir] se inyecta en las pruebas; en el teléfono es `startActivity`.
     */
    fun abrirInstalar(contexto: Context, abrir: (Intent) -> Unit = contexto::startActivity): Boolean {
        for (accion in DESTINOS) {
            try {
                abrir(Intent(accion).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return true
            } catch (_: ActivityNotFoundException) {
                // la siguiente
            } catch (_: SecurityException) {
                // la siguiente
            } catch (_: RuntimeException) {
                // la siguiente
            }
        }
        return false
    }

    /**
     * Panel de Revisión: si el mensaje dice que falta la voz, se le agrega «Toca aquí para instalarla» y tocarlo
     * abre la pantalla de Android. El toque solo hace algo mientras el mensaje siga diciendo eso.
     */
    fun ofrecer(mensaje: TextView, texto: String) {
        if (idiomaSinVoz(texto) == null) return
        mensaje.text = texto + " · " + Interfaz.t("Toca aquí para instalarla", "Tap here to install one")
        mensaje.setOnClickListener { vista ->
            if (idiomaSinVoz((vista as TextView).text) != null) abrirInstalar(vista.context)
        }
    }

    /** Una voz instalada en el teléfono, sin lo de Android (para filtrar y probar sin teléfono). */
    data class Opcion(val nombre: String, val lengua: String, val pais: String, val pideRed: Boolean, val sinInstalar: Boolean)

    /** Solo voces locales e instaladas del idioma, ordenadas por nombre (igual que LectorLocal.voces). */
    fun locales(voces: Collection<Opcion>, idioma: Idioma): List<Opcion> {
        val codigo = idioma.name.lowercase()
        return voces.filter { it.lengua == codigo && !it.pideRed && !it.sinInstalar }.sortedBy { it.nombre }
    }

    /** La clave con que LectorLocal guarda la voz elegida para [idioma] (en «titans_keyboard»). */
    fun clave(idioma: Idioma): String = "voz_" + idioma.name
}
