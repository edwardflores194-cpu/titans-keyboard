package com.titanskeyboard.keyboard

import android.app.Application
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * v0.2.7 · Lo que el teclado usa para sugerir: el diccionario grande, el motor «mi manera de escribir»
 * y la memoria personal de siempre. El texto escrito nunca se guarda entero ni sale del teléfono.
 */
internal class MotorPrediccion(private val contexto: Context) {
    val manera: AlmacenManera by lazy { AlmacenManera.de(contexto) }

    /** [personales] son las entradas de la memoria del usuario; [respaldo], lo de siempre si el diccionario aún carga. */
    fun completar(
        palabra: String,
        idioma: Idioma,
        correccion: String?,
        personales: List<String>,
        respaldo: () -> List<String>,
    ): List<String> {
        val diccionario = DiccionarioGrande.de(contexto, idioma)
        val delDiccionario = diccionario?.completar(palabra) ?: respaldo()
        return Prediccion.completar(palabra, correccion, manera.completar(palabra), personales, delDiccionario)
    }

    fun siguientes(anterior: String, idioma: Idioma, mayuscula: Boolean): List<String> =
        Prediccion.siguientes(manera.siguientes(anterior), SiguientesBase.para(anterior, idioma), mayuscula)

    /** Carga el diccionario en segundo plano antes de la primera tecla. */
    fun precargar(idioma: Idioma) {
        DiccionarioGrande.de(contexto, idioma)
    }
}

/** Carga perezosa de `assets/diccionario/palabras-<idioma>.txt`, en un hilo aparte (nunca en la tecla). */
internal object DiccionarioGrande {
    private val cargados = ConcurrentHashMap<Idioma, LexicoGrande>()
    private val pedidos = ConcurrentHashMap.newKeySet<Idioma>()
    private val hilo = Executors.newSingleThreadExecutor { r -> Thread(r, "titans-diccionario").apply { isDaemon = true } }

    fun de(contexto: Context, idioma: Idioma): LexicoGrande? {
        cargados[idioma]?.let { return it }
        if (pedidos.add(idioma)) {
            val app = contexto.applicationContext
            hilo.execute {
                try {
                    val nombre = "diccionario/palabras-" + idioma.name.lowercase() + ".txt"
                    val texto = app.assets.open(nombre).use { it.readBytes() }.decodeToString()
                    cargados[idioma] = LexicoGrande.desdeTexto(texto)
                } catch (_: Exception) {
                    // Sin diccionario se sigue con la lista corta de siempre; se puede reintentar luego.
                    pedidos.remove(idioma)
                }
            }
        }
        return null
    }
}

/**
 * Guarda el motor «mi manera de escribir» cifrado (AES-GCM con una llave de Android Keystore que nunca sale
 * del teléfono), en `noBackupFilesDir` (fuera de la copia de seguridad), sin Internet y sin registros.
 * Todo pasa en un solo hilo, así un borrado nunca se cruza con un guardado. Se guarda unos segundos
 * después del último cambio, no en cada tecla.
 */
