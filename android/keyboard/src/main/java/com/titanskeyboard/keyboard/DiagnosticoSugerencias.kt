package com.titanskeyboard.keyboard

import android.content.Context
import android.content.SharedPreferences
import java.util.concurrent.Executors

/**
 * 1.3.0 · Por qué no salió ninguna sugerencia. Solo es un motivo: nunca lleva lo escrito, la app ni el campo.
 * Pública (no `internal`) porque Ajustes, en la app, pone su nombre en palabras.
 */
enum class MotivoSinSugerencia {
    /** El campo pide no sugerir (contraseña, número, correo, enlace…). */
    CAMPO_TIPO,
    /** El campo parece privado por sus pistas (tarjeta, clave, código…). */
    PISTA_SENSIBLE,
    /** El modo privado del teclado está encendido. */
    PRIVADO,
    /** La memoria personal todavía se estaba leyendo. */
    MEMORIA_SIN_LEER,
    /**
     * La memoria cifrada no se pudo leer (Keystore) y no hay copia del interruptor «Sugerencias»: por si la persona las
     * había apagado, no se muestran.
     */
    MEMORIA_FALLO,
    /** La persona apagó las sugerencias en «Mi memoria». */
    APAGADAS,
    /** La app no dejó leer el texto que hay junto al cursor. */
    SIN_TEXTO_APP,
    /** Había texto seleccionado o la app estaba armando una palabra (composición). */
    SELECCION_O_COMPOSICION,
    /** La palabra va pegada a un signo que no abre palabra («don't», «e-mail», «hola.mundo»). */
    SIGNO_PEGADO,
    /** El diccionario grande de ese idioma todavía se estaba cargando. */
    DICCIONARIO_CARGANDO,
    /** Ninguna palabra empieza así. */
    SIN_COINCIDENCIAS,
    /** Tras «palabra + espacio» no hay ninguna palabra que suela seguir. */
    SIN_PAR_SIGUIENTE,
}

/** 1.3.0 · Cómo está la memoria personal para decidir si se sugiere. */
internal enum class EstadoMemoriaSugerencias {
    LEYENDO, ENCENDIDAS, APAGADAS, FALLO_SIN_COPIA;

    companion object {
        /**
         * [sugerir]: el interruptor leído del archivo cifrado (null si no se leyó). [fallo]: la lectura falló.
         * [copia]: la copia del interruptor fuera del archivo (null si nunca se guardó, p. ej. si venía de la 0.3.x).
         * Leída → su interruptor. Falló con copia → la copia. Falló sin copia → no se sabe: no se sugiere.
         */
        fun de(sugerir: Boolean?, fallo: Boolean, copia: Boolean?): EstadoMemoriaSugerencias = when {
            sugerir != null -> if (sugerir) ENCENDIDAS else APAGADAS
            !fallo -> LEYENDO
            copia == null -> FALLO_SIN_COPIA
            copia -> ENCENDIDAS
            else -> APAGADAS
        }
    }
}

/** 1.3.0 · La regla de siempre para mostrar sugerencias, en una función pura (se prueba sin teléfono). */
internal object ReglaSugerencias {
    /**
     * null = se pueden mostrar. Revisión 1.3.0: el modo privado manda primero y después las pistas sensibles y
     * las contraseñas (permiteDictado falso): de esos campos el diagnóstico no anota nada, ni que se abrieron.
     */
    fun bloqueo(
        permiteSugerencias: Boolean,
        permiteDictado: Boolean,
        privado: Boolean,
        memoria: EstadoMemoriaSugerencias,
    ): MotivoSinSugerencia? = when {
        privado -> MotivoSinSugerencia.PRIVADO
        !permiteDictado -> MotivoSinSugerencia.PISTA_SENSIBLE
        !permiteSugerencias -> MotivoSinSugerencia.CAMPO_TIPO
        memoria == EstadoMemoriaSugerencias.LEYENDO -> MotivoSinSugerencia.MEMORIA_SIN_LEER
        memoria == EstadoMemoriaSugerencias.FALLO_SIN_COPIA -> MotivoSinSugerencia.MEMORIA_FALLO
        memoria == EstadoMemoriaSugerencias.APAGADAS -> MotivoSinSugerencia.APAGADAS
        else -> null
    }

