package com.titanskeyboard.keyboard

import android.content.Context

enum class MotorLocal {
    VOSK, WHISPER, CANARY, NEMOTRON,

    /** 1.4.0 · Parakeet TDT 0.6B v3 (descarga opcional). Nunca se guarda en «motor_local»: lo decide [conParakeet]. */
    PARAKEET;

    fun guardar(contexto: Context) {
        preferencias(contexto).edit().putString("motor_local", name).apply()
    }

    companion object {
        internal fun de(valor: String?) = entries.firstOrNull { it.name == valor } ?: VOSK

        /** El de fábrica hasta la v0.2.9 (y el respaldo de Canary): Vosk; Whisper si Vosk no carga (16 KiB). */
        internal fun predeterminado(pagina: Long) = if (pagina > 4096L) WHISPER else VOSK

        fun predeterminado() = predeterminado(pagina())

        /**
         * v0.2.10 · Memoria total mínima para usar Canary de fábrica. Canary INT8 pesa unos 207 MB y en el
         * banco de la Fase 03 llegó a unos 600 MiB de memoria; un teléfono vendido como «6 GB» reporta unos
         * 5.5 GB, por eso el corte va en 5.000.000.000 bytes.
         */
        const val MEMORIA_CANARY = 5_000_000_000L

        /** ¿El teléfono tiene memoria de sobra para Canary? Nunca en un teléfono marcado «poca memoria». */
        internal fun memoriaSuficiente(memoriaTotal: Long, pocaMemoria: Boolean) =
            !pocaMemoria && memoriaTotal >= MEMORIA_CANARY

        /**
         * v0.2.10 · El motor de fábrica. Solo una instalación NUEVA con memoria de sobra empieza con Canary
         * (el más exacto en el banco de español: 30,2 % de error contra 47,5 % de Vosk). Quien ya tenía la app
         * sigue con lo de antes, aunque nunca haya escogido motor.
         */
        internal fun deFabrica(pagina: Long, memoriaTotal: Long, pocaMemoria: Boolean, instalacionNueva: Boolean) =
            if (instalacionNueva && memoriaSuficiente(memoriaTotal, pocaMemoria)) CANARY else predeterminado(pagina)

        /**
         * v0.2.10 · El motor que de verdad se abre. Vosk solo entiende español: con el teclado en inglés se usa
         * Canary (si hay memoria) o Whisper, que sí entienden inglés. Sin la app autónoma ([hayProveedor]
         * falso) solo existe Vosk.
         *
         * 1.3.0 · «Motor para español»: en español, [espanol] AUTOMATICO (el de fábrica) usa Canary si el
         * teléfono tiene memoria de sobra. En un banco de pruebas de dictado (no incluido en el repositorio; voces
         * sintéticas a 1,0×–1,5×) Canary se equivocó en el 12,3 % de las palabras contra el 26,3 % de Whisper base.
         * Ojo: ese Whisper es el de sherpa-onnx (INT8), no el whisper.cpp Q5_1 de la app, así que la comparación es
         * aproximada (en el banco anterior de PC, con voz humana: Canary 30,2 %, Whisper 49,7 %, Vosk 47,5 %).
         * Sin memoria, o con ELEGIDO, manda «Motor local».
         * En inglés nada cambia: siempre manda «Motor local».
         */
        internal fun efectivo(
            elegido: MotorLocal,
            idioma: String,
            memoriaSuficiente: Boolean,
            hayProveedor: Boolean,
            espanol: MotorEspanol = MotorEspanol.AUTOMATICO,
        ): MotorLocal =
            when {
                !hayProveedor -> VOSK
                idioma == "es" && espanol == MotorEspanol.AUTOMATICO && memoriaSuficiente -> CANARY
                elegido == VOSK && idioma == "en" -> if (memoriaSuficiente) CANARY else WHISPER
                else -> elegido
            }

        /**
         * v0.2.10 · Si Canary no abre (sin memoria, biblioteca que no carga…), se prueba este. El de antes
         * (Vosk), salvo en inglés o en teléfonos donde Vosk no carga: ahí Whisper.
         *
         * 1.3.0: si la persona escogió Whisper o Vosk en «Motor local» ([guardado]) y Canary llegó por
         * «Motor para español», el respaldo es su motor (Vosk solo donde carga; nunca en inglés).
         */
        internal fun respaldo(motor: MotorLocal, idioma: String, pagina: Long, guardado: MotorLocal? = null): MotorLocal? = when (motor) {
            CANARY -> when {
                guardado == WHISPER -> WHISPER
                guardado == VOSK && idioma != "en" && pagina <= 4096L -> VOSK
                idioma == "en" || pagina > 4096L -> WHISPER
                else -> VOSK
            }
            else -> null
        }

        /**
         * v0.2.10 (revisión): si Canary ya falló al abrir en esta sesión del teclado, no se vuelve a intentar en
         * cada dictado: se abre directo su respaldo. Se reintenta al reiniciar el teclado o al volver a escoger
         * Canary en Ajustes.
         */
        internal fun aAbrir(
            efectivo: MotorLocal, canaryFallo: Boolean, idioma: String, pagina: Long, guardado: MotorLocal? = null,
        ): MotorLocal =
            if (efectivo == CANARY && canaryFallo) respaldo(CANARY, idioma, pagina, guardado) ?: CANARY else efectivo

        /**
         * 1.3.0 (revisión): qué motor probar después de que [motor] no abrió con [error]. «Motor ocupado» no cambia
         * de motor (es otro aviso): null. Lo demás, el [respaldo].
         */
        internal fun trasFallo(error: Throwable, motor: MotorLocal, idioma: String, pagina: Long, guardado: MotorLocal?): MotorLocal? =
            if (error is MotorOcupadoException) null else respaldo(motor, idioma, pagina, guardado)

        /** 1.3.0 (revisión): cambiar «Motor local» o «Motor para español» en Ajustes le da otra oportunidad a Canary. */
        internal fun reintentaCanary(claveCambiada: String?): Boolean =
            claveCambiada == "motor_local" || claveCambiada == MotorEspanol.CLAVE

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

        /** Instalación nueva: Android dice que se instaló y se actualizó por última vez a la misma hora. */
        private fun instalacionNueva(contexto: Context): Boolean = try {
            @Suppress("DEPRECATION")
            val info = contexto.packageManager.getPackageInfo(contexto.packageName, 0)
            info.firstInstallTime == info.lastUpdateTime
        } catch (_: Throwable) {
            false
        }

        /** Tamaño de página de memoria del teléfono, en bytes (4096 o 16384). */
        fun pagina(): Long = try {
            android.system.Os.sysconf(android.system.OsConstants._SC_PAGESIZE)
        } catch (_: Throwable) {
            4096L
        }

        /**
         * M-3 (v0.2.1): Vosk trae una biblioteca alineada a 4 KiB y no carga en teléfonos con páginas
         * más grandes. Ahí no se ofrece en Ajustes. Los demás motores no dependen de esto.
         */
        fun seleccionable(motor: MotorLocal, pagina: Long): Boolean = motor != VOSK || pagina <= 4096L

        /**
         * La elección guardada se respeta siempre. Sin elección, v0.2.10 decide el de fábrica una sola vez
         * ([deFabrica]) y lo guarda, para que no cambie solo con la próxima actualización.
         */
        fun leer(contexto: Context): MotorLocal {
            val preferencias = preferencias(contexto)
            return guardadoOFabrica(preferencias.getString("motor_local", null)) {
                val (total, poca) = memoria(contexto)
                deFabrica(pagina(), total, poca, instalacionNueva(contexto)).also {
                    preferencias.edit().putString("motor_local", it.name).apply()
                }
            }
        }

        /** Lo guardado manda siempre; solo sin nada válido guardado se calcula (y guarda) el de fábrica. */
        internal inline fun guardadoOFabrica(preferido: String?, fabrica: () -> MotorLocal): MotorLocal =
            entries.firstOrNull { it.name == preferido } ?: fabrica()

        private fun preferencias(contexto: Context) =
            contexto.getSharedPreferences("titans_keyboard", Context.MODE_PRIVATE)
    }
}

/**
 * 1.3.0 · «Motor para español» (Ajustes). AUTOMATICO (de fábrica): Canary en español si el teléfono tiene memoria
 * de sobra; si no, el de «Motor local». ELEGIDO: en español también manda «Motor local». No toca el inglés.
 */
enum class MotorEspanol {
    AUTOMATICO, ELEGIDO;

    fun guardar(contexto: Context) {
        contexto.getSharedPreferences("titans_keyboard", Context.MODE_PRIVATE).edit().putString(CLAVE, name).apply()
    }

    companion object {
        const val CLAVE = "motor_espanol"

        /** Cualquier valor desconocido o ausente es AUTOMATICO: así quien ya tenía Whisper pasa a Canary sin tocar nada. */
        internal fun de(valor: String?) = entries.firstOrNull { it.name == valor } ?: AUTOMATICO

        fun leer(contexto: Context): MotorEspanol =
            de(contexto.getSharedPreferences("titans_keyboard", Context.MODE_PRIVATE).getString(CLAVE, null))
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
