package com.titanskeyboard.keyboard.guia

import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.provider.Settings

/**
 * v0.2.12 · Guía de pantalla · Ajustes, en el mismo archivo privado del teclado («titans_keyboard»,
 * excluido de las copias de seguridad como el resto).
 *
 * - [guiaEncendida]: el interruptor de la app (1.2.0: APAGADO de fábrica; se enciende pasando por «¿Seguro?»).
 *   Además hace falta que el usuario encienda a mano el servicio en Accesibilidad de Android ([servicioActivo]);
 *   la app solo abre esa pantalla.
 * - Modo abierto: APAGADO de fábrica. Solo vale si se aceptó el aviso EN ESTA versión «mayor.menor»
 *   ([ReglasModoAbierto.versionMayor]); al actualizar a otra (p. ej. 1.2 → 1.3) vuelve a estar apagado hasta aceptar.
 * - 1.2.0 · [migrar]: una sola vez, al actualizar desde la 1.1.x (o en una instalación nueva), apaga el interruptor
 *   de la guía, olvida su aviso y apaga el Modo abierto, porque la guía ahora puede tocar. El servicio de
 *   Accesibilidad de Android no se toca.
 * - 1.3.0 · también una sola vez: «Escuchar entre tareas» y el Modo abierto quedan apagados al actualizar.
 * - [avisoGuiaVisto]: el aviso de la primera vez (el texto de la pantalla va a la IA conectada).
 * - [paquetesExtra]: apps que el usuario añade a la lista de no leer (Modo seguro).
 */
class AjustesGuia(private val preferencias: SharedPreferences) {
    constructor(contexto: Context) : this(contexto.getSharedPreferences(ARCHIVO, Context.MODE_PRIVATE))

    init {
        migrar()
    }

    /**
     * 1.2.0 · Migración de una sola vez (clave [MIGRADO_120]): la guía de la 1.1.x solo señalaba; la de la 1.2.0
     * puede tocar. Quien la tenía encendida debe volver a pasar por la ventana «¿Seguro?» con el texto nuevo.
     * Apaga el interruptor de la app (no el servicio de Accesibilidad), olvida el aviso visto y apaga el Modo
     * abierto. Devuelve verdadero si migró ahora.
     */
    fun migrar(): Boolean {
        val ahora130 = migrar130()
        if (preferencias.getBoolean(MIGRADO_120, false)) return ahora130
        preferencias.edit()
            .putBoolean(GUIA, false)
            .putBoolean(AVISO, false)
            .putBoolean(ABIERTO, false)
            .remove(ACEPTO)
            .putBoolean(MIGRADO_120, true)
            .apply()
        return true
    }

    /**
     * 1.3.0 · Migración de una sola vez (clave [MIGRADO_130]): «Escuchar entre tareas» (el micrófono abierto entre
     * tareas) queda APAGADO al llegar a la 1.3.0, pase lo que pase con lo guardado, y el Modo abierto también: se
     * vuelve a encender pasando por su «¿Seguro?» o su aviso. El interruptor de la guía, su aviso y el servicio de
     * Accesibilidad no se tocan (la guía de la 1.2.0 ya pedía ese «¿Seguro?» con lo que puede hacer).
     * Devuelve verdadero si migró ahora.
     */
    private fun migrar130(): Boolean {
        if (preferencias.getBoolean(MIGRADO_130, false)) return false
        preferencias.edit()
            .putBoolean(VIVA, false)
            .putBoolean(ABIERTO, false)
            .remove(ACEPTO)
            .putBoolean(MIGRADO_130, true)
            .apply()
        return true
    }

    var guiaEncendida: Boolean
        get() = preferencias.getBoolean(GUIA, false)
        set(valor) = preferencias.edit().putBoolean(GUIA, valor).apply()

    var avisoGuiaVisto: Boolean
        get() = preferencias.getBoolean(AVISO, false)
        set(valor) = preferencias.edit().putBoolean(AVISO, valor).apply()

    /** La versión «mayor.menor» en que se aceptó el riesgo del Modo abierto (vacío = nunca). */
    val aceptoRiesgoVersion: String get() = preferencias.getString(ACEPTO, "").orEmpty()