    /** Con la palabra en curso y la barra vacía: ¿el diccionario aún cargaba o de verdad no hay coincidencias? */
    fun sinOpciones(diccionarioListo: Boolean): MotivoSinSugerencia =
        if (diccionarioListo) MotivoSinSugerencia.SIN_COINCIDENCIAS else MotivoSinSugerencia.DICCIONARIO_CARGANDO

    /** Al terminar de cargar el diccionario o la memoria, se vuelve a llenar la barra si quedó vacía por eso. */
    fun rellenarAlCargar(ultimo: MotivoSinSugerencia?, cargo: MotivoSinSugerencia): Boolean = ultimo == cargo
}

/**
 * 1.3.0 · Qué se anota y cuándo (lógica pura). Los bloqueos del campo nunca se cuentan por tecla, porque contar
 * teclas en una contraseña revelaría su largo:
 * - Modo privado y campo privado por sus pistas: no se cuenta nada (ni siquiera que se abrió).
 * - Campo que pide no sugerir, memoria leyendo, memoria fallida y sugerencias apagadas: una vez por campo abierto.
 * - Lo demás (sí salieron, sin coincidencias, signo pegado…) solo pasa en campos normales: se cuenta por tecla.
 */
internal class PoliticaDiagnostico {
    private var campo = Long.MIN_VALUE
    private val yaEnCampo = HashSet<MotivoSinSugerencia>()

    fun debeAnotar(motivo: MotivoSinSugerencia?, generacionCampo: Long): Boolean {
        if (motivo == MotivoSinSugerencia.PRIVADO || motivo == MotivoSinSugerencia.PISTA_SENSIBLE) return false
        if (motivo == null || motivo !in UNA_VEZ_POR_CAMPO) return true
        if (generacionCampo != campo) {
            campo = generacionCampo
            yaEnCampo.clear()
        }
        return yaEnCampo.add(motivo)
    }

    companion object {
        private val UNA_VEZ_POR_CAMPO = setOf(
            MotivoSinSugerencia.CAMPO_TIPO, MotivoSinSugerencia.MEMORIA_SIN_LEER,
            MotivoSinSugerencia.MEMORIA_FALLO, MotivoSinSugerencia.APAGADAS,
        )
    }
}

/**
 * 1.3.0 · Contadores del diagnóstico (lógica pura). Solo números por idioma y motivo, más cuántas veces sí salieron
 * sugerencias. No hay forma de pasarle texto: solo recibe un [Idioma] y un [MotivoSinSugerencia].
 */
internal class ContadoresSugerencias {
    private val conteos = IntArray(Idioma.entries.size * COLUMNAS)

    /** [motivo] null = sí salieron sugerencias. */
    fun sumar(idioma: Idioma, motivo: MotivoSinSugerencia?) {
        val i = indice(idioma, motivo)
        if (conteos[i] < TOPE) conteos[i]++
    }

    fun conteo(idioma: Idioma, motivo: MotivoSinSugerencia?): Int = conteos[indice(idioma, motivo)]

    fun total(idioma: Idioma): Int = (0 until COLUMNAS).sumOf { conteos[idioma.ordinal * COLUMNAS + it] }

    fun borrar() = conteos.fill(0)

    /** Para guardar: clave «es.SIN_COINCIDENCIAS» (o «es.MOSTRADAS») → número. Solo las que no son cero. */
    fun aMapa(): Map<String, Int> = buildMap {
        for (idioma in Idioma.entries) for (c in 0 until COLUMNAS) {
            val n = conteos[idioma.ordinal * COLUMNAS + c]
            if (n > 0) put(clave(idioma, MotivoSinSugerencia.entries.getOrNull(c)), n)
        }
    }

    /** Lee lo guardado; cualquier clave que no sea idioma + motivo conocido se ignora. */
    fun cargar(mapa: Map<String, *>) {
        borrar()
        for (idioma in Idioma.entries) for (c in 0 until COLUMNAS) {
            val n = mapa[clave(idioma, MotivoSinSugerencia.entries.getOrNull(c))] as? Int ?: continue
            conteos[idioma.ordinal * COLUMNAS + c] = n.coerceIn(0, TOPE)
        }
    }