class AlmacenManera private constructor(private val app: Application) {
    private val disco = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "titans-manera").apply { isDaemon = true } }
    private val archivo = AtomicFile(File(app.noBackupFilesDir, "manera-v1.bin"))
    private val preferencias = app.getSharedPreferences("titans_keyboard", Context.MODE_PRIVATE)
    @Volatile private var modelo: ManeraDeEscribir? = null
    @Volatile private var noSePudoLeer = false
    private var pendiente: ScheduledFuture<*>? = null

    init {
        if (encendido) disco.execute { cargar() }
    }

    /** De fábrica encendido (aprende solo); se apaga en su pantalla. */
    val encendido: Boolean get() = preferencias.getBoolean(CLAVE_ENCENDIDO, true)

    internal fun registrar(escrita: ExtraerPalabras.Escrita) {
        if (!encendido) return
        disco.execute {
            if (!encendido) return@execute
            val m = cargar() ?: return@execute
            val cambio = synchronized(m) { m.registrar(escrita.palabra, escrita.anterior, escrita.alInicio, hoy()) }
            if (cambio) programarGuardado()
        }
    }

    internal fun completar(prefijo: String): List<String> {
        if (!encendido) return emptyList()
        val m = modelo ?: return emptyList()
        return synchronized(m) { m.completar(prefijo) }
    }

    internal fun siguientes(anterior: String): List<String> {
        if (!encendido) return emptyList()
        val m = modelo ?: return emptyList()
        return synchronized(m) { m.siguientes(anterior) }
    }

    /** Lo que ve la pantalla: copia de las palabras aprendidas (no los pares). */
    internal class Vista(
        val encendido: Boolean,
        val palabras: List<ManeraDeEscribir.Palabra>,
        val enObservacion: Int,
        val pares: Int,
        val error: Boolean,
    )

    internal fun consultar(recibir: (Vista) -> Unit) {
        disco.execute {
            val m = cargar()
            val vista = if (m == null) Vista(encendido, emptyList(), 0, 0, true)
                else synchronized(m) { Vista(encendido, m.aprendidas(), m.enObservacion(), m.cantidadPares, false) }
            app.mainExecutor.execute { recibir(vista) }
        }
    }

    internal fun olvidar(palabra: String, listo: (Boolean) -> Unit) {
        disco.execute {
            val m = cargar()
            val ok = try {
                if (m != null && synchronized(m) { m.olvidar(palabra) }) guardarAhora()
                m != null
            } catch (_: Exception) { false }
            app.mainExecutor.execute { listo(ok) }
        }
    }

    /** «Borrar todo lo aprendido»: borra el archivo y la llave. Lo que aún no se había guardado, también. */
    internal fun borrarTodo(listo: (Boolean) -> Unit) {
        disco.execute {
            val ok = try {
                pendiente?.cancel(false)
                pendiente = null
                modelo?.let { synchronized(it) { it.borrarTodo() } }
                modelo = ManeraDeEscribir()
                noSePudoLeer = false
                archivo.delete()
                check(!archivo.baseFile.exists())
                almacen().deleteEntry(ALIAS)
                true
            } catch (_: Exception) { false }
            app.mainExecutor.execute { listo(ok) }
        }
    }

    /** Apagado: no se aprende ni se sugiere nada aprendido. Lo pendiente (aprendido mientras estaba encendido) se guarda ya. */
    internal fun encender(valor: Boolean, listo: () -> Unit) {
        preferencias.edit().putBoolean(CLAVE_ENCENDIDO, valor).commit()
        disco.execute {
            if (pendiente != null) {
                pendiente?.cancel(false)
                pendiente = null
                try { guardarAhora() } catch (_: Exception) { }
            }
            if (valor) cargar()
            app.mainExecutor.execute(listo)
        }
    }

    private fun cargar(): ManeraDeEscribir? {
        modelo?.let { return it }
        if (noSePudoLeer) return null
        return try {
            leer().also { modelo = it }
        } catch (_: Exception) {
            // Un fallo de Keystore no autoriza a reemplazar lo guardado por una lista vacía.
            noSePudoLeer = true
            null
        }
    }

    private fun programarGuardado() {
        pendiente?.cancel(false)
        pendiente = disco.schedule({
            pendiente = null
            try { guardarAhora() } catch (_: Exception) { }
        }, ESPERA_GUARDAR_MS, TimeUnit.MILLISECONDS)
    }

    private fun leer(): ManeraDeEscribir {
        val bytes = try {
            archivo.readFully()
        } catch (error: java.io.FileNotFoundException) {
            if (archivo.baseFile.exists()) throw error
            return ManeraDeEscribir()
        }
        require(bytes.size in (IV + 16)..MAXIMO_BYTES)
        val cifrador = Cipher.getInstance(CIFRADO)
        val clave = almacen().getKey(ALIAS, null) as SecretKey
        cifrador.init(Cipher.DECRYPT_MODE, clave, GCMParameterSpec(128, bytes, 0, IV))
        val claro = cifrador.doFinal(bytes, IV, bytes.size - IV)
        return try { ManeraDeEscribir.desdeTexto(claro.decodeToString()) } finally { claro.fill(0) }
    }

    private fun guardarAhora() {
        val m = modelo ?: return
        val claro = synchronized(m) { m.aTexto() }.encodeToByteArray()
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

    private fun hoy(): Int = (System.currentTimeMillis() / 86_400_000L).toInt()

    companion object {
        const val CLAVE_ENCENDIDO = "manera.aprender"
        private const val ALIAS = "titans.teclado.manera.v1"
        private const val CIFRADO = "AES/GCM/NoPadding"
        private const val IV = 12
        private const val MAXIMO_BYTES = 1_000_000
        private const val ESPERA_GUARDAR_MS = 4_000L
        @Volatile private var compartida: AlmacenManera? = null

        fun de(contexto: Context): AlmacenManera =
            compartida ?: synchronized(this) {
                compartida ?: AlmacenManera(contexto.applicationContext as Application).also { compartida = it }
            }
    }
}
