package com.titanskeyboard.keyboard

import android.app.ActivityManager
import android.content.Context

/** 1.6.0 · Las voces propias que hablan en el teléfono, sin Internet. El [id] es lo que se guarda en los ajustes. */
enum class VozTitans(
    val id: String, val nombre: String, val mujer: Boolean,
    /** 1.6.0 · Cuánto más de prisa habla en «Rápido». */
    val rapido: Float,
) {
    ATLAS("atlas", "Atlas", false, 1.12f),
    PROMETEO("prometeo", "Prometeo", false, 1.12f),
    ARIA("aria", "Aria", true, 1.10f),
    DESTINNY("destinny", "Destinny", true, 1.10f);

    companion object {
        /** En «titans_keyboard». Sin valor: [DE_FABRICA]. */
        const val CLAVE = "voz_titans"
        /** 1.6.0 · «Rápido» encendido. Sin valor (de fábrica): «Normal». */
        const val CLAVE_RAPIDO = "voz_titans_rapido"
        /** 1.6.0 · Milisegundos que tardó en empezar la última lectura. Solo el número. */
        const val CLAVE_TARDO = "voz_titans_tardo"
        /** 1.6.0 · Milisegundos de silencio entre el primer trozo y el segundo de esa lectura. Solo el número. */
        const val CLAVE_PAUSA = "voz_titans_pausa"
        /** 1.6.0 · La que viene puesta (también para quien tenía «La del teléfono»). */
        val DE_FABRICA = ARIA
        fun de(id: String?): VozTitans = entries.find { it.id == id } ?: DE_FABRICA
    }
}

/**
 * Audio PCM de 16 bits little-endian, solo en memoria (nunca a archivo ni caché). [frecuencia] en Hz;
 * [canales] 1 o 2. 1.6.0 · [creadoMs]: lo que costó crearlo en el teléfono; 0 si no se sabe.
 */
class AudioVoz(val pcm: ByteArray, val frecuencia: Int, val canales: Int, val creadoMs: Long = 0) {
    // Nunca muestra el audio (por si alguien imprime el objeto).
    override fun toString() = "AudioVoz(${pcm.size} bytes, $frecuencia Hz, $canales canal(es))"
}

/** Lo que se dice de la voz Titans mientras lee. Nada: lee la del teléfono. */
enum class VozLectura {
    /** Se está preparando (la primera vez tarda más). */
    TITANS_PREPARANDO,
    TITANS,
    /** Siguió la voz del teléfono porque la voz Titans no pudo. */
    TITANS_FALLO,
}

/**
 * 1.6.0 · Lo que la app que aloja el teclado sabe hacer con las voces Titans. El teclado no conoce el motor: solo pide el
 * audio de un trozo de texto. Todo se llama desde el hilo principal, menos [acelerar].
 */
interface VocesTitans {
    /** ¿Esta APK trae las voces? */
    fun disponibles(): Boolean

    /** Hay memoria y el motor no viene fallando. */
    fun puede(): Boolean

    /** Parte el texto como mejor le suena al modelo. */
    fun partir(texto: String): List<String>

    /**
     * Pide el audio de [texto] (el trozo [numero] de la lectura). [alTerminar] llega después, una sola vez y en el hilo
     * principal: el audio, o null si no se pudo. Al cancelar ya no llega.
     */
    fun pedir(voz: VozTitans, texto: String, numero: Int, alTerminar: (AudioVoz?) -> Unit): CancelarNube

    /** Más rápida o más lenta sin cambiar el tono. Pesado: nunca en el hilo principal. */
    fun acelerar(audio: AudioVoz, velocidad: Float): AudioVoz

    /** Suelta el modelo de la memoria. */
    fun soltar()
}

/** La Application que trae voces Titans. */
interface ConVocesTitans { val vocesTitans: VocesTitans? }

/** Cuándo habla una voz Titans, en un solo lugar y comprobable sin teléfono. */
object ReglasVozTitans {
    /** Memoria libre mínima para abrir el modelo (unos 80 MB en disco y varias veces más al trabajar). */
    const val MEMORIA_LIBRE = 500L * 1024 * 1024

    /** La escogida en Ajustes (o la de fábrica), si esta APK trae las voces. */
    fun elegida(guardada: String?, disponibles: Boolean): VozTitans? = if (disponibles) VozTitans.de(guardada) else null

    /** La que va a sonar, o null para la del teléfono: solo en español, con memoria y sin fallos seguidos. */
    fun paraLeer(elegida: VozTitans?, idioma: Idioma, puede: () -> Boolean): VozTitans? =
        elegida?.takeIf { idioma == Idioma.ES && puede() }

    /**
     * 1.6.0 · A qué velocidad suena: la de lectura (0,75 a 1,5) por la de la voz, en una sola pasada. La del teléfono no pasa
     * por aquí.
     */
    fun ritmo(voz: VozTitans, lectura: Float, rapido: Boolean): Float = if (rapido) lectura * voz.rapido else lectura

    fun de(contexto: Context): VocesTitans? = (contexto.applicationContext as? ConVocesTitans)?.vocesTitans

    fun elegida(contexto: Context): VozTitans? = elegida(
        contexto.getSharedPreferences("titans_keyboard", Context.MODE_PRIVATE).getString(VozTitans.CLAVE, null),
        de(contexto)?.disponibles() == true,
    )

    fun guardar(contexto: Context, voz: VozTitans) =
        contexto.getSharedPreferences("titans_keyboard", Context.MODE_PRIVATE).edit().putString(VozTitans.CLAVE, voz.id).apply()

    fun hayMemoria(contexto: Context): Boolean = try {
        val info = ActivityManager.MemoryInfo()
        contexto.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
        !info.lowMemory && info.availMem >= MEMORIA_LIBRE
    } catch (_: RuntimeException) {
        false
    }

    /** 1.6.0 · Android dice que anda sin memoria: el modelo abierto y sin usar se suelta. */
    fun faltaMemoria(contexto: Context): Boolean = try {
        val info = ActivityManager.MemoryInfo()
        contexto.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
        info.lowMemory
    } catch (_: RuntimeException) {
        false
    }

    /**
     * Antes de abrir el micrófono: se calla lo que esté leyendo, para no grabarse. [soltar]: además deja libre la memoria
     * (el dictado la necesita). En una conversación no, porque la voz vuelve enseguida.
     */
    fun alEscuchar(contexto: Context, soltar: Boolean) {
        LectorLocal.callarTitans()
        if (soltar) de(contexto)?.soltar()
    }
}