    private fun indice(idioma: Idioma, motivo: MotivoSinSugerencia?) =
        idioma.ordinal * COLUMNAS + (motivo?.ordinal ?: MotivoSinSugerencia.entries.size)

    companion object {
        private val COLUMNAS = MotivoSinSugerencia.entries.size + 1
        const val TOPE = 999_999
        const val MOSTRADAS = "MOSTRADAS"

        fun clave(idioma: Idioma, motivo: MotivoSinSugerencia?): String =
            idioma.name.lowercase() + "." + (motivo?.name ?: MOSTRADAS)
    }
}

/**
 * 1.3.0 · «Diagnóstico de sugerencias»: cuenta, por idioma, cuántas veces salieron sugerencias y, cuando no,
 * por qué. Los números viven en memoria y se guardan en un archivo de preferencias aparte (solo números, sin
 * texto, sin Internet) cada [CADA] anotaciones y al cerrar el teclado. Se borran con «Borrar contadores».
 * Todo (leer el archivo, anotar, guardar) pasa en un hilo propio: nunca toca el disco en el hilo principal.
 */
class DiagnosticoSugerencias private constructor(contexto: Context) {
    private val app = contexto.applicationContext
    private val hilo = Executors.newSingleThreadExecutor { r -> Thread(r, "titans-diagnostico").apply { isDaemon = true } }
    private val contadores = ContadoresSugerencias()
    private var archivo: SharedPreferences? = null
    private var sinGuardar = 0

    init {
        hilo.execute { leerArchivo() }
    }

    private fun leerArchivo(): SharedPreferences = archivo ?: app.getSharedPreferences(ARCHIVO, Context.MODE_PRIVATE).also {
        archivo = it
        contadores.cargar(it.all)
    }

    internal fun anotar(idioma: Idioma, motivo: MotivoSinSugerencia?) = hilo.execute {
        leerArchivo()
        contadores.sumar(idioma, motivo)
        if (++sinGuardar >= CADA) guardarAhora()
    }

    /** Al cerrar el teclado: guarda lo pendiente (si hay). */
    fun guardar() = hilo.execute { if (sinGuardar > 0) guardarAhora() }

    /** Borra los contadores; [listo] corre en el hilo principal. */
    fun borrar(listo: () -> Unit = {}) = hilo.execute {
        val prefs = leerArchivo()
        contadores.borrar()
        sinGuardar = 0
        prefs.edit().clear().apply()
        app.mainExecutor.execute(listo)
    }

    /** Una fila por motivo con su número (solo las que no son cero), por idioma: «es» o «en». */
    data class Fila(val idioma: String, val motivo: MotivoSinSugerencia?, val conteo: Int)

    /** Las filas, leídas en el hilo del diagnóstico; [recibir] corre en el hilo principal. */
    fun filas(recibir: (List<Fila>) -> Unit) = hilo.execute {
        leerArchivo()
        val filas = Idioma.entries.flatMap { idioma ->
            (MotivoSinSugerencia.entries.map<MotivoSinSugerencia, MotivoSinSugerencia?> { it } + null)
                .map { Fila(idioma.name.lowercase(), it, contadores.conteo(idioma, it)) }
                .filter { it.conteo > 0 }
        }
        app.mainExecutor.execute { recibir(filas) }
    }

    private fun guardarAhora() {
        sinGuardar = 0
        val editor = leerArchivo().edit().clear()
        for ((clave, n) in contadores.aMapa()) editor.putInt(clave, n)
        editor.apply()
    }

    companion object {
        private const val ARCHIVO = "titans_diagnostico_sugerencias"
        private const val CADA = 40
        @Volatile private var compartido: DiagnosticoSugerencias? = null

        fun de(contexto: Context): DiagnosticoSugerencias =
            compartido ?: synchronized(this) {
                compartido ?: DiagnosticoSugerencias(contexto.applicationContext).also { compartido = it }
            }
    }
}