    /** Lo guardado en el interruptor, sin mirar la versión. */
    val modoAbiertoGuardado: Boolean get() = preferencias.getBoolean(ABIERTO, false)

    /** ¿Está de verdad encendido el Modo abierto con la versión [versionActual] de la app? */
    fun modoAbierto(versionActual: String): Boolean =
        ReglasModoAbierto.vigente(modoAbiertoGuardado, aceptoRiesgoVersion, versionActual)

    /** Solo desde la pantalla de aviso, después de marcar «Entiendo y acepto el riesgo». */
    fun encenderModoAbierto(versionActual: String) {
        preferencias.edit()
            .putBoolean(ABIERTO, true)
            .putString(ACEPTO, ReglasModoAbierto.versionMayor(versionActual))
            .apply()
    }

    /** Un toque: vuelve al Modo seguro (y para volver a encenderlo hay que aceptar el aviso otra vez). */
    fun apagarModoAbierto() {
        preferencias.edit().putBoolean(ABIERTO, false).remove(ACEPTO).apply()
    }

    var paquetesExtra: Set<String>
        get() = preferencias.getStringSet(EXTRA, emptySet()).orEmpty().toSet()
        set(valor) = preferencias.edit().putStringSet(EXTRA, valor.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()).apply()

    // ---- 1.2.0 · Burbuja de la guía ----

    /** «Burbuja de la guía» (APAGADA de fábrica; se enciende con «¿Seguro?»): se ve con la guía encendida y el teclado escondido. */
    var burbujaGuia: Boolean
        get() = preferencias.getBoolean(BURBUJA, false)
        set(valor) = preferencias.edit().putBoolean(BURBUJA, valor).apply()

    /** Dónde quedó la burbuja (fracción 0..1 de la pantalla; de fábrica a la derecha, un poco arriba del centro). */
    val burbujaX: Float get() = preferencias.getFloat(BURBUJA_X, 1f)
    val burbujaY: Float get() = preferencias.getFloat(BURBUJA_Y, 0.35f)

    fun guardarBurbuja(x: Float, y: Float) {
        preferencias.edit().putFloat(BURBUJA_X, x.coerceIn(0f, 1f)).putFloat(BURBUJA_Y, y.coerceIn(0f, 1f)).apply()
    }

    // ---- 1.3.0 · Modo conversación ----

    /** Cuánto dura como mucho una sesión de la guía (minutos: 5, 10 o 20; 10 de fábrica). */
    var duracionSesionMin: Int
        get() = preferencias.getInt(DURACION, 10).let { if (it in SesionGuia.DURACIONES_MIN) it else 10 }
        set(valor) = preferencias.edit().putInt(DURACION, if (valor in SesionGuia.DURACIONES_MIN) valor else 10).apply()

    /** «Avisos sonoros»: el pip al empezar a escuchar y el pip grave al dejar de escuchar. Encendido de fábrica. */
    var avisosSonoros: Boolean
        get() = preferencias.getBoolean(PIPS, true)
        set(valor) = preferencias.edit().putBoolean(PIPS, valor).apply()

    // ---- 1.3.0 · Oído vivo (modo live) ----

    /**
     * «Escuchar entre tareas»: APAGADO de fábrica (y tras actualizar, ver [migrar]). Encendido, un toque al atajo abre
     * una sesión en la que el teclado escucha solo entre tareas, con la notificación «Guía escuchando» y «Parar».
     * Apagado, todo queda como antes (un toque por tarea). Encenderlo pide «¿Seguro?» en Ajustes.
     */
    var escuchaViva: Boolean
        get() = preferencias.getBoolean(VIVA, false)
        set(valor) = preferencias.edit().putBoolean(VIVA, valor).apply()

    /** Segundos de silencio con el micrófono abierto antes de desconectarse (15, 30 o 60; 30 de fábrica). */
    var silencioVivoSeg: Int
        get() = preferencias.getInt(SILENCIO_VIVO, 30).let { if (it in SesionGuia.SILENCIOS_VIVO_S) it else 30 }
        set(valor) = preferencias.edit().putInt(SILENCIO_VIVO, if (valor in SesionGuia.SILENCIOS_VIVO_S) valor else 30).apply()

