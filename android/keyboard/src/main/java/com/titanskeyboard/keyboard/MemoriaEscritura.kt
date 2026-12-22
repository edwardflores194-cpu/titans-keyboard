package com.titanskeyboard.keyboard

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject

/** Solo se consultan preferencias y términos ya descifrados en la ruta de cada tecla. */
class MemoriaEscritura private constructor(private val app: android.app.Application) {
    private val disco = Executors.newSingleThreadExecutor()
    private val archivo = AtomicFile(File(app.noBackupFilesDir, "vocabulario-v1.bin"))
    @Volatile private var actual: DiccionarioEscritura? = null

    /** 1.3.0 · true si la última lectura falló (Keystore o archivo dañado); la memoria queda sin usar. */
    @Volatile private var fallo = false

    /**
     * 1.3.0 · Copia del interruptor «Sugerencias» fuera del archivo cifrado (solo un sí o no, nada escrito), para
     * respetarlo aunque el archivo no se pueda leer.
     */
    private val espejo = app.getSharedPreferences("titans_keyboard", android.content.Context.MODE_PRIVATE)

    init {
        disco.execute { cargar() }
    }

    /** Lee una vez; un fallo de Keystore no autoriza sustituir los datos por una lista vacía (queda null). */
    private fun cargar() {
        espejo.contains(ESPEJO_SUGERIR) // 1.3.0: carga las preferencias aquí, fuera del hilo principal
        if (actual != null) return
        actual = try {
            // 1.4.0: los términos de fábrica se ponen en memoria al leer; nunca se escriben en el archivo.
            leer().copy(fabrica = TerminosDeFabrica.entradas()).also { fallo = false }
        } catch (_: Exception) {
            fallo = true
            null
        }
        actual?.let { reflejar(it) }
        actual?.sugerencias("a", "es")
        actual?.sugerencias("a", "en")
    }

    private fun reflejar(diccionario: DiccionarioEscritura) {
        if (!espejo.contains(ESPEJO_SUGERIR) || espejo.getBoolean(ESPEJO_SUGERIR, true) != diccionario.sugerir) {
            espejo.edit().putBoolean(ESPEJO_SUGERIR, diccionario.sugerir).apply()
        }
    }

    /**
     * 1.3.0 · ¿Se pueden mostrar sugerencias? Según el interruptor de la persona; «leyendo» mientras la memoria se lee
     * (unos milisegundos). Si la lectura falló, se usa la copia del interruptor: las sugerencias del diccionario
     * grande y de los pares siguen, sin la memoria personal y sin aprender ni guardar nada. Si además no hay copia
     * (venía de la 0.3.x), no se sabe si las había apagado: no se muestran ([EstadoMemoriaSugerencias.FALLO_SIN_COPIA]).
     * La copia solo se lee tras el fallo, cuando el hilo del disco ya cargó las preferencias.
     */
    internal val estadoSugerencias: EstadoMemoriaSugerencias
        get() {
            val leida = actual
            val fallida = fallo
            val copia = if (leida == null && fallida && espejo.contains(ESPEJO_SUGERIR)) espejo.getBoolean(ESPEJO_SUGERIR, true) else null
            return EstadoMemoriaSugerencias.de(leida?.sugerir, fallida, copia)
        }

    /** 1.3.0 · La memoria no se pudo leer: se sugiere solo con el diccionario (para el diagnóstico). */
    val sinMemoria: Boolean get() = actual == null && fallo

    val sugerenciasActivas: Boolean get() = estadoSugerencias == EstadoMemoriaSugerencias.ENCENDIDAS
    val correccionesActivas: Boolean get() = actual?.let { it.personalizar && it.corregir } == true

    fun sugerencias(prefijo: String, idioma: String): List<String> =
        actual?.sugerencias(prefijo, idioma).orEmpty()

    fun correccion(palabra: String, idioma: String): String? = actual?.correccion(palabra, idioma)

