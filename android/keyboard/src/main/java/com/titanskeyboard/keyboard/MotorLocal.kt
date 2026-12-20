package com.titanskeyboard.keyboard

import android.content.Context

enum class MotorLocal {
    VOSK, WHISPER, CANARY, NEMOTRON;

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
}

data class ResultadoPcm(val texto: String, val confirmado: Boolean)

interface ReconocedorPcm : AutoCloseable {
    fun aceptar(pcm: ShortArray, cantidad: Int): List<ResultadoPcm>
    fun finalizar(vigente: () -> Boolean, entregar: (ResultadoPcm) -> Unit)
}