    companion object {
        const val BURBUJA = "guia_burbuja"
        const val VIVA = "guia_escucha_viva"
        const val SILENCIO_VIVO = "guia_silencio_vivo_s"
        const val DURACION = "guia_sesion_minutos"
        const val PIPS = "guia_avisos_sonoros"
        const val BURBUJA_X = "guia_burbuja_x"
        const val BURBUJA_Y = "guia_burbuja_y"

        /** Claves que, al cambiar, deben refrescar la burbuja de la guía. */
        val CLAVES_BURBUJA = setOf(BURBUJA, GUIA)

        const val ARCHIVO = "titans_keyboard"
        const val GUIA = "guia_encendida"
        const val AVISO = "guia_aviso_visto"
        const val ABIERTO = "guia_modo_abierto"
        const val ACEPTO = "guia_acepto_riesgo_version"
        const val EXTRA = "guia_paquetes_extra"
        const val MIGRADO_120 = "guia_migrado_1_2_0"
        const val MIGRADO_130 = "guia_migrado_1_3_0"

        /** Claves que, al cambiar, deben refrescar el distintivo «Modo abierto activo». */
        val CLAVES_MODO = setOf(ABIERTO, ACEPTO, GUIA)

        /** La versión de la app instalada (versionName), o vacío. */
        fun versionApp(contexto: Context): String = try {
            contexto.packageManager.getPackageInfo(contexto.packageName, 0).versionName.orEmpty()
        } catch (_: Exception) {
            ""
        }

        /** ¿Está encendido el servicio «Guía de pantalla» en Accesibilidad de Android? */
        fun servicioActivo(contexto: Context): Boolean {
            val lista = Settings.Secure.getString(contexto.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            return ReglasModoAbierto.servicioEnLista(lista, ComponentName(contexto, GuiaAccesibilidad::class.java).flattenToString(),
                contexto.packageName, GuiaAccesibilidad::class.java.name)
        }
    }
}

/** Reglas puras del Modo abierto (se prueban sin teléfono). */
object ReglasModoAbierto {
    /**
     * La versión que cuenta para el aviso del Modo abierto: «mayor.menor». «0.2.12-experimental» → «0.2»;
     * «1.2.0-beta» → «1.2»; «2.0» → «2.0». 1.2.0: antes, desde la 1.0 solo contaba el primer número, y así lo
     * aceptado en la 1.1 seguía valiendo en la 1.2 (que ya puede tocar). Ahora cada versión menor vuelve a pedirlo;
     * un arreglo (1.2.0 → 1.2.1) no.
     */
    fun versionMayor(version: String): String {
        val partes = version.trim().substringBefore('-').substringBefore(' ').split('.').filter { it.isNotEmpty() }
        val primera = partes.firstOrNull()?.takeWhile(Char::isDigit).orEmpty()
        if (primera.isEmpty()) return ""
        val segunda = partes.getOrNull(1)?.takeWhile(Char::isDigit).orEmpty()
        val mayor = primera.trimStart('0').ifEmpty { "0" }
        val menor = segunda.trimStart('0').ifEmpty { "0" }
        return if (segunda.isEmpty()) mayor else "$mayor.$menor"
    }

    fun vigente(guardado: Boolean, aceptado: String, versionActual: String): Boolean {
        if (!guardado || aceptado.isEmpty()) return false
        val mayor = versionMayor(versionActual)
        return mayor.isNotEmpty() && mayor == aceptado
    }

    /** ¿[lista] (ENABLED_ACCESSIBILITY_SERVICES, separada por «:») incluye el servicio? Acepta la forma corta «pkg/.Clase». */
    fun servicioEnLista(lista: String?, completo: String, paquete: String, clase: String): Boolean {
        if (lista.isNullOrBlank()) return false
        val corto = if (clase.startsWith("$paquete.")) "$paquete/" + clase.removePrefix(paquete) else null
        return lista.split(':').any { val e = it.trim(); e.equals(completo, true) || (corto != null && e.equals(corto, true)) }
    }
}