    /** v0.2.7: solo los términos que el usuario guardó (para mezclarlos con el diccionario grande). */
    fun personales(prefijo: String, idioma: String): List<String> =
        actual?.personales(prefijo, idioma).orEmpty()

    fun corregirDictado(texto: String, idioma: String): String =
        actual?.corregirDictado(texto, idioma) ?: texto

    fun aceptar(palabra: String, idioma: String) {
        val estado = actual ?: return
        if (estado.personalizar && estado.aprender && estado.sugerir) {
            actualizar({ it.aceptar(palabra, idioma) }) {}
        }
    }

    /**
     * 1.4.0 · «Aprender de mis correcciones del dictado»: lo llama la Revisión al insertar un texto dictado, solo
     * si el teclado ya comprobó que el campo lo permite (no contraseña ni sensible, sin modo privado ni teléfono
     * bloqueado). Con los interruptores apagados no se toca nada. Todo se queda en este archivo cifrado.
     */
    fun aprenderDeRevision(original: String, crudo: String, final: String, idioma: String) {
        val estado = actual ?: return
        if (!estado.personalizar || !estado.sugerir || !estado.aprender || !estado.aprenderCorrecciones) return
        actualizar({ it.aprenderDeRevision(original, crudo, final, idioma) }) {}
    }

    internal fun consultar(recibir: (DiccionarioEscritura?) -> Unit) {
        disco.execute {
            cargar()
            app.mainExecutor.execute { recibir(actual) }
        }
    }

    internal enum class Resultado { GUARDADO, INVALIDO, ERROR }

    /** Serializa lecturas y escrituras para que una aceptación pendiente no resucite datos borrados. */
    internal fun actualizar(
        cambio: (DiccionarioEscritura) -> DiccionarioEscritura,
        completar: (Resultado) -> Unit,
    ) {
        disco.execute {
            val resultado = try {
                val previo = checkNotNull(actual)
                val nuevo = cambio(previo)
                if (nuevo != previo) guardar(nuevo)
                actual = nuevo
                reflejar(nuevo)
                Resultado.GUARDADO
            } catch (_: IllegalArgumentException) {
                Resultado.INVALIDO
            } catch (_: Exception) {
                Resultado.ERROR
            }
            app.mainExecutor.execute { completar(resultado) }
        }
    }

    /** Solo se llama tras confirmar explícitamente el borrado completo en MemoriaActivity. */
    internal fun borrarTodo(completar: (Resultado) -> Unit) {
        disco.execute {
            val resultado = try {
                archivo.delete()
                check(!archivo.baseFile.exists())
                actual = DiccionarioEscritura(fabrica = TerminosDeFabrica.entradas())
                fallo = false
                reflejar(DiccionarioEscritura())
                almacen().deleteEntry(ALIAS)
                Resultado.GUARDADO
            } catch (_: Exception) {
                Resultado.ERROR
            }
            app.mainExecutor.execute { completar(resultado) }
        }
    }

