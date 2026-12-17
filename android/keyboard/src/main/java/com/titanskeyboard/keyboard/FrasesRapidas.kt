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

/**
 * v0.2.7 · Frases rápidas (Constructor 1): correo, firma y respuestas que el usuario repite. Las guarda él;
 * un toque en el panel las escribe en el campo. Solo viven en el teléfono, cifradas con Android
 * Keystore en la carpeta sin copia de seguridad; nunca salen por Internet ni se escriben en registros.
 */
internal data class FraseRapida(val id: Long, val titulo: String, val texto: String)

internal object ReglasFrases {
    const val MAX_FRASES = 30
    const val MAX_TITULO = 40
    const val MAX_TEXTO = 500

    enum class Problema { VACIA, TITULO_LARGO, TEXTO_LARGO, TOPE, PARECE_SECRETO, NO_EXISTE }

    /** Un número largo (tarjeta, cuenta) o un Seguro Social no se guarda como frase. */
    private val numeroLargo = Regex("""(?:\d[ \-.]?){13,}""")
    private val seguroSocial = Regex("""\b\d{3}-\d{2}-\d{4}\b""")

    fun problema(titulo: String, texto: String): Problema? = when {
        texto.isBlank() -> Problema.VACIA
        titulo.length > MAX_TITULO -> Problema.TITULO_LARGO
        texto.length > MAX_TEXTO -> Problema.TEXTO_LARGO
        numeroLargo.containsMatchIn(texto) || seguroSocial.containsMatchIn(texto) ||
            numeroLargo.containsMatchIn(titulo) || seguroSocial.containsMatchIn(titulo) -> Problema.PARECE_SECRETO
        else -> null
    }

    /** Título que se ve en el botón: el que puso el usuario o el comienzo del texto. */
    fun rotulo(frase: FraseRapida): String =
        frase.titulo.trim().ifEmpty { frase.texto.trim().replace(Regex("\\s+"), " ").take(MAX_TITULO) }

    sealed interface Cambio {
        data class Hecho(val lista: List<FraseRapida>) : Cambio
        data class Rechazado(val problema: Problema) : Cambio
    }

    fun agregar(lista: List<FraseRapida>, titulo: String, texto: String): Cambio {
        if (lista.size >= MAX_FRASES) return Cambio.Rechazado(Problema.TOPE)
        problema(titulo.trim(), texto)?.let { return Cambio.Rechazado(it) }
        val id = (lista.maxOfOrNull { it.id } ?: 0L) + 1
        return Cambio.Hecho(lista + FraseRapida(id, titulo.trim(), texto))
    }

    fun editar(lista: List<FraseRapida>, id: Long, titulo: String, texto: String): Cambio {
        if (lista.none { it.id == id }) return Cambio.Rechazado(Problema.NO_EXISTE)
        problema(titulo.trim(), texto)?.let { return Cambio.Rechazado(it) }
        return Cambio.Hecho(lista.map { if (it.id == id) FraseRapida(id, titulo.trim(), texto) else it })
    }

    fun borrar(lista: List<FraseRapida>, id: Long): List<FraseRapida> = lista.filter { it.id != id }

    /**
     * ¿Se ofrecen aquí? Nunca en contraseñas, PIN, tarjetas ni campos con pistas sensibles
     * (PoliticaEditor.permiteDictado), ni en modo privado, ni con el teléfono bloqueado, ni si la app
     * pidió no aprender (incógnito: también hace permiteDictado falso).
     */
    fun ofrecer(campoPermiteAyudas: Boolean, privado: Boolean, bloqueado: Boolean): Boolean =
        campoPermiteAyudas && !privado && !bloqueado

    fun aJson(lista: List<FraseRapida>): String {
        val arreglo = JSONArray()
        lista.forEach { arreglo.put(JSONObject().put("id", it.id).put("titulo", it.titulo).put("texto", it.texto)) }
        return JSONObject().put("version", 1).put("frases", arreglo).toString()
    }

