package com.titanskeyboard.keyboard

import android.content.Context

enum class MotorLocal {
    /** 1.6.0 · El de fábrica y el único de la APK que se ofrece. */
    CANARY,

    /** 1.6.0 · Ya no se escoge: entra solo si falta memoria para Canary o si no abre. También detecta el idioma. */
    WHISPER,

    /** 1.4.0 · Parakeet TDT 0.6B v3 (descarga opcional). Nunca se guarda en «motor_local»: lo decide [conParakeet]. */
    PARAKEET;

    companion object {
        /**
         * v0.2.10 · Memoria total mínima para usar Canary de fábrica. Canary INT8 pesa unos 207 MB y en el
         * banco de la Fase 03 llegó a unos 600 MiB de memoria; un teléfono vendido como «6 GB» reporta unos
         * 5.5 GB, por eso el corte va en 5.000.000.000 bytes.
         */
        const val MEMORIA_CANARY = 5_000_000_000L

        /** ¿El teléfono tiene memoria de sobra para Canary? Nunca en un teléfono marcado «poca memoria». */
        internal fun memoriaSuficiente(memoriaTotal: Long, pocaMemoria: Boolean) =
            !pocaMemoria && memoriaTotal >= MEMORIA_CANARY

        /** Donde las versiones de antes guardaban el motor escogido. */
        internal const val CLAVE = "motor_local"

        /**
         * 1.6.0 · Canary siempre, en español y en inglés; lo guardado de antes (Vosk, Whisper, Nemotron o nada) pasa a
         * Canary. Solo si el teléfono no tiene memoria para él se usa Whisper, salvo que la persona hubiera escogido
         * Canary a sabiendas ([guardado]): eso se respeta.
         */
        internal fun efectivo(guardado: String?, memoriaSuficiente: Boolean): MotorLocal =
            if (memoriaSuficiente || guardado == CANARY.name) CANARY else WHISPER

        /** Si Canary no abre (sin memoria, biblioteca que no carga…), se prueba Whisper. */
        internal fun respaldo(motor: MotorLocal): MotorLocal? = if (motor == CANARY) WHISPER else null

        /**
         * v0.2.10 (revisión): si Canary ya falló al abrir hace poco, no se vuelve a intentar en cada dictado: se abre
         * directo su respaldo.
         */
        internal fun aAbrir(efectivo: MotorLocal, canaryFallo: Boolean): MotorLocal =
            if (efectivo == CANARY && canaryFallo) WHISPER else efectivo

        /**
         * 1.6.0 · Cuánto se deja descansar a Canary tras un fallo. Antes se reintentaba al volver a escogerlo en Ajustes;
         * ya no hay qué escoger, así que se reintenta solo (casi siempre fue falta de memoria pasajera).
         */
        const val DESCANSO_CANARY_MS = 10 * 60_000L

        /** [fallo] es la hora del último fallo (null: ninguno), con el mismo reloj que [ahora]. */
        internal fun canaryDescansa(fallo: Long?, ahora: Long) = fallo != null && ahora - fallo < DESCANSO_CANARY_MS

        /**
         * 1.3.0 (revisión): qué motor probar después de que [motor] no abrió con [error]. «Motor ocupado» no cambia
         * de motor (es otro aviso): null. Lo demás, el [respaldo].
         */
        internal fun trasFallo(error: Throwable, motor: MotorLocal): MotorLocal? =
            if (error is MotorOcupadoException) null else respaldo(motor)

        /**
         * 1.4.0 · Parakeet (descarga opcional). Cuando está descargado, verificado y encendido en Ajustes
         * ([parakeetActivo]), se usa en español y en inglés (detecta solo el idioma); si no, el motor de siempre.
         */
        internal fun conParakeet(base: MotorLocal, parakeetActivo: Boolean): MotorLocal =
            if (parakeetActivo) PARAKEET else base

        /** 1.4.0 · «Usar Parakeet al dictar» (Ajustes, en «titans_keyboard»). Apagado de fábrica. */
        const val CLAVE_PARAKEET = "usar_parakeet"

        /** 1.4.0 · Cambia cada vez que se instala o borra el modelo (para que el teclado lo vuelva a intentar). */
        const val CLAVE_PARAKEET_MODELO = "parakeet_modelo"

        /** 1.4.0 · Tocar Parakeet en Ajustes, o instalarlo de nuevo, le da otra oportunidad si falló al cargar. */
        internal fun reintentaParakeet(claveCambiada: String?): Boolean =
            claveCambiada == CLAVE_PARAKEET || claveCambiada == CLAVE_PARAKEET_MODELO

        /**
         * 1.4.0 · Memoria total mínima para ofrecer Parakeet (el banco midió ~900 MB de memoria al dictar y un pico
         * de ~1.050 MB). Un teléfono vendido como «8 GB» reporta unos 7,3–7,6 GB: el corte va en 7.000.000.000.
         */
        const val MEMORIA_PARAKEET_TOTAL = 7_000_000_000L

        /** 1.4.0 · Memoria libre mínima justo antes de cargar Parakeet (el pico medido más ~250 MB de margen). */
        const val MEMORIA_PARAKEET_LIBRE = 1_300_000_000L

        /** 1.4.0 · ¿El teléfono puede tener Parakeet? (memoria total; nunca en un teléfono de «poca memoria»). */
        fun parakeetCabe(memoriaTotal: Long, pocaMemoria: Boolean): Boolean =
            !pocaMemoria && memoriaTotal >= MEMORIA_PARAKEET_TOTAL

        /** 1.4.0 · ¿Hay memoria libre ahora mismo para cargar Parakeet? Si no, se dicta con el motor de siempre. */
        fun parakeetCargaAhora(memoriaTotal: Long, pocaMemoria: Boolean, libre: Long, bajoUmbral: Boolean): Boolean =
            parakeetCabe(memoriaTotal, pocaMemoria) && !bajoUmbral && libre >= MEMORIA_PARAKEET_LIBRE

        /** Memoria total del teléfono y si Android lo marca como de poca memoria. */
        fun memoria(contexto: Context): Pair<Long, Boolean> = try {
            val gestor = contexto.getSystemService(android.app.ActivityManager::class.java)
            val info = android.app.ActivityManager.MemoryInfo()
            gestor.getMemoryInfo(info)
            info.totalMem to gestor.isLowRamDevice
        } catch (_: Throwable) {
            0L to true
        }

        fun memoriaSuficiente(contexto: Context): Boolean = memoria(contexto).let { memoriaSuficiente(it.first, it.second) }

        /** 1.6.0 · El motor de siempre (sin contar Parakeet) para este teléfono. */
        fun leer(contexto: Context): MotorLocal = efectivo(
            contexto.getSharedPreferences("titans_keyboard", Context.MODE_PRIVATE).getString(CLAVE, null), memoriaSuficiente(contexto),
        )
    }
}