    private fun leer(): DiccionarioEscritura {
        val bytes = try {
            archivo.readFully()
        } catch (error: java.io.FileNotFoundException) {
            if (archivo.baseFile.exists()) throw error
            return DiccionarioEscritura()
        }
        require(bytes.size in (IV + 16)..256_000)
        val cifrador = Cipher.getInstance(CIFRADO)
        val clave = almacen().getKey(ALIAS, null) as SecretKey
        cifrador.init(Cipher.DECRYPT_MODE, clave, GCMParameterSpec(128, bytes, 0, IV))
        val claro = cifrador.doFinal(bytes, IV, bytes.size - IV)
        val datos = try { JSONObject(claro.decodeToString()) } finally { claro.fill(0) }
        val lista = datos.getJSONArray("entradas")
        require(lista.length() <= DiccionarioEscritura.LIMITE)
        return DiccionarioEscritura(
            entradas = List(lista.length()) { indice ->
                val objeto = lista.getJSONObject(indice)
                EntradaEscritura(
                    ClaseEntrada.valueOf(objeto.getString("clase")),
                    objeto.getString("idioma"),
                    objeto.getString("texto"),
                    objeto.getString("origen"),
                    objeto.getInt("usos"),
                    objeto.optBoolean("aprendida", false),
                ).also { require(it.valida()) }
            },
            sugerir = datos.getBoolean("sugerir"),
            aprender = datos.getBoolean("aprender"),
            corregir = datos.getBoolean("corregir"),
            personalizar = datos.getBoolean("personalizar"),
            // 1.4.0: campos nuevos; un archivo de antes no los trae (valores de fábrica).
            fabricaActiva = datos.optBoolean("fabricaActiva", true),
            fabricaQuitadas = datos.optJSONArray("fabricaQuitadas")?.let { quitadas ->
                require(quitadas.length() <= 1_000)
                List(quitadas.length()) { quitadas.getString(it) }.toSet()
            }.orEmpty(),
            aprenderCorrecciones = datos.optBoolean("aprenderCorrecciones", false),
            candidatas = datos.optJSONArray("candidatas")?.let { lista2 ->
                require(lista2.length() <= AprendizajeDictado.TOPE_CANDIDATAS)
                List(lista2.length()) { indice ->
                    val objeto = lista2.getJSONObject(indice)
                    CandidataCorreccion(
                        objeto.getString("origen"), objeto.getString("texto"), objeto.getString("idioma"),
                        objeto.getInt("veces"), objeto.getLong("orden"),
                    )
                }.filter { it.valida() }
            }.orEmpty(),
        )
    }

    private fun guardar(diccionario: DiccionarioEscritura) {
        val entradas = JSONArray()
        for (entrada in diccionario.entradas) {
            entradas.put(JSONObject()
                .put("clase", entrada.clase.name)
                .put("idioma", entrada.idioma)
                .put("texto", entrada.texto)
                .put("origen", entrada.origen)
                .put("usos", entrada.usos)
                .apply { if (entrada.aprendida) put("aprendida", true) })
        }
        val candidatas = JSONArray()
        for (c in diccionario.candidatas) {
            candidatas.put(JSONObject()
                .put("origen", c.origen)
                .put("texto", c.texto)
                .put("idioma", c.idioma)
                .put("veces", c.veces)
                .put("orden", c.orden))
        }
        val claro = JSONObject()
            .put("entradas", entradas)
            .put("sugerir", diccionario.sugerir)
            .put("aprender", diccionario.aprender)
            .put("corregir", diccionario.corregir)
            .put("personalizar", diccionario.personalizar)
            .put("fabricaActiva", diccionario.fabricaActiva)
            .put("fabricaQuitadas", JSONArray(diccionario.fabricaQuitadas.toList()))
            .put("aprenderCorrecciones", diccionario.aprenderCorrecciones)
            .put("candidatas", candidatas)
            .toString().encodeToByteArray()
        val cifrador = Cipher.getInstance(CIFRADO)
        val cifrado = try {
            val clave = almacen().getKey(ALIAS, null) as? SecretKey ?: generarClave()
            cifrador.init(Cipher.ENCRYPT_MODE, clave)
            check(cifrador.iv.size == IV)
            cifrador.doFinal(claro)
        } finally {
            claro.fill(0)
        }
        val salida = archivo.startWrite()
        try {
            salida.write(cifrador.iv)
            salida.write(cifrado)
            archivo.finishWrite(salida)
        } catch (error: Exception) {
            archivo.failWrite(salida)
            throw error
        }
    }

    private fun almacen() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun generarClave(): SecretKey {
        val generador = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generador.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return generador.generateKey()
    }

    companion object {
        private const val ALIAS = "titans.teclado.memoria.v1"
        private const val ESPEJO_SUGERIR = "memoria.sugerir"
        private const val CIFRADO = "AES/GCM/NoPadding"
        private const val IV = 12
        @Volatile private var compartida: MemoriaEscritura? = null

        fun de(contexto: Context): MemoriaEscritura =
            compartida ?: synchronized(this) {
                compartida ?: MemoriaEscritura(contexto.applicationContext as android.app.Application).also { compartida = it }
            }
    }
}