    fun deJson(texto: String): List<FraseRapida> {
        val arreglo = JSONObject(texto).getJSONArray("frases")
        require(arreglo.length() <= MAX_FRASES)
        return List(arreglo.length()) { indice ->
            val objeto = arreglo.getJSONObject(indice)
            FraseRapida(objeto.getLong("id"), objeto.getString("titulo"), objeto.getString("texto")).also {
                require(it.titulo.length <= MAX_TITULO && it.texto.length <= MAX_TEXTO && it.texto.isNotBlank())
            }
        }
    }
}

/** Disco cifrado (AES-GCM con llave de Android Keystore), igual que la memoria de escritura. */
internal class AlmacenFrases private constructor(private val app: android.app.Application) {
    private val disco = Executors.newSingleThreadExecutor()
    private val archivo = AtomicFile(File(app.noBackupFilesDir, "frases-v1.bin"))
    @Volatile private var actual: List<FraseRapida>? = null

    enum class Resultado { GUARDADO, RECHAZADO, ERROR }

    /** Devuelve la lista (o null si no se pudo leer) en el hilo principal. */
    fun consultar(recibir: (List<FraseRapida>?) -> Unit) {
        disco.execute {
            if (actual == null) actual = try { leer() } catch (_: Exception) { null }
            val lista = actual
            app.mainExecutor.execute { recibir(lista) }
        }
    }

    fun cambiar(cambio: (List<FraseRapida>) -> ReglasFrases.Cambio, completar: (Resultado, ReglasFrases.Problema?) -> Unit) {
        disco.execute {
            var problema: ReglasFrases.Problema? = null
            val resultado = try {
                val previo = actual ?: leer().also { actual = it }
                when (val nuevo = cambio(previo)) {
                    is ReglasFrases.Cambio.Rechazado -> {
                        problema = nuevo.problema
                        Resultado.RECHAZADO
                    }
                    is ReglasFrases.Cambio.Hecho -> {
                        guardar(nuevo.lista)
                        actual = nuevo.lista
                        Resultado.GUARDADO
                    }
                }
            } catch (_: Exception) {
                Resultado.ERROR
            }
            app.mainExecutor.execute { completar(resultado, problema) }
        }
    }

    /** Solo tras confirmar «Borrar todas» en FrasesActivity. */
    fun borrarTodo(completar: (Resultado) -> Unit) {
        disco.execute {
            val resultado = try {
                archivo.delete()
                check(!archivo.baseFile.exists())
                actual = emptyList()
                almacen().deleteEntry(ALIAS)
                Resultado.GUARDADO
            } catch (_: Exception) {
                Resultado.ERROR
            }
            app.mainExecutor.execute { completar(resultado) }
        }
    }

    private fun leer(): List<FraseRapida> {
        val bytes = try {
            archivo.readFully()
        } catch (error: java.io.FileNotFoundException) {
            if (archivo.baseFile.exists()) throw error
            return emptyList()
        }
        require(bytes.size in (IV + 16)..128_000)
        val cifrador = Cipher.getInstance(CIFRADO)
        val clave = almacen().getKey(ALIAS, null) as SecretKey
        cifrador.init(Cipher.DECRYPT_MODE, clave, GCMParameterSpec(128, bytes, 0, IV))
        val claro = cifrador.doFinal(bytes, IV, bytes.size - IV)
        return try { ReglasFrases.deJson(claro.decodeToString()) } finally { claro.fill(0) }
    }

    private fun guardar(lista: List<FraseRapida>) {
        val claro = ReglasFrases.aJson(lista).encodeToByteArray()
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
        private const val ALIAS = "titans.teclado.frases.v1"
        private const val CIFRADO = "AES/GCM/NoPadding"
        private const val IV = 12
        @Volatile private var compartido: AlmacenFrases? = null

        fun de(contexto: Context): AlmacenFrases =
            compartido ?: synchronized(this) {
                compartido ?: AlmacenFrases(contexto.applicationContext as android.app.Application).also { compartido = it }
            }
    }
}