/** Implementado únicamente por la aplicación autónoma. */
interface MotoresLocales {
    fun abrir(motor: MotorLocal, idioma: String): ReconocedorPcm

    /** 1.4.0 · ¿La app trae el detector de idioma por voz ([DeteccionIdiomaVoz])? Otra app: no. */
    fun detectaIdioma(): Boolean = false

    /**
     * 1.4.0 · Como [abrir], pero el idioma lo decide el detector con el primer tramo de voz ([respaldo] si duda).
     * [alDecidir] se llama una vez, en el hilo del motor, antes de que llegue el texto de ese tramo.
     */
    fun abrirDetectando(motor: MotorLocal, respaldo: String, alDecidir: (Idioma) -> Unit): ReconocedorPcm =
        abrir(motor, respaldo)

    /**
     * 1.4.0 · ¿Parakeet está descargado, verificado, encendido en Ajustes y cabe en este teléfono? Otra app: no.
     * Si es sí, el teclado lo intenta primero; si no abre, sigue con el motor de siempre.
     */
    fun parakeetActivo(): Boolean = false
}

/**
 * 1.4.0 · Parakeet no se abrió por una razón conocida antes de cargarlo: poca memoria libre ([porMemoria]) o el
 * modelo falta, cambió o no pasa la revisión. El teclado sigue con el motor de siempre sin perder lo dictado.
 */
class ParakeetNoDisponibleException(val porMemoria: Boolean) :
    IllegalStateException(if (porMemoria) "Poca memoria para Parakeet" else "Modelo de Parakeet no disponible")

data class ResultadoPcm(val texto: String, val confirmado: Boolean)

interface ReconocedorPcm : AutoCloseable {
    /**
     * 1.4.0 · ¿Puede recibir ya otro bloque de audio atrasado? Al abrir el motor se le entrega de corrido lo dicho
     * mientras cargaba: los que trabajan con una cola corta dicen que no hasta avanzar, para no llenarla.
     */
    fun listoParaMas(): Boolean = true
    fun aceptar(pcm: ShortArray, cantidad: Int): List<ResultadoPcm>
    fun finalizar(vigente: () -> Boolean, entregar: (ResultadoPcm) -> Unit)
}
